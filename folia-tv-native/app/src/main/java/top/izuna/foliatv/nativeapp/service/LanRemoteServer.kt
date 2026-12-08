package top.izuna.foliatv.nativeapp.service

import android.content.Context
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import top.izuna.foliatv.nativeapp.domain.BackgroundMode
import top.izuna.foliatv.nativeapp.domain.FoliaTrack
import top.izuna.foliatv.nativeapp.domain.SubtitleMode
import top.izuna.foliatv.nativeapp.domain.VisualizerMode
import top.izuna.foliatv.nativeapp.player.FoliaPlayerController
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap

/**
 * Embedded LAN Phone Companion Server (port 28970).
 * Allows any phone on the same Wi-Fi to search all sources (Local/USB, Navidrome, NetEase, QQ, KuGou),
 * tap any song to play immediately on TV, switch all 12 visualizers & 4 backgrounds, trigger AI themes,
 * and enter server/API URLs using the phone keyboard.
 */
class LanRemoteServer(
    private val context: Context,
    private val controller: FoliaPlayerController,
    val activePort: Int = 28970,
) : NanoHTTPD(activePort) {

    private val trackPool = ConcurrentHashMap<String, FoliaTrack>()

    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri ?: "/"
        if (session.method == Method.OPTIONS) {
            return withCors(newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, ""))
        }

        return try {
            when {
                uri == "/" || uri == "/remote" || uri == "/remote/" -> serveRemoteHtml()
                uri == "/api/state" -> jsonOk(controller.buildSnapshotJson())
                uri == "/api/config" && session.method == Method.GET -> jsonOk(controller.config.toJson())
                uri == "/api/config" && session.method == Method.POST -> {
                    val body = JSONObject(readBody(session))
                    controller.updateConfigFromJson(body)
                    jsonOk(controller.config.toJson())
                }
                uri == "/api/command" && session.method == Method.POST -> handleCommand(JSONObject(readBody(session)))
                uri == "/api/search" -> handleOmniSearch(session.parameters["q"]?.firstOrNull().orEmpty())
                uri == "/api/local/tracks" -> handleLocalTracks(rescan = false)
                uri == "/api/local/scan" && session.method == Method.POST -> handleLocalTracks(rescan = true)
                uri == "/api/play-track" && session.method == Method.POST -> handlePlayTrack(JSONObject(readBody(session)))
                else -> withCors(newFixedLengthResponse(Response.Status.NOT_FOUND, "application/json", """{"error":"Not found"}"""))
            }
        } catch (e: Exception) {
            withCors(
                newFixedLengthResponse(
                    Response.Status.INTERNAL_ERROR,
                    "application/json",
                    JSONObject().put("error", e.message ?: "Server error").toString(),
                ),
            )
        }
    }

    private fun handleCommand(cmd: JSONObject): Response {
        when (cmd.optString("type")) {
            "play-pause" -> controller.togglePlayPause()
            "play" -> controller.play()
            "pause" -> controller.pause()
            "next" -> controller.playNext()
            "previous" -> controller.playPrevious()
            "seek" -> controller.seekToSec(cmd.optDouble("timeSec", 0.0))
            "seek-delta" -> controller.seekDeltaSec(cmd.optDouble("deltaSec", 0.0))
            "loop" -> controller.cycleLoopMode()
            "set-visualizer" -> controller.setVisualizerMode(VisualizerMode.fromId(cmd.optString("mode")))
            "set-background" -> controller.setBackgroundMode(BackgroundMode.fromId(cmd.optString("mode")))
            "set-subtitle" -> controller.setSubtitleMode(SubtitleMode.fromId(cmd.optString("mode")))
            "offset-delta" -> controller.adjustLyricOffsetMs(cmd.optInt("deltaMs", 0))
            "ai-theme" -> controller.generateAiThemeForCurrent()
            "play-demo" -> controller.playDemoTrack()
            "play-queue-index" -> {
                val idx = cmd.optInt("index", -1)
                if (idx in controller.queue.indices) {
                    controller.playTrackList(controller.queue, idx)
                }
            }
        }
        return jsonOk(JSONObject().put("ok", true).put("snapshot", controller.buildSnapshotJson()))
    }

    private fun handleOmniSearch(query: String): Response {
        val tracks = runBlocking {
            controller.onlineClients.omniSearch(query, controller.config, controller.localScanner.cachedTracks)
        }
        val arr = JSONArray()
        tracks.forEach { t ->
            trackPool[t.id] = t
            arr.put(t.toJson())
        }
        return jsonOk(JSONObject().put("tracks", arr))
    }

    private fun handleLocalTracks(rescan: Boolean): Response {
        val tracks = if (rescan || controller.localScanner.cachedTracks.isEmpty()) {
            runBlocking { controller.localScanner.scanAll() }
        } else {
            controller.localScanner.cachedTracks
        }
        val arr = JSONArray()
        tracks.forEach { t ->
            trackPool[t.id] = t
            arr.put(t.toJson())
        }
        return jsonOk(JSONObject().put("tracks", arr))
    }

    private fun handlePlayTrack(body: JSONObject): Response {
        val id = body.optString("id")
        val track = trackPool[id] ?: controller.localScanner.cachedTracks.firstOrNull { it.id == id }
            ?: return withCors(newFixedLengthResponse(Response.Status.NOT_FOUND, "application/json", """{"error":"Track not found"}"""))
        controller.playSingleTrack(track)
        return jsonOk(JSONObject().put("ok", true).put("playing", track.toJson()))
    }

    private fun serveRemoteHtml(): Response {
        val stream = context.assets.open("remote/index.html")
        return newChunkedResponse(Response.Status.OK, "text/html; charset=utf-8", stream)
    }

    private fun readBody(session: IHTTPSession): String {
        val len = session.headers["content-length"]?.toIntOrNull() ?: 0
        if (len <= 0) return "{}"
        val buf = ByteArray(len)
        var read = 0
        while (read < len) {
            val n = session.inputStream.read(buf, read, len - read)
            if (n <= 0) break
            read += n
        }
        return String(buf, 0, read, Charsets.UTF_8)
    }

    private fun jsonOk(obj: JSONObject): Response =
        withCors(newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", obj.toString()))

    private fun withCors(r: Response): Response {
        r.addHeader("Access-Control-Allow-Origin", "*")
        r.addHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        r.addHeader("Access-Control-Allow-Headers", "*")
        return r
    }

    companion object {
        fun resolveLanIpv4(): String {
            return try {
                val ifaces = NetworkInterface.getNetworkInterfaces()
                while (ifaces != null && ifaces.hasMoreElements()) {
                    val iface = ifaces.nextElement()
                    if (!iface.isUp || iface.isLoopback) continue
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val a = addrs.nextElement()
                        if (a is Inet4Address && !a.isLoopbackAddress) {
                            return a.hostAddress ?: continue
                        }
                    }
                }
                "127.0.0.1"
            } catch (_: Exception) {
                "127.0.0.1"
            }
        }

        fun buildRemoteUrl(port: Int = 28970): String = "http://${resolveLanIpv4()}:$port/remote"
    }
}
