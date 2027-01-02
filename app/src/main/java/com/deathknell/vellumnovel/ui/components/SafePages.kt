package com.deathknell.vellumnovel.ui.components

import android.net.Uri
import android.os.Message
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.deathknell.vellumnovel.data.network.OpenedSites
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * What a site's page may do inside the app. It can be read and used, and no more: it gets no permissions, opens no
 * windows and no other apps, and starts no downloads. Another site only comes up when the reader says so.
 */
class SafePages(start: String) {
    private val allowed = HashSet<String>().apply { siteOf(start)?.let(::add) }
    private var landed = false

    /** Where the first page ended up, which may be another site than asked for. */
    fun landedOn(url: String) {
        if (!landed) siteOf(url)?.let { allowed += it; landed = true }
    }

    fun allow(url: String) { siteOf(url)?.let(allowed::add) }

    enum class Step { GO, ASK, STOP }

    /** What to do with a page that wants to open in place of the one that shows. */
    fun step(url: String): Step {
        val site = siteOf(url) ?: return Step.STOP
        return if (!landed || site in allowed) Step.GO else Step.ASK
    }

    companion object {
        /** "example.com" of a web address. Null for anything else, such as an address that starts another app. */
        fun siteOf(url: String): String? = url.toHttpUrlOrNull()?.let(OpenedSites::siteOf)

        /** The line for a source that sends its readers somewhere else, or null. */
        fun movedLine(name: String, home: String, now: String): String? {
            val from = siteOf(home) ?: return null
            val to = siteOf(now) ?: return null
            return if (from == to) null else "$name now opens $to"
        }

        fun lockDown(view: WebView) {
            view.settings.apply {
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = false
                setGeolocationEnabled(false)
                allowFileAccess = false
                allowContentAccess = false
            }
            view.setDownloadListener { _, _, _, _, _ -> }
        }
    }

    /** Says no to everything a page may ask for. [onLink] gets the address of a link that wanted a window of its own. */
    open class Chrome(private val onLink: (String) -> Unit) : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) { callback?.invoke(origin, false, false) }
        override fun onShowFileChooser(webView: WebView?, filePathCallback: ValueCallback<Array<Uri>>?, fileChooserParams: FileChooserParams?): Boolean = false

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
            val hit = view.hitTestResult
            // Only a link the reader really touched. Scripts that open a window on any touch have no address here.
            if (isUserGesture && (hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE || hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)) {
                hit.extra?.takeIf { hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE }?.let(onLink)
            }
            return false
        }

        // Windows with a message are how pages scare people into tapping. The page's own text still shows.
        override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult): Boolean { result.cancel(); return true }
        override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult): Boolean { result.cancel(); return true }
        override fun onJsPrompt(view: WebView?, url: String?, message: String?, defaultValue: String?, result: JsPromptResult): Boolean { result.cancel(); return true }
        override fun onJsBeforeUnload(view: WebView?, url: String?, message: String?, result: JsResult): Boolean { result.confirm(); return true }
    }
}

/** Shown when a page wants to send the reader to another site. */
@Composable
internal fun LeaveBar(url: String, onOpen: () -> Unit, onStay: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text("This page wants to open ${SafePages.siteOf(url) ?: "another site"}. It may be an ad.", style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onOpen) { Text("Open it") }
                TextButton(onClick = onStay) { Text("Stay here") }
            }
        }
    }
}
