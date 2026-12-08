package top.izuna.foliatv

import java.net.URI
import java.util.Locale

/**
 * Host allowlist for `/api/lyric-proxy`, aligned with `folia-major/vite.config.ts`
 * plus AMLL TTML DB mirrors so QQ/KuGou/AMLL lyrics and album covers work without CORS issues.
 */
object LyricProxyAllowlist {
    private val exactHosts = setOf(
        "qq.com",
        "y.gtimg.cn",
        "kugou.com",
        "kgimg.com",
        "raw.githubusercontent.com",
        "cdn.jsdelivr.net",
        "fastly.jsdelivr.net",
        "gcore.jsdelivr.net",
        "amll-ttml-db.stevexmh.net",
    )

    private val suffixHosts = listOf(
        ".qq.com",
        ".kugou.com",
        ".kgimg.com",
        ".gtimg.cn",
    )

    fun isAllowed(urlStr: String): Boolean {
        val uri = try {
            URI(urlStr)
        } catch (_: Exception) {
            return false
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (exactHosts.contains(host)) return true
        return suffixHosts.any { host.endsWith(it) }
    }
}
