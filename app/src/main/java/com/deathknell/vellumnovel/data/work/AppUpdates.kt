package com.deathknell.vellumnovel.data.work

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import com.deathknell.vellumnovel.VellumApplication
import com.deathknell.vellumnovel.data.network.PlainError
import com.deathknell.vellumnovel.data.network.PlainException
import com.deathknell.vellumnovel.data.network.SiteAnswerException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** A version of the app on its releases page. */
@Serializable
data class AppRelease(
    val version: String,
    val url: String,
    val bytes: Long = 0L,
    /** The fingerprint GitHub gives for the file, or empty. */
    val sha256: String = "",
    val notes: String = ""
)

/** Reads the answer of the releases page. No Android in it, so it can be tested. */
object AppReleases {
    /** The newest release when it is newer than [current] and its file lies under [files], else null. */
    fun newer(answer: String, current: String, files: String): AppRelease? {
        val o = Json.parseToJsonElement(answer).jsonObject
        if (o.text("draft") == "true" || o.text("prerelease") == "true") return null
        val version = o.text("tag_name").removePrefix("v")
        if (!isNewer(version, current)) return null
        val file = o["assets"]?.jsonArray?.map { it.jsonObject }
            ?.firstOrNull { it.text("name").endsWith(".apk") && it.text("browser_download_url").startsWith(files) } ?: return null
        return AppRelease(
            version, file.text("browser_download_url"), file["size"]?.jsonPrimitive?.longOrNull ?: 0L,
            file.text("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:").orEmpty(), plainNotes(o.text("body"))
        )
    }

    private fun JsonObject.text(name: String) = this[name]?.jsonPrimitive?.contentOrNull.orEmpty()

    /** "2.10.0" is newer than "2.9.3". Anything that is no version is never newer. */
    fun isNewer(version: String, than: String): Boolean {
        val a = parts(version) ?: return false
        val b = parts(than) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
            if (d != 0) return d > 0
        }
        return false
    }

    private fun parts(v: String): List<Int>? = v.takeIf { Regex("\\d{1,5}(\\.\\d{1,5}){0,3}").matches(it) }?.split('.')?.map(String::toInt)

    /** What is new, without the marks and links GitHub adds. */
    internal fun plainNotes(body: String): String = body.substringBefore("**Full Changelog**").lineSequence()
        .map { it.trim().trimStart('#').replace("**", "").replace("`", "").trim() }
        .filter { it.isNotEmpty() && "http" !in it && it != "What's Changed" }
        .map { if (it.startsWith("* ")) "- " + it.drop(2) else it }
        .joinToString("\n").take(900)
}

data class AppUpdateState(
    val step: Step = Step.NONE,
    val release: AppRelease? = null,
    /** How much of the file is here, 0 to 1. */
    val part: Float = 0f,
    /** The reader pressed Update, so what happens is shown and it installs when it is ready. */
    val wanted: Boolean = false,
    /** What went wrong last, ready to show, or empty. */
    val problem: String = ""
) {
    enum class Step { NONE, CHECKING, CURRENT, FOUND, LOADING, READY, INSTALLING }

    val waits: Boolean get() = release != null && step != Step.INSTALLING
}

/**
 * Keeps the app itself up to date from its releases page. It looks when the app is opened, a few times a day at
 * most, and fetches a new version by itself on Wi-Fi. Installing always starts with the reader's tap, because
 * Android closes the app for it. Android takes only a file with the same signature as the installed app.
 */
class AppUpdates(
    private val context: Context,
    private val notes: CareState,
    private val scope: CoroutineScope,
    private val feed: String,
    private val files: String,
    private val current: String,
    /** False in the test app: the releases page has no file for it. */
    val works: Boolean,
    private val folder: File = File(context.cacheDir, "app_update"),
    /** Something is being written that a closing app would cut off. */
    private val appIsBusy: () -> Boolean = { false },
    private val onWifi: () -> Boolean = { isUnmetered(context) },
    private val fits: (File) -> Boolean = { isNewerCopyOfThisApp(context, it) },
    private val now: () -> Long = System::currentTimeMillis
) {
    private val _state = MutableStateFlow(AppUpdateState())
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private val client by lazy { OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build() }
    private var job: Job? = null
    private var lastTry = 0L
    private var remembered = false
    /** The reader was sent to the phone's settings to allow installing. */
    private var askedToAllow = false

    /** Called each time the app comes to the front. */
    fun appOpened() {
        if (!works) return
        if (askedToAllow) {
            askedToAllow = false
            if (mayInstall()) return install()
        }
        // Back in the app without having been closed: the reader said no to Android's question.
        _state.update { if (it.step == AppUpdateState.Step.INSTALLING) it.copy(step = AppUpdateState.Step.READY, wanted = false) else it }
        if (job?.isActive == true) return
        val due = notes.notes.value.let { it.appUpdates && now() - it.appCheckAt > EVERY } && now() - lastTry > RETRY_AFTER
        job = scope.launch(Dispatchers.IO) {
            recall()
            if (due) check(byHand = false)
        }
    }

    fun checkNow() {
        if (!works || job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) { check(byHand = true) }
    }

    /** The reader wants the new version: gets it when it is not here yet, then installs it. */
    fun update() {
        val release = _state.value.release ?: return
        if (_state.value.step == AppUpdateState.Step.READY) return install()
        _state.update { it.copy(wanted = true, problem = "") }
        val running = job?.takeIf { it.isActive }
        if (running != null && _state.value.step == AppUpdateState.Step.LOADING) return // it is loading already
        job = scope.launch(Dispatchers.IO) {
            // A look for new versions can be in its last moment. The tap counts all the same.
            try {
                running?.join()
            } catch (e: CancellationException) {
                running?.cancel()
                throw e
            }
            if (_state.value.let { it.step == AppUpdateState.Step.FOUND && it.wanted && it.problem.isEmpty() }) load(release)
        }
    }

    fun stop() {
        job?.cancel()
        _state.update { if (it.release == null) AppUpdateState() else it.copy(step = AppUpdateState.Step.FOUND, wanted = false, part = 0f) }
    }

    /** No more questions about this version. The More page still says it is there. */
    fun later() {
        _state.value.release?.let { r -> notes.update { it.copy(appLater = r.version) } }
        _state.update { it.copy(wanted = false, problem = "") }
    }

    fun setOn(on: Boolean) = notes.update { it.copy(appUpdates = on) }

    /** What an earlier start of the app found. */
    private fun recall() {
        if (remembered) return
        remembered = true
        val release = notes.notes.value.appRelease
        if (release == null || !AppReleases.isNewer(release.version, current)) {
            folder.deleteRecursively()
            if (release != null) notes.update { it.copy(appRelease = null) }
        } else _state.value = AppUpdateState(if (isHere(release)) AppUpdateState.Step.READY else AppUpdateState.Step.FOUND, release)
    }

    private suspend fun check(byHand: Boolean) {
        lastTry = now()
        val before = _state.value
        if (byHand) _state.value = before.copy(step = AppUpdateState.Step.CHECKING, problem = "")
        val toLoad: AppRelease? = try {
            val answer = client.newCall(Request.Builder().url(feed).header("Accept", "application/vnd.github+json").build()).execute().use { r ->
                if (!r.isSuccessful) throw SiteAnswerException(r.code, feed)
                r.body?.string().orEmpty()
            }
            val release = AppReleases.newer(answer, current, files)
            notes.update { it.copy(appCheckAt = now(), appRelease = release) }
            if (release == null) {
                _state.value = AppUpdateState(AppUpdateState.Step.CURRENT)
                folder.deleteRecursively()
                null
            } else if (isHere(release)) {
                _state.value = AppUpdateState(AppUpdateState.Step.READY, release)
                null
            } else if (onWifi() && notes.notes.value.appUpdates) release
            else {
                _state.value = AppUpdateState(AppUpdateState.Step.FOUND, release)
                null
            }
        } catch (e: CancellationException) {
            _state.value = before
            throw e
        } catch (e: Exception) {
            // A look nobody asked for fails in silence, and is tried again later.
            _state.value = if (byHand) before.copy(problem = PlainError.of(e)) else before
            null
        }
        if (toLoad != null) load(toLoad)
    }

    private suspend fun load(release: AppRelease) {
        _state.update { AppUpdateState(AppUpdateState.Step.LOADING, release, wanted = it.wanted) }
        val half = File(folder, "new.part")
        try {
            folder.deleteRecursively()
            folder.mkdirs()
            val sum = MessageDigest.getInstance("SHA-256")
            client.newCall(Request.Builder().url(release.url).build()).execute().use { r ->
                val body = r.body
                if (!r.isSuccessful || body == null) throw SiteAnswerException(r.code, release.url)
                val all = if (release.bytes > 0L) release.bytes else body.contentLength()
                var done = 0L
                var shown = 0
                half.outputStream().use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            sum.update(buffer, 0, n)
                            done += n
                            if (done > MOST_BYTES) throw PlainException(BROKEN)
                            val percent = if (all > 0L) (done * 100 / all).toInt().coerceAtMost(100) else 0
                            if (percent != shown) {
                                shown = percent
                                _state.update { it.copy(part = percent / 100f) }
                            }
                        }
                    }
                }
                if (release.bytes > 0L && done != release.bytes) throw IOException("cut short")
            }
            val print = sum.digest().joinToString("") { "%02x".format(it) }
            if (release.sha256.isNotEmpty() && !print.equals(release.sha256, ignoreCase = true)) throw PlainException(BROKEN)
            if (!fits(half)) throw PlainException(BROKEN)
            if (!half.renameTo(fileOf(release))) throw IOException("rename")
            val wanted = _state.value.wanted
            _state.value = AppUpdateState(AppUpdateState.Step.READY, release, 1f, wanted)
            if (wanted) install()
        } catch (e: CancellationException) {
            half.delete()
            throw e
        } catch (e: Exception) {
            half.delete()
            _state.update { AppUpdateState(AppUpdateState.Step.FOUND, release, wanted = it.wanted, problem = if (it.wanted) PlainError.of(e) else "") }
        }
    }

    private fun fileOf(release: AppRelease) = File(folder, "VellumNovel-${release.version}.apk")

    private fun isHere(release: AppRelease) = fileOf(release).let { it.isFile && (release.bytes <= 0L || it.length() == release.bytes) && fits(it) }

    fun mayInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    private fun install() {
        val release = _state.value.release ?: return
        if (appIsBusy()) {
            _state.update { it.copy(wanted = true, problem = "Books or a backup are being worked on. Try again when that is done.") }
            return
        }
        if (!mayInstall()) {
            // Android wants this switched on once for each app that installs something.
            askedToAllow = true
            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null))
            runCatching { context.startActivity(settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { installFailed("Allow VellumNovel to install apps in the phone's settings, then try again.") }
            return
        }
        _state.update { it.copy(step = AppUpdateState.Step.INSTALLING, wanted = true, problem = "") }
        scope.launch(Dispatchers.IO) {
            runCatching { hand(fileOf(release)) }.onFailure { installFailed("The new version could not be installed. Is there enough free space?") }
        }
    }

    /** Gives the file to Android. What comes of it arrives in [InstallAnswers]. */
    private fun hand(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(file.length())
        // From the second update on, newer phones need no question of their own.
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("app", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(context, id, Intent(context, InstallAnswers::class.java), flags).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    /** Null when the reader said no. */
    internal fun installFailed(problem: String?) = _state.update {
        it.copy(step = if (it.release == null) AppUpdateState.Step.NONE else AppUpdateState.Step.READY, wanted = problem != null, problem = problem.orEmpty())
    }

    companion object {
        private const val EVERY = 6 * 3_600_000L
        private const val RETRY_AFTER = 10 * 60_000L
        private const val MOST_BYTES = 300_000_000L
        private const val BROKEN = "The downloaded file is not right, so it was thrown away. Try again later."

        private fun isUnmetered(context: Context) =
            context.getSystemService(ConnectivityManager::class.java)?.let { it.activeNetwork != null && !it.isActiveNetworkMetered } == true

        private fun isNewerCopyOfThisApp(context: Context, file: File): Boolean = runCatching {
            val new = context.packageManager.getPackageArchiveInfo(file.path, 0) ?: return false
            val old = context.packageManager.getPackageInfo(context.packageName, 0)
            new.packageName == context.packageName && PackageInfoCompat.getLongVersionCode(new) > PackageInfoCompat.getLongVersionCode(old)
        }.getOrDefault(false)
    }
}

/** Android's answers about an install. When it works the app is closed before anything arrives. */
class InstallAnswers : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updates = (context.applicationContext as? VellumApplication)?.container?.care?.appUpdates ?: return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val ask = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                runCatching { context.startActivity(ask!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { updates.installFailed("Android did not ask whether to install it. Try again.") }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> updates.installFailed(null)
            PackageInstaller.STATUS_FAILURE_STORAGE -> updates.installFailed("There is not enough free space on this phone.")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, PackageInstaller.STATUS_FAILURE_INVALID ->
                updates.installFailed("Android can't put this version over the one you have. Your library is untouched.")
            else -> updates.installFailed("Android did not install it. Your library is untouched.")
        }
    }
}
