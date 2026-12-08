package top.izuna.foliatv.nativeapp.visualizer

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import top.izuna.foliatv.nativeapp.domain.FoliaThemePalette
import top.izuna.foliatv.nativeapp.domain.LyricLine
import top.izuna.foliatv.nativeapp.domain.LyricWord
import top.izuna.foliatv.nativeapp.domain.SubtitleMode
import kotlin.math.max
import kotlin.math.sin

/**
 * Shared Folia word-by-word progressive glow & sweep drawing utilities used across all 12 visualizers.
 */
object LyricDrawHelpers {

    data class WrappedRow(
        val words: List<LyricWord>,
        val width: Float,
    )

    fun wrapWords(words: List<LyricWord>, paint: Paint, maxWidth: Float): List<WrappedRow> {
        if (words.isEmpty()) return emptyList()
        val rows = mutableListOf<WrappedRow>()
        var current = mutableListOf<LyricWord>()
        var curW = 0f
        for (w in words) {
            val ww = paint.measureText(w.text)
            if (current.isNotEmpty() && curW + ww > maxWidth) {
                rows.add(WrappedRow(current, curW))
                current = mutableListOf(w)
                curW = ww
            } else {
                current.add(w)
                curW += ww
            }
        }
        if (current.isNotEmpty()) rows.add(WrappedRow(current, curW))
        return rows
    }

    /**
     * Draws a single row of words with Folia's signature word-by-word clip sweep,
     * active glow halo, and gentle vertical lift.
     */
    fun drawGlowWordRow(
        canvas: Canvas,
        row: WrappedRow,
        startX: Float,
        baselineY: Float,
        timeSec: Double,
        basePaint: Paint,
        activePaint: Paint,
        glowColor: Int,
        liftPx: Float = 4f,
    ) {
        var cursorX = startX
        val ascent = basePaint.ascent()
        val descent = basePaint.descent()

        for (word in row.words) {
            val ww = basePaint.measureText(word.text)
            val dur = max(0.05, word.endSec - word.startSec)
            val progress = ((timeSec - word.startSec) / dur).toFloat().coerceIn(0f, 1f)

            val yLift = if (progress > 0f && progress < 1f) {
                -sin(progress * Math.PI).toFloat() * liftPx
            } else if (progress >= 1f) {
                -liftPx * 0.25f
            } else {
                0f
            }

            // 1. Base dim word
            canvas.drawText(word.text, cursorX, baselineY + yLift, basePaint)

            // 2. Sweeping active illuminated portion
            if (progress > 0f) {
                val glowRadius = if (progress < 1f) 14f else 6f
                activePaint.setShadowLayer(glowRadius, 0f, 0f, glowColor)
                canvas.save()
                canvas.clipRect(
                    cursorX - 6f,
                    baselineY + ascent - 16f,
                    cursorX + ww * progress + 2f,
                    baselineY + descent + 16f,
                )
                canvas.drawText(word.text, cursorX, baselineY + yLift, activePaint)
                canvas.restore()
                activePaint.clearShadowLayer()
            }

            cursorX += ww
        }
    }

    fun resolveSubtitleText(line: LyricLine, mode: SubtitleMode): String? = when (mode) {
        SubtitleMode.NONE -> null
        SubtitleMode.TRANSLATION -> line.translation?.takeIf { it.isNotBlank() }
        SubtitleMode.ROMANIZATION -> line.romanization?.takeIf { it.isNotBlank() }
        SubtitleMode.BOTH -> listOfNotNull(
            line.romanization?.takeIf { it.isNotBlank() },
            line.translation?.takeIf { it.isNotBlank() },
        ).joinToString("  ·  ").takeIf { it.isNotBlank() }
    }

    fun drawBottomSubtitleOverlay(
        canvas: Canvas,
        w: Float,
        h: Float,
        line: LyricLine?,
        nextLine: LyricLine?,
        subtitleMode: SubtitleMode,
        palette: FoliaThemePalette,
        paint: Paint,
        overscanPx: Float,
    ) {
        if (line == null || subtitleMode == SubtitleMode.NONE) return
        val sub = resolveSubtitleText(line, subtitleMode)
        val displayText = sub ?: nextLine?.takeIf { !it.isInterlude }?.fullText
        if (displayText.isNullOrBlank()) return

        paint.textAlign = Paint.Align.CENTER
        paint.color = palette.textSubtitle
        paint.textSize = (h * 0.032f).coerceIn(22f, 36f)
        paint.setShadowLayer(8f, 0f, 2f, Color.argb(180, 0, 0, 0))
        canvas.drawText(displayText, w * 0.5f, h - overscanPx - 28f, paint)
        paint.clearShadowLayer()
    }

    fun seedHash(seed: String): Int {
        var h = 2166136261L
        for (c in seed) {
            h = h xor c.code.toLong()
            h = (h * 16777619L) and 0xffffffffL
        }
        return h.toInt()
    }

    fun pseudoRandom(seed: Int): Float {
        val x = sin(seed * 12.9898 + 78.233) * 43758.5453
        return (x - kotlin.math.floor(x)).toFloat()
    }
}
