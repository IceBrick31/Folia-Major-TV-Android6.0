package top.izuna.foliatv.nativeapp.data

import android.content.Context
import org.json.JSONObject
import top.izuna.foliatv.nativeapp.domain.BackgroundMode
import top.izuna.foliatv.nativeapp.domain.SubtitleMode
import top.izuna.foliatv.nativeapp.domain.VisualizerMode

data class TvAppConfig(
    val neteaseApiBase: String = "",
    val neteaseCookie: String = "",
    val qqApiBase: String = "",
    val kugouApiBase: String = "",
    val navidromeUrl: String = "",
    val navidromeUsername: String = "",
    val navidromePassword: String = "",
    val aiProvider: String = "gemini",
    val aiApiBase: String = "",
    val aiApiKey: String = "",
    val aiModel: String = "",
    val visualizerMode: VisualizerMode = VisualizerMode.CLASSIC,
    val backgroundMode: BackgroundMode = BackgroundMode.FLUID,
    val subtitleMode: SubtitleMode = SubtitleMode.TRANSLATION,
    val lyricFontScale: Float = 1.0f,
    val lyricOffsetMs: Int = 0,
    val overscanPx: Int = 20,
    val keepScreenOn: Boolean = true,
    val lanPort: Int = 28970,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("neteaseApiBase", neteaseApiBase)
        put("neteaseLoggedIn", neteaseCookie.isNotBlank())
        put("qqApiBase", qqApiBase)
        put("kugouApiBase", kugouApiBase)
        put("navidromeUrl", navidromeUrl)
        put("navidromeUsername", navidromeUsername)
        put("navidromePassword", navidromePassword)
        put("aiProvider", aiProvider)
        put("aiApiBase", aiApiBase)
        put("aiApiKey", aiApiKey)
        put("aiModel", aiModel)
        put("visualizerMode", visualizerMode.id)
        put("backgroundMode", backgroundMode.id)
        put("subtitleMode", subtitleMode.id)
        put("lyricFontScale", lyricFontScale.toDouble())
        put("lyricOffsetMs", lyricOffsetMs)
        put("overscanPx", overscanPx)
        put("keepScreenOn", keepScreenOn)
        put("lanPort", lanPort)
    }
}

class TvConfigStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("folia_tv_native_cfg", Context.MODE_PRIVATE)

    @Synchronized
    fun load(): TvAppConfig {
        val raw = prefs.getString(KEY, null) ?: return TvAppConfig()
        return try {
            val j = JSONObject(raw)
            TvAppConfig(
                neteaseApiBase = cleanUrl(j.optString("neteaseApiBase", "")),
                neteaseCookie = j.optString("neteaseCookie", ""),
                qqApiBase = cleanUrl(j.optString("qqApiBase", "")),
                kugouApiBase = cleanUrl(j.optString("kugouApiBase", "")),
                navidromeUrl = cleanUrl(j.optString("navidromeUrl", "")),
                navidromeUsername = j.optString("navidromeUsername", "").trim(),
                navidromePassword = j.optString("navidromePassword", ""),
                aiProvider = j.optString("aiProvider", "gemini"),
                aiApiBase = cleanUrl(j.optString("aiApiBase", "")),
                aiApiKey = j.optString("aiApiKey", "").trim(),
                aiModel = j.optString("aiModel", "").trim(),
                visualizerMode = VisualizerMode.fromId(j.optString("visualizerMode", "classic")),
                backgroundMode = BackgroundMode.fromId(j.optString("backgroundMode", "fluid")),
                subtitleMode = SubtitleMode.fromId(j.optString("subtitleMode", "translation")),
                lyricFontScale = j.optDouble("lyricFontScale", 1.0).toFloat().coerceIn(0.75f, 1.5f),
                lyricOffsetMs = j.optInt("lyricOffsetMs", 0).coerceIn(-10000, 10000),
                overscanPx = j.optInt("overscanPx", 20).coerceIn(0, 80),
                keepScreenOn = j.optBoolean("keepScreenOn", true),
                lanPort = j.optInt("lanPort", 28970).coerceIn(1024, 65535),
            )
        } catch (_: Exception) {
            TvAppConfig()
        }
    }

    @Synchronized
    fun save(config: TvAppConfig): TvAppConfig {
        val j = config.toJson().put("neteaseCookie", config.neteaseCookie)
        prefs.edit().putString(KEY, j.toString()).apply()
        return config
    }

    @Synchronized
    fun applyJsonPatch(patch: JSONObject): TvAppConfig {
        val cur = load()
        val updated = cur.copy(
            neteaseApiBase = if (patch.has("neteaseApiBase")) cleanUrl(patch.optString("neteaseApiBase")) else cur.neteaseApiBase,
            neteaseCookie = if (patch.has("neteaseCookie")) patch.optString("neteaseCookie") else cur.neteaseCookie,
            qqApiBase = if (patch.has("qqApiBase")) cleanUrl(patch.optString("qqApiBase")) else cur.qqApiBase,
            kugouApiBase = if (patch.has("kugouApiBase")) cleanUrl(patch.optString("kugouApiBase")) else cur.kugouApiBase,
            navidromeUrl = if (patch.has("navidromeUrl")) cleanUrl(patch.optString("navidromeUrl")) else cur.navidromeUrl,
            navidromeUsername = if (patch.has("navidromeUsername")) patch.optString("navidromeUsername").trim() else cur.navidromeUsername,
            navidromePassword = if (patch.has("navidromePassword")) patch.optString("navidromePassword") else cur.navidromePassword,
            aiProvider = if (patch.has("aiProvider")) patch.optString("aiProvider", "gemini") else cur.aiProvider,
            aiApiBase = if (patch.has("aiApiBase")) cleanUrl(patch.optString("aiApiBase")) else cur.aiApiBase,
            aiApiKey = if (patch.has("aiApiKey")) patch.optString("aiApiKey").trim() else cur.aiApiKey,
            aiModel = if (patch.has("aiModel")) patch.optString("aiModel").trim() else cur.aiModel,
            visualizerMode = if (patch.has("visualizerMode")) VisualizerMode.fromId(patch.optString("visualizerMode")) else cur.visualizerMode,
            backgroundMode = if (patch.has("backgroundMode")) BackgroundMode.fromId(patch.optString("backgroundMode")) else cur.backgroundMode,
            subtitleMode = if (patch.has("subtitleMode")) SubtitleMode.fromId(patch.optString("subtitleMode")) else cur.subtitleMode,
            lyricFontScale = if (patch.has("lyricFontScale")) patch.optDouble("lyricFontScale", cur.lyricFontScale.toDouble()).toFloat().coerceIn(0.75f, 1.5f) else cur.lyricFontScale,
            lyricOffsetMs = if (patch.has("lyricOffsetMs")) patch.optInt("lyricOffsetMs", cur.lyricOffsetMs).coerceIn(-10000, 10000) else cur.lyricOffsetMs,
            overscanPx = if (patch.has("overscanPx")) patch.optInt("overscanPx", cur.overscanPx).coerceIn(0, 80) else cur.overscanPx,
            keepScreenOn = if (patch.has("keepScreenOn")) patch.optBoolean("keepScreenOn", cur.keepScreenOn) else cur.keepScreenOn,
        )
        return save(updated)
    }

    private fun cleanUrl(raw: String): String {
        val t = raw.trim().trimEnd('/')
        return if (t.startsWith("http://") || t.startsWith("https://")) t else ""
    }

    companion object {
        private const val KEY = "config_v2"
    }
}
