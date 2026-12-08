package top.izuna.foliatv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Foreground Android TV service owning the EmbeddedTvServer (LAN phone remote + native proxy)
 * and MediaSessionCompat (HDMI-CEC & TV remote hardware media buttons).
 */
class TvServerService : Service() {

    private var mediaSession: MediaSessionCompat? = null

    override fun onCreate() {
        super.onCreate()
        ensureRuntimeStarted(this)
        setupMediaSession()
        startForeground(NOTIFICATION_ID, buildNotification("Folia TV 运行中 · 手机遥控 ${getLanRemoteUrl()}"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureRuntimeStarted(this)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    private fun setupMediaSession() {
        val session = MediaSessionCompat(this, "FoliaTvMediaSession")
        session.setCallback(
            object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    enqueueSimpleCommand("play")
                }

                override fun onPause() {
                    enqueueSimpleCommand("pause")
                }

                override fun onSkipToNext() {
                    enqueueSimpleCommand("next")
                }

                override fun onSkipToPrevious() {
                    enqueueSimpleCommand("previous")
                }

                override fun onSeekTo(pos: Long) {
                    serverInstance?.enqueueCommand(
                        JSONObject()
                            .put("id", "ms-${System.currentTimeMillis()}")
                            .put("type", "seek")
                            .put("timeSec", pos / 1000.0),
                    )
                }
            },
        )
        session.isActive = true
        mediaSession = session
        activeSession = session
    }

    private fun enqueueSimpleCommand(type: String) {
        serverInstance?.enqueueCommand(
            JSONObject()
                .put("id", "ms-${System.currentTimeMillis()}")
                .put("type", type),
        )
    }

    private fun buildNotification(contentText: String): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Folia TV 后台播放与遥控服务",
                NotificationManager.IMPORTANCE_LOW,
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Folia TV")
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "folia_tv_playback"
        private const val NOTIFICATION_ID = 28970

        @Volatile
        var configStoreInstance: TvConfigStore? = null
            private set

        @Volatile
        var localScannerInstance: LocalMusicScanner? = null
            private set

        @Volatile
        var serverInstance: EmbeddedTvServer? = null
            private set

        @Volatile
        var activePort: Int = TvConfigStore.DEFAULT_LAN_PORT
            private set

        @Volatile
        private var activeSession: MediaSessionCompat? = null

        @Synchronized
        fun ensureRuntimeStarted(context: android.content.Context) {
            val appCtx = context.applicationContext
            val store = configStoreInstance ?: TvConfigStore(appCtx).also { configStoreInstance = it }
            val scanner = localScannerInstance ?: LocalMusicScanner(appCtx).also { localScannerInstance = it }
            if (serverInstance == null || serverInstance?.isAlive == false) {
                val port = store.readJson().optInt("lanPort", TvConfigStore.DEFAULT_LAN_PORT)
                activePort = port
                val srv = EmbeddedTvServer(appCtx, store, scanner, port)
                try {
                    srv.start(5000, false)
                    serverInstance = srv
                } catch (_: Exception) {
                    serverInstance = srv
                }
            }
        }

        fun updateMediaSession(snapshot: JSONObject) {
            val session = activeSession ?: return
            val isPlaying = snapshot.optBoolean("isPlaying", false)
            val positionMs = (snapshot.optDouble("currentTimeSec", 0.0) * 1000.0).toLong()
            val durationMs = (snapshot.optDouble("durationSec", 0.0) * 1000.0).toLong()

            val state = PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_SEEK_TO,
                )
                .setState(
                    if (isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    positionMs,
                    1.0f,
                )
                .build()
            session.setPlaybackState(state)

            val meta = MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, snapshot.optString("title", "Folia TV"))
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, snapshot.optString("artist", ""))
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, snapshot.optString("album", ""))
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, durationMs)
                .build()
            session.setMetadata(meta)
        }

        fun resolveLanIpv4(): String {
            return try {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces != null && interfaces.hasMoreElements()) {
                    val iface = interfaces.nextElement()
                    if (!iface.isUp || iface.isLoopback) continue
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            return addr.hostAddress ?: continue
                        }
                    }
                }
                "127.0.0.1"
            } catch (_: Exception) {
                "127.0.0.1"
            }
        }

        fun getLanRemoteUrl(): String = "http://${resolveLanIpv4()}:$activePort/remote"
    }
}
