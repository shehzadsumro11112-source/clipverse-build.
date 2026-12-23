package com.desk.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** One video the browser is saving. Its fields are read by the Downloads screen every second. */
class VideoJob(val id: Long, val title: String, val page: String, val video: String, val audio: String?) {
    @Volatile var state = QUEUED
    @Volatile var pct = 0
    @Volatile var bytes = 0L
    @Volatile var speed = 0L      // bytes per second
    @Volatile var left = 0L       // seconds
    @Volatile var error: String? = null
    @Volatile var uri: Uri? = null
    @Volatile var pauseAsked = false
    @Volatile var cancelAsked = false

    // where to go on after a pause or a lost connection
    var videoMedia: HlsMedia? = null
    var audioMedia: HlsMedia? = null
    var phase = 0          // 0 picture parts, 1 sound parts, 2 making the MP4
    var index = 0          // next part of this phase
    var partBytes = 0L     // bytes of this phase already in its file
    var done = 0           // parts done in all phases

    companion object {
        const val QUEUED = 0
        const val RUNNING = 1
        const val PAUSED = 2
        const val MAKING = 3
        const val DONE = 4
        const val FAILED = 5
        const val CANCELLED = 6
    }
}

/** The videos being saved (newest first). They live while the browser runs. */
object VideoJobs {
    val list = CopyOnWriteArrayList<VideoJob>()
    fun find(id: Long): VideoJob? = list.firstOrNull { it.id == id }
    fun active(): Boolean = list.any { it.state == VideoJob.QUEUED || it.state == VideoJob.RUNNING || it.state == VideoJob.MAKING }
}

private class Paused : IOException("Paused")

/**
 * Saves a streamed video (HLS) as one MP4 file: downloads its pieces in order, then puts the picture and
 * sound into an MP4 without changing their quality. Runs with a notification, so it goes on when the
 * browser is closed. Downloads can be paused, resumed and cancelled (here, in the notification and in
 * the Downloads screen). Protected (encrypted) and live streams are not saved.
 */
class HlsService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    /** the phone's processor stays awake while a video is being saved (the screen may be off) */
    private fun awake(on: Boolean) {
        if (on && wake == null) {
            wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RayanBrowser:video").apply {
                    setReferenceCounted(false)
                    acquire(6 * 60 * 60_000L)
                }
        } else if (!on) {
            try {
                wake?.release()
            } catch (_: Exception) {
            }
            wake = null
        }
    }

    /** Android 15+: the phone allows this kind of service six hours a day; "Resume" goes on from here */
    override fun onTimeout(startId: Int, fgsType: Int) {
        for (j in VideoJobs.list) {
            if (j.state == VideoJob.QUEUED) j.state = VideoJob.PAUSED else if (j.state == VideoJob.RUNNING) j.pauseAsked = true
        }
        finish()
    }

    override fun onDestroy() {
        awake(false)
        super.onDestroy()
    }

    override fun onCreate() {
        super.onCreate()
        // parts left by a browser that was closed by the phone: nobody can resume them any more
        Thread {
            File(cacheDir, "hls").listFiles()?.forEach { f ->
                if (VideoJobs.find(f.name.toLongOrNull() ?: -1L) == null) f.deleteRecursively()
            }
        }.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        val job = VideoJobs.find(intent?.getLongExtra(EXTRA_ID, 0L) ?: 0L)
        channel()
        if (action == ACTION_START || action == ACTION_RESUME) {
            // started with startForegroundService: show the notification at once
            ServiceCompat.startForeground(
                this, FG_ID, note(job?.title ?: "Video", "Starting download…", 0, job?.id ?: 0L),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
            )
        }
        if (job != null) synchronized(VideoJobs) {
            when (action) {
                ACTION_PAUSE -> {
                    if (job.state == VideoJob.RUNNING) job.pauseAsked = true
                    else if (job.state == VideoJob.QUEUED) {
                        job.state = VideoJob.PAUSED
                        resultNote(job)
                    }
                }
                ACTION_RESUME -> if (job.state == VideoJob.PAUSED || job.state == VideoJob.FAILED) {
                    job.pauseAsked = false
                    job.error = null
                    job.state = VideoJob.QUEUED
                    nm().cancel(noteId(job))
                }
                ACTION_CANCEL -> {
                    job.cancelAsked = true
                    if (job.state != VideoJob.RUNNING && job.state != VideoJob.MAKING) forget(job)
                }
            }
        }
        if (VideoJobs.list.any { it.state == VideoJob.QUEUED } && !running) {
            running = true
            awake(true)
            Thread { work() }.start()
        }
        if (!running) finish()
        return START_NOT_STICKY
    }

    private fun nm() = getSystemService(NotificationManager::class.java)

    private fun forget(job: VideoJob) {
        job.state = VideoJob.CANCELLED
        VideoJobs.list.remove(job)
        nm().cancel(noteId(job))
        Thread { File(cacheDir, "hls/${job.id}").deleteRecursively() }.start()
    }

    private fun finish() {
        awake(false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun work() {
        while (true) {
            val job = synchronized(VideoJobs) {
                VideoJobs.list.lastOrNull { it.state == VideoJob.QUEUED }?.also { it.state = VideoJob.RUNNING }
            } ?: break
            update(job, "Starting download…", job.pct)
            try {
                val uri = save(job)
                File(cacheDir, "hls/${job.id}").deleteRecursively()
                done(job, uri)
            } catch (e: Throwable) {
                synchronized(VideoJobs) { stopped(job, e) }
            }
        }
        handler.post {
            running = false
            if (VideoJobs.list.any { it.state == VideoJob.QUEUED }) {
                running = true
                Thread { work() }.start()
            } else finish()
        }
    }

    private fun stopped(job: VideoJob, e: Throwable) {
        when {
            job.cancelAsked -> handler.post { forget(job) }
            e is Paused -> {
                job.pauseAsked = false
                job.state = VideoJob.PAUSED
                handler.post { resultNote(job) }
            }
            else -> {
                // the parts stay, so "Resume" goes on from here
                job.error = e.message ?: "error"
                job.state = VideoJob.FAILED
                handler.post {
                    resultNote(job)
                    listener?.invoke(job.title, null, job.error)
                }
            }
        }
    }

    // ---------- downloading ----------

    private lateinit var executor: GeckoWebExecutor

    private fun fetch(job: VideoJob, url: String): ByteArray {
        var last: Throwable? = null
        for (attempt in 0 until 4) {
            if (job.cancelAsked) throw IOException("Cancelled")
            if (job.pauseAsked) throw Paused()
            try {
                val req = WebRequest.Builder(url).referrer(job.page).build()
                val res = executor.fetch(req).poll(90_000) ?: throw IOException("no answer")
                if (res.statusCode !in 200..299) throw IOException("server answered ${res.statusCode}")
                return res.body?.use { it.readBytes() } ?: throw IOException("empty answer")
            } catch (e: Throwable) {
                last = e
                Thread.sleep(700L * (attempt + 1))
            }
        }
        throw IOException("a part could not be downloaded (check the internet): " + (last?.message ?: ""))
    }

    private fun parts(m: HlsMedia): Int = m.segments.size + (if (m.initUrl != null) 1 else 0)

    private fun save(job: VideoJob): Uri {
        executor = GeckoWebExecutor(Engine.get(applicationContext))
        if (job.videoMedia == null) {
            val v = Hls.media(String(fetch(job, job.video)), job.video)
            val a = job.audio?.let { Hls.media(String(fetch(job, it)), it) }
            if (v.encrypted || a?.encrypted == true) throw IOException("this video is protected (encrypted)")
            if (v.live) throw IOException("live streams can't be saved")
            if (v.segments.isEmpty()) throw IOException("the stream has no parts")
            job.videoMedia = v
            job.audioMedia = a
        }
        val video = job.videoMedia!!
        val audio = job.audioMedia
        val total = parts(video) + (audio?.let { parts(it) } ?: 0)
        val dir = File(cacheDir, "hls/${job.id}").apply { mkdirs() }
        val videoFile = File(dir, "video.part")
        val audioFile = File(dir, "audio.part")

        if (job.phase == 0) {
            download(job, video, videoFile, total)
            job.phase = 1
            job.index = 0
            job.partBytes = 0
        }
        if (job.phase == 1) {
            if (audio != null) download(job, audio, audioFile, total)
            job.phase = 2
        }
        job.state = VideoJob.MAKING
        job.pct = 100
        update(job, "Making the MP4 file…", 100)
        try {
            return output(job.title) { fd, path -> remux(job, videoFile, if (audio != null) audioFile else null, fd, path) }
        } catch (e: Throwable) {
            if (job.cancelAsked) throw e
            // the parts could not be put into MP4: keep the stream file itself (plays in VLC / MX Player)
            if (audio != null) throw IOException("the picture and sound could not be joined: ${e.message}")
            val ext = if (video.initUrl != null) "mp4" else "ts"
            return copyOut(videoFile, job.title, ext)
        }
    }

    private fun download(job: VideoJob, m: HlsMedia, file: File, total: Int) {
        val urls = ArrayList<String>()
        m.initUrl?.let { urls.add(it) }
        urls.addAll(m.segments)
        // a part that was only half written when it stopped is dropped and loaded again
        if (file.length() < job.partBytes) {
            job.done -= job.index
            job.bytes -= job.partBytes
            job.index = 0
            job.partBytes = 0
        }
        RandomAccessFile(file, "rw").use { it.setLength(job.partBytes) }

        val pool = Executors.newFixedThreadPool(4)
        val window = ArrayDeque<Future<ByteArray>>()
        var next = job.index
        val start = System.currentTimeMillis()
        val startBytes = job.bytes
        val startDone = job.done
        var lastNote = 0L
        var checked = false
        fun fill() {
            while (window.size < 8 && next < urls.size) {
                val u = urls[next++]
                window.addLast(pool.submit(Callable { fetch(job, u) }))
            }
        }
        try {
            FileOutputStream(file, true).buffered(1 shl 20).use { out ->
                fill()
                while (window.isNotEmpty()) {
                    if (job.cancelAsked) throw IOException("Cancelled")
                    if (job.pauseAsked) throw Paused()
                    val data = try {
                        window.removeFirst().get()
                    } catch (e: ExecutionException) {
                        throw (e.cause ?: e)
                    }
                    out.write(data)
                    job.index++
                    job.done++
                    job.bytes += data.size
                    job.partBytes += data.size
                    fill()
                    val got = job.done - startDone
                    // after the first parts: is there room for the rest and for the MP4?
                    if (!checked && got >= 10) {
                        checked = true
                        val avg = (job.bytes - startBytes) / got
                        val need = avg * (total - job.done) + avg * total
                        if (StatFs(cacheDir.path).availableBytes < need) {
                            throw IOException("not enough free space (about ${need / (1 shl 20)} MB needed)")
                        }
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastNote > 800) {
                        lastNote = now
                        val ms = (now - start).coerceAtLeast(1)
                        job.pct = job.done * 100 / total.coerceAtLeast(1)
                        job.speed = (job.bytes - startBytes) * 1000 / ms
                        job.left = if (got > 0) ms * (total - job.done) / got / 1000 else 0
                        update(job, progressText(job), job.pct)
                    }
                }
            }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun mb(b: Long): String =
        if (b >= 1L shl 30) String.format(java.util.Locale.US, "%.2f GB", b / 1073741824.0) else "${b / (1 shl 20)} MB"

    private fun progressText(j: VideoJob): String {
        val left = if (j.left >= 3600) "${j.left / 3600} h ${j.left % 3600 / 60} min left"
        else if (j.left >= 60) "${j.left / 60} min left" else "${j.left} s left"
        return "${j.pct}%  •  ${mb(j.bytes)}  •  ${j.speed / 1024} KB/s  •  $left"
    }

    // ---------- MP4 ----------

    private fun remux(job: VideoJob, video: File, audio: File?, fd: java.io.FileDescriptor?, path: String?) {
        val muxer = if (fd != null) MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        else MediaMuxer(path!!, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        class Source(val ex: MediaExtractor, val map: HashMap<Int, Int>)
        val sources = ArrayList<Source>()
        try {
            fun add(f: File, takeVideo: Boolean, takeAudio: Boolean) {
                val ex = MediaExtractor()
                ex.setDataSource(f.path)
                val map = HashMap<Int, Int>()
                for (i in 0 until ex.trackCount) {
                    val fmt = ex.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    val isVideo = mime.startsWith("video/")
                    val isAudio = mime.startsWith("audio/")
                    if ((isVideo && takeVideo) || (isAudio && takeAudio)) {
                        map[i] = muxer.addTrack(fmt)
                        ex.selectTrack(i)
                    }
                }
                sources.add(Source(ex, map))
            }
            add(video, true, audio == null)
            if (audio != null) add(audio, false, true)
            if (sources.all { it.map.isEmpty() }) throw IOException("no picture or sound found")
            muxer.start()
            val buf = ByteBuffer.allocateDirect(8 shl 20)
            val info = MediaCodec.BufferInfo()
            // write the samples in time order across the files
            while (true) {
                if (job.cancelAsked) throw IOException("Cancelled")
                var pick: Source? = null
                var best = Long.MAX_VALUE
                for (s in sources) {
                    val t = s.ex.sampleTime
                    if (t >= 0 && s.ex.sampleTrackIndex >= 0 && t < best) {
                        best = t
                        pick = s
                    }
                }
                val s = pick ?: break
                val track = s.map[s.ex.sampleTrackIndex]
                val size = s.ex.readSampleData(buf, 0)
                if (track != null && size > 0) {
                    info.set(0, size, s.ex.sampleTime, if (s.ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer.writeSampleData(track, buf, info)
                }
                s.ex.advance()
            }
            muxer.stop()
        } finally {
            for (s in sources) s.ex.release()
            try {
                muxer.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun safeName(title: String, ext: String): String {
        val base = title.replace(Regex("[\\\\/:*?\"<>|]"), " ").replace(Regex("\\s+"), " ").trim().take(90)
        return (base.ifBlank { "video_" + System.currentTimeMillis() }) + "." + ext
    }

    /** Writes the MP4 straight into Downloads (no second copy on the phone). */
    private fun output(title: String, write: (java.io.FileDescriptor?, String?) -> Unit): Uri {
        val name = safeName(title, "mp4")
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("could not create the file")
            try {
                contentResolver.openFileDescriptor(uri, "rw")?.use { pfd -> write(pfd.fileDescriptor, null) }
                    ?: throw IOException("could not write the file")
                contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                return uri
            } catch (e: Throwable) {
                contentResolver.delete(uri, null, null)
                throw e
            }
        }
        @Suppress("DEPRECATION")
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
        val f = File(dir, FileNames.free(dir, name))
        try {
            write(null, f.path)
        } catch (e: Throwable) {
            f.delete()
            throw e
        }
        android.media.MediaScannerConnection.scanFile(this, arrayOf(f.path), null, null)
        return Uri.fromFile(f)
    }

    private fun copyOut(file: File, title: String, ext: String): Uri {
        val name = safeName(title, ext)
        val mime = if (ext == "ts") "video/mp2t" else "video/mp4"
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("could not create the file")
            contentResolver.openOutputStream(uri)?.use { os -> file.inputStream().use { it.copyTo(os, 1 shl 20) } }
            return uri
        }
        @Suppress("DEPRECATION")
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
        val f = File(dir, FileNames.free(dir, name))
        file.copyTo(f, true)
        android.media.MediaScannerConnection.scanFile(this, arrayOf(f.path), null, null)
        return Uri.fromFile(f)
    }

    // ---------- notification ----------

    private fun channel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = nm()
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Video downloads", NotificationManager.IMPORTANCE_LOW))
            }
        }
    }

    private fun noteId(job: VideoJob): Int = NOTE_BASE + (job.id % 100_000).toInt()

    private fun action(act: String, job: VideoJob): PendingIntent {
        val i = Intent(this, HlsService::class.java).setAction(act).putExtra(EXTRA_ID, job.id)
        val code = noteId(job) * 4 + when (act) { ACTION_PAUSE -> 1; ACTION_RESUME -> 2; else -> 3 }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (act == ACTION_RESUME && Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(this, code, i, flags)
        else PendingIntent.getService(this, code, i, flags)
    }

    /** tapping a download notification opens the browser's Downloads screen */
    private fun openDownloads(): PendingIntent {
        val i = Intent(this, LibraryActivity::class.java)
            .putExtra(LibraryActivity.EXTRA_MODE, LibraryActivity.MODE_DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(this, 3, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** the notification of the download that is running now */
    private fun note(title: String, text: String, pct: Int, id: Long): Notification {
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(openDownloads())
            .setProgress(100, pct, pct == 0)
        VideoJobs.find(id)?.let { job ->
            if (job.state == VideoJob.RUNNING) b.addAction(0, "Pause", action(ACTION_PAUSE, job))
            b.addAction(0, "Cancel", action(ACTION_CANCEL, job))
        }
        return b.build()
    }

    private fun update(job: VideoJob, text: String, pct: Int) {
        val n = note(job.title, text, pct, job.id)
        handler.post { if (running && job.state != VideoJob.PAUSED) nm().notify(FG_ID, n) }
    }

    /** a paused or stopped download keeps a notification of its own, with Resume and Cancel */
    private fun resultNote(job: VideoJob) {
        val paused = job.state == VideoJob.PAUSED
        val text = if (paused) "Paused  •  ${job.pct}%  •  ${mb(job.bytes)}" else "Stopped: ${job.error}"
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(if (paused) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
            .setContentTitle(job.title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openDownloads())
            .setOnlyAlertOnce(true)
            .addAction(0, if (paused) "Resume" else "Try again", action(ACTION_RESUME, job))
            .addAction(0, "Cancel", action(ACTION_CANCEL, job))
        nm().notify(noteId(job), b.build())
    }

    /** the name the file really got (the phone adds "(1)" when there is one with this name) */
    private fun savedName(uri: Uri): String? = try {
        if (uri.scheme == "file") uri.path?.let { File(it).name }
        else contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) {
        null
    }

    private fun done(job: VideoJob, uri: Uri) {
        val name = savedName(uri)?.takeIf { it.isNotBlank() } ?: safeName(job.title, "mp4")
        val open = FileJobs.openIntent(this, uri.toString(), if (name.endsWith(".ts")) "video/mp2t" else "video/mp4")
        handler.post {
            val b = NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Saved to Downloads")
                .setContentText(job.title)
                .setAutoCancel(true)
            b.setContentIntent(
                if (open == null) openDownloads()
                else PendingIntent.getActivity(this, noteId(job), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )
            Store.init(this)
            Store.addDownload(-job.id, name, uri.toString())
            // only now: the Downloads screen then finds the saved file in its list
            job.uri = uri
            job.state = VideoJob.DONE
            VideoJobs.list.remove(job)
            nm().notify(noteId(job), b.build())
            listener?.invoke(job.title, uri, null)
        }
    }

    companion object {
        const val EXTRA_ID = "id"
        const val ACTION_START = "start"
        const val ACTION_PAUSE = "pause"
        const val ACTION_RESUME = "resume"
        const val ACTION_CANCEL = "cancel"
        private const val CHANNEL = "video_downloads"
        private const val FG_ID = 4101
        private const val NOTE_BASE = 300_000
        private var lastId = 0L

        /** the browser screen hears when a download ends (to show a message) */
        var listener: ((String, Uri?, String?) -> Unit)? = null

        /** Adds the video to the list (it shows in Downloads at once) and starts saving it. */
        fun start(context: Context, video: String, audio: String?, title: String, page: String) {
            val id = maxOf(System.currentTimeMillis(), lastId + 1).also { lastId = it }
            VideoJobs.list.add(0, VideoJob(id, title, page, video, audio))
            control(context, ACTION_START, id)
        }

        /** Pause, resume or cancel a download (from the Downloads screen). */
        fun control(context: Context, action: String, id: Long) {
            val i = Intent(context, HlsService::class.java).setAction(action).putExtra(EXTRA_ID, id)
            if ((action == ACTION_START || action == ACTION_RESUME) && Build.VERSION.SDK_INT >= 26) context.startForegroundService(i)
            else context.startService(i)
        }
    }
}
