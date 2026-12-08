package top.izuna.foliatv.nativeapp.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil.ImageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import top.izuna.foliatv.nativeapp.data.TvAppConfig
import top.izuna.foliatv.nativeapp.data.TvConfigStore
import top.izuna.foliatv.nativeapp.domain.BackgroundMode
import top.izuna.foliatv.nativeapp.domain.FoliaThemePalette
import top.izuna.foliatv.nativeapp.domain.FoliaTrack
import top.izuna.foliatv.nativeapp.domain.LoopMode
import top.izuna.foliatv.nativeapp.domain.LyricDocument
import top.izuna.foliatv.nativeapp.domain.MusicSourceType
import top.izuna.foliatv.nativeapp.domain.SubtitleMode
import top.izuna.foliatv.nativeapp.domain.VisualizerMode
import top.izuna.foliatv.nativeapp.lyrics.LyricDemoProvider
import top.izuna.foliatv.nativeapp.sources.LocalMusicScanner
import top.izuna.foliatv.nativeapp.sources.NavidromeClient
import top.izuna.foliatv.nativeapp.sources.OnlineMusicClients
import top.izuna.foliatv.nativeapp.theme.ThemeEngine
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random

/**
 * Central application playback engine owning Media3 ExoPlayer, track queue, high-precision lyric clock,
 * album cover bitmap & Folia color palette, multi-source lyric matching, and live UI/Remote observers.
 */
class FoliaPlayerController(
    private val context: Context,
    val configStore: TvConfigStore,
    val localScanner: LocalMusicScanner,
    val navidromeClient: NavidromeClient,
    val onlineClients: OnlineMusicClients,
) {
    interface Listener {
        fun onPlaybackChanged()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val imageLoader = ImageLoader(context.applicationContext)
    private val listeners = CopyOnWriteArrayList<Listener>()

    private val exoPlayer: ExoPlayer = ExoPlayer.Builder(context.applicationContext).build()

    @Volatile var config: TvAppConfig = configStore.load()
        private set
    @Volatile var queue: List<FoliaTrack> = emptyList()
        private set
    @Volatile var currentIndex: Int = -1
        private set
    @Volatile var currentTrack: FoliaTrack? = null
        private set
    @Volatile var lyrics: LyricDocument = LyricDocument.EMPTY
        private set
    @Volatile var themePalette: FoliaThemePalette = FoliaThemePalette()
        private set
    @Volatile var coverBitmap: Bitmap? = null
        private set
    @Volatile var loopMode: LoopMode = LoopMode.ALL
        private set
    @Volatile var statusMessage: String = ""
        private set

    // Monotonic high-precision clock anchor for smooth 60fps lyric rendering without Binder stalls
    @Volatile private var anchorPositionMs: Long = 0L
    @Volatile private var anchorElapsedMs: Long = android.os.SystemClock.elapsedRealtime()
    @Volatile private var anchorPlaying: Boolean = false
    @Volatile private var cachedDurationMs: Long = 0L
    private var playJob: Job? = null

    init {
        exoPlayer.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    syncClockAnchor()
                    notifyListeners()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    syncClockAnchor()
                    if (playbackState == Player.STATE_ENDED) {
                        if (loopMode == LoopMode.ONE) {
                            exoPlayer.seekTo(0)
                            exoPlayer.play()
                        } else {
                            playNext()
                        }
                    }
                    notifyListeners()
                }

                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int,
                ) {
                    syncClockAnchor()
                }
            },
        )
    }

    fun addListener(listener: Listener) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun isPlaying(): Boolean = anchorPlaying

    fun getDurationSec(): Double {
        if (cachedDurationMs > 0L) return cachedDurationMs / 1000.0
        return currentTrack?.durationSec ?: 0.0
    }

    /**
     * Sub-millisecond interpolated playback time in seconds (including user's lyricOffsetMs).
     * Safe to call every frame inside 60fps Choreographer / onDraw.
     */
    fun getLyricTimeSec(): Double {
        val rawMs = if (anchorPlaying) {
            anchorPositionMs + (android.os.SystemClock.elapsedRealtime() - anchorElapsedMs)
        } else {
            anchorPositionMs
        }
        return ((rawMs + config.lyricOffsetMs) / 1000.0).coerceAtLeast(0.0)
    }

    fun getRawTimeSec(): Double {
        val rawMs = if (anchorPlaying) {
            anchorPositionMs + (android.os.SystemClock.elapsedRealtime() - anchorElapsedMs)
        } else {
            anchorPositionMs
        }
        return (rawMs / 1000.0).coerceAtLeast(0.0)
    }

    fun syncClockAnchor() {
        mainHandler.post {
            anchorPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            anchorElapsedMs = android.os.SystemClock.elapsedRealtime()
            anchorPlaying = exoPlayer.isPlaying
            val dur = exoPlayer.duration
            if (dur > 0L) cachedDurationMs = dur
        }
    }

    fun playDemoTrack() {
        val demo = LyricDemoProvider.createDemoTrack(context)
        playTrackList(listOf(demo), 0)
    }

    fun playTrackList(tracks: List<FoliaTrack>, startIndex: Int) {
        if (tracks.isEmpty()) return
        val idx = startIndex.coerceIn(0, tracks.lastIndex)
        queue = tracks
        currentIndex = idx
        startTrack(tracks[idx])
    }

    fun playSingleTrack(track: FoliaTrack) {
        val existingIdx = queue.indexOfFirst { it.id == track.id }
        if (existingIdx >= 0) {
            currentIndex = existingIdx
            startTrack(queue[existingIdx])
        } else {
            val newQueue = listOf(track) + queue.take(99)
            queue = newQueue
            currentIndex = 0
            startTrack(track)
        }
    }

    private fun startTrack(track: FoliaTrack) {
        playJob?.cancel()
        currentTrack = track
        cachedDurationMs = 0L
        lyrics = LyricDocument.EMPTY
        coverBitmap = null
        statusMessage = "正在加载：${track.title}..."
        notifyListeners()

        playJob = scope.launch {
            val playableUrl = onlineClients.resolvePlayableUrl(track, config)
            if (playableUrl.isNullOrBlank()) {
                statusMessage = "无法获取播放地址：${track.title}"
                notifyListeners()
                return@launch
            }

            exoPlayer.stop()
            exoPlayer.setMediaItem(MediaItem.fromUri(Uri.parse(playableUrl)))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            anchorPositionMs = 0L
            anchorElapsedMs = android.os.SystemClock.elapsedRealtime()
            anchorPlaying = true
            statusMessage = ""
            notifyListeners()

            // Parallel: load album cover + palette + lyrics
            launch {
                val bmp = loadCoverBitmap(track.coverUrl)
                if (currentTrack?.id == track.id) {
                    coverBitmap = bmp
                    themePalette = ThemeEngine.extractFromBitmap(bmp)
                    notifyListeners()
                }
            }

            launch {
                val doc = if (track.source == MusicSourceType.DEMO) {
                    LyricDemoProvider.createDemoLyrics()
                } else {
                    onlineClients.autoMatchLyrics(track, config)
                }
                if (currentTrack?.id == track.id) {
                    lyrics = doc
                    notifyListeners()
                }
            }
        }
    }

    fun generateAiThemeForCurrent() {
        val track = currentTrack ?: return
        if (config.aiApiKey.isBlank()) {
            statusMessage = "请先在设置或手机遥控端填写 AI API Key"
            notifyListeners()
            return
        }
        statusMessage = "AI 正在根据歌词意境生成配色..."
        notifyListeners()
        scope.launch {
            val snippet = lyrics.lines.filter { !it.isInterlude }.take(12).joinToString("\n") { it.fullText }
            val generated = ThemeEngine.generateWithAi(
                title = track.title,
                artist = track.artist,
                lyricSnippet = snippet,
                provider = config.aiProvider,
                apiBase = config.aiApiBase,
                apiKey = config.aiApiKey,
                model = config.aiModel,
            )
            if (generated != null) {
                themePalette = generated
                statusMessage = "已应用 AI 主题：${generated.moodLabel}"
            } else {
                statusMessage = "AI 主题生成失败，请检查 Key 与接口地址"
            }
            notifyListeners()
        }
    }

    fun togglePlayPause() {
        mainHandler.post {
            if (exoPlayer.isPlaying) {
                exoPlayer.pause()
            } else if (currentTrack == null) {
                playDemoTrack()
            } else {
                exoPlayer.play()
            }
            syncClockAnchor()
            notifyListeners()
        }
    }

    fun play() = mainHandler.post {
        if (currentTrack == null) playDemoTrack() else exoPlayer.play()
        syncClockAnchor()
        notifyListeners()
    }

    fun pause() = mainHandler.post {
        exoPlayer.pause()
        syncClockAnchor()
        notifyListeners()
    }

    fun playNext() {
        if (queue.isEmpty()) return
        val nextIdx = when (loopMode) {
            LoopMode.SHUFFLE -> if (queue.size > 1) Random.nextInt(queue.size) else 0
            else -> (currentIndex + 1) % queue.size
        }
        currentIndex = nextIdx
        startTrack(queue[nextIdx])
    }

    fun playPrevious() {
        if (queue.isEmpty()) return
        val prevIdx = if (currentIndex <= 0) queue.lastIndex else currentIndex - 1
        currentIndex = prevIdx
        startTrack(queue[prevIdx])
    }

    fun seekToSec(sec: Double) {
        mainHandler.post {
            val targetMs = (sec * 1000.0).toLong().coerceAtLeast(0L)
            exoPlayer.seekTo(targetMs)
            anchorPositionMs = targetMs
            anchorElapsedMs = android.os.SystemClock.elapsedRealtime()
            notifyListeners()
        }
    }

    fun seekDeltaSec(deltaSec: Double) = seekToSec(getRawTimeSec() + deltaSec)

    fun cycleLoopMode(): LoopMode {
        loopMode = loopMode.next()
        notifyListeners()
        return loopMode
    }

    fun setVisualizerMode(mode: VisualizerMode) {
        config = configStore.save(config.copy(visualizerMode = mode))
        notifyListeners()
    }

    fun nextVisualizerMode(): VisualizerMode {
        val all = VisualizerMode.entries
        val next = all[(all.indexOf(config.visualizerMode) + 1) % all.size]
        setVisualizerMode(next)
        return next
    }

    fun setBackgroundMode(mode: BackgroundMode) {
        config = configStore.save(config.copy(backgroundMode = mode))
        notifyListeners()
    }

    fun setSubtitleMode(mode: SubtitleMode) {
        config = configStore.save(config.copy(subtitleMode = mode))
        notifyListeners()
    }

    fun adjustLyricOffsetMs(deltaMs: Int) {
        config = configStore.save(config.copy(lyricOffsetMs = (config.lyricOffsetMs + deltaMs).coerceIn(-10000, 10000)))
        notifyListeners()
    }

    fun updateConfigFromJson(patch: JSONObject) {
        config = configStore.applyJsonPatch(patch)
        notifyListeners()
    }

    fun buildSnapshotJson(): JSONObject {
        val t = currentTrack
        return JSONObject().apply {
            put("title", t?.title ?: "Folia TV")
            put("artist", t?.artist ?: "等待点歌")
            put("album", t?.album ?: "")
            put("coverUrl", t?.coverUrl ?: JSONObject.NULL)
            put("isPlaying", isPlaying())
            put("currentTimeSec", getRawTimeSec())
            put("durationSec", getDurationSec())
            put("visualizerMode", config.visualizerMode.id)
            put("backgroundMode", config.backgroundMode.id)
            put("subtitleMode", config.subtitleMode.id)
            put("loopMode", loopMode.id)
            put("lyricOffsetMs", config.lyricOffsetMs)
            put("lyricSource", lyrics.sourceLabel)
            put("moodLabel", themePalette.moodLabel)
            put("queueSize", queue.size)
            val qArr = JSONArray()
            queue.take(30).forEach { qArr.put(it.toJson()) }
            put("queue", qArr)
        }
    }

    private suspend fun loadCoverBitmap(url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        return try {
            val req = ImageRequest.Builder(context)
                .data(url)
                .allowHardware(false) // Palette requires software-readable pixels
                .size(512)
                .build()
            val result = imageLoader.execute(req)
            (result.drawable as? BitmapDrawable)?.bitmap
        } catch (_: Exception) {
            null
        }
    }

    private fun notifyListeners() {
        mainHandler.post {
            listeners.forEach { it.onPlaybackChanged() }
        }
    }

    fun release() {
        playJob?.cancel()
        exoPlayer.release()
    }
}
