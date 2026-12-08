package top.izuna.foliatv.nativeapp.visualizer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import top.izuna.foliatv.nativeapp.domain.BackgroundMode
import top.izuna.foliatv.nativeapp.domain.FoliaThemePalette
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renders Folia's 4 atmospheric background modes at 60fps on Android 6.0+ hardware Canvas
 * without needing WebGL2 shaders.
 */
class BackgroundRenderer {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val coverPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dstRect = RectF()
    private val srcRect = Rect()

    private var lastCoverSource: Bitmap? = null
    private var softCoverCache: Bitmap? = null

    fun draw(
        canvas: Canvas,
        w: Float,
        h: Float,
        mode: BackgroundMode,
        palette: FoliaThemePalette,
        coverBitmap: Bitmap?,
        animSec: Float,
        pulse: Float,
    ) {
        if (w <= 0f || h <= 0f) return

        when (mode) {
            BackgroundMode.OBSIDIAN -> {
                canvas.drawColor(Color.parseColor("#060608"))
            }
            BackgroundMode.FLUID -> {
                drawFluid(canvas, w, h, palette, animSec, pulse)
            }
            BackgroundMode.LATENT -> {
                drawLatent(canvas, w, h, palette, animSec, pulse)
            }
            BackgroundMode.COVER_BLUR -> {
                drawSoftCover(canvas, w, h, palette, coverBitmap, animSec)
            }
        }

        // Subtle cinematic vignette so white/gold lyrics pop crisply across the living room
        if (mode != BackgroundMode.OBSIDIAN) {
            vignettePaint.shader = RadialGradient(
                w * 0.5f,
                h * 0.5f,
                maxOf(w, h) * 0.72f,
                intArrayOf(Color.TRANSPARENT, Color.argb(145, 5, 6, 10)),
                floatArrayOf(0.45f, 1.0f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w, h, vignettePaint)
        }
    }

    private fun drawFluid(
        canvas: Canvas,
        w: Float,
        h: Float,
        palette: FoliaThemePalette,
        t: Float,
        pulse: Float,
    ) {
        bgPaint.shader = LinearGradient(
            0f,
            0f,
            w,
            h,
            palette.bgPrimary,
            palette.bgSecondary,
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val rBase = maxOf(w, h) * (0.42f + pulse * 0.05f)
        drawOrb(
            canvas,
            w * (0.28f + 0.16f * sin(t * 0.27f)),
            h * (0.32f + 0.14f * cos(t * 0.21f)),
            rBase,
            withAlpha(palette.bgOrbA, 125),
        )
        drawOrb(
            canvas,
            w * (0.74f + 0.15f * cos(t * 0.23f)),
            h * (0.64f + 0.16f * sin(t * 0.19f)),
            rBase * 1.08f,
            withAlpha(palette.bgOrbB, 115),
        )
        drawOrb(
            canvas,
            w * (0.52f + 0.22f * sin(t * 0.17f + 1.8f)),
            h * (0.46f + 0.18f * cos(t * 0.25f + 0.7f)),
            rBase * 0.82f,
            withAlpha(palette.bgOrbC, 80),
        )
    }

    private fun drawLatent(
        canvas: Canvas,
        w: Float,
        h: Float,
        palette: FoliaThemePalette,
        t: Float,
        pulse: Float,
    ) {
        canvas.drawColor(Color.parseColor("#08090F"))
        val breath = 0.5f + 0.5f * sin(t * 0.6f)
        val radius = maxOf(w, h) * (0.55f + breath * 0.12f + pulse * 0.06f)
        drawOrb(canvas, w * 0.5f + sin(t * 0.18f) * w * 0.18f, h * 0.45f, radius, withAlpha(palette.bgOrbA, 95))
        drawOrb(canvas, w * 0.5f - cos(t * 0.15f) * w * 0.22f, h * 0.60f, radius * 0.85f, withAlpha(palette.bgOrbB, 85))
    }

    private fun drawSoftCover(
        canvas: Canvas,
        w: Float,
        h: Float,
        palette: FoliaThemePalette,
        coverBitmap: Bitmap?,
        t: Float,
    ) {
        if (coverBitmap == null || coverBitmap.isRecycled) {
            drawFluid(canvas, w, h, palette, t, 0f)
            return
        }
        val soft = getOrBuildSoftCover(coverBitmap)
        if (soft == null) {
            drawFluid(canvas, w, h, palette, t, 0f)
            return
        }
        // Slow subtle Ken Burns drift (recreates Folia FluidBackground feel at near-zero CPU cost)
        val scale = 1.16f + 0.04f * sin(t * 0.18f)
        val dw = w * scale
        val dh = h * scale
        val dx = (w - dw) * 0.5f + sin(t * 0.13f) * w * 0.03f
        val dy = (h - dh) * 0.5f + cos(t * 0.11f) * h * 0.03f
        srcRect.set(0, 0, soft.width, soft.height)
        dstRect.set(dx, dy, dx + dw, dy + dh)
        coverPaint.alpha = 215
        canvas.drawBitmap(soft, srcRect, dstRect, coverPaint)
        canvas.drawColor(Color.argb(120, 8, 9, 14))
    }

    /**
     * Downsamples the cover bitmap to 24x24 and upsamples to 96x96 (identical technique to
     * `folia-major/src/components/visualizer/backgrounds/common/FluidBackground.tsx`),
     * producing a silky GPU-filtered soft-focus wash with zero RenderScript dependency on Android 6.
     */
    private fun getOrBuildSoftCover(source: Bitmap): Bitmap? {
        if (source === lastCoverSource && softCoverCache != null && !softCoverCache!!.isRecycled) {
            return softCoverCache
        }
        return try {
            val tiny = Bitmap.createScaledBitmap(source, 20, 20, true)
            val soft = Bitmap.createScaledBitmap(tiny, 96, 96, true)
            if (tiny !== soft) tiny.recycle()
            lastCoverSource = source
            softCoverCache = soft
            soft
        } catch (_: Exception) {
            null
        }
    }

    private fun drawOrb(canvas: Canvas, cx: Float, cy: Float, radius: Float, centerColor: Int) {
        orbPaint.shader = RadialGradient(
            cx,
            cy,
            radius.coerceAtLeast(1f),
            intArrayOf(centerColor, Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, radius, orbPaint)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
}
