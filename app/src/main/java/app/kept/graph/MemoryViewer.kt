package app.kept.graph

import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import app.kept.AppGraph
import app.kept.memory.KeptMemory

/**
 * relate-memory's memory graph viewer: the people, places and things memory knows, linked by the facts about them, with
 * the words each came from (a note by its name, a chat by its date) and a timeline of what was learned when.
 *
 * The page is made on the phone from memory and shown offline: JavaScript runs in it, but it can't load anything from
 * the network, and links never leave it.
 *
 * @param refresh Change it to load the page again, e.g. after memory learned something.
 */
@Composable
fun MemoryViewer(graph: AppGraph, modifier: Modifier = Modifier, refresh: Int = 0) {
    val dark = isSystemInDarkTheme()
    val page by produceState<Result<String>?>(null, dark, refresh) {
        value = runCatching { graph.memory.use { it.graphHtml(KeptMemory.USER, title = "Kept's memory", theme = if (dark) "dark" else "light", embedded = true) } }
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (val p = page) {
            null -> CircularProgressIndicator()
            else -> p.fold(
                onSuccess = { html ->
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                // Full size: with "wrap content" the page collapses to nothing.
                                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                                settings.javaScriptEnabled = true
                                settings.blockNetworkLoads = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                                }
                            }
                        },
                        update = { w ->
                            if (w.tag != html.hashCode()) { w.tag = html.hashCode(); w.loadDataWithBaseURL(null, html, "text/html", "utf-8", null) }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                },
                onFailure = { Text("Couldn't draw memory: ${it.message?.take(120)}") },
            )
        }
    }
}
