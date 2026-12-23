package com.desk.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/** What a web page is playing now (set by the browser screen, used by the notification). */
object NowPlaying {
    var media: org.mozilla.geckoview.MediaSession? = null
    var title: String = ""
    var site: String = ""
    var playing: Boolean = false
}

/**
 * Keeps a page's sound or video playing when the screen is off or another app is open, with
 * Play / Pause / Stop in the notification. Never used for YouTube.
 */
class MediaService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> NowPlaying.media?.play()
            ACTION_PAUSE -> NowPlaying.media?.pause()
            ACTION_STOP -> {
                NowPlaying.media?.pause()
                NowPlaying.media = null
            }
        }
        if (NowPlaying.media == null) {
            finish()
            return START_NOT_STICKY
        }
        // the button shows the new state at once; the page confirms it a moment later
        if (intent?.action == ACTION_PLAY) NowPlaying.playing = true
        if (intent?.action == ACTION_PAUSE) NowPlaying.playing = false
        channel(this)
        val n = build(this)
        try {
            ServiceCompat.startForeground(
                this, NOTE_ID, n,
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
            )
            running = true
        } catch (e: Exception) {
            // the phone does not allow it right now: the notification still shows the controls
            getSystemService(NotificationManager::class.java).notify(NOTE_ID, n)
        }
        return START_NOT_STICKY
    }

    private fun finish() {
        running = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(NOTE_ID)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_PLAY = "play"
        const val ACTION_PAUSE = "pause"
        const val ACTION_STOP = "stop"
        private const val CHANNEL = "playing"
        private const val NOTE_ID = 4301
        @Volatile private var running = false

        private fun channel(c: Context) {
            if (Build.VERSION.SDK_INT >= 26) {
                val nm = c.getSystemService(NotificationManager::class.java)
                if (nm.getNotificationChannel(CHANNEL) == null) {
                    nm.createNotificationChannel(NotificationChannel(CHANNEL, "Playing in background", NotificationManager.IMPORTANCE_LOW))
                }
            }
        }

        private fun action(c: Context, act: String, code: Int): PendingIntent {
            val i = Intent(c, MediaService::class.java).setAction(act)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return if (act == ACTION_PLAY && Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(c, code, i, flags)
            else PendingIntent.getService(c, code, i, flags)
        }

        private fun build(c: Context): Notification {
            val open = Intent(c, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            val playing = NowPlaying.playing
            return NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(if (playing) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause)
                .setContentTitle(NowPlaying.title.ifBlank { NowPlaying.site.ifBlank { "Playing" } })
                .setContentText(NowPlaying.site)
                .setContentIntent(PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                .setOnlyAlertOnce(true)
                .setOngoing(playing)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .addAction(
                    if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (playing) "Pause" else "Play",
                    action(c, if (playing) ACTION_PAUSE else ACTION_PLAY, if (playing) 1 else 2)
                )
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", action(c, ACTION_STOP, 3))
                .build()
        }

        /**
         * Shows or updates the controls. The service is started only while the browser is on screen
         * (the phone does not allow starting it from the background); after that the notification is updated.
         */
        fun refresh(c: Context, onScreen: Boolean) {
            if (NowPlaying.media == null) {
                stop(c)
                return
            }
            if (running) {
                channel(c)
                c.getSystemService(NotificationManager::class.java).notify(NOTE_ID, build(c))
            } else if (onScreen) {
                try {
                    val i = Intent(c, MediaService::class.java)
                    if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
                } catch (e: Exception) {
                    android.util.Log.e("RayanBrowser", "media service", e)
                }
            }
        }

        fun stop(c: Context) {
            NowPlaying.media = null
            NowPlaying.playing = false
            if (running) {
                try {
                    c.startService(Intent(c, MediaService::class.java).setAction(ACTION_STOP))
                } catch (e: Exception) {
                    c.stopService(Intent(c, MediaService::class.java))
                }
            }
            c.getSystemService(NotificationManager::class.java).cancel(NOTE_ID)
        }
    }
}
