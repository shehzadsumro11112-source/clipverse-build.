package com.desk.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.mozilla.geckoview.MediaSession.Feature

/** What one web page plays: the page tells it, the phone's player controls show it. */
class Playing(val media: org.mozilla.geckoview.MediaSession) {
    var title: String = ""
    var artist: String = ""
    /** the picture that the page gives, else the site's icon */
    var art: Bitmap? = null
    var playing: Boolean = false
        private set
    /** length in seconds (0 = not known, for example a live stream) */
    var length = 0.0
        private set
    private var place = 0.0
    private var rate = 1.0
    private var toldAt = 0L
    /** what the page can do ([Feature]) */
    var can = 0L

    fun can(f: Long) = can and f != 0L

    /** the place in the video now, in seconds */
    fun now(): Double {
        val p = if (playing) place + (SystemClock.elapsedRealtime() - toldAt) / 1000.0 * rate else place
        return if (length > 0) p.coerceIn(0.0, length) else p.coerceAtLeast(0.0)
    }

    val speed: Float get() = rate.toFloat()

    fun position(at: Double, long: Double, speed: Double) {
        length = if (long.isNaN() || long.isInfinite() || long < 0) 0.0 else long
        place = if (at.isNaN() || at.isInfinite() || at < 0) 0.0 else at
        rate = if (speed.isNaN() || speed <= 0) 1.0 else speed
        toldAt = SystemClock.elapsedRealtime()
    }

    fun seek(to: Double) = position(to, length, rate)

    fun playing(on: Boolean) {
        place = now()
        toldAt = SystemClock.elapsedRealtime()
        playing = on
    }
}

/** The page that the player controls belong to (the one that played last). */
object NowPlaying {
    var now: Playing? = null
    /** name of the page and its site, for the time when the page gives no title of its own ("" in Incognito) */
    var page: String = ""
    var site: String = ""
    var icon: Bitmap? = null
    var incognito = false

    fun title(): String = when {
        incognito -> "A site is playing media"
        else -> (now?.title ?: "").ifBlank { page.ifBlank { site.ifBlank { "Playing" } } }
    }

    fun line(): String = if (incognito) "" else (now?.artist ?: "").ifBlank { site }

    fun picture(): Bitmap? = if (incognito) null else now?.art ?: icon

    fun clear() {
        now = null
        page = ""
        site = ""
        icon = null
        incognito = false
    }
}

/**
 * Keeps a page's sound or video playing when the screen is off or another app is open. The phone shows its own player
 * controls for it (notification, lock screen, headphones, floating window), like for Chrome. Never used for YouTube.
 */
class MediaService : Service() {
    private var controls: MediaSession? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        controls = MediaSession(this, "RayanBrowser").apply {
            setCallback(Buttons(), Handler(Looper.getMainLooper()))
            setSessionActivity(openBrowser())
        }
    }

    /** the buttons of the phone's player controls and of headphones */
    private inner class Buttons : MediaSession.Callback() {
        override fun onPlay() = act(ACTION_PLAY)
        override fun onPause() = act(ACTION_PAUSE)
        override fun onStop() = act(ACTION_STOP)
        override fun onSeekTo(pos: Long) {
            NowPlaying.now?.let {
                it.seek(pos / 1000.0)
                it.media.seekTo(pos / 1000.0, false)
                show()
            }
        }

        override fun onSkipToNext() = act(ACTION_NEXT)
        override fun onSkipToPrevious() = act(ACTION_PREVIOUS)
        override fun onFastForward() = act(ACTION_FORWARD)
        override fun onRewind() = act(ACTION_BACK)
        override fun onCustomAction(action: String, extras: Bundle?) = act(action)
    }

    private fun act(action: String?) {
        val n = NowPlaying.now
        val m = n?.media
        when (action) {
            // the button shows the new state at once; the page confirms it a moment later
            ACTION_PLAY -> {
                m?.play()
                n?.playing(true)
            }
            ACTION_PAUSE -> {
                m?.pause()
                n?.playing(false)
            }
            ACTION_NEXT -> m?.nextTrack()
            ACTION_PREVIOUS -> m?.previousTrack()
            ACTION_FORWARD -> m?.seekForward()
            ACTION_BACK -> m?.seekBackward()
            ACTION_STOP -> {
                m?.pause()
                NowPlaying.clear()
            }
        }
        if (NowPlaying.now == null) finish() else show()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (NowPlaying.now == null) {
            // the page was closed in the meantime. The phone still wants to see a notification of a service that was
            // started this way, else it closes the whole browser
            channel()
            foreground(Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_note_pause).setContentTitle("Stopped").build())
            finish()
        } else act(intent?.action)
        return START_NOT_STICKY
    }

    /** the controls as they are now */
    private fun show() {
        val now = NowPlaying.now ?: return
        channel()
        controls?.apply {
            setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, NowPlaying.title())
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, NowPlaying.line())
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, if (now.length > 0) (now.length * 1000).toLong() else -1L)
                    .apply { NowPlaying.picture()?.let { putBitmap(MediaMetadata.METADATA_KEY_ART, it) } }
                    .build()
            )
            setPlaybackState(state(now))
            if (!isActive) isActive = true
        }
        foreground(build(now))
    }

    private fun foreground(n: Notification) {
        try {
            ServiceCompat.startForeground(
                this, NOTE_ID, n,
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
            )
        } catch (e: Exception) {
            // the phone does not allow it right now: the notification still shows the controls
            getSystemService(NotificationManager::class.java).notify(NOTE_ID, n)
        }
    }

    private fun state(n: Playing): PlaybackState {
        var a = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
        if (n.length > 0) a = a or PlaybackState.ACTION_SEEK_TO
        if (n.can(Feature.NEXT_TRACK)) a = a or PlaybackState.ACTION_SKIP_TO_NEXT
        if (n.can(Feature.PREVIOUS_TRACK)) a = a or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (n.length > 0) a = a or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND
        val b = PlaybackState.Builder().setActions(a).setState(
            if (n.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
            (n.now() * 1000).toLong(), if (n.playing) n.speed else 0f
        )
        // Android 13+ takes the other buttons from here
        if (n.length > 0 && !n.can(Feature.PREVIOUS_TRACK)) b.addCustomAction(ACTION_BACK, "Back 10 seconds", R.drawable.ic_note_back10)
        if (n.length > 0 && !n.can(Feature.NEXT_TRACK)) b.addCustomAction(ACTION_FORWARD, "Forward 10 seconds", R.drawable.ic_note_forward10)
        b.addCustomAction(ACTION_STOP, "Stop", R.drawable.ic_note_close)
        return b.build()
    }

    private fun build(n: Playing): Notification {
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(if (n.playing) R.drawable.ic_note_play else R.drawable.ic_note_pause)
            .setContentTitle(NowPlaying.title())
            .setContentText(NowPlaying.line())
            .setContentIntent(openBrowser())
            .setDeleteIntent(action(ACTION_STOP, 3))
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(n.playing)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setGroup("playing")     // (else old phones hide it in one bundle with the finished downloads)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        NowPlaying.picture()?.let { b.setLargeIcon(it) }
        if (!NowPlaying.incognito && n.artist.isNotBlank()) b.setSubText(NowPlaying.site)
        val small = ArrayList<Int>()
        var i = 0
        fun add(icon: Int, name: String, act: String, code: Int, inSmall: Boolean) {
            b.addAction(Notification.Action.Builder(Icon.createWithResource(this, icon), name, action(act, code)).build())
            if (inSmall) small.add(i)
            i++
        }
        if (n.can(Feature.PREVIOUS_TRACK)) add(R.drawable.ic_note_prev, "Previous", ACTION_PREVIOUS, 4, true)
        else if (n.length > 0) add(R.drawable.ic_note_back10, "Back 10 seconds", ACTION_BACK, 5, true)
        if (n.playing) add(R.drawable.ic_note_pause, "Pause", ACTION_PAUSE, 1, true)
        else add(R.drawable.ic_note_play, "Play", ACTION_PLAY, 2, true)
        if (n.can(Feature.NEXT_TRACK)) add(R.drawable.ic_note_next, "Next", ACTION_NEXT, 6, true)
        else if (n.length > 0) add(R.drawable.ic_note_forward10, "Forward 10 seconds", ACTION_FORWARD, 7, true)
        add(R.drawable.ic_note_close, "Stop", ACTION_STOP, 3, false)
        b.style = Notification.MediaStyle().setMediaSession(controls?.sessionToken).setShowActionsInCompactView(*small.toIntArray())
        return b.build()
    }

    private fun openBrowser(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun action(act: String, code: Int): PendingIntent {
        val i = Intent(this, MediaService::class.java).setAction(act)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (act == ACTION_PLAY) PendingIntent.getForegroundService(this, code, i, flags)
        else PendingIntent.getService(this, code, i, flags)
    }

    private fun channel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Playing in background", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun finish() {
        // a page that starts to play now gets a new service: this one is on its way out
        if (instance === this) instance = null
        controls?.isActive = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(NOTE_ID)
        stopSelf()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        controls?.release()
        controls = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_PLAY = "play"
        const val ACTION_PAUSE = "pause"
        const val ACTION_STOP = "stop"
        const val ACTION_NEXT = "next"
        const val ACTION_PREVIOUS = "previous"
        const val ACTION_FORWARD = "forward"
        const val ACTION_BACK = "back"
        private const val CHANNEL = "playing"
        private const val NOTE_ID = 4301
        private var instance: MediaService? = null

        /**
         * Shows or updates the controls. The service is started only while the browser is on screen
         * (the phone does not allow starting it from the background); after that the controls are updated.
         */
        fun refresh(c: Context, onScreen: Boolean) {
            val now = NowPlaying.now
            if (now == null) {
                stop(c)
                return
            }
            val s = instance
            if (s != null) s.show()
            else if (onScreen && now.playing) try {
                c.startForegroundService(Intent(c, MediaService::class.java))
            } catch (e: Exception) {
                android.util.Log.e("RayanBrowser", "media service", e)
            }
        }

        fun stop(c: Context) {
            NowPlaying.clear()
            instance?.finish()
            c.getSystemService(NotificationManager::class.java).cancel(NOTE_ID)
        }
    }
}

/**
 * The sound of web pages next to the sound of other apps, like Chrome: a page that starts to play pauses the phone's
 * music player; a phone call or another player pauses the page (after the call it goes on), and so does unplugging the
 * headphones.
 */
class SoundFocus(
    private val c: Context, private val playing: () -> List<org.mozilla.geckoview.MediaSession>
) : AudioManager.OnAudioFocusChangeListener {
    private val am = c.getSystemService(AudioManager::class.java)
    private val ui = Handler(Looper.getMainLooper())
    private var request: AudioFocusRequest? = null
    /** paused by a phone call or a short sound of another app: they go on after it */
    private var waiting: List<org.mozilla.geckoview.MediaSession> = emptyList()
    private var unplugged: BroadcastReceiver? = null

    /** a page started to play */
    fun started(m: org.mozilla.geckoview.MediaSession) {
        if (unplugged == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    pauseAll()
                }
            }
            ContextCompat.registerReceiver(c, r, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
            unplugged = r
        }
        if (request != null) return
        val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
            )
            .setOnAudioFocusChangeListener(this, ui).build()
        if (am.requestAudioFocus(r) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) request = r
        else if (am.mode != AudioManager.MODE_NORMAL) m.pause()     // in the middle of a phone call
    }

    /** nothing in the browser can play any more */
    fun ended() {
        request?.let { am.abandonAudioFocusRequest(it) }
        request = null
        waiting = emptyList()
        unplugged?.let {
            try {
                c.unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        unplugged = null
    }

    private fun pauseAll(): List<org.mozilla.geckoview.MediaSession> = playing().onEach { it.pause() }

    override fun onAudioFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                for (m in waiting) if (m.isActive) m.play()
                waiting = emptyList()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> waiting = (waiting + pauseAll()).distinct()
            AudioManager.AUDIOFOCUS_LOSS -> {
                waiting = emptyList()
                pauseAll()
                // the next page that plays asks again
                request?.let { am.abandonAudioFocusRequest(it) }
                request = null
            }
            // "a little quieter for a moment" is done by the phone itself
        }
    }
}
