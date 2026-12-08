package top.izuna.foliatv.nativeapp.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import top.izuna.foliatv.nativeapp.domain.FoliaTrack
import top.izuna.foliatv.nativeapp.domain.LyricDocument
import top.izuna.foliatv.nativeapp.domain.LyricLine
import top.izuna.foliatv.nativeapp.domain.LyricWord
import top.izuna.foliatv.nativeapp.domain.MusicSourceType
import top.izuna.foliatv.nativeapp.lyrics.LyricParser
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * Native OpenSubsonic / Navidrome client matching Folia's `navidromeService.ts` protocol:
 * MD5(password + salt) authentication, random/starred/search3/playlist browsing,
 * direct audio streaming, cover art URLs, and OpenSubsonic structured lyrics.
 */
class NavidromeClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
) {

    fun buildAuthQuery(baseUrl: String, username: String, password: String, endpoint: String, extra: Map<String, String> = emptyMap()): String? {
        val base = baseUrl.trim().trimEnd('/')
        if (base.isBlank() || username.isBlank()) return null
        val urlBuilder = "$base/rest/$endpoint".toHttpUrlOrNull()?.newBuilder() ?: return null
        val salt = UUID.randomUUID().toString().replace("-", "").take(10)
        val token = md5Hex(password + salt)
        urlBuilder
            .addQueryParameter("u", username)
            .addQueryParameter("t", token)
            .addQueryParameter("s", salt)
            .addQueryParameter("v", "1.16.1")
            .addQueryParameter("c", "FoliaTV")
            .addQueryParameter("f", "json")
        extra.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        return urlBuilder.build().toString()
    }

    suspend fun getRandomSongs(baseUrl: String, username: String, password: String, size: Int = 50): List<FoliaTrack> =
        withContext(Dispatchers.IO) {
            val url = buildAuthQuery(baseUrl, username, password, "getRandomSongs", mapOf("size" to size.toString())) ?: return@withContext emptyList()
            val body = fetchJson(url) ?: return@withContext emptyList()
            val arr = body.optJSONObject("subsonic-response")
                ?.optJSONObject("randomSongs")
                ?.optJSONArray("song") ?: return@withContext emptyList()
            parseSongsArray(arr, baseUrl, username, password)
        }

    suspend fun search(baseUrl: String, username: String, password: String, query: String): List<FoliaTrack> =
        withContext(Dispatchers.IO) {
            val url = buildAuthQuery(
                baseUrl,
                username,
                password,
                "search3",
                mapOf("query" to query, "songCount" to "40", "albumCount" to "0", "artistCount" to "0"),
            ) ?: return@withContext emptyList()
            val body = fetchJson(url) ?: return@withContext emptyList()
            val arr = body.optJSONObject("subsonic-response")
                ?.optJSONObject("searchResult3")
                ?.optJSONArray("song") ?: return@withContext emptyList()
            parseSongsArray(arr, baseUrl, username, password)
        }

    suspend fun getStarredSongs(baseUrl: String, username: String, password: String): List<FoliaTrack> =
        withContext(Dispatchers.IO) {
            val url = buildAuthQuery(baseUrl, username, password, "getStarred2") ?: return@withContext emptyList()
            val body = fetchJson(url) ?: return@withContext emptyList()
            val arr = body.optJSONObject("subsonic-response")
                ?.optJSONObject("starred2")
                ?.optJSONArray("song") ?: return@withContext emptyList()
            parseSongsArray(arr, baseUrl, username, password)
        }

    suspend fun getLyricsBySongId(baseUrl: String, username: String, password: String, songId: String): LyricDocument? =
        withContext(Dispatchers.IO) {
            val url = buildAuthQuery(baseUrl, username, password, "getLyricsBySongId", mapOf("id" to songId)) ?: return@withContext null
            val body = fetchJson(url) ?: return@withContext null
            val list = body.optJSONObject("subsonic-response")
                ?.optJSONObject("lyricsList")
                ?.optJSONArray("structuredLyrics") ?: return@withContext null
            val first = list.optJSONObject(0) ?: return@withContext null
            val synced = first.optBoolean("synced", false)
            val linesArr = first.optJSONArray("line") ?: return@withContext null
            if (!synced || linesArr.length() == 0) return@withContext null

            val parsed = mutableListOf<Pair<Double, String>>()
            for (i in 0 until linesArr.length()) {
                val item = linesArr.optJSONObject(i) ?: continue
                val startSec = item.optLong("start", -1L) / 1000.0
                val text = item.optString("value", "").trim()
                if (startSec >= 0 && text.isNotEmpty()) {
                    parsed.add(startSec to text)
                }
            }
            if (parsed.isEmpty()) return@withContext null
            val lyricLines = parsed.mapIndexed { idx, (start, text) ->
                val nextStart = parsed.getOrNull(idx + 1)?.first
                val end = if (nextStart != null && nextStart > start + 0.2) nextStart - 0.04 else start + max(2.5, text.length * 0.22)
                val chars = text.map { it.toString() }
                val step = max(0.05, (end - start) / max(1, chars.size))
                val words = chars.mapIndexed { ci, ch -> LyricWord(ch, start + ci * step, start + (ci + 1) * step) }
                LyricLine(start, end, text, words)
            }
            LyricDocument(lyricLines, isWordByWord = false, sourceLabel = "Navidrome")
        }

    private fun parseSongsArray(arr: JSONArray, baseUrl: String, username: String, password: String): List<FoliaTrack> {
        val out = mutableListOf<FoliaTrack>()
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val songId = s.optString("id")
            if (songId.isBlank()) continue
            val coverId = s.optString("coverArt", songId)
            val streamUrl = buildAuthQuery(baseUrl, username, password, "stream", mapOf("id" to songId)) ?: continue
            val coverUrl = buildAuthQuery(baseUrl, username, password, "getCoverArt", mapOf("id" to coverId, "size" to "600"))
            out.add(
                FoliaTrack(
                    id = "navidrome-$songId",
                    remoteId = songId,
                    title = s.optString("title", "Unknown"),
                    artist = s.optString("artist", "Unknown"),
                    album = s.optString("album", ""),
                    durationSec = s.optDouble("duration", 0.0),
                    source = MusicSourceType.NAVIDROME,
                    streamUrl = streamUrl,
                    coverUrl = coverUrl,
                ),
            )
        }
        return out
    }

    private fun fetchJson(url: String): JSONObject? {
        return try {
            httpClient.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                JSONObject(resp.body?.string().orEmpty())
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        fun md5Hex(input: String): String =
            MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }
}
