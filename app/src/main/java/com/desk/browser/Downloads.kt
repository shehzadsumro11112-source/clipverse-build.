package com.desk.browser

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.StatFs
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** One file the browser is saving. Its fields are read by the Downloads screen and the notification. */
class FileJob(val id: Long, name: String, mime: String, val url: String, val page: String, val incognito: Boolean) {
    @Volatile var name = name
    @Volatile var mime = mime
    @Volatile var state = RUNNING
    /** size of the whole file, -1 = the server did not say */
    @Volatile var total = -1L
    @Volatile var done = 0L
    /** bytes per second */
    @Volatile var speed = 0L
    @Volatile var error = ""
    /** the server can send the file from the middle, so it goes on where it stopped */
    @Volatile var ranges = false
    /** ETag or Last-Modified: says if the file on the server is still the same one */
    @Volatile var tag = ""
    /** the file in Downloads: a content:// address, or a path on Android 9 and older */
    @Volatile var saved = ""

    /** the page asked to open the file with another app ("Open in app" of the PDF viewer) */
    var openAfter = false

    /** changes with every start, pause and cancel: an older worker of this job then stops writing */
    var run = 0
    var body: InputStream? = null

    val pct: Int get() = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else -1
    val left: Long get() = if (total > 0 && speed > 0) (total - done) / speed else -1
    val working: Boolean get() = state == RUNNING || state == WAITING
    /** it can be started again after it stopped */
    val again: Boolean get() = url.startsWith("http")

    companion object {
        const val RUNNING = 1
        const val PAUSED = 2
        /** no internet: it goes on by itself when the internet is back */
        const val WAITING = 3
        const val FAILED = 4
        const val DONE = 5
        const val CANCELLED = 6
    }
}

/**
 * All downloads of ordinary files (APK, AAB, ZIP, PDF, pictures …), like Chrome:
 *  - they go on while another app is open or the screen is off ([DownloadService] keeps the browser awake),
 *  - after a lost connection they go on where they stopped,
 *  - they can be paused, resumed and cancelled, and an unfinished one is still there after a restart,
 *  - the file only shows in the phone's Downloads folder when it is complete.
 */
object FileJobs {
    val list = CopyOnWriteArrayList<FileJob>()

    /** the browser screen hears when a download ends (the intent opens the file, null = no app for it) */
    var onEnd: ((FileJob, Intent?) -> Unit)? = null

    private lateinit var app: Context
    private val ui = Handler(Looper.getMainLooper())
    private val disk = Executors.newSingleThreadExecutor()
    private var lastId = 0L
    private var loaded = false

    private class Stop : IOException("stopped")
    /** the server refused: asking again does not help */
    private class Refused(m: String) : IOException(m)

    // ------------------------------------------------------------------ start, pause, resume, cancel

    @Synchronized
    fun init(c: Context) {
        if (loaded) return
        loaded = true
        app = c.applicationContext
        Store.init(app)
        try {
            val a = JSONArray(File(app.filesDir, "downloads.json").takeIf { it.exists() }?.readText() ?: "[]")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val j = FileJob(o.getLong("id"), o.getString("name"), o.getString("mime"), o.optString("url"), o.optString("page"), false)
                j.total = o.optLong("total", -1L)
                j.done = o.optLong("done")
                j.ranges = o.optBoolean("ranges")
                j.tag = o.optString("tag")
                j.saved = o.optString("saved")
                j.error = o.optString("error")
                // it was running when the phone closed the browser: "resumeInterrupted" starts it again
                j.state = if (o.optInt("state") == FileJob.FAILED) FileJob.FAILED else FileJob.PAUSED
                if (o.optInt("state") == FileJob.RUNNING || o.optInt("state") == FileJob.WAITING) j.error = INTERRUPTED
                list.add(j)
                lastId = maxOf(lastId, j.id)
            }
        } catch (e: Exception) {
            android.util.Log.e("RayanBrowser", "downloads list", e)
        }
    }

    private const val INTERRUPTED = "interrupted"

    /** Downloads that were running when the phone closed the browser go on (called when the browser opens). */
    fun resumeInterrupted(c: Context) {
        init(c)
        for (j in list) if (j.state == FileJob.PAUSED && j.error == INTERRUPTED) {
            if (j.again) resume(c, j.id) else fail(j, "The browser was closed. Download it again from the page.")
        }
    }

    private fun save() {
        val a = JSONArray()
        for (j in list) {
            if (j.incognito || j.state == FileJob.DONE || j.state == FileJob.CANCELLED) continue
            a.put(
                JSONObject().put("id", j.id).put("name", j.name).put("mime", j.mime).put("url", j.url).put("page", j.page)
                    .put("total", j.total).put("done", j.done).put("ranges", j.ranges).put("tag", j.tag)
                    .put("saved", j.saved).put("error", j.error).put("state", j.state)
            )
        }
        val text = a.toString()
        disk.execute {
            try {
                val f = File(app.filesDir, "downloads.json")
                val t = File(app.filesDir, "downloads.json.new")
                t.writeText(text)
                t.renameTo(f)
            } catch (e: Exception) {
                android.util.Log.e("RayanBrowser", "downloads list", e)
            }
        }
    }

    fun find(id: Long): FileJob? = list.firstOrNull { it.id == id }

    fun active(): FileJob? = list.firstOrNull { it.working }

    @Synchronized
    private fun newId(): Long = maxOf(System.currentTimeMillis(), lastId + 1).also { lastId = it }

    private fun header(r: WebResponse, name: String): String? =
        r.headers.entries.firstOrNull { it.key.equals(name, true) }?.value

    /** A file the page sent ([response] is already being answered by the server). */
    fun start(c: Context, response: WebResponse, page: String, incognito: Boolean, wantedName: String? = null): FileJob? {
        init(c)
        val body = response.body ?: return null
        val type = (header(response, "content-type") ?: "").substringBefore(';').trim().lowercase()
        val name = wantedName ?: FileNames.fromResponse(header(response, "content-disposition"), response.uri, type)
        val job = FileJob(newId(), name, FileNames.mimeFor(name, type), response.uri.takeIf { it.startsWith("http") } ?: "", page, incognito)
        readHeaders(job, response)
        job.openAfter = response.requestExternalApp
        response.setReadTimeoutMillis(if (job.ranges) 45_000L else 180_000L)
        launch(job, body)
        return job
    }

    /** A file that is already in the browser's hands (data: address, a picture the page made, a PDF of the page). */
    fun startBytes(c: Context, body: InputStream, size: Long, name: String, type: String, page: String, incognito: Boolean): FileJob {
        init(c)
        val job = FileJob(newId(), name, FileNames.mimeFor(name, type), "", page, incognito)
        job.total = size
        launch(job, body)
        return job
    }

    private fun readHeaders(job: FileJob, r: WebResponse) {
        // a compressed answer: its length is not the length of the file, and it cannot be continued in the middle
        val packed = header(r, "content-encoding")?.trim()?.lowercase()?.let { it.isNotEmpty() && it != "identity" } == true
        job.total = if (packed) -1L else header(r, "content-length")?.trim()?.toLongOrNull()?.takeIf { it > 0 } ?: -1L
        job.ranges = !packed && header(r, "accept-ranges")?.contains("bytes", true) == true
        job.tag = header(r, "etag")?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("W/") }
            ?: header(r, "last-modified")?.trim() ?: ""
    }

    private fun launch(job: FileJob, body: InputStream?) {
        if (!list.contains(job)) list.add(0, job)
        val my = synchronized(job) {
            job.run++
            job.body = body
            job.state = FileJob.RUNNING
            job.error = ""
            job.run
        }
        Notes.cancelEnd(app, job)
        save()
        DownloadService.sync(app)
        Thread({ work(job, my, body) }, "download-" + job.id).start()
    }

    fun pause(id: Long) {
        val j = find(id) ?: return
        if (!j.working) return
        stopWorker(j, FileJob.PAUSED)
        Notes.stopped(app, j)
    }

    fun resume(c: Context, id: Long) {
        init(c)
        val j = find(id) ?: return
        if (j.working || j.state == FileJob.DONE) return
        if (!j.again) {
            fail(j, "Download it again from the page")
            return
        }
        Engine.get(app)     // the engine must be started on the main thread
        launch(j, null)
    }

    fun cancel(id: Long) {
        val j = find(id) ?: return
        stopWorker(j, FileJob.CANCELLED)
        list.remove(j)
        Notes.cancelAll(app, j)
        val saved = j.saved
        disk.execute { delete(saved) }
        save()
    }

    /** stops the thread of this job (a thread that waits for the network ends a little later, without writing) */
    private fun stopWorker(j: FileJob, state: Int) {
        val body = synchronized(j) {
            j.run++
            j.state = state
            j.speed = 0
            j.body.also { j.body = null }
        }
        if (body != null) disk.execute { close(body) }
        save()
        DownloadService.sync(app)
    }

    private fun fail(j: FileJob, why: String) {
        j.error = why
        j.speed = 0
        j.state = FileJob.FAILED
        save()
        DownloadService.sync(app)
        Notes.stopped(app, j)
        ui.post { onEnd?.invoke(j, null) }
    }

    private fun close(i: InputStream?) {
        try {
            i?.close()
        } catch (_: Exception) {
        }
    }

    private fun delete(saved: String) {
        try {
            if (saved.startsWith("content://")) app.contentResolver.delete(Uri.parse(saved), null, null)
            else if (saved.isNotEmpty()) File(saved).delete()
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------------ the work

    private fun work(job: FileJob, my: Int, first: InputStream?) {
        var input = first
        var fails = 0
        var restarts = 0
        try {
            while (true) {
                val before = job.done
                try {
                    if (input == null) input = ask(job, my)
                    synchronized(job) {
                        if (job.run != my) throw Stop()
                        job.body = input
                        job.state = FileJob.RUNNING
                    }
                    copy(job, my, input)
                    finish(job, my)
                    return
                } catch (e: Stop) {
                    throw e
                } catch (e: Refused) {
                    throw e
                } catch (e: Exception) {
                    close(input)
                    input = null
                    if (job.run != my) throw Stop()
                    android.util.Log.w("RayanBrowser", "download ${job.name}: ${e.message} after ${job.done} of ${job.total}")
                    if (!job.again) throw e
                    if (noSpace(e)) throw IOException("Not enough free space on the phone")
                    if (job.done - before > 256 * 1024) fails = 0
                    // the server cannot continue in the middle: a small file starts again by itself, a big one waits for a tap
                    if (!job.ranges && job.done > 0) {
                        if (++restarts > 2 || job.done > 40L * 1024 * 1024) throw IOException("The connection was lost")
                    }
                    waitForInternet(job, my)
                    if (++fails > 6) throw IOException("The connection was lost")
                    nap(job, my, longArrayOf(500, 1500, 3000, 6000, 10_000, 15_000)[fails - 1])
                }
            }
        } catch (e: Stop) {
            close(input)
        } catch (e: Throwable) {
            close(input)
            synchronized(job) {
                if (job.run != my) return
                job.run++
                job.body = null
            }
            fail(job, e.message ?: "The file could not be saved")
        }
    }

    private fun noSpace(e: Throwable): Boolean = (e.message ?: "").contains("ENOSPC") || (e.cause?.message ?: "").contains("ENOSPC")

    private fun nap(job: FileJob, my: Int, ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (job.run != my) throw Stop()
            Thread.sleep(200)
        }
    }

    private fun online(): Boolean {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun waitForInternet(job: FileJob, my: Int) {
        if (online()) return
        synchronized(job) {
            if (job.run != my) throw Stop()
            job.state = FileJob.WAITING
            job.speed = 0
        }
        Notes.progress(app, job)
        val end = System.currentTimeMillis() + 60 * 60_000L
        while (!online()) {
            if (System.currentTimeMillis() > end) throw IOException("No internet")
            nap(job, my, 1500)
        }
        nap(job, my, 1000)
    }

    /** Asks the server for the file, from the place where it stopped. */
    private fun ask(job: FileJob, my: Int): InputStream {
        val have = if (job.ranges) sizeOnPhone(job) else 0L
        synchronized(job) {
            if (job.run != my) throw Stop()
            job.done = have
        }
        if (job.total in 1..have) return ByteArray(0).inputStream()      // everything is here already
        val b = WebRequest.Builder(job.url).cacheMode(WebRequest.CACHE_MODE_NO_STORE)
        if (job.page.startsWith("http")) b.referrer(job.page)
        if (have > 0) {
            b.header("Range", "bytes=$have-")
            if (job.tag.isNotEmpty()) b.header("If-Range", job.tag)
        }
        val flags = if (job.incognito) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else GeckoWebExecutor.FETCH_FLAGS_NONE
        val r = GeckoWebExecutor(Engine.get(app)).fetch(b.build(), flags).poll(60_000) ?: throw IOException("The server does not answer")
        val body = r.body
        when {
            r.statusCode == 206 && have > 0 -> {
                val from = header(r, "content-range")?.substringAfter("bytes ", "")?.substringBefore('-')?.trim()?.toLongOrNull()
                if (from != null && from != have) {
                    close(body)
                    job.ranges = false
                    throw IOException("The server sent another part")
                }
            }
            r.statusCode in 200..299 -> {
                // the whole file again: the file on the server changed, or the server cannot continue
                synchronized(job) {
                    if (job.run != my) throw Stop()
                    readHeaders(job, r)
                    job.done = 0
                }
            }
            r.statusCode == 416 -> {
                close(body)
                job.ranges = false
                throw IOException("The server cannot continue the file")
            }
            r.statusCode in listOf(408, 425, 429) || r.statusCode >= 500 -> {
                close(body)
                throw IOException("The server is busy (${r.statusCode})")
            }
            else -> {
                close(body)
                throw Refused(
                    if (r.statusCode in listOf(401, 403, 404, 410)) "The link has expired or needs a sign-in (${r.statusCode}). Open the page and download again."
                    else "The server answered ${r.statusCode}"
                )
            }
        }
        r.setReadTimeoutMillis(if (job.ranges) 45_000L else 180_000L)
        return body ?: throw IOException("The server sent nothing")
    }

    private fun copy(job: FileJob, my: Int, input: InputStream) {
        val out = open(job)
        try {
            val buf = ByteArray(128 * 1024)
            out.channel.truncate(job.done)
            out.channel.position(job.done)
            var mark = System.nanoTime()
            var markBytes = job.done
            var shown = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                synchronized(job) {
                    if (job.run != my) throw Stop()
                    out.write(buf, 0, n)
                    job.done += n
                }
                val now = System.nanoTime()
                if (now - mark > 1_000_000_000L) {
                    val s = (job.done - markBytes) * 1_000_000_000L / (now - mark)
                    job.speed = if (job.speed == 0L) s else (job.speed * 2 + s) / 3
                    mark = now
                    markBytes = job.done
                }
                if (now - shown > 700_000_000L) {
                    shown = now
                    Notes.progress(app, job)
                }
            }
            if (job.total > 0 && job.done < job.total) throw IOException("The connection was cut")
        } finally {
            try {
                out.close()
            } catch (_: Exception) {
            }
        }
    }

    // ------------------------------------------------------------------ the file in Downloads

    /** closes the phone's file handle together with the stream */
    private class Target(val pfd: ParcelFileDescriptor) : FileOutputStream(pfd.fileDescriptor) {
        override fun close() {
            super.close()
            pfd.close()
        }
    }

    private fun open(job: FileJob): FileOutputStream {
        if (job.saved.isEmpty() || !exists(job)) {
            if (job.total > 0) {
                val free = try {
                    StatFs(Environment.getExternalStorageDirectory().path).availableBytes
                } catch (e: Exception) {
                    Long.MAX_VALUE
                }
                if (free < job.total + 8L * 1024 * 1024) throw Refused("Not enough free space (${size(job.total)} needed)")
            }
            job.done = 0
            job.saved = create(job)
            save()
        }
        return if (job.saved.startsWith("content://")) {
            Target(app.contentResolver.openFileDescriptor(Uri.parse(job.saved), "rw") ?: throw IOException("The file could not be made"))
        } else FileOutputStream(File(job.saved), true)
    }

    private fun create(job: FileJob): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, job.name)
                put(MediaStore.MediaColumns.MIME_TYPE, job.mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = try {
                app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
            } catch (e: Exception) {
                // a name the phone does not like, or too many files with this name
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, FileNames.stamped(job.name))
                app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
            }
            return uri?.toString() ?: throw IOException("The file could not be made in Downloads")
        }
        @Suppress("DEPRECATION")
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
        return File(dir, FileNames.free(dir, job.name) + ".part").path
    }

    private fun exists(job: FileJob): Boolean = try {
        if (job.saved.startsWith("content://")) app.contentResolver.openFileDescriptor(Uri.parse(job.saved), "r")?.use { true } ?: false
        else File(job.saved).exists()
    } catch (e: Exception) {
        false
    }

    private fun sizeOnPhone(job: FileJob): Long = try {
        when {
            job.saved.isEmpty() -> 0L
            job.saved.startsWith("content://") -> app.contentResolver.openFileDescriptor(Uri.parse(job.saved), "r")?.use { it.statSize.coerceAtLeast(0L) } ?: 0L
            else -> File(job.saved).length()
        }
    } catch (e: Exception) {
        0L
    }

    private fun finish(job: FileJob, my: Int) {
        synchronized(job) {
            if (job.run != my) throw Stop()
            job.run++
            job.body = null
        }
        if (job.saved.startsWith("content://")) {
            val uri = Uri.parse(job.saved)
            var ok = false
            for (attempt in 0 until 3) try {
                val v = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                    if (attempt > 0) put(MediaStore.MediaColumns.DISPLAY_NAME, FileNames.stamped(job.name))
                }
                app.contentResolver.update(uri, v, null, null)
                ok = true
                break
            } catch (e: Exception) {
                android.util.Log.w("RayanBrowser", "finish ${job.name}", e)
            }
            if (!ok) throw IOException("The file could not be put into Downloads")
            // the phone may have given it another name, for example "app (1).apk"
            try {
                app.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0)?.takeIf { n -> n.isNotBlank() }?.let { n -> job.name = n }
                }
            } catch (_: Exception) {
            }
        } else {
            val part = File(job.saved)
            val want = part.name.removeSuffix(".part")
            // the ".part" file in the folder is this download itself: only a finished file takes the name away
            val name = if (!File(part.parentFile, want).exists()) want else FileNames.free(part.parentFile!!, want)
            val to = File(part.parentFile, name)
            if (!part.renameTo(to)) throw IOException("The file could not be put into Downloads")
            job.name = name
            job.saved = to.path
            android.media.MediaScannerConnection.scanFile(app, arrayOf(to.path), null, null)
        }
        job.total = job.done
        job.speed = 0
        job.state = FileJob.DONE
        ui.post {
            list.remove(job)
            Store.addDownload(-job.id, job.name, job.saved)
            save()
            DownloadService.sync(app)
            val open = openIntent(app, job.saved, job.mime)
            Notes.done(app, job, open)
            onEnd?.invoke(job, open)
        }
    }

    /** opens a saved file with the phone's app for it (an APK opens the installer); null = no app can open it */
    fun openIntent(c: Context, saved: String, mime: String): Intent? {
        val uri = contentUri(c, saved) ?: return null
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return i
    }

    /** a content:// address for a saved file (older Android versions saved plain paths) */
    fun contentUri(c: Context, saved: String): Uri? {
        if (saved.startsWith("content://")) return Uri.parse(saved)
        val path = FileNames.path(saved)
        if (path.isEmpty()) return null
        val listed = try {
            c.contentResolver.query(
                MediaStore.Files.getContentUri("external"), arrayOf(MediaStore.MediaColumns._ID),
                @Suppress("DEPRECATION") (MediaStore.MediaColumns.DATA + "=?"), arrayOf(path), null
            )?.use { if (it.moveToFirst()) ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), it.getLong(0)) else null }
        } catch (e: Exception) {
            null
        }
        // a file that was saved a moment ago is not in the phone's list yet
        return listed ?: try {
            File(path).takeIf { it.canRead() }?.let { Shared.uri(c, it) }
        } catch (e: Exception) {
            null
        }
    }

    // ------------------------------------------------------------------ texts

    fun size(b: Long): String = when {
        b < 0 -> "?"
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> String.format(Locale.US, "%.0f KB", b / 1024.0)
        b < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024))
        else -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024 * 1024))
    }

    private fun time(s: Long): String = when {
        s >= 3600 -> "${s / 3600} h ${s % 3600 / 60} min left"
        s >= 60 -> "${s / 60} min left"
        else -> "$s s left"
    }

    /** "24.1 / 59.5 MB  ·  2.1 MB/s  ·  17 s left" */
    fun line(j: FileJob): String {
        val much = if (j.total > 0) "${size(j.done)} / ${size(j.total)}" else size(j.done)
        return when (j.state) {
            FileJob.PAUSED -> "Paused  ·  $much"
            FileJob.WAITING -> "Waiting for internet  ·  $much"
            FileJob.FAILED -> j.error.ifEmpty { "Stopped" } + if (j.again) "  ·  $much" else ""
            else -> much + (if (j.speed > 0) "  ·  ${size(j.speed)}/s" else "") + (if (j.left >= 0) "  ·  ${time(j.left)}" else "")
        }
    }
}

/** File names and types of downloads. */
object FileNames {
    /** the plain path of a file that was saved as a path or as a file:// address (Android 8 and 9) */
    fun path(saved: String): String = if (saved.startsWith("file://")) Uri.decode(saved.removePrefix("file://")) else saved

    /** name from the server's headers, else from the address; the type adds a missing ending */
    fun fromResponse(disposition: String?, uri: String, type: String): String {
        val cd = disposition ?: ""
        var name = Regex("filename\\*\\s*=\\s*(?:UTF-8|utf-8)?'[^']*'([^;]+)").find(cd)?.groupValues?.get(1)?.let { Uri.decode(it.trim('"', ' ')) }
            ?: Regex("filename\\s*=\\s*\"((?:[^\"\\\\]|\\\\.)*)\"", RegexOption.IGNORE_CASE).find(cd)?.groupValues?.get(1)?.replace(Regex("\\\\(.)"), "$1")
            ?: Regex("filename\\s*=\\s*([^\";]+)", RegexOption.IGNORE_CASE).find(cd)?.groupValues?.get(1)?.trim()
            ?: ""
        if (name.isBlank() && uri.startsWith("http")) {
            name = Uri.parse(uri).lastPathSegment ?: ""
            // "image.php" that sends a picture is saved as "image.jpg"
            val real = MimeTypeMap.getSingleton().getExtensionFromMimeType(type)
            if (real != null && ext(name) in setOf("php", "asp", "aspx", "ashx", "jsp", "cgi", "do", "html", "htm") && type != "text/html" && type != "application/octet-stream") {
                name = name.substringBeforeLast('.') + "." + if (real == "jpeg") "jpg" else real
            }
        }
        name = clean(name)
        if (name.isBlank()) name = "download"
        // no ending ("app"): take it from the type the server sent
        if (!Regex("\\.[A-Za-z0-9]{1,8}$").containsMatchIn(name)) {
            val ext = when (type) {
                "application/vnd.android.package-archive" -> "apk"
                "text/html" -> "html"
                "" , "application/octet-stream", "binary/octet-stream" -> null
                else -> MimeTypeMap.getSingleton().getExtensionFromMimeType(type)
            }
            if (ext != null) name += ".$ext"
        }
        return name
    }

    /** a name the phone's storage accepts, at most 200 bytes long, with its ending kept */
    fun clean(raw: String): String {
        var n = raw.substringAfterLast('/').replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f\\u007f]"), "_").trim().trimStart('.')
        val dot = n.lastIndexOf('.')
        val ext = if (dot > 0 && n.length - dot <= 10) n.substring(dot) else ""
        var base = if (ext.isEmpty()) n else n.substring(0, dot)
        while (base.toByteArray().size + ext.toByteArray().size > 200) base = base.dropLast(1)
        n = base.trimEnd() + ext
        return n
    }

    fun ext(name: String): String = name.substringAfterLast('.', "").lowercase()

    /**
     * The type the file is saved with. It must be the type the phone knows for the name's ending: with another
     * type the phone adds a second ending ("app.aab.zip") or loses it for a second copy ("app.aab (1)").
     */
    fun mimeFor(name: String, type: String): String = when (val e = ext(name)) {
        "apk" -> "application/vnd.android.package-archive"
        "" -> type.ifEmpty { "application/octet-stream" }
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(e) ?: "application/octet-stream"
    }

    /** "app.apk" -> "app-1766530000.apk" */
    fun stamped(name: String): String {
        val e = ext(name)
        val s = System.currentTimeMillis() / 1000
        return if (e.isEmpty()) "$name-$s" else name.dropLast(e.length + 1) + "-$s.$e"
    }

    /** "app.apk", or "app (1).apk" when there is one already (Android 9 and older; newer phones do it themselves) */
    fun free(dir: File, name: String): String {
        if (!File(dir, name).exists() && !File(dir, "$name.part").exists()) return name
        val e = ext(name)
        val base = if (e.isEmpty()) name else name.dropLast(e.length + 1)
        for (i in 1..999) {
            val n = "$base ($i)" + if (e.isEmpty()) "" else ".$e"
            if (!File(dir, n).exists() && !File(dir, "$n.part").exists()) return n
        }
        return stamped(name)
    }

    /** picture for a file in the Downloads list */
    fun icon(name: String): Int = when (ext(name)) {
        "apk", "aab", "xapk", "apks" -> R.drawable.ic_android
        "zip", "rar", "7z", "tar", "gz", "tgz" -> R.drawable.ic_archive
        "jpg", "jpeg", "png", "gif", "webp", "svg", "bmp", "heic", "avif" -> R.drawable.ic_image
        "mp4", "mkv", "webm", "mov", "m4v", "3gp", "ts", "avi" -> R.drawable.ic_movie
        "mp3", "m4a", "wav", "ogg", "opus", "aac", "flac" -> R.drawable.ic_music
        "pdf" -> R.drawable.ic_pdf
        "txt", "doc", "docx", "csv", "xls", "xlsx", "ppt", "pptx", "html", "json", "md" -> R.drawable.ic_doc
        else -> R.drawable.ic_file
    }
}

/** The notifications of file downloads: one for each file, with Pause / Resume / Cancel, like Chrome. */
object Notes {
    private const val CHANNEL = "file_downloads"
    private const val CHANNEL_END = "file_downloads_done"

    fun runId(j: FileJob): Int = 50_000 + (j.id % 40_000).toInt()
    private fun endId(j: FileJob): Int = 100_000 + (j.id % 40_000).toInt()

    fun allowed(c: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun channels(c: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        }
        if (nm.getNotificationChannel(CHANNEL_END) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_END, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null) })
        }
    }

    private fun screen(c: Context): PendingIntent {
        val i = Intent(c, LibraryActivity::class.java).putExtra(LibraryActivity.EXTRA_MODE, LibraryActivity.MODE_DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(c, 7, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun act(c: Context, action: String, j: FileJob): PendingIntent {
        val i = Intent(c, DownloadService::class.java).setAction(action).putExtra(DownloadService.EXTRA_ID, j.id)
        val code = runId(j) * 4 + when (action) { DownloadService.PAUSE -> 1; DownloadService.RESUME -> 2; else -> 3 }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (action == DownloadService.RESUME && Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(c, code, i, flags)
        else PendingIntent.getService(c, code, i, flags)
    }

    fun running(c: Context, j: FileJob): Notification = NotificationCompat.Builder(c, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(j.name)
        .setContentText(FileJobs.line(j))
        .setProgress(100, j.pct.coerceAtLeast(0), j.pct < 0 || j.state == FileJob.WAITING)
        .setSubText(if (j.pct >= 0) "${j.pct}%" else null)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSortKey(j.id.toString())
        .setContentIntent(screen(c))
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .apply {
            if (j.again) addAction(0, "Pause", act(c, DownloadService.PAUSE, j))
            addAction(0, "Cancel", act(c, DownloadService.CANCEL, j))
        }
        .build()

    /** shown for a moment when the service starts and nothing is left to do */
    fun idle(c: Context): Notification {
        channels(c)
        return NotificationCompat.Builder(c, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("Downloads").build()
    }

    private fun show(c: Context, id: Int, n: Notification) {
        if (!allowed(c)) return
        try {
            NotificationManagerCompat.from(c).notify(id, n)
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
    }

    fun progress(c: Context, j: FileJob) {
        channels(c)
        synchronized(j) {
            if (j.working) show(c, runId(j), running(c, j))
        }
    }

    /** paused or stopped: the notification stays, with Resume */
    fun stopped(c: Context, j: FileJob) {
        channels(c)
        cancelRun(c, j)
        val b = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(if (j.state == FileJob.FAILED) android.R.drawable.stat_notify_error else android.R.drawable.ic_media_pause)
            .setContentTitle(j.name)
            .setContentText(FileJobs.line(j))
            .setStyle(NotificationCompat.BigTextStyle().bigText(FileJobs.line(j)))
            .setOnlyAlertOnce(true)
            .setContentIntent(screen(c))
        if (j.pct >= 0) b.setProgress(100, j.pct, false)
        if (j.again) b.addAction(0, "Resume", act(c, DownloadService.RESUME, j))
        b.addAction(0, "Cancel", act(c, DownloadService.CANCEL, j))
        show(c, endId(j), b.build())
    }

    fun done(c: Context, j: FileJob, open: Intent?) {
        channels(c)
        cancelRun(c, j)
        val tap = if (open != null && open.resolveActivity(c.packageManager) != null)
            PendingIntent.getActivity(c, endId(j), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        else screen(c)
        show(
            c, endId(j), NotificationCompat.Builder(c, CHANNEL_END)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(j.name)
                .setContentText("Download complete  ·  ${FileJobs.size(j.done)}")
                .setAutoCancel(true)
                .setContentIntent(tap)
                .build()
        )
    }

    private fun cancelRun(c: Context, j: FileJob) = NotificationManagerCompat.from(c).cancel(runId(j))
    fun cancelEnd(c: Context, j: FileJob) = NotificationManagerCompat.from(c).cancel(endId(j))
    fun cancelAll(c: Context, j: FileJob) {
        cancelRun(c, j)
        cancelEnd(c, j)
    }
}

/**
 * Keeps the browser awake while files are being downloaded, so the phone does not stop them when another
 * app is open or the screen is off. The work itself is done by [FileJobs].
 */
class DownloadService : Service() {
    private var shown = 0
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        FileJobs.init(this)
        val id = intent?.getLongExtra(EXTRA_ID, 0L) ?: 0L
        when (intent?.action) {
            PAUSE -> FileJobs.pause(id)
            RESUME -> FileJobs.resume(this, id)
            CANCEL -> FileJobs.cancel(id)
            null -> if (intent == null) FileJobs.resumeInterrupted(this)     // the phone started the service again
        }
        attach(true)
        return START_STICKY
    }

    /** shows the notification of a running download as the service's own, or ends the service */
    private fun attach(started: Boolean) {
        val job = FileJobs.active()
        if (job != null || started) {
            val id = if (job != null) Notes.runId(job) else IDLE_ID
            if (id != shown || started) try {
                Notes.channels(this)
                ServiceCompat.startForeground(
                    this, id, if (job != null) Notes.running(this, job) else Notes.idle(this),
                    if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
                )
                shown = id
            } catch (e: Exception) {
                // the phone does not allow it right now: the download goes on as long as the browser lives
                android.util.Log.w("RayanBrowser", "download service", e)
            }
        }
        if (job == null) {
            release()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            shown = 0
            stopSelf()
        } else if (wake == null) {
            wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RayanBrowser:download").apply {
                    setReferenceCounted(false)
                    acquire(6 * 60 * 60_000L)
                }
        }
    }

    private fun release() {
        try {
            wake?.release()
        } catch (_: Exception) {
        }
        wake = null
    }

    /** Android 15+: the phone allows this kind of service six hours a day */
    override fun onTimeout(startId: Int, fgsType: Int) {
        for (j in FileJobs.list) if (j.working) FileJobs.pause(j.id)
        attach(false)
    }

    override fun onDestroy() {
        instance = null
        release()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_ID = "id"
        const val PAUSE = "pause"
        const val RESUME = "resume"
        const val CANCEL = "cancel"
        private const val IDLE_ID = 49_999
        private var instance: DownloadService? = null
        private val ui = Handler(Looper.getMainLooper())

        /** starts, updates or ends the service after a change in the list */
        fun sync(c: Context) {
            ui.post {
                val s = instance
                if (s != null) s.attach(false)
                else if (FileJobs.active() != null) try {
                    ContextCompat.startForegroundService(c, Intent(c, DownloadService::class.java).setAction("start"))
                } catch (e: Exception) {
                    // started while the browser is behind another app: it runs without the service
                    android.util.Log.w("RayanBrowser", "download service", e)
                }
            }
        }
    }
}
