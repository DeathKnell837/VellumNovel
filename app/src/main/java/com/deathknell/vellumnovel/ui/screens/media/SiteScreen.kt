package com.deathknell.vellumnovel.ui.screens.media

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.deathknell.vellumnovel.ui.components.LeaveBar
import com.deathknell.vellumnovel.ui.components.SafePages

/**
 * A service's own site inside the app, like a small browser: its reader, its player, its ads and its
 * rules. Before another site opens, the reader is asked.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SiteScreen(name: String, url: String, onClose: () -> Unit, onVisited: (String) -> Unit = {}) {
    val context = LocalContext.current
    val home = remember(url) { Uri.parse(url).host.orEmpty().split(".").takeLast(2).joinToString(".") }
    var title by remember { mutableStateOf(name) }
    var progress by remember { mutableFloatStateOf(0f) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var canBack by remember { mutableStateOf(false) }
    val guard = remember(url) { SafePages(url) }
    var leaving by remember(url) { mutableStateOf<String?>(null) }
    fun wants(to: String) {
        when (guard.step(to)) {
            SafePages.Step.GO -> web?.loadUrl(to)
            SafePages.Step.ASK -> leaving = to
            SafePages.Step.STOP -> Unit
        }
    }
    BackHandler { val w = web; if (w != null && w.canGoBack()) w.goBack() else onClose() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            IconButton(onClick = { web?.reload() }) { Icon(Icons.Rounded.Refresh, contentDescription = "Load again") }
            IconButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web?.url ?: url))) } }) {
                Icon(Icons.Rounded.OpenInBrowser, contentDescription = "Open in the phone's browser")
            }
        }
        if (progress in 0.01f..0.99f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        leaving?.let { to -> LeaveBar(to, onOpen = { leaving = null; guard.allow(to); web?.loadUrl(to) }, onStay = { leaving = null }) }
        AndroidView(
            factory = { ctx ->
                val holder = FrameLayout(ctx)
                val view = WebView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    SafePages.lockDown(this)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val to = request.url.toString()
                            if (!request.isForMainFrame) return SafePages.siteOf(to) == null
                            return when (guard.step(to)) {
                                SafePages.Step.GO -> false
                                SafePages.Step.ASK -> { leaving = to; true }
                                SafePages.Step.STOP -> true
                            }
                        }
                        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { canBack = view.canGoBack() }
                        override fun onPageFinished(view: WebView, url: String?) {
                            canBack = view.canGoBack()
                            if (url != null) guard.landedOn(url)
                            if (url != null && url.startsWith("https://") && Uri.parse(url).host.orEmpty().let { it == home || it.endsWith(".$home") }) onVisited(url)
                        }
                    }
                    webChromeClient = object : SafePages.Chrome(::wants) {
                        private var full: View? = null
                        override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress / 100f }
                        override fun onReceivedTitle(view: WebView, t: String?) { if (!t.isNullOrBlank()) title = t }
                        override fun onShowCustomView(view: View, callback: CustomViewCallback) { full = view; holder.addView(view) }
                        override fun onHideCustomView() { full?.let(holder::removeView); full = null }
                    }
                    loadUrl(url)
                }
                web = view
                holder.addView(view)
                holder
            },
            onRelease = { web?.destroy(); web = null },
            modifier = Modifier.fillMaxWidth().weight(1f).navigationBarsPadding()
        )
    }
}
