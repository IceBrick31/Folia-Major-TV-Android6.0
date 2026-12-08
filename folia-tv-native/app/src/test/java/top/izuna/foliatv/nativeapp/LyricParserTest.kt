package top.izuna.foliatv.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.izuna.foliatv.nativeapp.lyrics.LyricParser
import top.izuna.foliatv.nativeapp.sources.NavidromeClient

class LyricParserTest {

    @Test
    fun parsesStandardLrcWithTranslationAndInterludes() {
        val lrc = """
            [00:05.00]第一句歌词
            [00:12.00]第二句歌词
        """.trimIndent()
        val trans = """
            [00:05.00]First lyric line
            [00:12.00]Second lyric line
        """.trimIndent()

        val doc = LyricParser.parse(lrc, "lrc", translationLrc = trans)
        // Intro interlude (>3s) + line 1 + gap interlude + line 2
        assertTrue(doc.lines.first().isInterlude)
        val nonInterludes = doc.lines.filter { !it.isInterlude }
        assertEquals(2, nonInterludes.size)
        assertEquals("第一句歌词", nonInterludes[0].fullText)
        assertEquals("First lyric line", nonInterludes[0].translation)
        assertTrue(nonInterludes[0].words.isNotEmpty())
    }

    @Test
    fun parsesNeteaseYrcWordByWord() {
        val yrc = "[2000,3000](2000,500,0)星(2500,500,0)光(3000,2000,0)闪烁"
        val doc = LyricParser.parse(yrc, "yrc", includeInterludes = false)
        assertTrue(doc.isWordByWord)
        assertEquals(1, doc.lines.size)
        assertEquals("星光闪烁", doc.lines[0].fullText)
        assertEquals(3, doc.lines[0].words.size)
        assertEquals(2.5, doc.lines[0].words[1].startSec, 0.01)
    }

    @Test
    fun parsesQqQrcAndKugouKrc() {
        val qrc = "[1000,2000]夜(1000,600)空(1600,1400)"
        val qDoc = LyricParser.parse(qrc, "qrc", includeInterludes = false)
        assertEquals("夜空", qDoc.lines[0].fullText)
        assertEquals(2, qDoc.lines[0].words.size)

        val krc = "[3000,2000]<0,500,0>月<500,1500,0>亮"
        val kDoc = LyricParser.parse(krc, "krc", includeInterludes = false)
        assertEquals("月亮", kDoc.lines[0].fullText)
        assertEquals(3.5, kDoc.lines[0].words[1].startSec, 0.01)
    }

    @Test
    fun parsesAppleTtmlWithWordSpansAndTranslation() {
        val ttml = """
            <tt><body><div>
              <p begin="00:01.000" end="00:04.000">
                <span begin="00:01.000" end="00:02.000">Hello </span>
                <span begin="00:02.000" end="00:04.000">World</span>
                <span ttm:role="x-translation">你好世界</span>
              </p>
            </div></body></tt>
        """.trimIndent()
        val doc = LyricParser.parse(ttml, "ttml", includeInterludes = false)
        assertTrue(doc.isWordByWord)
        assertEquals("Hello World", doc.lines[0].fullText)
        assertEquals("你好世界", doc.lines[0].translation)
    }

    @Test
    fun computesSubsonicMd5AuthHash() {
        assertEquals("e99a18c428cb38d5f260853678922e03", NavidromeClient.md5Hex("abc123"))
    }
}
