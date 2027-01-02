package com.deathknell.vellumnovel.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.deathknell.vellumnovel.VellumApplication
import com.deathknell.vellumnovel.data.network.OpenedSites
import com.deathknell.vellumnovel.data.network.ResilientHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI

/**
 * Shows a site inside the app, so the reader can pass its human check by hand. The cookie the site
 * gives them is shared with the app's own requests. [onRetry] is Done: load the page again that
 * needed the check.
 */
@Composable
fun SourceBrowserDialog(
    url: String,
    sourceName: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        SourceBrowserPage(url, sourceName, onRetry, onDismiss)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun SourceBrowserPage(url: String, sourceName: String, onDone: () -> Unit, onClose: () -> Unit) {
    var address by remember(url) { mutableStateOf(url) }
    var progress by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WebView?>(null) }
    // The site's normal page is there: no human check on it, and no error.
    var normal by remember { mutableStateOf(false) }
    val container = (LocalContext.current.applicationContext as? VellumApplication)?.container
    val openedSites = container?.httpClient?.openedSites
    val guard = remember(url) { SafePages(url) }
    // Another site that the page wants to go to.
    var leaving by remember(url) { mutableStateOf<String?>(null) }
    // Where the site really opened, when that is another one than its source says.
    var moved by remember(url) { mutableStateOf<String?>(null) }
    val home = remember(sourceName, url) {
        runCatching { container?.sourceRegistry?.sourcesFlow?.value?.firstOrNull { it.meta.displayName == sourceName }?.meta?.webUrl }.getOrNull()?.ifBlank { null } ?: url
    }
    fun wants(to: String) {
        when (guard.step(to)) {
            SafePages.Step.GO -> web?.loadUrl(to)
            SafePages.Step.ASK -> leaving = to
            SafePages.Step.STOP -> Unit
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            web?.let {
                it.stopLoading()
                it.destroy()
            }
            web = null
        }
    }
    BackHandler { if (web?.canGoBack() == true) web?.goBack() else onClose() }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(
                        text = sourceName.ifBlank { "Website" },
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = hostOf(address),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { failed = false; web?.reload() }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Load the page again")
                }
            }
            Box(modifier = Modifier.fillMaxWidth().height(3.dp)) {
                if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            }

            moved?.let { HelpText(it, Modifier.padding(horizontal = Dimens.Page, vertical = 8.dp)) }
            leaving?.let { to -> LeaveBar(to, onOpen = { leaving = null; guard.allow(to); web?.loadUrl(to) }, onStay = { leaving = null }) }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            web = this
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            SafePages.lockDown(this)
                            settings.userAgentString?.takeIf { it.isNotBlank() }?.let { ResilientHttpClient.runtimeUserAgent = it }
                            CookieManager.getInstance().let {
                                it.setAcceptCookie(true)
                                it.setAcceptThirdPartyCookies(this, true)
                            }
                            webChromeClient = object : SafePages.Chrome(::wants) {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                private var refused = false

                                override fun onPageStarted(view: WebView?, newUrl: String?, favicon: Bitmap?) {
                                    failed = false
                                    refused = false
                                    normal = false
                                    if (!newUrl.isNullOrBlank()) address = newUrl
                                }

                                override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                                    runCatching { CookieManager.getInstance().flush() }
                                    val at = finishedUrl?.toHttpUrlOrNull() ?: return
                                    if (failed) return
                                    if (moved == null) moved = SafePages.movedLine(sourceName.ifBlank { "This source" }, home, at.toString())
                                    guard.landedOn(at.toString())
                                    if (refused) return
                                    view?.evaluateJavascript(OpenedSites.IS_CHECK_JS) { check ->
                                        if (check != "false") return@evaluateJavascript
                                        normal = true
                                        openedSites?.opened(at)
                                    }
                                }

                                override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
                                    if (request?.isForMainFrame == true) refused = true
                                }

                                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                                    if (request?.isForMainFrame == true) failed = true
                                }

                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val to = request?.url?.toString().orEmpty()
                                    // What is inside the page's own frames stays there. Only whole pages can lead away.
                                    if (request?.isForMainFrame != true) return SafePages.siteOf(to) == null
                                    return when (guard.step(to)) {
                                        SafePages.Step.GO -> false
                                        SafePages.Step.ASK -> { leaving = to; true }
                                        SafePages.Step.STOP -> true
                                    }
                                }
                            }
                            loadUrl(url)
                        }
                    }
                )
                if (failed) {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Column(modifier = Modifier.padding(Dimens.Page)) {
                            Notice(
                                title = "The page didn't load",
                                text = "Check your connection, then try again.",
                                icon = Icons.Rounded.WifiOff,
                                actionLabel = "Try again",
                                onAction = { failed = false; web?.reload() }
                            )
                        }
                    }
                }
            }

            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.Page, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(Dimens.Gap)
                ) {
                    Text(
                        if (normal) "The site let you in. If it asks something first, answer it. Then tap Done, and the app goes on from here."
                        else "If the site asks, show that you're human. Once its normal page is there, tap Done. Ads may tell you to tap Allow. You never need to.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    MainButton(
                        text = "Done",
                        onClick = {
                            runCatching { CookieManager.getInstance().flush() }
                            onDone()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

private fun hostOf(url: String): String =
    runCatching { URI(url).host }.getOrNull()?.removePrefix("www.") ?: url.substringAfter("://").substringBefore('/')
