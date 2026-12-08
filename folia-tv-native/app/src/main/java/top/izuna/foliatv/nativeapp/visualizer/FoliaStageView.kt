package top.izuna.foliatv.nativeapp.visualizer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View
import top.izuna.foliatv.nativeapp.domain.BackgroundMode
import top.izuna.foliatv.nativeapp.domain.FoliaThemePalette
import top.izuna.foliatv.nativeapp.domain.LyricDocument
import top.izuna.foliatv.nativeapp.domain.LyricLine
import top.izuna.foliatv.nativeapp.domain.SubtitleMode
import top.izuna.foliatv.nativeapp.domain.VisualizerMode
import top.izuna.foliatv.nativeapp.player.FoliaPlayerController
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Full-screen 60fps native Android TV lyric stage rendering all 12 Folia visualizers:
 * Classic, Lumiere, Fume, Partita, Cadenza, Pendolo, Monet, Tilt, Diorama, Nebbia, Hanabi, Still.
 */
class FoliaStageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var controller: FoliaPlayerController? = null

    private val bgRenderer = BackgroundRenderer()
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val coverRect = RectF()
    private val clipPath = Path()
    private val camera3d = Camera()
    private val matrix3d = Matrix()

    private var smoothScrollIndex = 0f
    private var lastFrameNanos = 0L
    private var animSec = 0f
    private var running = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            val dt = if (lastFrameNanos == 0L) 0.016f else ((frameTimeNanos - lastFrameNanos) / 1e9f).coerceIn(0.001f, 0.05f)
            lastFrameNanos = frameTimeNanos
            val playing = controller?.isPlaying() == true
            val mode = controller?.config?.visualizerMode ?: VisualizerMode.CLASSIC
            if (playing || mode != VisualizerMode.STILL) {
                animSec += dt
            }
            invalidate()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    init {
        basePaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        activePaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        subtitlePaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    override fun onDetachedFromWindow() {
        running = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val ctrl = controller ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cfg = ctrl.config
        val palette = ctrl.themePalette
        val doc = ctrl.lyrics
        val timeSec = ctrl.getLyricTimeSec()
        val playing = ctrl.isPlaying()
        val pulse = if (playing) (0.5f + 0.5f * sin(animSec * 3.8f)) else 0.1f

        val bgMode = if (cfg.visualizerMode == VisualizerMode.STILL) BackgroundMode.OBSIDIAN else cfg.backgroundMode
        bgRenderer.draw(canvas, w, h, bgMode, palette, ctrl.coverBitmap, animSec, pulse)

        val overscan = cfg.overscanPx.toFloat()
        val activeIdx = doc.findActiveLineIndex(timeSec)
        val targetScroll = max(0, activeIdx).toFloat()
        smoothScrollIndex += (targetScroll - smoothScrollIndex) * 0.14f

        if (doc.lines.isEmpty()) {
            drawNoLyricStage(canvas, w, h, ctrl, palette, overscan)
            return
        }

        val scale = cfg.lyricFontScale
        when (cfg.visualizerMode) {
            VisualizerMode.CLASSIC -> drawClassic(canvas, w, h, doc, activeIdx, timeSec, palette, cfg.subtitleMode, scale, overscan)
            VisualizerMode.LUMIERE -> drawLumiere(canvas, w, h, doc, activeIdx, timeSec, palette, cfg.subtitleMode, scale, overscan, pulse)
            VisualizerMode.FUME -> drawFume(canvas, w, h, doc, activeIdx, timeSec, palette, cfg.subtitleMode, scale, overscan)
            VisualizerMode.PARTITA -> drawPartita(canvas, w, h, doc, activeIdx, timeSec, palette, cfg.subtitleMode, scale, overscan)
            VisualizerMode.CADENZA -> drawCadenza(canvas, w, h, doc, activeIdx, timeSec, palette, cfg.subtitleMode, scale, overscan, pulse)
            VisualizerMode.PENDOLO -> drawPendolo(canvas, w, h, doc, activeIdx, timeSec, palette, cfg.subtitleMode, scale, overscan)
            VisualizerMode.MONET -> drawMonet(canvas, w, h, doc, activeIdx, timeSec, ctrl.coverBitmap, ctrl.currentTrack?.title.orEmpty(), ctrl.currentTrack?.artist.orEmpty(), palette, cfg.subtitleMode, scale, overscan)
            VisualizerMode.TILT -> drawTilt3d(canvas, w, h, doc, activeIdx, timeSec, palette, cfg.subtitleMode, scale, overscan)
            VisualizerMode.DIORAMA -> drawDiorama(canvas, w, h, doc, activeIdx, timeSec, palette, cfg.subtitleMode, scale, overscan, pulse)
            VisualizerMode.NEBBIA -> drawNebbia(canvas, w, h, doc, activeIdx, timeSec, palette, cfg.subtitleMode, scale, overscan)
            VisualizerMode.HANABI -> drawHanabi(canvas, w, h, doc, activeIdx, timeSec, palette, cfg.subtitleMode, scale, overscan)
            VisualizerMode.STILL -> drawStill(canvas, w, h, doc, activeIdx, timeSec, ctrl.coverBitmap, ctrl.currentTrack?.title.orEmpty(), ctrl.currentTrack?.artist.orEmpty(), palette, cfg.subtitleMode, scale, overscan)
        }

        // Subtle top-left now playing header badge
        drawTopHeader(canvas, w, ctrl, palette, overscan)
    }

    // 1. CLASSIC — Folia's signature GlowWord spring-scrolled list
    private fun drawClassic(
        canvas: Canvas,
        w: Float,
        h: Float,
        doc: LyricDocument,
        activeIdx: Int,
        timeSec: Double,
        palette: FoliaThemePalette,
        subMode: SubtitleMode,
        scale: Float,
        overscan: Float,
    ) {
        val centerY = h * 0.48f
        val rowSpacing = h * 0.145f * scale
        val maxW = w - overscan * 2 - w * 0.14f
        val startRange = max(0, activeIdx - 3)
        val endRange = min(doc.lines.lastIndex, max(0, activeIdx) + 4)

        for (i in startRange..endRange) {
            val line = doc.lines[i]
            val delta = i - smoothScrollIndex
            val y = centerY + delta * rowSpacing
            val dist = abs(delta)
            val isActive = i == activeIdx

            val fontSize = (h * (if (isActive) 0.062f else 0.044f) * scale).coerceIn(26f, 84f)
            val alpha = (255 * (1f - dist * 0.28f).coerceIn(0.14f, 1f)).toInt()

            basePaint.textSize = fontSize
            activePaint.textSize = fontSize
            basePaint.textAlign = Paint.Align.LEFT
            activePaint.textAlign = Paint.Align.LEFT

            val rows = LyricDrawHelpers.wrapWords(line.words, basePaint, maxW)
            val totalRowH = rows.size * fontSize * 1.24f
            var rowY = y - totalRowH * 0.5f + fontSize

            if (isActive) {
                basePaint.color = Color.argb(95, 255, 255, 255)
                activePaint.color = palette.textActive
                for (r in rows) {
                    val rx = (w - r.width) * 0.5f
                    LyricDrawHelpers.drawGlowWordRow(canvas, r, rx, rowY, timeSec, basePaint, activePaint, palette.accent, liftPx = 5f)
                    rowY += fontSize * 1.24f
                }
                val sub = LyricDrawHelpers.resolveSubtitleText(line, subMode)
                if (!sub.isNullOrBlank()) {
                    subtitlePaint.textAlign = Paint.Align.CENTER
                    subtitlePaint.textSize = (fontSize * 0.48f).coerceIn(20f, 34f)
                    subtitlePaint.color = palette.textSubtitle
                    canvas.drawText(sub, w * 0.5f, rowY + 6f, subtitlePaint)
                }
            } else {
                basePaint.color = Color.argb(alpha, 232, 234, 246)
                for (r in rows) {
                    val rx = (w - r.width) * 0.5f
                    var cx = rx
                    for (word in r.words) {
                        canvas.drawText(word.text, cx, rowY, basePaint)
                        cx += basePaint.measureText(word.text)
                    }
                    rowY += fontSize * 1.24f
                }
            }
        }
    }

    // 2. LUMIERE — Stage volumetric spotlights & floating dust illuminating active lyric words
    private fun drawLumiere(
        canvas: Canvas,
        w: Float,
        h: Float,
        doc: LyricDocument,
        activeIdx: Int,
        timeSec: Double,
        palette: FoliaThemePalette,
        subMode: SubtitleMode,
        scale: Float,
        overscan: Float,
        pulse: Float,
    ) {
        // Dark theater field
        canvas.drawColor(Color.argb(120, 4, 5, 10))

        // 3 sweeping volumetric stage light cones from top
        for (beam in 0 until 3) {
            val topX = w * (0.22f + beam * 0.28f)
            val swing = sin(animSec * (0.55f + beam * 0.17f) + beam * 1.9f) * w * 0.20f
            val botX = topX + swing
            val coneHalf = w * (0.13f + pulse * 0.03f)
            clipPath.reset()
            clipPath.moveTo(topX - 24f, 0f)
            clipPath.lineTo(topX + 24f, 0f)
            clipPath.lineTo(botX + coneHalf, h)
            clipPath.lineTo(botX - coneHalf, h)
            clipPath.close()

            val beamColor = when (beam) {
                0 -> palette.accent
                1 -> palette.bgOrbA
                else -> palette.bgOrbC
            }
            fxPaint.shader = LinearGradient(
                topX,
                0f,
                botX,
                h * 0.92f,
                Color.argb(75, Color.red(beamColor), Color.green(beamColor), Color.blue(beamColor)),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
            canvas.drawPath(clipPath, fxPaint)
        }
        fxPaint.shader = null

        // Floating stage dust particles
        fxPaint.color = Color.argb(95, 255, 250, 230)
        for (i in 0 until 28) {
            val px = ((LyricDrawHelpers.pseudoRandom(i * 13 + 7) * w + animSec * (12f + (i % 5) * 4f)) % w)
            val py = ((LyricDrawHelpers.pseudoRandom(i * 29 + 3) * h + sin(animSec + i) * 18f + h) % h)
            val pr = 1.6f + (i % 3) * 1.1f
            canvas.drawCircle(px, py, pr, fxPaint)
        }

        // Illuminated centered active lyric + upcoming line
        val activeLine = doc.lines.getOrNull(activeIdx)
        val nextLine = doc.lines.getOrNull(activeIdx + 1)
        if (activeLine != null) {
            val fontSize = (h * 0.076f * scale).coerceIn(34f, 96f)
            basePaint.textSize = fontSize
            activePaint.textSize = fontSize
            basePaint.color = Color.argb(72, 255, 255, 255)
            activePaint.color = Color.WHITE
            val rows = LyricDrawHelpers.wrapWords(activeLine.words, basePaint, w * 0.78f)
            var y = h * 0.48f - (rows.size - 1) * fontSize * 0.6f
            for (r in rows) {
                LyricDrawHelpers.drawGlowWordRow(canvas, r, (w - r.width) * 0.5f, y, timeSec, basePaint, activePaint, palette.accent, liftPx = 7f)
                y += fontSize * 1.28f
            }
        }
        LyricDrawHelpers.drawBottomSubtitleOverlay(canvas, w, h, activeLine, nextLine, subMode, palette, subtitlePaint, overscan)
    }

    // 3. FUME — Kinetic floating PV typography
    private fun drawFume(
        canvas: Canvas,
        w: Float,
        h: Float,
        doc: LyricDocument,
        activeIdx: Int,
        timeSec: Double,
        palette: FoliaThemePalette,
        subMode: SubtitleMode,
        scale: Float,
        overscan: Float,
    ) {
        val line = doc.lines.getOrNull(activeIdx) ?: return
        val nextLine = doc.lines.getOrNull(activeIdx + 1)
        val lineProg = ((timeSec - line.startSec) / max(0.3, line.endSec - line.startSec)).toFloat().coerceIn(0f, 1f)
        val seed = LyricDrawHelpers.seedHash(line.fullText + activeIdx)

        // Large atmospheric kinetic composition
        val fontSize = (h * 0.085f * scale).coerceIn(38f, 108f)
        basePaint.textSize = fontSize
        activePaint.textSize = fontSize

        val driftX = (LyricDrawHelpers.pseudoRandom(seed) - 0.5f) * w * 0.14f + lineProg * 28f
        val driftY = (LyricDrawHelpers.pseudoRandom(seed + 17) - 0.5f) * h * 0.14f - lineProg * 18f
        val rows = LyricDrawHelpers.wrapWords(line.words, basePaint, w * 0.74f)
        var y = h * 0.48f + driftY - (rows.size - 1) * fontSize * 0.55f

        basePaint.color = Color.argb(65, 255, 255, 255)
        activePaint.color = palette.textActive
        for ((rIdx, r) in rows.withIndex()) {
            val staggerX = (if (rIdx % 2 == 0) -24f else 24f) + driftX
            LyricDrawHelpers.drawGlowWordRow(
                canvas,
                r,
                (w - r.width) * 0.5f + staggerX,
                y,
                timeSec,
                basePaint,
                activePaint,
                palette.accent,
                liftPx = 8f,
            )
            y += fontSize * 1.26f
        }

        // Faint ghost of previous line drifting upward
        doc.lines.getOrNull(activeIdx - 1)?.let { prev ->
            basePaint.textSize = fontSize * 0.45f
            basePaint.color = Color.argb(((1f - lineProg) * 70f).toInt().coerceIn(0, 70), 255, 255, 255)
            basePaint.textAlign = Paint.Align.CENTER
            canvas.drawText(prev.fullText, w * 0.5f - driftX * 0.6f, h * 0.22f - lineProg * 36f, basePaint)
            basePaint.textAlign = Paint.Align.LEFT
        }
        LyricDrawHelpers.drawBottomSubtitleOverlay(canvas, w, h, line, nextLine, subMode, palette, subtitlePaint, overscan)
    }

    // 4. PARTITA — Editorial staggered alternating-column typography
    private fun drawPartita(
        canvas: Canvas,
        w: Float,
        h: Float,
        doc: LyricDocument,
        activeIdx: Int,
        timeSec: Double,
        palette: FoliaThemePalette,
        subMode: SubtitleMode,
        scale: Float,
        overscan: Float,
    ) {
        val start = max(0, activeIdx - 2)
        val end = min(doc.lines.lastIndex, max(0, activeIdx) + 3)
        val centerY = h * 0.48f
        val stepY = h * 0.16f * scale

        // Subtle vertical editorial rule
        strokePaint.color = Color.argb(38, 255, 255, 255)
        strokePaint.strokeWidth = 2f
        canvas.drawLine(w * 0.5f, overscan + 56f, w * 0.5f, h - overscan - 72f, strokePaint)

        for (i in start..end) {
            val line = doc.lines[i]
            val delta = i - smoothScrollIndex
            val y = centerY + delta * stepY
            val isActive = i == activeIdx
            val leftCol = i % 2 == 0
            val colMaxW = w * 0.41f
            val colX = if (leftCol) overscan + w * 0.06f else w * 0.53f

            val fontSize = (h * (if (isActive) 0.056f else 0.038f) * scale).coerceIn(22f, 72f)
            basePaint.textSize = fontSize
            activePaint.textSize = fontSize
            basePaint.textAlign = Paint.Align.LEFT
            activePaint.textAlign = Paint.Align.LEFT

            val rows = LyricDrawHelpers.wrapWords(line.words, basePaint, colMaxW)
            var ry = y
            if (isActive) {
                basePaint.color = Color.argb(90, 255, 255, 255)
                activePaint.color = palette.textActive
                for (r in rows) {
                    LyricDrawHelpers.drawGlowWordRow(canvas, r, colX, ry, timeSec, basePaint, activePaint, palette.accent, liftPx = 5f)
                    ry += fontSize * 1.24f
                }
            } else {
                val alpha = (210 * (1f - abs(delta) * 0.3f).coerceIn(0.15f, 1f)).toInt()
                basePaint.color = Color.argb(alpha, 218, 222, 240)
                for (r in rows) {
                    var cx = colX
                    for (word in r.words) {
                        canvas.drawText(word.text, cx, ry, basePaint)
                        cx += basePaint.measureText(word.text)
                    }
                    ry += fontSize * 1.24f
                }
            }
        }
        LyricDrawHelpers.drawBottomSubtitleOverlay(canvas, w, h, doc.lines.getOrNull(activeIdx), doc.lines.getOrNull(activeIdx + 1), subMode, palette, subtitlePaint, overscan)
    }

    // 5. CADENZA — Dynamic spatial word placement & rhythmic choreography
    private fun drawCadenza(
        canvas: Canvas,
        w: Float,
        h: Float,
        doc: LyricDocument,
        activeIdx: Int,
        timeSec: Double,
        palette: FoliaThemePalette,
        subMode: SubtitleMode,
        scale: Float,
        overscan: Float,
        pulse: Float,
    ) {
        val line = doc.lines.getOrNull(activeIdx) ?: return
        val seed = LyricDrawHelpers.seedHash(line.fullText + activeIdx)
        val count = line.words.size.coerceAtLeast(1)
        val cols = min(count, 6)
        val baseFont = (h * 0.068f * scale).coerceIn(28f, 84f)

        for ((idx, word) in line.words.withIndex()) {
            val dur = max(0.05, word.endSec - word.startSec)
            val prog = ((timeSec - word.startSec) / dur).toFloat().coerceIn(0f, 1f)
            val isLit = timeSec >= word.startSec

            val col = idx % cols
            val row = idx / cols
            val totalRows = (count + cols - 1) / cols
            val jitterX = (LyricDrawHelpers.pseudoRandom(seed + idx * 11) - 0.5f) * 34f
            val jitterY = (LyricDrawHelpers.pseudoRandom(seed + idx * 23) - 0.5f) * 28f

            val x = w * (0.18f + (col + 0.5f) / cols * 0.64f) + jitterX
            val y = h * (0.48f + (row - (totalRows - 1) * 0.5f) * 0.16f) + jitterY

            val popScale = if (prog in 0.01f..0.99f) 1.18f + pulse * 0.08f else if (isLit) 1.04f else 0.90f
            activePaint.textSize = baseFont * popScale
            activePaint.textAlign = Paint.Align.CENTER
            activePaint.color = if (isLit) {
                if (prog < 1f) palette.accent else palette.textActive
            } else {
                Color.argb(72, 235, 238, 250)
            }
            if (isLit) {
                activePaint.setShadowLayer(16f, 0f, 0f, palette.accent)
            }
            canvas.drawText(word.text, x, y, activePaint)
            activePaint.clearShadowLayer()
        }
        activePaint.textAlign = Paint.Align.LEFT
        LyricDrawHelpers.drawBottomSubtitleOverlay(canvas, w, h, line, doc.lines.getOrNull(activeIdx + 1), subMode, palette, subtitlePaint, overscan)
    }

    // 6. PENDOLO — Mechanical clockwork gears & rotating radial lyric dial
    private fun drawPendolo(
        canvas: Canvas,
        w: Float,
        h: Float,
        doc: LyricDocument,
        activeIdx: Int,
        timeSec: Double,
        palette: FoliaThemePalette,
        subMode: SubtitleMode,
        scale: Float,
        overscan: Float,
    ) {
        val cx = w * 0.16f
        val cy = h * 0.52f
        val mainR = min(w, h) * 0.42f

        // Interlocking rotating gears
        drawGear(canvas, cx, cy, mainR, 24, smoothScrollIndex * 18f + animSec * 4f, palette.accent, 68)
        drawGear(canvas, cx + mainR * 0.72f, cy + mainR * 0.68f, mainR * 0.36f, 14, -animSec * 16f, palette.bgOrbC, 54)
        drawGear(canvas, cx + mainR * 0.55f, cy - mainR * 0.75f, mainR * 0.28f, 12, animSec * 22f, palette.bgOrbA, 50)

        // Outer dial ticks
        strokePaint.color = Color.argb(65, 255, 255, 255)
        strokePaint.strokeWidth = 2f
        canvas.drawCircle(cx, cy, mainR * 1.15f, strokePaint)
        for (t in 0 until 60) {
            val ang = t * 6.0 * PI / 180.0
            val inner = if (t % 5 == 0) mainR * 1.07f else mainR * 1.11f
            canvas.drawLine(
                (cx + cos(ang) * inner).toFloat(),
                (cy + sin(ang) * inner).toFloat(),
                (cx + cos(ang) * mainR * 1.15f).toFloat(),
                (cy + sin(ang) * mainR * 1.15f).toFloat(),
                strokePaint,
            )
        }

        // Radial rotating lyric lines extending out from the clockwork axis
        val start = max(0, activeIdx - 3)
        val end = min(doc.lines.lastIndex, max(0, activeIdx) + 4)
        val textOriginX = cx + mainR * 0.52f
        val maxTextW = w - textOriginX - overscan - 32f

        for (i in start..end) {
            val line = doc.lines[i]
            val delta = i - smoothScrollIndex
            val angleDeg = delta * 13.5f
            val isActive = i == activeIdx

            canvas.save()
            canvas.rotate(angleDeg, cx, cy)
            val fontSize = (h * (if (isActive) 0.056f else 0.038f) * scale).coerceIn(22f, 70f)
            basePaint.textSize = fontSize
            activePaint.textSize = fontSize
            val rows = LyricDrawHelpers.wrapWords(line.words, basePaint, maxTextW)
            var ry = cy + fontSize * 0.35f
            if (isActive) {
                basePaint.color = Color.argb(88, 255, 255, 255)
                activePaint.color = palette.textActive
                for (r in rows) {
                    LyricDrawHelpers.drawGlowWordRow(canvas, r, textOriginX, ry, timeSec, basePaint, activePaint, palette.accent, liftPx = 4f)
                    ry += fontSize * 1.2f
                }
            } else {
                val alpha = (180 * (1f - abs(delta) * 0.28f).coerceIn(0.12f, 1f)).toInt()
                basePaint.color = Color.argb(alpha, 224, 226, 240)
                for (r in rows) {
                    var x = textOriginX
                    for (word in r.words) {
                        canvas.drawText(word.text, x, ry, basePaint)
                        x += basePaint.measureText(word.text)
                    }
                    ry += fontSize * 1.2f
                }
            }
            canvas.restore()
        }
        LyricDrawHelpers.drawBottomSubtitleOverlay(canvas, w, h, doc.lines.getOrNull(activeIdx), doc.lines.getOrNull(activeIdx + 1), subMode, palette, subtitlePaint, overscan)
    }

    private fun drawGear(canvas: Canvas, cx: Float, cy: Float, radius: Float, teeth: Int, angleDeg: Float, color: Int, alpha: Int) {
        canvas.save()
        canvas.rotate(angleDeg, cx, cy)
        strokePaint.color = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
        strokePaint.strokeWidth = 3f
        canvas.drawCircle(cx, cy, radius * 0.88f, strokePaint)
        canvas.drawCircle(cx, cy, radius * 0.25f, strokePaint)
        for (i in 0 until teeth) {
            val a = i * (2.0 * PI / teeth)
            val x1 = (cx + cos(a) * radius * 0.88f).toFloat()
            val y1 = (cy + sin(a) * radius * 0.88f).toFloat()
            val x2 = (cx + cos(a) * radius).toFloat()
            val y2 = (cy + sin(a) * radius).toFloat()
            canvas.drawLine(x1, y1, x2, y2, strokePaint)
        }
        for (s in 0 until 6) {
            val a = s * (PI / 3.0)
            canvas.drawLine(
                (cx + cos(a) * radius * 0.25f).toFloat(),
                (cy + sin(a) * radius * 0.25f).toFloat(),
                (cx + cos(a) * radius * 0.88f).toFloat(),
                (cy + sin(a) * radius * 0.88f).toFloat(),
                strokePaint,
            )
        }
        canvas.restore()
    }

    // 7. MONET — Left framed album artwork gallery + right smooth lyric rail
    private fun drawMonet(
        canvas: Canvas,
        w: Float,
        h: Float,
        doc: LyricDocument,
        activeIdx: Int,
        timeSec: Double,
        cover: Bitmap?,
        title: String,
        artist: String,
        palette: FoliaThemePalette,
        subMode: SubtitleMode,
        scale: Float,
        overscan: Float,
    ) {
        val artSize = min(w * 0.30f, h * 0.50f)
        val artLeft = overscan + w * 0.06f
        val artTop = (h - artSize) * 0.44f
        coverRect.set(artLeft, artTop, artLeft + artSize, artTop + artSize)

        // Ambient frame glow
        fxPaint.shader = RadialGradient(
            coverRect.centerX(),
            coverRect.centerY(),
            artSize * 0.8f,
            intArrayOf(Color.argb(110, Color.red(palette.accent), Color.green(palette.accent), Color.blue(palette.accent)), Color.TRANSPARENT),
            floatArrayOf(0.4f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(coverRect.centerX(), coverRect.centerY(), artSize * 0.8f, fxPaint)
        fxPaint.shader = null

        drawRoundedCover(canvas, cover, coverRect, 26f, palette)

        // Track title & artist under cover frame
        activePaint.textAlign = Paint.Align.LEFT
        activePaint.color = Color.WHITE
        activePaint.textSize = (h * 0.036f).coerceIn(22f, 36f)
        canvas.drawText(title.take(22), artLeft, coverRect.bottom + 46f, activePaint)
        subtitlePaint.textAlign = Paint.Align.LEFT
        subtitlePaint.color = palette.textSubtitle
        subtitlePaint.textSize = (h * 0.026f).coerceIn(17f, 26f)
        canvas.drawText(artist.take(26), artLeft, coverRect.bottom + 82f, subtitlePaint)

        // Right-side smooth lyric rail
        val railX = artLeft + artSize + w * 0.07f
        val railMaxW = w - railX - overscan - 24f
        val centerY = h * 0.48f
        val spacing = h * 0.135f * scale
        val start = max(0, activeIdx - 3)
        val end = min(doc.lines.lastIndex, max(0, activeIdx) + 4)

        for (i in start..end) {
            val line = doc.lines[i]
            val delta = i - smoothScrollIndex
            val y = centerY + delta * spacing
            val isActive = i == activeIdx
            val fontSize = (h * (if (isActive) 0.056f else 0.038f) * scale).coerceIn(22f, 68f)
            basePaint.textSize = fontSize
            activePaint.textSize = fontSize
            val rows = LyricDrawHelpers.wrapWords(line.words, basePaint, railMaxW)
            var ry = y
            if (isActive) {
                basePaint.color = Color.argb(90, 255, 255, 255)
                activePaint.color = palette.textActive
                for (r in rows) {
                    LyricDrawHelpers.drawGlowWordRow(canvas, r, railX, ry, timeSec, basePaint, activePaint, palette.accent, liftPx = 4f)
                    ry += fontSize * 1.24f
                }
                LyricDrawHelpers.resolveSubtitleText(line, subMode)?.let { sub ->
                    subtitlePaint.textAlign = Paint.Align.LEFT
                    subtitlePaint.textSize = (fontSize * 0.48f).coerceIn(18f, 30f)
                    subtitlePaint.color = palette.textSubtitle
                    canvas.drawText(sub, railX, ry + 4f, subtitlePaint)
                }
            } else {
                val alpha = (185 * (1f - abs(delta) * 0.27f).coerceIn(0.14f, 1f)).toInt()
                basePaint.color = Color.argb(alpha, 224, 228, 244)
                for (r in rows) {
                    var x = railX
                    for (word in r.words) {
                        canvas.drawText(word.text, x, ry, basePaint)
                        x += basePaint.measureText(word.text)
                    }
                    ry += fontSize * 1.24f
                }
            }
        }
    }

    // 8. TILT — 3D tilted perspective stage via android.graphics.Camera
    private fun drawTilt3d(
        canvas: Canvas,
        w: Float,
        h: Float,
        doc: LyricDocument,
        activeIdx: Int,
        timeSec: Double,
        palette: FoliaThemePalette,
        subMode: SubtitleMode,
        scale: Float,
        overscan: Float,
    ) {
        canvas.save()
        camera3d.save()
        camera3d.rotateX(14f + sin(animSec * 0.4f) * 3f)
        camera3d.rotateY(-18f + cos(animSec * 0.35f) * 4f)
        camera3d.getMatrix(matrix3d)
        camera3d.restore()
        matrix3d.preTranslate(-w * 0.5f, -h * 0.5f)
        matrix3d.postTranslate(w * 0.5f, h * 0.5f)
        canvas.concat(matrix3d)
        drawClassic(canvas, w, h, doc, activeIdx, timeSec, palette, subMode, scale * 1.05f, overscan)
        canvas.restore()
    }

    // 9. DIORAMA — Layered 3D plane + mirrored water reflection + beat ripples
    private fun drawDiorama(
        canvas: Canvas,
        w: Float,
        h: Float,
        doc: LyricDocument,
        activeIdx: Int,
        timeSec: Double,
        palette: FoliaThemePalette,
        subMode: SubtitleMode,
        scale: Float,
        overscan: Float,
        pulse: Float,
    ) {
        val horizonY = h * 0.62f
        // Rippling water mirror horizon
        for (r in 0 until 4) {
            val phase = (animSec * 0.55f + r * 0.25f) % 1f
            val rx = w * (0.14f + phase * 0.42f)
            val ry = h * (0.025f + phase * 0.09f)
            strokePaint.color = Color.argb(((1f - phase) * 85f).toInt(), Color.red(palette.accent), Color.green(palette.accent), Color.blue(palette.accent))
            strokePaint.strokeWidth = 2.5f
            canvas.drawOval(w * 0.5f - rx, horizonY + 38f - ry, w * 0.5f + rx, horizonY + 38f + ry, strokePaint)
        }

        val line = doc.lines.getOrNull(activeIdx) ?: return
        val fontSize = (h * (0.072f + pulse * 0.005f) * scale).coerceIn(32f, 92f)
        basePaint.textSize = fontSize
        activePaint.textSize = fontSize
        val rows = LyricDrawHelpers.wrapWords(line.words, basePaint, w * 0.78f)
        val baseY = horizonY - 26f - (rows.size - 1) * fontSize * 1.15f

        basePaint.color = Color.argb(85, 255, 255, 255)
        activePaint.color = Color.WHITE
        var y = baseY
        for (r in rows) {
            LyricDrawHelpers.drawGlowWordRow(canvas, r, (w - r.width) * 0.5f, y, timeSec, basePaint, activePaint, palette.accent, liftPx = 8f)
            y += fontSize * 1.15f
        }

        // Mirrored water reflection underneath horizon
        canvas.save()
        canvas.translate(0f, horizonY * 2f + 16f)
        canvas.scale(1f, -0.58f)
        basePaint.color = Color.argb(55, Color.red(palette.accent), Color.green(palette.accent), Color.blue(palette.accent))
        activePaint.color = Color.argb(95, 255, 255, 255)
        var refY = baseY
        for (r in rows) {
            LyricDrawHelpers.drawGlowWordRow(canvas, r, (w - r.width) * 0.5f, refY, timeSec, basePaint, activePaint, palette.accent, liftPx = 0f)
            refY += fontSize * 1.15f
        }
        canvas.restore()

        LyricDrawHelpers.drawBottomSubtitleOverlay(canvas, w, h, line, doc.lines.getOrNull(activeIdx + 1), subMode, palette, subtitlePaint, overscan)
    }

    // 10. NEBBIA — Rainy night frosted glass bokeh + raindrops + glowing handwritten lyrics
    private fun drawNebbia(
        canvas: Canvas,
        w: Float,
        h: Float,
        doc: LyricDocument,
        activeIdx: Int,
        timeSec: Double,
        palette: FoliaThemePalette,
        subMode: SubtitleMode,
        scale: Float,
        overscan: Float,
    ) {
        // City night bokeh lights behind frosted glass
        for (i in 0 until 18) {
            val bx = ((LyricDrawHelpers.pseudoRandom(i * 19 + 5) * w - animSec * (22f + (i % 4) * 9f)) % w + w) % w
            val by = h * (0.28f + LyricDrawHelpers.pseudoRandom(i * 31 + 11) * 0.52f)
            val br = 24f + (i % 5) * 16f
            val c = if (i % 3 == 0) palette.accent else if (i % 3 == 1) palette.bgOrbB else palette.bgOrbA
            fxPaint.shader = RadialGradient(
                bx,
                by,
                br,
                intArrayOf(Color.argb(85, Color.red(c), Color.green(c), Color.blue(c)), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(bx, by, br, fxPaint)
        }
        fxPaint.shader = null

        // Frosted mist veil
        canvas.drawColor(Color.argb(70, 14, 18, 28))

        // Falling raindrops on glass
        strokePaint.color = Color.argb(95, 220, 232, 255)
        strokePaint.strokeWidth = 2f
        for (d in 0 until 32) {
            val rx = LyricDrawHelpers.pseudoRandom(d * 41 + 9) * w
            val speed = 130f + (d % 5) * 45f
            val ry = ((LyricDrawHelpers.pseudoRandom(d * 53 + 2) * h + animSec * speed) % h)
            val len = 14f + (d % 4) * 8f
            canvas.drawLine(rx, ry, rx - 3f, ry + len, strokePaint)
        }

        // Progressive wipe-through glowing lyric text
        val line = doc.lines.getOrNull(activeIdx)
        if (line != null) {
            val fontSize = (h * 0.074f * scale).coerceIn(32f, 92f)
            basePaint.textSize = fontSize
            activePaint.textSize = fontSize
            basePaint.color = Color.argb(55, 215, 228, 245)
            activePaint.color = Color.WHITE
            val rows = LyricDrawHelpers.wrapWords(line.words, basePaint, w * 0.78f)
            var y = h * 0.48f - (rows.size - 1) * fontSize * 0.55f
            for (r in rows) {
                LyricDrawHelpers.drawGlowWordRow(canvas, r, (w - r.width) * 0.5f, y, timeSec, basePaint, activePaint, Color.parseColor("#93C5FD"), liftPx = 3f)
                y += fontSize * 1.25f
            }
        }
        LyricDrawHelpers.drawBottomSubtitleOverlay(canvas, w, h, line, doc.lines.getOrNull(activeIdx + 1), subMode, palette, subtitlePaint, overscan)
    }

    // 11. HANABI — Night sky firework bursts synced to lyric phrases
    private fun drawHanabi(
        canvas: Canvas,
        w: Float,
        h: Float,
        doc: LyricDocument,
        activeIdx: Int,
        timeSec: Double,
        palette: FoliaThemePalette,
        subMode: SubtitleMode,
        scale: Float,
        overscan: Float,
    ) {
        canvas.drawColor(Color.argb(130, 5, 6, 14))
        // 3 rhythmic firework shells blooming in the night sky
        for (shell in 0 until 3) {
            val period = 3.2f + shell * 0.9f
            val local = (animSec + shell * 1.3f) % period
            val burstProg = (local / period).coerceIn(0f, 1f)
            val cycleIdx = ((animSec + shell * 1.3f) / period).toInt()
            val fx = w * (0.18f + LyricDrawHelpers.pseudoRandom(cycleIdx * 17 + shell * 31) * 0.64f)
            val fy = h * (0.18f + LyricDrawHelpers.pseudoRandom(cycleIdx * 23 + shell * 47) * 0.36f)
            val color = when (shell) {
                0 -> palette.accent
                1 -> palette.bgOrbB
                else -> palette.bgOrbA
            }
            val alpha = ((1f - burstProg) * 210f).toInt().coerceIn(0, 210)
            fxPaint.color = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
            val maxR = min(w, h) * (0.16f + (shell % 2) * 0.06f)
            val sparks = 24
            for (s in 0 until sparks) {
                val ang = s * (2.0 * PI / sparks)
                val dist = maxR * sin(burstProg * PI * 0.5).toFloat()
                val sx = fx + (cos(ang) * dist).toFloat()
                val sy = fy + (sin(ang) * dist).toFloat() + burstProg * burstProg * 42f
                canvas.drawCircle(sx, sy, (4.5f * (1f - burstProg)).coerceAtLeast(1.2f), fxPaint)
            }
        }

        val line = doc.lines.getOrNull(activeIdx)
        if (line != null) {
            val fontSize = (h * 0.072f * scale).coerceIn(32f, 90f)
            basePaint.textSize = fontSize
            activePaint.textSize = fontSize
            basePaint.color = Color.argb(80, 255, 255, 255)
            activePaint.color = Color.WHITE
            val rows = LyricDrawHelpers.wrapWords(line.words, basePaint, w * 0.8f)
            var y = h * 0.54f - (rows.size - 1) * fontSize * 0.55f
            for (r in rows) {
                LyricDrawHelpers.drawGlowWordRow(canvas, r, (w - r.width) * 0.5f, y, timeSec, basePaint, activePaint, palette.accent, liftPx = 6f)
                y += fontSize * 1.25f
            }
        }
        LyricDrawHelpers.drawBottomSubtitleOverlay(canvas, w, h, line, doc.lines.getOrNull(activeIdx + 1), subMode, palette, subtitlePaint, overscan)
    }

    // 12. STILL — Ultra-low-CPU OLED minimalist mode
    private fun drawStill(
        canvas: Canvas,
        w: Float,
        h: Float,
        doc: LyricDocument,
        activeIdx: Int,
        timeSec: Double,
        cover: Bitmap?,
        title: String,
        artist: String,
        palette: FoliaThemePalette,
        subMode: SubtitleMode,
        scale: Float,
        overscan: Float,
    ) {
        val artSize = min(w, h) * 0.24f
        coverRect.set((w - artSize) * 0.5f, overscan + h * 0.11f, (w + artSize) * 0.5f, overscan + h * 0.11f + artSize)
        drawRoundedCover(canvas, cover, coverRect, 20f, palette)

        subtitlePaint.textAlign = Paint.Align.CENTER
        subtitlePaint.textSize = 24f
        subtitlePaint.color = Color.argb(175, 220, 220, 230)
        canvas.drawText("$title  ·  $artist", w * 0.5f, coverRect.bottom + 42f, subtitlePaint)

        val line = doc.lines.getOrNull(activeIdx)
        if (line != null) {
            val fontSize = (h * 0.062f * scale).coerceIn(28f, 76f)
            basePaint.textSize = fontSize
            activePaint.textSize = fontSize
            basePaint.color = Color.argb(85, 255, 255, 255)
            activePaint.color = Color.WHITE
            val rows = LyricDrawHelpers.wrapWords(line.words, basePaint, w * 0.8f)
            var y = coverRect.bottom + h * 0.17f
            for (r in rows) {
                LyricDrawHelpers.drawGlowWordRow(canvas, r, (w - r.width) * 0.5f, y, timeSec, basePaint, activePaint, palette.accent, liftPx = 2f)
                y += fontSize * 1.25f
            }
        }
        LyricDrawHelpers.drawBottomSubtitleOverlay(canvas, w, h, line, doc.lines.getOrNull(activeIdx + 1), subMode, palette, subtitlePaint, overscan)
    }

    private fun drawNoLyricStage(canvas: Canvas, w: Float, h: Float, ctrl: FoliaPlayerController, palette: FoliaThemePalette, overscan: Float) {
        val artSize = min(w, h) * 0.34f
        coverRect.set((w - artSize) * 0.5f, (h - artSize) * 0.36f, (w + artSize) * 0.5f, (h - artSize) * 0.36f + artSize)
        drawRoundedCover(canvas, ctrl.coverBitmap, coverRect, 28f, palette)

        activePaint.textAlign = Paint.Align.CENTER
        activePaint.color = Color.WHITE
        activePaint.textSize = (h * 0.052f).coerceIn(28f, 54f)
        canvas.drawText(ctrl.currentTrack?.title ?: "Folia TV · 辞曲新境", w * 0.5f, coverRect.bottom + 64f, activePaint)

        subtitlePaint.textAlign = Paint.Align.CENTER
        subtitlePaint.color = palette.textSubtitle
        subtitlePaint.textSize = (h * 0.03f).coerceIn(20f, 32f)
        val hint = ctrl.statusMessage.ifBlank {
            if (ctrl.currentTrack == null) "按确认键 / 菜单键打开曲库、体验动效演示或手机扫码点歌"
            else "${ctrl.currentTrack?.artist.orEmpty()} · 暂无匹配歌词"
        }
        canvas.drawText(hint, w * 0.5f, coverRect.bottom + 110f, subtitlePaint)
        activePaint.textAlign = Paint.Align.LEFT
        drawTopHeader(canvas, w, ctrl, palette, overscan)
    }

    private fun drawRoundedCover(canvas: Canvas, cover: Bitmap?, rect: RectF, radius: Float, palette: FoliaThemePalette) {
        canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
        canvas.clipPath(clipPath)
        if (cover != null && !cover.isRecycled) {
            canvas.drawBitmap(cover, null, rect, null)
        } else {
            fxPaint.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, palette.bgOrbA, palette.bgOrbB, Shader.TileMode.CLAMP)
            canvas.drawRect(rect, fxPaint)
            fxPaint.shader = null
            // Iconic Folia 4-block emblem on placeholder cover
            val s = rect.width()
            fxPaint.color = Color.parseColor("#E3342A")
            canvas.drawRect(rect.left + s * 0.25f, rect.top + s * 0.20f, rect.left + s * 0.44f, rect.top + s * 0.46f, fxPaint)
            fxPaint.color = Color.parseColor("#F7C918")
            canvas.drawRect(rect.left + s * 0.48f, rect.top + s * 0.20f, rect.left + s * 0.76f, rect.top + s * 0.35f, fxPaint)
            fxPaint.color = Color.parseColor("#1F5BC6")
            canvas.drawRect(rect.left + s * 0.25f, rect.top + s * 0.50f, rect.left + s * 0.66f, rect.top + s * 0.65f, fxPaint)
            fxPaint.color = Color.WHITE
            canvas.drawRect(rect.left + s * 0.25f, rect.top + s * 0.69f, rect.left + s * 0.44f, rect.top + s * 0.82f, fxPaint)
        }
        canvas.restore()
    }

    private fun drawTopHeader(canvas: Canvas, w: Float, ctrl: FoliaPlayerController, palette: FoliaThemePalette, overscan: Float) {
        val track = ctrl.currentTrack ?: return
        subtitlePaint.textAlign = Paint.Align.LEFT
        subtitlePaint.textSize = 22f
        subtitlePaint.color = Color.argb(170, 244, 244, 245)
        canvas.drawText("${track.title}  ·  ${track.artist}", overscan + 22f, overscan + 34f, subtitlePaint)

        subtitlePaint.textAlign = Paint.Align.RIGHT
        subtitlePaint.color = Color.argb(150, Color.red(palette.accent), Color.green(palette.accent), Color.blue(palette.accent))
        val rightLabel = "${ctrl.config.visualizerMode.label}  ·  按确认/菜单键呼出控制台"
        canvas.drawText(rightLabel, w - overscan - 22f, overscan + 34f, subtitlePaint)
    }
}
