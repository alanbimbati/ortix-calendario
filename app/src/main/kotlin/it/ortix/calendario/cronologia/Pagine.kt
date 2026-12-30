package it.ortix.calendario.cronologia

import android.annotation.SuppressLint
import android.content.Intent
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import it.ortix.calendario.ui.Model
import it.ortix.calendario.ui.Page

/* Le pagine 3D stanno nell'APK. Ortix ha il permesso di rete (per Syncthing): qui dentro non si usa mai.
   Ogni richiesta è servita dall'app; quelle verso altri indirizzi ricevono un rifiuto. */

private const val HOST = "appassets.androidplatform.net"
private val MIME = mapOf("html" to "text/html", "js" to "text/javascript", "css" to "text/css", "json" to "application/json",
    "glb" to "model/gltf-binary", "svg" to "image/svg+xml", "png" to "image/png", "jpg" to "image/jpeg")

private val PAGINE_3D = setOf("viewer.html", "astrolabio.html", "mappe.html")

private fun refuse(code: Int, reason: String) = WebResourceResponse("text/plain", "utf-8", code, reason, null, "".byteInputStream())

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PagineScreen(m: Model, page: String, title: String) {
    var web by remember { mutableStateOf<WebView?>(null) }
    fun back() { web?.takeIf { it.canGoBack() }?.goBack() ?: m.back() }
    BackHandler { back() }
    Page(title, ::back) {
        AndroidView({ c ->
            WebView(c).apply {
                // Senza misure esplicite la WebView dentro Compose dà alla pagina un'altezza nulla e il 3D resta vuoto.
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.blockNetworkLoads = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse {
                        val path = req.url.path?.removePrefix("/")
                        if (req.url.host != HOST || path == null) return refuse(403, "Forbidden")
                        return runCatching {
                            WebResourceResponse(MIME[path.substringAfterLast('.')] ?: "application/octet-stream", "utf-8", c.assets.open("cronologia/$path"))
                                // Anche ciò che non passa di qui (WebSocket) non può uscire dall'app.
                                .apply { responseHeaders = mapOf("Content-Security-Policy" to "connect-src 'self' data: blob:") }
                        }.getOrElse { refuse(404, "Not found") }
                    }

                    override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                        if (req.url.host == HOST) {
                            // La guida rimanda anche alle pagine 3D: con una WebView vecchia resterebbero vuote.
                            val old = webViewVersion(c)
                            if (old !in 1 until WEB_3D || req.url.lastPathSegment !in PAGINE_3D) return false
                            m.message("Serve Android System WebView $WEB_3D o più recente: qui c'è la $old")
                            return true
                        }
                        // Solo su un tocco dell'utente, e solo collegamenti web: si aprono nel browser.
                        if (req.hasGesture() && req.url.scheme == "https") runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, req.url)) }
                            .onFailure { m.message("Nessun browser su questo telefono") }
                        return true
                    }
                }
                loadUrl("https://$HOST/www/$page")
                web = this
            }
        }, Modifier.fillMaxSize(), onRelease = { it.destroy() })
    }
}
