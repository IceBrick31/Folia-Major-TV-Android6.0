package top.izuna.foliatv.nativeapp.domain

data class LyricWord(
    val text: String,
    val startSec: Double,
    val endSec: Double,
)

data class LyricLine(
    val startSec: Double,
    val endSec: Double,
    val fullText: String,
    val words: List<LyricWord>,
    val translation: String? = null,
    val romanization: String? = null,
    val isInterlude: Boolean = false,
    val isChorus: Boolean = false,
)

data class LyricDocument(
    val lines: List<LyricLine>,
    val isWordByWord: Boolean = false,
    val sourceLabel: String = "",
) {
    /**
     * Finds the active line index at [timeSec] using binary search.
     * Returns -1 before the first line.
     */
    fun findActiveLineIndex(timeSec: Double): Int {
        if (lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.lastIndex
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startSec <= timeSec) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }

    companion object {
        val EMPTY = LyricDocument(emptyList(), isWordByWord = false, sourceLabel = "")
    }
}
