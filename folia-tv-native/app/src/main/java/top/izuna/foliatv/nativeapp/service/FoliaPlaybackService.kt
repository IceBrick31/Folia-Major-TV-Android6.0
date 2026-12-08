package top.izuna.foliatv.nativeapp.service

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
import top.izuna.foliatv.nativeapp.FoliaTvApp
import top.izuna.foliatv.nativeapp.R
import top.izuna.foliatv.nativeapp.player.FoliaPlayerController

/**
 * Android 6.0+ compatible media playback foreground service with MediaSessionCompat
 * for HDMI-CEC and TV remote hardware media button control.
 */
class FoliaPlaybackService : Service(), FoliaPlayerController.Listener {

    private var mediaSession: MediaSessionCompat? = null

    override fun onCreate() {
        super.onCreate()
        val app = FoliaTvApp.instance
        app.ensureLanServerStarted()
        setupMediaSession(app.playerController)
        app.playerController.addListener(this)
        startForeground(NOTIF_ID, buildNotification("Folia TV · 手机遥控 ${LanRemoteServer.buildRemoteUrl(app.configStore.load().lanPort)}"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        FoliaTvApp.instance.playerController.removeListener(this)
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    override fun onPlaybackChanged() {
        val ctrl = FoliaTvApp.instance.playerController
        val session = mediaSession ?: return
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
                if (ctrl.isPlaying()) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                (ctrl.getRawTimeSec() * 1000.0).toLong(),
                1.0f,
            )
            .build()
        session.setPlaybackState(state)

        val t = ctrl.currentTrack
        val meta = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, t?.title ?: "Folia TV")
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, t?.artist ?: "")
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, t?.album ?: "")
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, (ctrl.getDurationSec() * 1000.0).toLong())
            .build()
        session.setMetadata(meta)
    }

    private fun setupMediaSession(ctrl: FoliaPlayerController) {
        val session = MediaSessionCompat(this, "FoliaTvNativeSession")
        session.setCallback(
            object : MediaSessionCompat.Callback() {
                override fun onPlay() { ctrl.play() }
                override fun onPause() { ctrl.pause() }
                override fun onSkipToNext() = ctrl.playNext()
                override fun onSkipToPrevious() = ctrl.playPrevious()
                override fun onSeekTo(pos: Long) = ctrl.seekToSec(pos / 1000.0)
            },
        )
        session.isActive = true
        mediaSession = session
    }

    private fun buildNotification(text: String): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Folia TV 播放服务", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Folia TV")
            .setContentText(text)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "folia_tv_native_channel"
        private const val NOTIF_ID = 28971
    }
}
