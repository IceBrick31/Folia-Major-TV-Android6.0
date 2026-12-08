package top.izuna.foliatv.nativeapp.lyrics

import android.content.Context
import top.izuna.foliatv.nativeapp.domain.FoliaTrack
import top.izuna.foliatv.nativeapp.domain.LyricDocument
import top.izuna.foliatv.nativeapp.domain.MusicSourceType
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Provides an instant offline demo track (synthesized warm ambient electric-piano chord progression WAV)
 * paired with word-by-word timed bilingual lyrics so users can test all 12 Folia visualizers
 * immediately upon launching Folia TV without configuring any NAS/API first.
 */
object LyricDemoProvider {

    const val DEMO_TRACK_ID = "folia-tv-demo-01"

    fun createDemoTrack(context: Context): FoliaTrack {
        val wavFile = ensureDemoWav(context)
        return FoliaTrack(
            id = DEMO_TRACK_ID,
            title = "辞曲新境 · Folia TV 动效演示",
            artist = "Folia Stage Showcase",
            album = "Android TV Native Preview",
            durationSec = 36.0,
            source = MusicSourceType.DEMO,
            localAudioPath = wavFile.absolutePath,
            streamUrl = wavFile.toURI().toString(),
        )
    }

    fun createDemoLyrics(): LyricDocument {
        val yrc = """
            [2000,4200](2000,450,0)星(2450,450,0)光(2900,500,0)落(3400,500,0)在(3900,600,0)客(4500,600,0)厅(5100,1100,0)大屏
            [6800,4800](6800,500,0)每(7300,450,0)一(7750,550,0)句(8300,600,0)歌(8900,700,0)词(9600,700,0)随(10300,1300,0)光呼吸
            [12200,5000](12200,600,0)按(12800,600,0)遥(13400,600,0)控(14000,600,0)器(14600,700,0)切(15300,700,0)换(16000,1200,0)十二种舞台
            [18000,4600](18000,500,0)经典(18500,500,0)·(19000,600,0)绘光(19600,600,0)·(20200,600,0)浮名(20800,600,0)·(21400,1200,0)云阶与时计
            [23200,5000](23200,600,0)莫奈(23800,600,0)画框(24400,600,0)映着(25000,650,0)雨夜(25650,750,0)雾笺(26400,1800,0)与夜空花火
            [29000,5600](29000,650,0)手机(29650,650,0)扫码(30300,650,0)连接(30950,650,0)曲库(31600,800,0)让音乐(32400,2200,0)点亮整片夜空
        """.trimIndent()

        val translation = """
            [00:02.00]Starlight falls across the living room screen
            [00:06.80]Every lyric word breathes and glows in rhythm
            [00:12.20]Press your TV remote to switch 12 immersive stages
            [00:18.00]Classic · Lumiere · Fume · Partita · Pendolo
            [00:23.20]Monet frames reflect rainy Nebbia glass and Hanabi skies
            [00:29.00]Scan with your phone to connect your music library tonight
        """.trimIndent()

        return LyricParser.parse(
            rawContent = yrc,
            formatHint = "yrc",
            translationLrc = translation,
            sourceLabel = "内置逐字演示",
        )
    }

    private fun ensureDemoWav(context: Context): File {
        val out = File(context.cacheDir, "folia_tv_demo_ambient.wav")
        if (out.isFile && out.length() > 44) return out

        val sampleRate = 22050
        val durationSec = 36
        val totalSamples = sampleRate * durationSec
        val pcm = ByteArray(totalSamples * 2)

        // Warm 4-chord ambient progression (Cmaj7 -> Am7 -> Fmaj7 -> G6)
        val chords = arrayOf(
            doubleArrayOf(261.63, 329.63, 392.00, 493.88),
            doubleArrayOf(220.00, 261.63, 329.63, 392.00),
            doubleArrayOf(174.61, 220.00, 261.63, 329.63),
            doubleArrayOf(196.00, 246.94, 293.66, 329.63),
        )

        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            val chordIdx = ((t / 4.5).toInt()) % chords.size
            val localT = t % 4.5
            val env = (1.0 - exp(-localT * 6.0)) * exp(-localT * 0.42)
            val fadeOut = if (t > durationSec - 2.0) (durationSec - t) / 2.0 else 1.0
            var mix = 0.0
            for (freq in chords[chordIdx]) {
                mix += sin(2.0 * PI * freq * t) * 0.16
                mix += sin(2.0 * PI * freq * 2.0 * t) * 0.04
            }
            val sample = (mix * env * fadeOut * 22000.0).toInt().coerceIn(-32767, 32767)
            pcm[i * 2] = (sample and 0xff).toByte()
            pcm[i * 2 + 1] = ((sample ushr 8) and 0xff).toByte()
        }

        FileOutputStream(out).use { fos ->
            writeWavHeader(fos, totalSamples * 2, sampleRate, 1, 16)
            fos.write(pcm)
        }
        return out
    }

    private fun writeWavHeader(fos: FileOutputStream, dataLen: Int, sampleRate: Int, channels: Int, bits: Int) {
        val totalLen = dataLen + 36
        val byteRate = sampleRate * channels * bits / 8
        val header = ByteArray(44)
        fun putStr(off: Int, s: String) = s.forEachIndexed { idx, c -> header[off + idx] = c.code.toByte() }
        fun putInt(off: Int, v: Int) {
            header[off] = (v and 0xff).toByte()
            header[off + 1] = ((v ushr 8) and 0xff).toByte()
            header[off + 2] = ((v ushr 16) and 0xff).toByte()
            header[off + 3] = ((v ushr 24) and 0xff).toByte()
        }
        fun putShort(off: Int, v: Int) {
            header[off] = (v and 0xff).toByte()
            header[off + 1] = ((v ushr 8) and 0xff).toByte()
        }
        putStr(0, "RIFF")
        putInt(4, totalLen)
        putStr(8, "WAVE")
        putStr(12, "fmt ")
        putInt(16, 16)
        putShort(20, 1)
        putShort(22, channels)
        putInt(24, sampleRate)
        putInt(28, byteRate)
        putShort(32, channels * bits / 8)
        putShort(34, bits)
        putStr(36, "data")
        putInt(40, dataLen)
        fos.write(header)
    }
}
