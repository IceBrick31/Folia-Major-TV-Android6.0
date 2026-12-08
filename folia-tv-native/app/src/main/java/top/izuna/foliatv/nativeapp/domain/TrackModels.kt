package top.izuna.foliatv.nativeapp.domain

import android.graphics.Color
import org.json.JSONObject

enum class MusicSourceType(val id: String, val label: String) {
    DEMO("demo", "演示"),
    LOCAL("local", "本地/U盘"),
    NAVIDROME("navidrome", "Navidrome"),
    NETEASE("netease", "网易云"),
    QQ("qq", "QQ音乐"),
    KUGOU("kugou", "酷狗"),
}

enum class VisualizerMode(val id: String, val label: String, val desc: String) {
    CLASSIC("classic", "经典", "逐字发光弹簧滚动"),
    LUMIERE("lumiere", "绘光", "舞台体积光束照亮歌词"),
    FUME("fume", "浮名", "大屏动感排版文字 PV"),
    PARTITA("partita", "云阶", "错落分栏杂志排版"),
    CADENZA("cadenza", "心象", "空间散点律动编排"),
    PENDOLO("pendolo", "时计", "机械齿轮与放射歌词"),
    MONET("monet", "莫奈", "左侧画框与右侧柔光轨"),
    TILT("tilt", "倾诉", "3D 倾斜透视沉浸舞台"),
    DIORAMA("diorama", "镜台", "立体水镜折射与光粒子"),
    NEBBIA("nebbia", "雾笺", "雨夜起雾窗与逐字笔迹"),
    HANABI("hanabi", "花火", "夜空随拍烟花绽放"),
    STILL("still", "静", "极简低占用 OLED 护屏");

    companion object {
        fun fromId(id: String?): VisualizerMode =
            entries.firstOrNull { it.id == id } ?: CLASSIC
    }
}

enum class BackgroundMode(val id: String, val label: String) {
    FLUID("fluid", "流光"),
    LATENT("latent", "隐现"),
    COVER_BLUR("cover_blur", "封面柔焦"),
    OBSIDIAN("obsidian", "暗夜纯黑");

    companion object {
        fun fromId(id: String?): BackgroundMode =
            entries.firstOrNull { it.id == id } ?: FLUID
    }
}

enum class SubtitleMode(val id: String, val label: String) {
    TRANSLATION("translation", "译文"),
    ROMANIZATION("romanization", "音译"),
    BOTH("both", "双语"),
    NONE("none", "关闭");

    companion object {
        fun fromId(id: String?): SubtitleMode =
            entries.firstOrNull { it.id == id } ?: TRANSLATION
    }
}

enum class LoopMode(val id: String, val label: String) {
    ALL("all", "列表循环"),
    ONE("one", "单曲循环"),
    SHUFFLE("shuffle", "随机播放");

    fun next(): LoopMode = when (this) {
        ALL -> ONE
        ONE -> SHUFFLE
        SHUFFLE -> ALL
    }
}

data class FoliaTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationSec: Double = 0.0,
    val source: MusicSourceType,
    val streamUrl: String = "",
    val coverUrl: String? = null,
    val localAudioPath: String? = null,
    val localLyricPath: String? = null,
    val localLyricFormat: String? = null,
    val remoteId: String = "",
    val folderName: String = "",
    val storageLabel: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("artist", artist)
        put("album", album)
        put("durationSec", durationSec)
        put("source", source.id)
        put("sourceLabel", source.label)
        put("coverUrl", coverUrl ?: JSONObject.NULL)
        put("folderName", folderName)
        put("storageLabel", storageLabel)
        put("hasLocalLyric", !localLyricPath.isNullOrBlank())
    }
}

data class FoliaThemePalette(
    val bgPrimary: Int = Color.parseColor("#0D1021"),
    val bgSecondary: Int = Color.parseColor("#1B1438"),
    val bgOrbA: Int = Color.parseColor("#3B5BFF"),
    val bgOrbB: Int = Color.parseColor("#E3345A"),
    val bgOrbC: Int = Color.parseColor("#F7C918"),
    val accent: Int = Color.parseColor("#F7C918"),
    val textActive: Int = Color.WHITE,
    val textInactive: Int = Color.argb(110, 244, 244, 245),
    val textSubtitle: Int = Color.argb(185, 224, 228, 245),
    val moodLabel: String = "夜色流光",
)
