package top.izuna.foliatv.nativeapp.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import top.izuna.foliatv.nativeapp.data.TvAppConfig
import top.izuna.foliatv.nativeapp.domain.FoliaTrack
import top.izuna.foliatv.nativeapp.domain.LyricDocument
import top.izuna.foliatv.nativeapp.domain.MusicSourceType
import top.izuna.foliatv.nativeapp.lyrics.LyricParser
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class NeteaseQrSession(val unikey: String, val qrUrl: String)
data class NeteaseQrCheckResult(val code: Int, val message: String, val cookie: String)

/**
 * Native OkHttp clients for NetEase Cloud Music (with TV QR Login), QQ Music, KuGou Music,
 * and Folia-style multi-source automatic word-level lyric matching.
 */
class OnlineMusicClients(
    private val navidromeClient: NavidromeClient,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
) {

    // -------- NetEase Cloud Music (NeteaseCloudMusicApiEnhanced) --------

    suspend fun neteaseCreateQr(apiBase: String): NeteaseQrSession? = withContext(Dispatchers.IO) {
        val base = apiBase.trim().trimEnd('/')
        if (base.isBlank()) return@withContext null
        val keyJson = getJson("$base/login/qr/key?timestamp=${System.currentTimeMillis()}") ?: return@withContext null
        val unikey = keyJson.optJSONObject("data")?.optString("unikey").orEmpty()
        if (unikey.isBlank()) return@withContext null
        val createJson = getJson("$base/login/qr/create?key=${enc(unikey)}&timestamp=${System.currentTimeMillis()}") ?: return@withContext null
        val qrUrl = createJson.optJSONObject("data")?.optString("qrurl").orEmpty()
        if (qrUrl.isBlank()) return@withContext null
        NeteaseQrSession(unikey, qrUrl)
    }

    suspend fun neteaseCheckQr(apiBase: String, unikey: String): NeteaseQrCheckResult = withContext(Dispatchers.IO) {
        val base = apiBase.trim().trimEnd('/')
        val json = getJson("$base/login/qr/check?key=${enc(unikey)}&timestamp=${System.currentTimeMillis()}")
            ?: return@withContext NeteaseQrCheckResult(-1, "网络请求失败", "")
        NeteaseQrCheckResult(
            code = json.optInt("code", -1),
            message = json.optString("message", ""),
            cookie = json.optString("cookie", ""),
        )
    }

    suspend fun searchNetease(apiBase: String, cookie: String, query: String): List<FoliaTrack> = withContext(Dispatchers.IO) {
        val base = apiBase.trim().trimEnd('/')
        if (base.isBlank() || query.isBlank()) return@withContext emptyList()
        val url = appendCookie("$base/cloudsearch?keywords=${enc(query)}&type=1&limit=30", cookie)
        val json = getJson(url) ?: return@withContext emptyList()
        val songs = json.optJSONObject("result")?.optJSONArray("songs") ?: return@withContext emptyList()
        val out = mutableListOf<FoliaTrack>()
        for (i in 0 until songs.length()) {
            val s = songs.optJSONObject(i) ?: continue
            val id = s.optLong("id").toString()
            val arArr = s.optJSONArray("ar")
            val artist = buildString {
                if (arArr != null) {
                    for (j in 0 until arArr.length()) {
                        if (j > 0) append(" / ")
                        append(arArr.optJSONObject(j)?.optString("name").orEmpty())
                    }
                }
            }.ifBlank { "未知歌手" }
            val al = s.optJSONObject("al")
            out.add(
                FoliaTrack(
                    id = "netease-$id",
                    remoteId = id,
                    title = s.optString("name", "Unknown"),
                    artist = artist,
                    album = al?.optString("name", "").orEmpty(),
                    durationSec = s.optLong("dt", 0L) / 1000.0,
                    source = MusicSourceType.NETEASE,
                    coverUrl = al?.optString("picUrl")?.takeIf { it.isNotBlank() },
                ),
            )
        }
        out
    }

    suspend fun getNeteaseHotSongs(apiBase: String, cookie: String): List<FoliaTrack> = withContext(Dispatchers.IO) {
        val base = apiBase.trim().trimEnd('/')
        if (base.isBlank()) return@withContext emptyList()
        // NetEase Hot Song Chart (id = 3778678)
        val url = appendCookie("$base/playlist/track/all?id=3778678&limit=40&offset=0", cookie)
        val json = getJson(url) ?: return@withContext emptyList()
        val songs = json.optJSONArray("songs") ?: return@withContext emptyList()
        val out = mutableListOf<FoliaTrack>()
        for (i in 0 until songs.length()) {
            val s = songs.optJSONObject(i) ?: continue
            val id = s.optLong("id").toString()
            val ar = s.optJSONArray("ar")?.optJSONObject(0)?.optString("name").orEmpty().ifBlank { "未知歌手" }
            val al = s.optJSONObject("al")
            out.add(
                FoliaTrack(
                    id = "netease-$id",
                    remoteId = id,
                    title = s.optString("name", "Unknown"),
                    artist = ar,
                    album = al?.optString("name", "").orEmpty(),
                    durationSec = s.optLong("dt", 0L) / 1000.0,
                    source = MusicSourceType.NETEASE,
                    coverUrl = al?.optString("picUrl")?.takeIf { it.isNotBlank() },
                ),
            )
        }
        out
    }

    suspend fun resolveNeteaseAudioUrl(apiBase: String, cookie: String, songId: String): String? = withContext(Dispatchers.IO) {
        val base = apiBase.trim().trimEnd('/')
        if (base.isBlank()) return@withContext null
        val v1 = getJson(appendCookie("$base/song/url/v1?id=$songId&level=exhigh", cookie))
        val url1 = v1?.optJSONArray("data")?.optJSONObject(0)?.optString("url").orEmpty()
        if (url1.startsWith("http")) return@withContext url1
        val legacy = getJson(appendCookie("$base/song/url?id=$songId", cookie))
        legacy?.optJSONArray("data")?.optJSONObject(0)?.optString("url")?.takeIf { it.startsWith("http") }
    }

    suspend fun fetchNeteaseLyrics(apiBase: String, cookie: String, songId: String): LyricDocument? = withContext(Dispatchers.IO) {
        val base = apiBase.trim().trimEnd('/')
        if (base.isBlank()) return@withContext null
        val json = getJson(appendCookie("$base/lyric/new?id=$songId", cookie))
            ?: getJson(appendCookie("$base/lyric?id=$songId", cookie))
            ?: return@withContext null
        val yrc = json.optJSONObject("yrc")?.optString("lyric").orEmpty()
        val lrc = json.optJSONObject("lrc")?.optString("lyric").orEmpty()
        val tlyric = json.optJSONObject("ytlrc")?.optString("lyric").orEmpty()
            .ifBlank { json.optJSONObject("tlyric")?.optString("lyric").orEmpty() }
        val roma = json.optJSONObject("yromalrc")?.optString("lyric").orEmpty()
            .ifBlank { json.optJSONObject("romalrc")?.optString("lyric").orEmpty() }

        if (yrc.isNotBlank()) {
            val doc = LyricParser.parse(yrc, "yrc", tlyric, roma, sourceLabel = "网易云逐字 YRC")
            if (doc.lines.isNotEmpty()) return@withContext doc
        }
        if (lrc.isNotBlank()) {
            val doc = LyricParser.parse(lrc, "lrc", tlyric, roma, sourceLabel = "网易云 LRC")
            if (doc.lines.isNotEmpty()) return@withContext doc
        }
        null
    }

    // -------- QQ Music (qq-music-api) --------

    suspend fun searchQq(apiBase: String, query: String): List<FoliaTrack> = withContext(Dispatchers.IO) {
        val base = apiBase.trim().trimEnd('/')
        if (base.isBlank() || query.isBlank()) return@withContext emptyList()
        val json = getJson("$base/getSearchByKey?key=${enc(query)}&limit=25&page=1") ?: return@withContext emptyList()
        val list = json.optJSONObject("response")?.optJSONObject("data")?.optJSONObject("song")?.optJSONArray("list")
            ?: json.optJSONObject("data")?.optJSONObject("song")?.optJSONArray("list")
            ?: return@withContext emptyList()
        val out = mutableListOf<FoliaTrack>()
        for (i in 0 until list.length()) {
            val s = list.optJSONObject(i) ?: continue
            val mid = s.optString("songmid").ifBlank { s.optString("mid") }
            if (mid.isBlank()) continue
            val singer = s.optJSONArray("singer")?.optJSONObject(0)?.optString("name").orEmpty().ifBlank { "未知歌手" }
            val albumMid = s.optString("albummid").ifBlank { s.optJSONObject("album")?.optString("mid").orEmpty() }
            val cover = if (albumMid.isNotBlank()) "https://y.gtimg.cn/music/photo_new/T002R500x500M000$albumMid.jpg" else null
            out.add(
                FoliaTrack(
                    id = "qq-$mid",
                    remoteId = mid,
                    title = s.optString("songname").ifBlank { s.optString("name", "Unknown") },
                    artist = singer,
                    album = s.optString("albumname").ifBlank { s.optJSONObject("album")?.optString("name").orEmpty() },
                    durationSec = s.optDouble("interval", 0.0),
                    source = MusicSourceType.QQ,
                    coverUrl = cover,
                ),
            )
        }
        out
    }

    suspend fun resolveQqAudioUrl(apiBase: String, songMid: String): String? = withContext(Dispatchers.IO) {
        val base = apiBase.trim().trimEnd('/')
        if (base.isBlank()) return@withContext null
        val json = getJson("$base/getMusicPlay?songmid=${enc(songMid)}") ?: return@withContext null
        val playUrl = json.optJSONObject("data")?.optJSONObject("playUrl")?.optJSONObject(songMid)?.optString("url").orEmpty()
        playUrl.takeIf { it.startsWith("http") }
    }

    suspend fun fetchQqLyrics(apiBase: String, songMid: String): LyricDocument? = withContext(Dispatchers.IO) {
        val base = apiBase.trim().trimEnd('/')
        if (base.isBlank()) return@withContext null
        val json = getJson("$base/getLyric?songmid=${enc(songMid)}") ?: return@withContext null
        val resp = json.optJSONObject("response") ?: json.optJSONObject("data") ?: json
        val lrc = resp.optString("lyric")
        val trans = resp.optString("trans")
        if (lrc.isBlank()) return@withContext null
        val doc = LyricParser.parse(lrc, null, trans, null, sourceLabel = "QQ音乐")
        doc.takeIf { it.lines.isNotEmpty() }
    }

    // -------- KuGou Music (KuGouMusicApi) --------

    suspend fun searchKugou(apiBase: String, query: String): List<FoliaTrack> = withContext(Dispatchers.IO) {
        val base = apiBase.trim().trimEnd('/')
        if (base.isBlank() || query.isBlank()) return@withContext emptyList()
        val json = getJson("$base/search?keywords=${enc(query)}&pagesize=25") ?: return@withContext emptyList()
        val list = json.optJSONObject("data")?.optJSONArray("lists") ?: return@withContext emptyList()
        val out = mutableListOf<FoliaTrack>()
        for (i in 0 until list.length()) {
            val s = list.optJSONObject(i) ?: continue
            val hash = s.optString("FileHash").ifBlank { s.optString("HQFileHash") }
            if (hash.isBlank()) continue
            out.add(
                FoliaTrack(
                    id = "kugou-$hash",
                    remoteId = hash,
                    title = s.optString("SongName", "Unknown").replace(Regex("<[^>]+>"), ""),
                    artist = s.optString("SingerName", "未知歌手").replace(Regex("<[^>]+>"), ""),
                    album = s.optString("AlbumName", ""),
                    durationSec = s.optDouble("Duration", 0.0),
                    source = MusicSourceType.KUGOU,
                ),
            )
        }
        out
    }

    suspend fun resolveKugouAudioUrl(apiBase: String, hash: String): String? = withContext(Dispatchers.IO) {
        val base = apiBase.trim().trimEnd('/')
        if (base.isBlank()) return@withContext null
        val json = getJson("$base/song/url?hash=${enc(hash)}") ?: return@withContext null
        val urls = json.optJSONArray("url")
        if (urls != null && urls.length() > 0) {
            val first = urls.optString(0)
            if (first.startsWith("http")) return@withContext first
        }
        json.optString("url").takeIf { it.startsWith("http") }
    }

    // -------- Unified Audio URL & Smart Lyric Auto-Match (Folia Omni Pipeline) --------

    suspend fun resolvePlayableUrl(track: FoliaTrack, config: TvAppConfig): String? {
        if (track.streamUrl.isNotBlank()) return track.streamUrl
        if (!track.localAudioPath.isNullOrBlank()) return File(track.localAudioPath).toURI().toString()
        return when (track.source) {
            MusicSourceType.NETEASE -> resolveNeteaseAudioUrl(config.neteaseApiBase, config.neteaseCookie, track.remoteId)
            MusicSourceType.QQ -> resolveQqAudioUrl(config.qqApiBase, track.remoteId)
            MusicSourceType.KUGOU -> resolveKugouAudioUrl(config.kugouApiBase, track.remoteId)
            else -> null
        }
    }

    suspend fun autoMatchLyrics(track: FoliaTrack, config: TvAppConfig): LyricDocument {
        // 1. Local sidecar lyric file
        if (!track.localLyricPath.isNullOrBlank()) {
            try {
                val f = File(track.localLyricPath)
                if (f.isFile && f.canRead()) {
                    val raw = f.readText(Charsets.UTF_8)
                    val doc = LyricParser.parse(raw, track.localLyricFormat, sourceLabel = "本地歌词")
                    if (doc.lines.isNotEmpty()) return doc
                }
            } catch (_: Exception) {
            }
        }

        // 2. Native source lyrics first
        when (track.source) {
            MusicSourceType.NAVIDROME -> {
                navidromeClient.getLyricsBySongId(config.navidromeUrl, config.navidromeUsername, config.navidromePassword, track.remoteId)
                    ?.let { return it }
            }
            MusicSourceType.NETEASE -> {
                fetchNeteaseLyrics(config.neteaseApiBase, config.neteaseCookie, track.remoteId)?.let { return it }
            }
            MusicSourceType.QQ -> {
                fetchQqLyrics(config.qqApiBase, track.remoteId)?.let { return it }
            }
            else -> {}
        }

        // 3. Cross-source smart lyric fallback: NetEase -> QQ (mirrors Folia auto-match chain)
        val query = "${track.title} ${track.artist}".trim()
        if (config.neteaseApiBase.isNotBlank()) {
            val hits = searchNetease(config.neteaseApiBase, config.neteaseCookie, query)
            hits.firstOrNull()?.let { best ->
                fetchNeteaseLyrics(config.neteaseApiBase, config.neteaseCookie, best.remoteId)?.let { return it }
            }
        }
        if (config.qqApiBase.isNotBlank()) {
            val hits = searchQq(config.qqApiBase, query)
            hits.firstOrNull()?.let { best ->
                fetchQqLyrics(config.qqApiBase, best.remoteId)?.let { return it }
            }
        }

        return LyricDocument.EMPTY
    }

    suspend fun omniSearch(query: String, config: TvAppConfig, localTracks: List<FoliaTrack>): List<FoliaTrack> {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        val results = mutableListOf<FoliaTrack>()
        // Local matches first
        results.addAll(
            localTracks.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.artist.contains(q, ignoreCase = true) ||
                    it.album.contains(q, ignoreCase = true)
            }.take(15),
        )
        if (config.navidromeUrl.isNotBlank()) {
            results.addAll(navidromeClient.search(config.navidromeUrl, config.navidromeUsername, config.navidromePassword, q).take(15))
        }
        if (config.neteaseApiBase.isNotBlank()) {
            results.addAll(searchNetease(config.neteaseApiBase, config.neteaseCookie, q).take(15))
        }
        if (config.qqApiBase.isNotBlank()) {
            results.addAll(searchQq(config.qqApiBase, q).take(15))
        }
        if (config.kugouApiBase.isNotBlank()) {
            results.addAll(searchKugou(config.kugouApiBase, q).take(15))
        }
        return results
    }

    private fun appendCookie(url: String, cookie: String): String {
        if (cookie.isBlank()) return url
        val b = url.toHttpUrlOrNull()?.newBuilder() ?: return url
        b.addQueryParameter("cookie", cookie)
        return b.build().toString()
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun getJson(url: String): JSONObject? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "FoliaTV/0.2.0 (Android TV)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                JSONObject(resp.body?.string().orEmpty())
            }
        } catch (_: Exception) {
            null
        }
    }
}
