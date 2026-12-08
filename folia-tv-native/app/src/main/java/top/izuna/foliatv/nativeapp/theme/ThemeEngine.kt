package top.izuna.foliatv.nativeapp.theme

import android.graphics.Bitmap
import android.graphics.Color
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import top.izuna.foliatv.nativeapp.domain.FoliaThemePalette
import java.util.concurrent.TimeUnit

/**
 * Generates Folia atmospheric color themes either offline via Album Cover Palette extraction
 * or online via Gemini / OpenAI-compatible AI API based on song mood and lyrics.
 */
object ThemeEngine {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    fun extractFromBitmap(bitmap: Bitmap?): FoliaThemePalette {
        if (bitmap == null) return FoliaThemePalette()
        val p = Palette.from(bitmap).maximumColorCount(16).generate()
        val darkMuted = p.getDarkMutedColor(Color.parseColor("#0D1021"))
        val darkVibrant = p.getDarkVibrantColor(Color.parseColor("#1B1438"))
        val vibrant = p.getVibrantColor(Color.parseColor("#3B5BFF"))
        val lightVibrant = p.getLightVibrantColor(Color.parseColor("#F7C918"))
        val muted = p.getMutedColor(Color.parseColor("#E3345A"))

        return FoliaThemePalette(
            bgPrimary = darken(darkMuted, 0.45f),
            bgSecondary = darken(darkVibrant, 0.55f),
            bgOrbA = vibrant,
            bgOrbB = muted,
            bgOrbC = lightVibrant,
            accent = brightenIfDark(lightVibrant),
            textActive = Color.WHITE,
            textInactive = Color.argb(118, 244, 244, 248),
            textSubtitle = Color.argb(190, 224, 230, 248),
            moodLabel = "封面流光配色",
        )
    }

    suspend fun generateWithAi(
        title: String,
        artist: String,
        lyricSnippet: String,
        provider: String,
        apiBase: String,
        apiKey: String,
        model: String,
    ): FoliaThemePalette? = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext null
        val prompt = """
            You are Folia's music visual director. Return ONLY compact JSON with keys:
            {"bgPrimary":"#111428","bgSecondary":"#1c1230","bgOrbA":"#3b5bff","bgOrbB":"#e3345a","bgOrbC":"#f7c918","accent":"#f7c918","moodLabel":"4-char Chinese mood"}
            Song: $title - $artist
            Lyrics excerpt: ${lyricSnippet.take(500)}
        """.trimIndent()

        val rawJsonText = try {
            if (provider.equals("gemini", ignoreCase = true)) {
                callGemini(apiBase, apiKey, model.ifBlank { "gemini-2.5-flash" }, prompt)
            } else {
                callOpenAiCompatible(apiBase.ifBlank { "https://api.openai.com/v1" }, apiKey, model.ifBlank { "gpt-4o-mini" }, prompt)
            }
        } catch (_: Exception) {
            null
        } ?: return@withContext null

        parseThemeJson(rawJsonText)
    }

    private fun callGemini(apiBase: String, apiKey: String, model: String, prompt: String): String? {
        val base = apiBase.ifBlank { "https://generativelanguage.googleapis.com" }.trimEnd('/')
        val url = "$base/v1beta/models/$model:generateContent?key=$apiKey"
        val body = JSONObject().put(
            "contents",
            JSONArray().put(
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))),
            ),
        )
        val req = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val root = JSONObject(resp.body?.string().orEmpty())
            return root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
        }
    }

    private fun callOpenAiCompatible(apiBase: String, apiKey: String, model: String, prompt: String): String? {
        val base = apiBase.trimEnd('/')
        val url = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        val body = JSONObject()
            .put("model", model)
            .put(
                "messages",
                JSONArray().put(JSONObject().put("role", "user").put("content", prompt)),
            )
            .put("temperature", 0.7)
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val root = JSONObject(resp.body?.string().orEmpty())
            return root.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
        }
    }

    private fun parseThemeJson(text: String): FoliaThemePalette? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            val obj = JSONObject(text.substring(start, end + 1))
            FoliaThemePalette(
                bgPrimary = darken(Color.parseColor(obj.optString("bgPrimary", "#0D1021")), 0.75f),
                bgSecondary = darken(Color.parseColor(obj.optString("bgSecondary", "#1B1438")), 0.8f),
                bgOrbA = Color.parseColor(obj.optString("bgOrbA", "#3B5BFF")),
                bgOrbB = Color.parseColor(obj.optString("bgOrbB", "#E3345A")),
                bgOrbC = Color.parseColor(obj.optString("bgOrbC", "#F7C918")),
                accent = brightenIfDark(Color.parseColor(obj.optString("accent", "#F7C918"))),
                moodLabel = obj.optString("moodLabel", "AI 情绪配色").take(12),
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun darken(color: Int, factor: Float): Int {
        val r = (Color.red(color) * factor).toInt().coerceIn(6, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(6, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(10, 255)
        return Color.rgb(r, g, b)
    }

    private fun brightenIfDark(color: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        if (hsv[2] < 0.75f) hsv[2] = 0.92f
        if (hsv[1] < 0.35f) hsv[1] = 0.65f
        return Color.HSVToColor(hsv)
    }
}
