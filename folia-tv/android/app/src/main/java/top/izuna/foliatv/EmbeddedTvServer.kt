package top.izuna.foliatv

import android.content.Context
import fi.iki.elonen.NanoHTTPD
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Embedded LAN HTTP Server (port 28970) running inside TvServerService.
 * Serves:
 *  - `/remote` (+ assets): Phone Companion Remote Web UI
 *  - `/api/remote/state`, `/api/remote/command`, `/api/remote/config`: Live phone <-> TV sync
 *  - `/api/lyric-proxy`: CORS-free native OkHttp relay for QQ/KuGou/AMLL lyrics & covers
 *  - `/api/tv-proxy/{source}/{encodedBase}/...`: CORS-free native relay for self-hosted NetEase/QQ/KuGou APIs
 *  - `/api/tv-local/...`: Local/USB music track list, Range-capable audio streaming, sidecar lyrics & covers
 */
class EmbeddedTvServer(
    private val context: Context,
    private val configStore: TvConfigStore,
    private val localScanner: LocalMusicScanner,
    port: Int = TvConfigStore.DEFAULT_LAN_PORT,
) : NanoHTTPD(port) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val commandQueue = ConcurrentLinkedQueue<JSONObject>()
    private val latestSnapshot = AtomicReference(
        JSONObject().apply {
            put("title", "Folia TV")
            put("artist", "")
            put("isPlaying", false)
            put("currentTimeSec", 0)
            put("durationSec", 0)
            put("visualizerMode", "classic")
            put("backgroundMode", "latent")
            put("lyricOffsetMs", 0)
        },
    )

    fun updatePlaybackSnapshot(snapshot: JSONObject) {
        latestSnapshot.set(snapshot)
    }

    fun enqueueCommand(command: JSONObject) {
        commandQueue.offer(command)
    }

    fun drainCommands(): JSONArray {
        val arr = JSONArray()
        var count = 0
        while (count < 50) {
            val next = commandQueue.poll() ?: break
            arr.put(next)
            count++
        }
        return arr
    }

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri ?: "/"
        if (session.method == Method.OPTIONS) {
            return withCors(newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, ""))
        }

        return try {
            when {
                uri == "/" || uri == "/remote" || uri == "/remote/" -> serveAsset("remote/index.html", "text/html; charset=utf-8")
                uri == "/remote.css" || uri == "/remote/remote.css" -> serveAsset("remote/remote.css", "text/css; charset=utf-8")
                uri == "/remote.js" || uri == "/remote/remote.js" -> serveAsset("remote/remote.js", "application/javascript; charset=utf-8")
                uri == "/api/remote/state" -> {
                    val body = JSONObject().put("ok", true).put("snapshot", latestSnapshot.get())
                    withCors(newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", body.toString()))
                }
                uri == "/api/remote/command" && session.method == Method.POST -> handleRemoteCommandPost(session)
                uri == "/api/remote/config" && session.method == Method.GET -> {
                    withCors(newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", configStore.readJson().toString()))
                }
                uri == "/api/remote/config" && session.method == Method.POST -> handleConfigPost(session)
                uri == "/api/lyric-proxy" -> handleLyricProxy(session)
                uri.startsWith("/api/tv-proxy/") -> handleTvApiProxy(session)
                uri == "/api/tv-local/tracks" -> {
                    val tracks = localScanner.listCachedTracksJson()
                    val body = JSONObject().put("tracks", tracks)
                    withCors(newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", body.toString()))
                }
                uri == "/api/tv-local/file" -> handleLocalAudioStream(session)
                uri == "/api/tv-local/lyric" -> handleLocalLyric(session)
                uri == "/api/tv-local/cover" -> handleLocalCover(session)
                else -> withCors(newFixedLengthResponse(Response.Status.NOT_FOUND, "application/json", """{"error":"Not found"}"""))
            }
        } catch (e: Exception) {
            withCors(
                newFixedLengthResponse(
                    Response.Status.INTERNAL_ERROR,
                    "application/json",
                    JSONObject().put("error", e.message ?: "Internal server error").toString(),
                ),
            )
        }
    }

    private fun readBodyBytes(session: IHTTPSession): ByteArray {
        val contentLength = session.headers["content-length"]?.toIntOrNull() ?: 0
        if (contentLength <= 0) return ByteArray(0)
        val buf = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            val n = session.inputStream.read(buf, read, contentLength - read)
            if (n <= 0) break
            read += n
        }
        return if (read == contentLength) buf else buf.copyOf(read)
    }

    private fun handleRemoteCommandPost(session: IHTTPSession): Response {
        val raw = String(readBodyBytes(session), Charsets.UTF_8)
        val cmd = JSONObject(raw)
        if (cmd.optString("type") == "update-config") {
            cmd.optJSONObject("patch")?.let { configStore.saveJson(it) }
        }
        enqueueCommand(cmd)
        return withCors(newFixedLengthResponse(Response.Status.OK, "application/json", """{"ok":true}"""))
    }

    private fun handleConfigPost(session: IHTTPSession): Response {
        val raw = String(readBodyBytes(session), Charsets.UTF_8)
        val saved = configStore.saveJson(JSONObject(raw))
        enqueueCommand(JSONObject().put("id", "cfg-${System.currentTimeMillis()}").put("type", "update-config").put("patch", saved))
        return withCors(newFixedLengthResponse(Response.Status.OK, "application/json", saved.toString()))
    }

    private fun handleLyricProxy(session: IHTTPSession): Response {
        val targetUrl = session.parms["url"]
            ?: return withCors(newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json", """{"error":"Missing url"}"""))
        if (!LyricProxyAllowlist.isAllowed(targetUrl)) {
            return withCors(newFixedLengthResponse(Response.Status.FORBIDDEN, "application/json", """{"error":"Domain not allowed"}"""))
        }
        return proxyHttpRequest(session, targetUrl)
    }

    private fun handleTvApiProxy(session: IHTTPSession): Response {
        // Path format: /api/tv-proxy/{source}/{encodedBase}/{restPath...}
        val stripped = session.uri.removePrefix("/api/tv-proxy/")
        val parts = stripped.split("/", limit = 3)
        if (parts.size < 2) {
            return withCors(newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json", """{"error":"Invalid proxy path"}"""))
        }
        val decodedBase = URLDecoder.decode(parts[1], "UTF-8").trimEnd('/')
        if (!decodedBase.startsWith("http://") && !decodedBase.startsWith("https://")) {
            return withCors(newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json", """{"error":"Invalid target base"}"""))
        }
        val restPath = if (parts.size == 3) "/${parts[2]}" else ""
        val qs = session.queryParameterString?.takeIf { it.isNotBlank() }?.let { "?$it" } ?: ""
        return proxyHttpRequest(session, "$decodedBase$restPath$qs")
    }

    fun proxyHttpRequest(session: IHTTPSession, targetUrl: String): Response {
        val reqBuilder = Request.Builder().url(targetUrl)
        val ignoredHeaders = setOf("host", "connection", "content-length", "origin", "referer", "accept-encoding")
        session.headers.forEach { (k, v) ->
            if (!ignoredHeaders.contains(k.lowercase(Locale.ROOT))) {
                reqBuilder.header(k, v)
            }
        }

        val methodName = session.method.name
        if (methodName == "POST" || methodName == "PUT" || methodName == "PATCH") {
            val bodyBytes = readBodyBytes(session)
            val contentType = session.headers["content-type"] ?: "application/json"
            reqBuilder.method(methodName, bodyBytes.toRequestBody(contentType.toMediaTypeOrNull()))
        } else {
            reqBuilder.method(methodName, null)
        }

        httpClient.newCall(reqBuilder.build()).execute().use { upstream ->
            val bytes = upstream.body?.bytes() ?: ByteArray(0)
            val contentType = upstream.header("Content-Type") ?: "application/octet-stream"
            val status = Response.Status.lookup(upstream.code) ?: Response.Status.OK
            val resp = newFixedLengthResponse(status, contentType, ByteArrayInputStream(bytes), bytes.size.toLong())
            upstream.headers("Set-Cookie").forEach { cookie ->
                resp.addHeader("Set-Cookie", cookie)
            }
            return withCors(resp)
        }
    }

    private fun handleLocalAudioStream(session: IHTTPSession): Response {
        val id = session.parms["id"] ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Missing id")
        val track = localScanner.getTrack(id) ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Track not found")
        val file = track.audioFile
        val mime = guessAudioMime(file)
        val fileLen = file.length()
        val rangeHeader = session.headers["range"]

        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            val rangeSpec = rangeHeader.removePrefix("bytes=").split("-")
            val start = rangeSpec.getOrNull(0)?.toLongOrNull() ?: 0L
            val end = rangeSpec.getOrNull(1)?.toLongOrNull()?.coerceAtMost(fileLen - 1) ?: (fileLen - 1)
            val contentLength = (end - start + 1).coerceAtLeast(0L)
            val fis = FileInputStream(file)
            fis.skip(start)
            val resp = newFixedLengthResponse(Response.Status.PARTIAL_CONTENT, mime, fis, contentLength)
            resp.addHeader("Accept-Ranges", "bytes")
            resp.addHeader("Content-Range", "bytes $start-$end/$fileLen")
            return withCors(resp)
        }

        val resp = newFixedLengthResponse(Response.Status.OK, mime, FileInputStream(file), fileLen)
        resp.addHeader("Accept-Ranges", "bytes")
        return withCors(resp)
    }

    private fun handleLocalLyric(session: IHTTPSession): Response {
        val id = session.parms["id"] ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Missing id")
        val file = localScanner.getTrack(id)?.lyricFile
            ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Lyric not found")
        val text = file.readText(Charsets.UTF_8)
        return withCors(newFixedLengthResponse(Response.Status.OK, "text/plain; charset=utf-8", text))
    }

    private fun handleLocalCover(session: IHTTPSession): Response {
        val id = session.parms["id"] ?: return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "Missing id")
        val file = localScanner.getTrack(id)?.coverFile
            ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Cover not found")
        val mime = if (file.extension.equals("png", ignoreCase = true)) "image/png" else "image/jpeg"
        return withCors(newFixedLengthResponse(Response.Status.OK, mime, FileInputStream(file), file.length()))
    }

    private fun serveAsset(assetPath: String, mime: String): Response {
        val stream = context.assets.open(assetPath)
        return newChunkedResponse(Response.Status.OK, mime, stream)
    }

    private fun guessAudioMime(file: File): String = when (file.extension.lowercase(Locale.ROOT)) {
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "m4a", "aac", "alac" -> "audio/mp4"
        "ogg" -> "audio/ogg"
        "opus" -> "audio/opus"
        "wav" -> "audio/wav"
        else -> "application/octet-stream"
    }

    private fun withCors(response: Response): Response {
        response.addHeader("Access-Control-Allow-Origin", "*")
        response.addHeader("Access-Control-Allow-Methods", "GET, POST, PUT, PATCH, DELETE, OPTIONS")
        response.addHeader("Access-Control-Allow-Headers", "*")
        return response
    }
}
