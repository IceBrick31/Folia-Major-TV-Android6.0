package top.izuna.foliatv

import android.content.Context
import org.json.JSONObject

/**
 * SharedPreferences-backed persistence for Folia TV runtime configuration
 * (NetEase / QQ / KuGou API bases, Navidrome credentials, AI provider, TV overscan, screen wake).
 */
class TvConfigStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun readJson(): JSONObject {
        val raw = prefs.getString(KEY_CONFIG_JSON, null)
        if (raw.isNullOrBlank()) {
            return defaultConfig()
        }
        return try {
            val parsed = JSONObject(raw)
            val merged = defaultConfig()
            val keys = parsed.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                merged.put(k, parsed.get(k))
            }
            merged
        } catch (_: Exception) {
            defaultConfig()
        }
    }

    @Synchronized
    fun saveJson(patchOrFull: JSONObject): JSONObject {
        val current = readJson()
        val keys = patchOrFull.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            current.put(k, patchOrFull.get(k))
        }
        prefs.edit().putString(KEY_CONFIG_JSON, current.toString()).apply()
        return current
    }

    fun renderRuntimeConfigJs(lanRemoteUrl: String): String {
        val cfg = readJson()
        val out = JSONObject()
        out.put("aiProvider", cfg.optString("aiProvider", "gemini"))
        out.put("neteaseApiBase", cfg.optString("neteaseApiBase", ""))
        out.put("qqApiBase", cfg.optString("qqApiBase", ""))
        out.put("kugouApiBase", cfg.optString("kugouApiBase", ""))
        out.put("useNativeCorsProxy", cfg.optBoolean("useNativeCorsProxy", true))
        out.put("navidromeUrl", cfg.optString("navidromeUrl", ""))
        out.put("navidromeUsername", cfg.optString("navidromeUsername", ""))
        out.put("navidromePassword", cfg.optString("navidromePassword", ""))
        out.put("tvLanRemoteUrl", lanRemoteUrl)
        return "window.__FOLIA_RUNTIME_CONFIG__ = Object.assign(window.__FOLIA_RUNTIME_CONFIG__ || {}, $out);"
    }

    companion object {
        private const val PREFS_NAME = "folia_tv_runtime_config"
        private const val KEY_CONFIG_JSON = "config_json"
        const val DEFAULT_LAN_PORT = 28970

        private fun defaultConfig(): JSONObject = JSONObject().apply {
            put("neteaseApiBase", "")
            put("qqApiBase", "")
            put("kugouApiBase", "")
            put("useNativeCorsProxy", true)
            put("navidromeUrl", "")
            put("navidromeUsername", "")
            put("navidromePassword", "")
            put("aiProvider", "gemini")
            put("aiApiBase", "")
            put("aiApiKey", "")
            put("aiModel", "")
            put("overscanPx", 24)
            put("keepScreenOn", true)
            put("tvRenderQuality", "balanced")
            put("lanPort", DEFAULT_LAN_PORT)
        }
    }
}
