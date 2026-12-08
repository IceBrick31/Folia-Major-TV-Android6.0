package top.izuna.foliatv

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import com.getcapacitor.Bridge
import com.getcapacitor.BridgeWebViewClient
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit

/**
 * Extends Capacitor's BridgeWebViewClient so requests inside http://localhost for:
 *  - `/runtime-config.js` (dynamic runtime config from Android SharedPreferences)
 *  - `/api/lyric-proxy` (QQ/KuGou/AMLL CORS-free relay)
 *  - `/api/tv-proxy/...` (self-hosted NetEase/QQ/KuGou/Navidrome CORS-free relay)
 *  - `/api/tv-local/...` (TV storage & USB drive audio/lyric/cover files)
 * are transparently served by the local Android native runtime.
 */
class FoliaTvBridgeWebViewClient(bridge: Bridge) : BridgeWebViewClient(bridge) {

    private val localRelayClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url ?: return super.shouldInterceptRequest(view, request)
        val host = url.host ?: ""
        val path = url.path ?: ""

        if (host == "localhost" || host == "127.0.0.1") {
            if (path == "/runtime-config.js") {
                val store = TvServerService.configStoreInstance
                if (store != null) {
                    val js = store.renderRuntimeConfigJs(TvServerService.getLanRemoteUrl())
                    val bytes = js.toByteArray(Charsets.UTF_8)
                    return WebResourceResponse(
                        "application/javascript",
                        "utf-8",
                        200,
                        "OK",
                        mapOf("Cache-Control" to "no-store"),
                        ByteArrayInputStream(bytes),
                    )
                }
            }

            if (
                path == "/api/lyric-proxy" ||
                path.startsWith("/api/tv-proxy/") ||
                path.startsWith("/api/tv-local/")
            ) {
                return forwardToEmbeddedServer(request)
            }
        }

        return super.shouldInterceptRequest(view, request)
    }

    private fun forwardToEmbeddedServer(request: WebResourceRequest): WebResourceResponse {
        val port = TvServerService.activePort
        val encodedQuery = request.url.encodedQuery?.takeIf { it.isNotBlank() }?.let { "?$it" } ?: ""
        val target = "http://127.0.0.1:$port${request.url.encodedPath}$encodedQuery"

        return try {
            val reqBuilder = Request.Builder().url(target)
            request.requestHeaders?.forEach { (k, v) ->
                if (!k.equals("Host", ignoreCase = true)) {
                    reqBuilder.header(k, v)
                }
            }
            // Note: WebResourceRequest in Android WebView only exposes GET/HEAD bodies reliably;
            // POST requests to /api/tv-proxy should use CapacitorHttp or direct port 28970 if needed.
            if (request.method.equals("GET", ignoreCase = true) || request.method.equals("HEAD", ignoreCase = true)) {
                reqBuilder.method(request.method, null)
            } else {
                reqBuilder.method("GET", null)
            }

            val resp = localRelayClient.newCall(reqBuilder.build()).execute()
            val bodyStream = resp.body?.byteStream() ?: ByteArrayInputStream(ByteArray(0))
            val contentTypeHeader = resp.header("Content-Type") ?: "application/octet-stream"
            val mimeType = contentTypeHeader.substringBefore(";").trim()
            val charset = if (contentTypeHeader.contains("charset=", ignoreCase = true)) {
                contentTypeHeader.substringAfter("charset=").substringBefore(";").trim()
            } else {
                "utf-8"
            }

            val responseHeaders = LinkedHashMap<String, String>()
            responseHeaders["Access-Control-Allow-Origin"] = "*"
            responseHeaders["Access-Control-Allow-Headers"] = "*"
            resp.header("Accept-Ranges")?.let { responseHeaders["Accept-Ranges"] = it }
            resp.header("Content-Range")?.let { responseHeaders["Content-Range"] = it }
            resp.header("Content-Length")?.let { responseHeaders["Content-Length"] = it }

            WebResourceResponse(
                mimeType,
                charset,
                resp.code,
                resp.message.ifBlank { "OK" },
                responseHeaders,
                bodyStream,
            )
        } catch (e: Exception) {
            val err = """{"error":"${e.message ?: "Relay failed"}"}""".toByteArray(Charsets.UTF_8)
            WebResourceResponse(
                "application/json",
                "utf-8",
                502,
                "Bad Gateway",
                mapOf("Access-Control-Allow-Origin" to "*"),
                ByteArrayInputStream(err),
            )
        }
    }
}
