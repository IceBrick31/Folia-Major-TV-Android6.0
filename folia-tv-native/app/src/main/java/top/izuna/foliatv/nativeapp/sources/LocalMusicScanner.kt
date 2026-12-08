package top.izuna.foliatv.nativeapp.sources

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.izuna.foliatv.nativeapp.domain.FoliaTrack
import top.izuna.foliatv.nativeapp.domain.MusicSourceType
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * Android 6.0+ compatible local storage and USB drive music scanner.
 * Scans MediaStore plus external/USB mount roots (/storage, /mnt/usb, /mnt/media_rw)
 * common on MIUI TV and Android TV boxes, pairing sibling lyrics and folder covers.
 */
class LocalMusicScanner(private val context: Context) {

    @Volatile
    var cachedTracks: List<FoliaTrack> = emptyList()
        private set

    suspend fun scanAll(): List<FoliaTrack> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, FoliaTrack>()

        // 1. MediaStore audio query
        scanMediaStore(found)

        // 2. Direct walk of removable USB drives (Xiaomi/MIUI TV mounts under /storage/<UUID> or /mnt/usb)
        val usbRoots = listOf(File("/storage"), File("/mnt/usb"), File("/mnt/media_rw"))
        for (root in usbRoots) {
            if (!root.isDirectory || !root.canRead()) continue
            root.listFiles()?.forEach { vol ->
                val n = vol.name
                if (vol.isDirectory && vol.canRead() && n != "self" && n != "emulated") {
                    walkDir(vol, "U盘($n)", 0, found)
                }
            }
        }

        // 3. Internal Music / Download folders
        val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        if (musicDir.isDirectory && musicDir.canRead()) {
            walkDir(musicDir, "本机音乐", 0, found)
        }
        val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (dlDir.isDirectory && dlDir.canRead()) {
            walkDir(dlDir, "本机下载", 0, found)
        }

        val sorted = found.values.sortedBy { it.title.lowercase(Locale.ROOT) }
        cachedTracks = sorted
        sorted
    }

    private fun scanMediaStore(out: MutableMap<String, FoliaTrack>) {
        val projection = arrayOf(
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
        )
        try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                "${MediaStore.Audio.Media.TITLE} ASC",
            )?.use { c ->
                val iTitle = c.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val iArtist = c.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val iAlbum = c.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val iDur = c.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val iData = c.getColumnIndex(MediaStore.Audio.Media.DATA)

                while (c.moveToNext() && out.size < MAX_TRACKS) {
                    val path = if (iData >= 0) c.getString(iData) else null
                    if (path.isNullOrBlank()) continue
                    val file = File(path)
                    if (!file.isFile || !file.canRead() || !isAudio(file)) continue

                    val id = "local-" + hash(file.absolutePath)
                    val (lyricFile, lyricFmt) = findSiblingLyric(file)
                    val coverFile = findFolderCover(file.parentFile)

                    val title = (if (iTitle >= 0) c.getString(iTitle) else null)?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
                    val artist = (if (iArtist >= 0) c.getString(iArtist) else null)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "未知歌手"
                    val album = (if (iAlbum >= 0) c.getString(iAlbum) else null)?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: (file.parentFile?.name ?: "本地音乐")
                    val dur = if (iDur >= 0) c.getLong(iDur) / 1000.0 else 0.0

                    out[id] = FoliaTrack(
                        id = id,
                        title = title,
                        artist = artist,
                        album = album,
                        durationSec = dur,
                        source = MusicSourceType.LOCAL,
                        streamUrl = file.toURI().toString(),
                        coverUrl = coverFile?.toURI()?.toString(),
                        localAudioPath = file.absolutePath,
                        localLyricPath = lyricFile?.absolutePath,
                        localLyricFormat = lyricFmt,
                        folderName = file.parentFile?.name ?: "Music",
                        storageLabel = if (path.startsWith("/storage/emulated")) "本机" else "外接存储",
                    )
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun walkDir(dir: File, storageLabel: String, depth: Int, out: MutableMap<String, FoliaTrack>) {
        if (depth > MAX_DEPTH || out.size >= MAX_TRACKS) return
        val files = dir.listFiles() ?: return
        for (f in files) {
            if (out.size >= MAX_TRACKS) break
            if (f.name.startsWith(".")) continue
            if (f.isDirectory) {
                if (f.name.equals("Android", true) || f.name.equals("LOST.DIR", true)) continue
                walkDir(f, storageLabel, depth + 1, out)
            } else if (f.isFile && f.canRead() && isAudio(f)) {
                val id = "local-" + hash(f.absolutePath)
                if (out.containsKey(id)) continue

                val meta = extractMeta(f)
                val (lyricFile, lyricFmt) = findSiblingLyric(f)
                val coverFile = findFolderCover(f.parentFile)

                out[id] = FoliaTrack(
                    id = id,
                    title = meta.title,
                    artist = meta.artist,
                    album = meta.album,
                    durationSec = meta.durationSec,
                    source = MusicSourceType.LOCAL,
                    streamUrl = f.toURI().toString(),
                    coverUrl = coverFile?.toURI()?.toString(),
                    localAudioPath = f.absolutePath,
                    localLyricPath = lyricFile?.absolutePath,
                    localLyricFormat = lyricFmt,
                    folderName = f.parentFile?.name ?: "Music",
                    storageLabel = storageLabel,
                )
            }
        }
    }

    private data class QuickMeta(val title: String, val artist: String, val album: String, val durationSec: Double)

    private fun extractMeta(file: File): QuickMeta {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.absolutePath)
            val title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
            val artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() } ?: "未知歌手"
            val album = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() } ?: (file.parentFile?.name ?: "U盘音乐")
            val dur = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
            QuickMeta(title, artist, album, dur)
        } catch (_: Exception) {
            QuickMeta(file.nameWithoutExtension, "未知歌手", file.parentFile?.name ?: "U盘音乐", 0.0)
        } finally {
            try { r.release() } catch (_: Exception) {}
        }
    }

    private fun findSiblingLyric(audio: File): Pair<File?, String?> {
        val dir = audio.parentFile ?: return null to null
        val base = audio.nameWithoutExtension
        for (ext in LYRIC_EXTS) {
            val cand = File(dir, "$base.$ext")
            if (cand.isFile && cand.canRead()) return cand to ext
        }
        return null to null
    }

    private fun findFolderCover(dir: File?): File? {
        if (dir == null) return null
        for (name in COVER_NAMES) {
            val f = File(dir, name)
            if (f.isFile && f.canRead()) return f
        }
        return null
    }

    private fun isAudio(file: File): Boolean = AUDIO_EXTS.contains(file.extension.lowercase(Locale.ROOT))

    private fun hash(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(10).joinToString("") { "%02x".format(it) }

    companion object {
        private const val MAX_TRACKS = 2000
        private const val MAX_DEPTH = 5
        private val AUDIO_EXTS = setOf("flac", "mp3", "m4a", "aac", "ogg", "opus", "wav", "alac", "ape", "wma")
        private val LYRIC_EXTS = listOf("ttml", "yrc", "qrc", "krc", "vtt", "lrc")
        private val COVER_NAMES = listOf("cover.jpg", "cover.png", "folder.jpg", "folder.png", "front.jpg", "front.png")
    }
}
