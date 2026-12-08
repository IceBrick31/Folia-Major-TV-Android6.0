package top.izuna.foliatv.nativeapp.lyrics

import top.izuna.foliatv.nativeapp.domain.LyricDocument
import top.izuna.foliatv.nativeapp.domain.LyricLine
import top.izuna.foliatv.nativeapp.domain.LyricWord
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Native Kotlin port of Folia's multi-format lyric parser (`folia-major/src/utils/lyrics/parserCore.ts`).
 * Supports: LRC, Enhanced word-timed LRC, NetEase YRC, QQ QRC, KuGou KRC, Apple TTML, WebVTT,
 * automatic interlude insertion (gaps > 3s), and translation/romanization merging.
 */
object LyricParser {

    const val INTERLUDE_TEXT = "......"

    private val LRC_TAG_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val ENHANCED_WORD_REGEX = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>([^<]*)""")
    private val YRC_LINE_REGEX = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val YRC_WORD_REGEX = Regex("""\((\d+),(\d+)(?:,\d+)?\)([^(]*)""")
    private val QRC_LINE_REGEX = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val QRC_WORD_REGEX = Regex("""([^(]+?)\((\d+),(\d+)\)""")
    private val KRC_LINE_REGEX = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val KRC_WORD_REGEX = Regex("""<(\d+),(\d+)(?:,\d+)?>([^<]*)""")
    private val VTT_CUE_REGEX = Regex("""(\d{2}:)?(\d{2}):(\d{2})[.,](\d{3})\s*-->\s*(\d{2}:)?(\d{2}):(\d{2})[.,](\d{3})""")
    private val TTML_P_REGEX = Regex("""<p\b([^>]*)>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)
    private val TTML_SPAN_REGEX = Regex("""<span\b([^>]*)>([\s\S]*?)</span>""", RegexOption.IGNORE_CASE)
    private val ATTR_BEGIN_REGEX = Regex("""begin\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ATTR_END_REGEX = Regex("""end\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    fun detectFormat(content: String, formatHint: String? = null): String {
        val hint = formatHint?.lowercase(Locale.ROOT)?.trim()
        if (!hint.isNullOrBlank()) return hint
        val sample = content.trimStart()
        if (sample.startsWith("<?xml") || sample.contains("<tt ") || sample.contains("<p begin=")) return "ttml"
        if (sample.startsWith("WEBVTT")) return "vtt"
        val firstTimed = sample.lineSequence().firstOrNull { it.trim().startsWith("[") }?.trim() ?: ""
        if (YRC_LINE_REGEX.matches(firstTimed) && YRC_WORD_REGEX.containsMatchIn(firstTimed)) return "yrc"
        if (KRC_LINE_REGEX.matches(firstTimed) && KRC_WORD_REGEX.containsMatchIn(firstTimed)) return "krc"
        if (QRC_LINE_REGEX.matches(firstTimed) && QRC_WORD_REGEX.containsMatchIn(firstTimed)) return "qrc"
        if (ENHANCED_WORD_REGEX.containsMatchIn(sample)) return "enhanced-lrc"
        return "lrc"
    }

    fun parse(
        rawContent: String,
        formatHint: String? = null,
        translationLrc: String? = null,
        romanizationLrc: String? = null,
        sourceLabel: String = "",
        includeInterludes: Boolean = true,
    ): LyricDocument {
        if (rawContent.isBlank()) return LyricDocument.EMPTY
        val fmt = detectFormat(rawContent, formatHint)
        val (baseLines, isWordTimed) = when (fmt) {
            "yrc" -> parseYrc(rawContent) to true
            "qrc" -> parseQrc(rawContent) to true
            "krc" -> parseKrc(rawContent) to true
            "ttml" -> parseTtml(rawContent)
            "vtt" -> parseVtt(rawContent) to false
            "enhanced-lrc" -> parseEnhancedLrc(rawContent) to true
            else -> parseLrc(rawContent) to false
        }

        if (baseLines.isEmpty()) return LyricDocument.EMPTY

        val transMap = if (!translationLrc.isNullOrBlank()) parseSimpleTimedMap(translationLrc) else emptyList()
        val romaMap = if (!romanizationLrc.isNullOrBlank()) parseSimpleTimedMap(romanizationLrc) else emptyList()

        val merged = baseLines.map { line ->
            val trans = line.translation ?: findNearestAuxiliary(line.startSec, transMap)
            val roma = line.romanization ?: findNearestAuxiliary(line.startSec, romaMap)
            line.copy(translation = trans, romanization = roma)
        }

        val withChorus = markChorusHeuristics(merged)
        val finalLines = if (includeInterludes) attachInterludes(withChorus) else withChorus
        return LyricDocument(
            lines = finalLines,
            isWordByWord = isWordTimed,
            sourceLabel = sourceLabel.ifBlank { fmt.uppercase(Locale.ROOT) },
        )
    }

    fun parseLrc(content: String): List<LyricLine> {
        val entries = mutableListOf<Pair<Double, String>>()
        content.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEach
            val matches = LRC_TAG_REGEX.findAll(trimmed).toList()
            if (matches.isEmpty()) return@forEach
            val text = trimmed.replace(LRC_TAG_REGEX, "").trim()
            if (text.isEmpty()) return@forEach
            for (m in matches) {
                val sec = parseLrcTimestamp(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                entries.add(sec to text)
            }
        }
        val sorted = entries.sortedBy { it.first }
        // Group identical timestamps (some LRC files put translation on duplicate timestamp)
        val grouped = mutableListOf<Triple<Double, String, String?>>()
        for ((t, text) in sorted) {
            val last = grouped.lastOrNull()
            if (last != null && abs(last.first - t) < 0.03 && last.third == null && last.second != text) {
                grouped[grouped.lastIndex] = Triple(last.first, last.second, text)
            } else {
                grouped.add(Triple(t, text, null))
            }
        }

        return grouped.mapIndexed { idx, (start, text, trans) ->
            val nextStart = grouped.getOrNull(idx + 1)?.first
            val end = estimateEndSec(start, nextStart, text)
            LyricLine(
                startSec = start,
                endSec = end,
                fullText = text,
                words = buildSynthesizedWords(text, start, end),
                translation = trans,
            )
        }
    }

    fun parseEnhancedLrc(content: String): List<LyricLine> {
        val result = mutableListOf<LyricLine>()
        content.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            val leadMatch = LRC_TAG_REGEX.find(trimmed) ?: return@forEach
            val lineStart = parseLrcTimestamp(leadMatch.groupValues[1], leadMatch.groupValues[2], leadMatch.groupValues[3])
            val body = trimmed.substring(leadMatch.range.last + 1)
            val wordMatches = ENHANCED_WORD_REGEX.findAll(body).toList()
            if (wordMatches.isEmpty()) {
                val plain = body.trim()
                if (plain.isNotEmpty()) {
                    val end = lineStart + max(1.5, plain.length * 0.18)
                    result.add(LyricLine(lineStart, end, plain, buildSynthesizedWords(plain, lineStart, end)))
                }
                return@forEach
            }
            val words = mutableListOf<LyricWord>()
            for (i in wordMatches.indices) {
                val m = wordMatches[i]
                val wStart = parseLrcTimestamp(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                val wText = m.groupValues[4]
                if (wText.isEmpty()) continue
                val nextMatch = wordMatches.getOrNull(i + 1)
                val wEnd = if (nextMatch != null) {
                    parseLrcTimestamp(nextMatch.groupValues[1], nextMatch.groupValues[2], nextMatch.groupValues[3])
                } else {
                    wStart + max(0.35, wText.length * 0.14)
                }
                words.add(LyricWord(wText, wStart, max(wStart + 0.05, wEnd)))
            }
            if (words.isNotEmpty()) {
                val full = words.joinToString("") { it.text }.trim()
                if (full.isNotEmpty()) {
                    result.add(LyricLine(words.first().startSec, words.last().endSec, full, words))
                }
            }
        }
        return normalizeEndTimes(result.sortedBy { it.startSec })
    }

    fun parseYrc(content: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        content.lineSequence().forEach { raw ->
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("{")) return@forEach
            val m = YRC_LINE_REGEX.matchEntire(trimmed) ?: return@forEach
            val lineStart = m.groupValues[1].toLong() / 1000.0
            val lineDur = m.groupValues[2].toLong() / 1000.0
            val body = m.groupValues[3]
            val words = YRC_WORD_REGEX.findAll(body).mapNotNull { wm ->
                val ws = wm.groupValues[1].toLong() / 1000.0
                val wd = wm.groupValues[2].toLong() / 1000.0
                val txt = wm.groupValues[3]
                if (txt.isEmpty()) null else LyricWord(txt, ws, max(ws + 0.04, ws + wd))
            }.toList()
            if (words.isNotEmpty()) {
                val full = words.joinToString("") { it.text }.trim()
                if (full.isNotEmpty()) {
                    val end = max(lineStart + lineDur, words.last().endSec)
                    lines.add(LyricLine(lineStart, end, full, words))
                }
            }
        }
        return normalizeEndTimes(lines.sortedBy { it.startSec })
    }

    fun parseQrc(content: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        content.lineSequence().forEach { raw ->
            val trimmed = raw.trim()
            val m = QRC_LINE_REGEX.matchEntire(trimmed) ?: return@forEach
            val lineStart = m.groupValues[1].toLong() / 1000.0
            val lineDur = m.groupValues[2].toLong() / 1000.0
            val body = m.groupValues[3]
            val words = QRC_WORD_REGEX.findAll(body).mapNotNull { wm ->
                val txt = wm.groupValues[1]
                val ws = wm.groupValues[2].toLong() / 1000.0
                val wd = wm.groupValues[3].toLong() / 1000.0
                if (txt.isEmpty()) null else LyricWord(txt, ws, max(ws + 0.04, ws + wd))
            }.toList()
            if (words.isNotEmpty()) {
                val full = words.joinToString("") { it.text }.trim()
                if (full.isNotEmpty()) {
                    lines.add(LyricLine(lineStart, max(lineStart + lineDur, words.last().endSec), full, words))
                }
            }
        }
        return normalizeEndTimes(lines.sortedBy { it.startSec })
    }

    fun parseKrc(content: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        content.lineSequence().forEach { raw ->
            val trimmed = raw.trim()
            val m = KRC_LINE_REGEX.matchEntire(trimmed) ?: return@forEach
            val lineStart = m.groupValues[1].toLong() / 1000.0
            val lineDur = m.groupValues[2].toLong() / 1000.0
            val body = m.groupValues[3]
            val words = KRC_WORD_REGEX.findAll(body).mapNotNull { wm ->
                val offsetMs = wm.groupValues[1].toLong()
                val durMs = wm.groupValues[2].toLong()
                val txt = wm.groupValues[3]
                val ws = lineStart + offsetMs / 1000.0
                if (txt.isEmpty()) null else LyricWord(txt, ws, max(ws + 0.04, ws + durMs / 1000.0))
            }.toList()
            if (words.isNotEmpty()) {
                val full = words.joinToString("") { it.text }.trim()
                if (full.isNotEmpty()) {
                    lines.add(LyricLine(lineStart, max(lineStart + lineDur, words.last().endSec), full, words))
                }
            }
        }
        return normalizeEndTimes(lines.sortedBy { it.startSec })
    }

    fun parseTtml(content: String): Pair<List<LyricLine>, Boolean> {
        val lines = mutableListOf<LyricLine>()
        var hasWordSpans = false
        for (pMatch in TTML_P_REGEX.findAll(content)) {
            val attrs = pMatch.groupValues[1]
            val inner = pMatch.groupValues[2]
            val pBegin = parseClockTime(ATTR_BEGIN_REGEX.find(attrs)?.groupValues?.get(1)) ?: continue
            val pEnd = parseClockTime(ATTR_END_REGEX.find(attrs)?.groupValues?.get(1)) ?: (pBegin + 4.0)

            var translation: String? = null
            var romanization: String? = null
            val words = mutableListOf<LyricWord>()

            for (sMatch in TTML_SPAN_REGEX.findAll(inner)) {
                val sAttrs = sMatch.groupValues[1]
                val sText = decodeXmlEntities(sMatch.groupValues[2].replace(Regex("<[^>]+>"), ""))
                if (sAttrs.contains("x-translation", ignoreCase = true)) {
                    translation = sText.trim().takeIf { it.isNotEmpty() }
                    continue
                }
                if (sAttrs.contains("x-roman", ignoreCase = true)) {
                    romanization = sText.trim().takeIf { it.isNotEmpty() }
                    continue
                }
                val sBegin = parseClockTime(ATTR_BEGIN_REGEX.find(sAttrs)?.groupValues?.get(1))
                val sEnd = parseClockTime(ATTR_END_REGEX.find(sAttrs)?.groupValues?.get(1))
                if (sBegin != null && sEnd != null && sText.isNotEmpty()) {
                    hasWordSpans = true
                    words.add(LyricWord(sText, sBegin, max(sBegin + 0.04, sEnd)))
                }
            }

            if (words.isNotEmpty()) {
                val full = words.joinToString("") { it.text }.trim()
                if (full.isNotEmpty()) {
                    lines.add(LyricLine(pBegin, pEnd, full, words, translation = translation, romanization = romanization))
                }
            } else {
                val plain = decodeXmlEntities(inner.replace(Regex("<[^>]+>"), "")).trim()
                if (plain.isNotEmpty()) {
                    lines.add(
                        LyricLine(
                            pBegin,
                            pEnd,
                            plain,
                            buildSynthesizedWords(plain, pBegin, pEnd),
                            translation = translation,
                            romanization = romanization,
                        ),
                    )
                }
            }
        }
        return normalizeEndTimes(lines.sortedBy { it.startSec }) to hasWordSpans
    }

    fun parseVtt(content: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        val rawLines = content.lines()
        var i = 0
        while (i < rawLines.size) {
            val m = VTT_CUE_REGEX.find(rawLines[i])
            if (m != null) {
                val startH = m.groupValues[1].trimEnd(':').toDoubleOrNull() ?: 0.0
                val start = startH * 3600 + m.groupValues[2].toDouble() * 60 + m.groupValues[3].toDouble() + m.groupValues[4].toDouble() / 1000.0
                val endH = m.groupValues[5].trimEnd(':').toDoubleOrNull() ?: 0.0
                val end = endH * 3600 + m.groupValues[6].toDouble() * 60 + m.groupValues[7].toDouble() + m.groupValues[8].toDouble() / 1000.0
                val textBuf = mutableListOf<String>()
                i++
                while (i < rawLines.size && rawLines[i].isNotBlank()) {
                    textBuf.add(rawLines[i].replace(Regex("<[^>]+>"), "").trim())
                    i++
                }
                val text = textBuf.firstOrNull().orEmpty()
                val trans = textBuf.getOrNull(1)
                if (text.isNotEmpty()) {
                    lines.add(LyricLine(start, max(start + 0.5, end), text, buildSynthesizedWords(text, start, max(start + 0.5, end)), translation = trans))
                }
            }
            i++
        }
        return lines.sortedBy { it.startSec }
    }

    private fun attachInterludes(lines: List<LyricLine>): List<LyricLine> {
        if (lines.isEmpty()) return lines
        val out = mutableListOf<LyricLine>()
        fun makeInterlude(start: Double, end: Double): LyricLine {
            val dur = max(0.6, end - start)
            val step = dur / 6.0
            val dots = (0 until 6).map { idx ->
                LyricWord(".", start + idx * step, start + (idx + 1) * step)
            }
            return LyricLine(start, end, INTERLUDE_TEXT, dots, isInterlude = true)
        }

        if (lines.first().startSec > 3.0) {
            out.add(makeInterlude(0.4, lines.first().startSec - 0.35))
        }
        for (i in lines.indices) {
            val cur = lines[i]
            out.add(cur)
            val next = lines.getOrNull(i + 1)
            if (next != null) {
                val gap = next.startSec - cur.endSec
                if (gap > 3.2) {
                    out.add(makeInterlude(cur.endSec + 0.1, next.startSec - 0.1))
                }
            }
        }
        return out
    }

    private fun markChorusHeuristics(lines: List<LyricLine>): List<LyricLine> {
        val counts = HashMap<String, Int>()
        for (l in lines) {
            val key = l.fullText.lowercase(Locale.ROOT).replace(Regex("""[\s,.!?，。！？]"""), "")
            if (key.length >= 4) counts[key] = (counts[key] ?: 0) + 1
        }
        return lines.map { l ->
            val key = l.fullText.lowercase(Locale.ROOT).replace(Regex("""[\s,.!?，。！？]"""), "")
            l.copy(isChorus = (counts[key] ?: 0) >= 2)
        }
    }

    private fun parseSimpleTimedMap(lrc: String): List<Pair<Double, String>> {
        val out = mutableListOf<Pair<Double, String>>()
        lrc.lineSequence().forEach { raw ->
            val trimmed = raw.trim()
            val matches = LRC_TAG_REGEX.findAll(trimmed).toList()
            if (matches.isEmpty()) return@forEach
            val text = trimmed.replace(LRC_TAG_REGEX, "").trim()
            if (text.isEmpty() || text == "//") return@forEach
            for (m in matches) {
                out.add(parseLrcTimestamp(m.groupValues[1], m.groupValues[2], m.groupValues[3]) to text)
            }
        }
        return out.sortedBy { it.first }
    }

    private fun findNearestAuxiliary(timeSec: Double, entries: List<Pair<Double, String>>): String? {
        if (entries.isEmpty()) return null
        var bestText: String? = null
        var bestDiff = 0.45
        for ((t, text) in entries) {
            val diff = abs(t - timeSec)
            if (diff < bestDiff) {
                bestDiff = diff
                bestText = text
            }
        }
        return bestText
    }

    private fun parseLrcTimestamp(minStr: String, secStr: String, fracStr: String): Double {
        val min = minStr.toDoubleOrNull() ?: 0.0
        val sec = secStr.toDoubleOrNull() ?: 0.0
        val frac = when (fracStr.length) {
            0 -> 0.0
            1 -> (fracStr.toDoubleOrNull() ?: 0.0) / 10.0
            2 -> (fracStr.toDoubleOrNull() ?: 0.0) / 100.0
            else -> (fracStr.take(3).toDoubleOrNull() ?: 0.0) / 1000.0
        }
        return min * 60.0 + sec + frac
    }

    private fun parseClockTime(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim()
        if (s.endsWith("ms")) return s.removeSuffix("ms").toDoubleOrNull()?.div(1000.0)
        if (s.endsWith("s")) return s.removeSuffix("s").toDoubleOrNull()
        val parts = s.split(":")
        return when (parts.size) {
            1 -> parts[0].toDoubleOrNull()
            2 -> (parts[0].toDoubleOrNull() ?: 0.0) * 60.0 + (parts[1].toDoubleOrNull() ?: 0.0)
            3 -> (parts[0].toDoubleOrNull() ?: 0.0) * 3600.0 + (parts[1].toDoubleOrNull() ?: 0.0) * 60.0 + (parts[2].toDoubleOrNull() ?: 0.0)
            else -> null
        }
    }

    private fun estimateEndSec(startSec: Double, nextStartSec: Double?, text: String): Double {
        val estimated = startSec + max(2.2, minOf(7.5, text.length * 0.24))
        return if (nextStartSec != null && nextStartSec > startSec + 0.3) {
            minOf(estimated, nextStartSec - 0.04)
        } else {
            estimated
        }
    }

    private fun normalizeEndTimes(lines: List<LyricLine>): List<LyricLine> =
        lines.mapIndexed { idx, line ->
            val next = lines.getOrNull(idx + 1)
            val end = if (next != null && line.endSec > next.startSec) {
                max(line.startSec + 0.2, next.startSec - 0.02)
            } else {
                max(line.startSec + 0.4, line.endSec)
            }
            line.copy(endSec = end)
        }

    /**
     * Splits a line-timed lyric into smooth word/character slices so even standard LRC files
     * get silky word-by-word sweep animations across all 12 Folia visualizers.
     */
    private fun buildSynthesizedWords(text: String, startSec: Double, endSec: Double): List<LyricWord> {
        val tokens = tokenizeDisplayUnits(text)
        if (tokens.isEmpty()) return emptyList()
        val totalDur = max(0.4, endSec - startSec)
        val totalWeight = tokens.sumOf { max(1, it.trim().length) }.coerceAtLeast(1)
        var cursor = startSec
        return tokens.map { tok ->
            val weight = max(1, tok.trim().length)
            val dur = totalDur * (weight.toDouble() / totalWeight.toDouble())
            val w = LyricWord(tok, cursor, cursor + dur)
            cursor += dur
            w
        }
    }

    private fun tokenizeDisplayUnits(text: String): List<String> {
        val units = mutableListOf<String>()
        val latinBuf = StringBuilder()
        for (ch in text) {
            val isLatinOrDigit = ch.code < 128 && !ch.isWhitespace()
            if (isLatinOrDigit) {
                latinBuf.append(ch)
            } else {
                if (latinBuf.isNotEmpty()) {
                    units.add(latinBuf.toString())
                    latinBuf.setLength(0)
                }
                if (ch.isWhitespace()) {
                    if (units.isNotEmpty()) {
                        units[units.lastIndex] = units.last() + " "
                    }
                } else {
                    units.add(ch.toString())
                }
            }
        }
        if (latinBuf.isNotEmpty()) units.add(latinBuf.toString())
        return units
    }

    private fun decodeXmlEntities(text: String): String = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
}
