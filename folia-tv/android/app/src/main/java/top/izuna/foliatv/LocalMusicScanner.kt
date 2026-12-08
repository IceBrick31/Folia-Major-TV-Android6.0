package top.izuna.foliatv

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Native Android TV local storage & USB drive audio scanner.
 * Scans MediaStore plus mounted external/USB volumes under /storage/, automatically pairs sibling
 * lyric files (.yrc/.qrc/.krc/.ttml/.vtt/.lrc) and album covers, and indexes safe opaque track IDs.
 */
class LocalMusicScanner(private val context: Context) {

    data class IndexedTrack(
        val id: String,
        val title: String,
        val artist: String,
        val album: String,
        val durationSec: Double,
        val audioFile: File,
        val lyricFile: File?,
        val lyricFormat: String?,
        val coverFile: File?,
        val folderName: String,
        val storageLabel: String,
    )

    private val trackById = ConcurrentHashMap<String, IndexedTrack>()

    fun getTrack(id: String): IndexedTrack? = trackById[id]

    fun listCachedTracksJson(): JSONArray {
        val arr = JSONArray()
        trackById.values.sortedBy { it.title.lowercase(Locale.ROOT) }.forEach { arr.put(it.toJson()) }
        return arr
    }

    fun scan(includeUsb: Boolean = true): Pair<JSONArray, JSONArray> {
        val discovered = LinkedHashMap<String, IndexedTrack>()
        val scannedDirs = LinkedHashSet<String>()

        // 1. Scan Android MediaStore audio entries (fast, includes internal Music/Download folders)
        scanMediaStore(discovered, scannedDirs)

        // 2. Directly walk removable USB / SD storage volumes under /storage/* (often unindexed on Android TV)
        if (includeUsb) {
            val storageRoot = File("/storage")
            storageRoot.listFiles()?.forEach { volume ->
                val name = volume.name
                if (volume.isDirectory && volume.canRead() && name != "self" && name != "emulated") {
                    scannedDirs.add(volume.absolutePath)
                    walkDirectory(volume, storageLabel = "USB ($name)", depth = 0, out = discovered)
                }
            }
        }

        // 3. Ensure primary Music & Download directories are covered even if MediaStore lags
        val primaryMusic = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        if (primaryMusic.isDirectory && primaryMusic.canRead()) {
            scannedDirs.add(primaryMusic.absolutePath)
            walkDirectory(primaryMusic, storageLabel = "本机音乐", depth = 0, out = discovered)
        }

        trackById.clear()
        trackById.putAll(discovered)

        val tracksArr = JSONArray()
        discovered.values.sortedBy { it.title.lowercase(Locale.ROOT) }.forEach { tracksArr.put(it.toJson()) }
        val dirsArr = JSONArray()
        scannedDirs.forEach { dirsArr.put(it) }
        return tracksArr to dirsArr
    }

    private fun scanMediaStore(
        out: MutableMap<String, IndexedTrack>,
        scannedDirs: MutableSet<String>,
    ) {
        val projection = arrayOf(
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                "${MediaStore.Audio.Media.TITLE} ASC",
            )?.use { cursor ->
                val titleIdx = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val artistIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val durIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val dataIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)

                while (cursor.moveToNext() && out.size < MAX_TRACKS) {
                    val path = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    if (path.isNullOrBlank()) continue
                    val file = File(path)
                    if (!file.isFile || !file.canRead()) continue
                    if (!isAudioFile(file)) continue

                    file.parentFile?.absolutePath?.let { scannedDirs.add(it) }
                    val id = stableId(file.absolutePath)
                    val title = (if (titleIdx >= 0) cursor.getString(titleIdx) else null)
                        ?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
                    val artist = (if (artistIdx >= 0) cursor.getString(artistIdx) else null)
                        ?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "未知歌手"
                    val album = (if (albumIdx >= 0) cursor.getString(albumIdx) else null)
                        ?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: (file.parentFile?.name ?: "本地曲库")
                    val durationSec = if (durIdx >= 0) cursor.getLong(durIdx) / 1000.0 else 0.0

                    val (lyricFile, lyricFormat) = findSiblingLyric(file)
                    val coverFile = findFolderCover(file.parentFile)

                    out[id] = IndexedTrack(
                        id = id,
                        title = title,
                        artist = artist,
                        album = album,
                        durationSec = durationSec,
                        audioFile = file,
                        lyricFile = lyricFile,
                        lyricFormat = lyricFormat,
                        coverFile = coverFile,
                        folderName = file.parentFile?.name ?: "Music",
                        storageLabel = if (path.startsWith("/storage/emulated")) "本机存储" else "外部存储",
                    )
                }
            }
        } catch (_: SecurityException) {
            // Permission not granted yet; caller reports permissionRequired
        } catch (_: Exception) {
            // Ignore provider errors and allow filesystem walk fallback
        }
    }

    private fun walkDirectory(
        dir: File,
        storageLabel: String,
        depth: Int,
        out: MutableMap<String, IndexedTrack>,
    ) {
        if (depth > MAX_DEPTH || out.size >= MAX_TRACKS) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (out.size >= MAX_TRACKS) break
            if (child.name.startsWith(".")) continue
            if (child.isDirectory) {
                if (child.name.equals("Android", ignoreCase = true) || child.name.equals("LOST.DIR", ignoreCase = true)) {
                    continue
                }
                walkDirectory(child, storageLabel, depth + 1, out)
            } else if (child.isFile && child.canRead() && isAudioFile(child)) {
                val id = stableId(child.absolutePath)
                if (out.containsKey(id)) continue

                val meta = readQuickMetadata(child)
                val (lyricFile, lyricFormat) = findSiblingLyric(child)
                val coverFile = findFolderCover(child.parentFile)

                out[id] = IndexedTrack(
                    id = id,
                    title = meta.title,
                    artist = meta.artist,
                    album = meta.album,
                    durationSec = meta.durationSec,
                    audioFile = child,
                    lyricFile = lyricFile,
                    lyricFormat = lyricFormat,
                    coverFile = coverFile,
                    folderName = child.parentFile?.name ?: "Music",
                    storageLabel = storageLabel,
                )
            }
        }
    }

    private data class QuickMeta(val title: String, val artist: String, val album: String, val durationSec: Double)

    private fun readQuickMetadata(file: File): QuickMeta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() } ?: "未知歌手"
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() } ?: (file.parentFile?.name ?: "USB 音乐")
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            QuickMeta(title, artist, album, durationMs / 1000.0)
        } catch (_: Exception) {
            QuickMeta(file.nameWithoutExtension, "未知歌手", file.parentFile?.name ?: "USB 音乐", 0.0)
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Pairs same-directory, same-basename lyric files in Folia's preferred word-timed priority order.
     */
    private fun findSiblingLyric(audioFile: File): Pair<File?, String?> {
        val dir = audioFile.parentFile ?: return null to null
        val base = audioFile.nameWithoutExtension
        for (ext in LYRIC_EXTENSIONS) {
            val candidate = File(dir, "$base.$ext")
            if (candidate.isFile && candidate.canRead()) {
                return candidate to ext
            }
        }
        return null to null
    }

    private fun findFolderCover(dir: File?): File? {
        if (dir == null) return null
        for (name in COVER_FILENAMES) {
            val f = File(dir, name)
            if (f.isFile && f.canRead()) return f
        }
        return null
    }

    private fun isAudioFile(file: File): Boolean {
        val ext = file.extension.lowercase(Locale.ROOT)
        return AUDIO_EXTENSIONS.contains(ext)
    }

    private fun stableId(path: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(path.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun IndexedTrack.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("artist", artist)
        put("album", album)
        put("durationSec", durationSec)
        put("streamUrl", "/api/tv-local/file?id=$id")
        put("lyricUrl", if (lyricFile != null) "/api/tv-local/lyric?id=$id" else JSONObject.NULL)
        put("lyricFormat", lyricFormat ?: JSONObject.NULL)
        put("coverUrl", if (coverFile != null) "/api/tv-local/cover?id=$id" else JSONObject.NULL)
        put("folderName", folderName)
        put("storageLabel", storageLabel)
        put("fileSizeBytes", audioFile.length())
    }

    companion object {
        private const val MAX_TRACKS = 2500
        private const val MAX_DEPTH = 5
        private val AUDIO_EXTENSIONS = setOf("flac", "mp3", "m4a", "aac", "ogg", "opus", "wav", "ape", "alac", "wma")
        private val LYRIC_EXTENSIONS = listOf("ttml", "yrc", "qrc", "krc", "vtt", "lrc")
        private val COVER_FILENAMES = listOf("cover.jpg", "cover.png", "folder.jpg", "folder.png", "front.jpg", "front.png")
    }
}
