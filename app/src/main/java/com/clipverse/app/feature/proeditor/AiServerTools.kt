package com.clipverse.app.feature.proeditor

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

/**
 * AI tools that run on OUR Oracle server (https://clipverse.duckdns.org/ai, set up with tools/ai-server/setup.sh):
 * stabilize, smooth slow-mo (ffmpeg) and voice only / remove vocals (demucs). The server holds no keys; it checks the login.
 */
object AiServer {
    /** ClipVerse account service (voice tools), then the video server (stabilize, slow-mo). Each says in /ai/health which tools it has. */
    private val HOSTS = listOf("https://account.clipverse.duckdns.org/ai", "https://clipverse.duckdns.org/ai")
    private var hostCache: Pair<Long, List<Pair<String, Set<String>>>>? = null

    /** The first server that is up and has [op]. */
    private fun hostFor(op: String): String {
        val now = System.currentTimeMillis()
        val list = hostCache?.takeIf { now - it.first < 3 * 60_000L }?.second ?: run {
            val quick = client.newBuilder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build()
            HOSTS.mapNotNull { h ->
                runCatching {
                    quick.newCall(Request.Builder().url("$h/health").build()).execute().use { r ->
                        if (!r.isSuccessful) null else {
                            val ops = JSONObject(r.body?.string().orEmpty()).optJSONArray("ops")
                            h to (0 until (ops?.length() ?: 0)).map { ops!!.getString(it) }.toSet()
                        }
                    }
                }.getOrNull()
            }.also { hostCache = now to it }
        }
        list.firstOrNull { op in it.second }?.let { return it.first }
        hostCache = null
        throw IllegalStateException(
            if (list.isEmpty()) "The AI server cannot be reached. Please try again later."
            else if (op == "vocals" || op == "novocals") "The voice tools are being switched on at the server. Please try again a little later."
            else "This tool is not on the AI server yet."
        )
    }
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).writeTimeout(120, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build()

    private class Progress(val file: File, val type: MediaType, val onSent: (Int) -> Unit) : RequestBody() {
        override fun contentType() = type
        override fun contentLength() = file.length()
        override fun writeTo(sink: BufferedSink) {
            val total = file.length().coerceAtLeast(1L)
            var sent = 0L
            var last = -1
            file.source().use { src ->
                while (true) {
                    val n = src.read(sink.buffer, 256 * 1024L)
                    if (n < 0) break
                    sink.flush()
                    sent += n
                    val p = (sent * 100 / total).toInt()
                    if (p != last) { last = p; onSent(p) }
                }
            }
        }
    }

    private suspend fun token(force: Boolean): String =
        FirebaseAuth.getInstance().currentUser?.getIdToken(force)?.await()?.token ?: throw com.clipverse.app.feature.join.JoinDoor.needed()

    private fun error(body: String, code: Int): String =
        runCatching { JSONObject(body).optString("error") }.getOrNull()?.takeIf { it.isNotBlank() } ?: when (code) {
            404, 502, 503 -> "The AI server is not set up yet (or busy). Please try again later."
            else -> "Server error $code"
        }

    /**
     * Sends [input] for [op] ("stabilize", "slowmo", "vocals", "novocals"), using [ssSec]..[ssSec]+[durSec] of it, waits for the
     * server and saves the result in [out]. [status] gets short texts for the screen ("Uploading 40%", "Working 12%" ...).
     */
    suspend fun process(input: File, op: String, ssSec: Double, durSec: Double, factor: Int, out: File, status: (String) -> Unit) =
        withContext(Dispatchers.IO) {
            status("Connecting...")
            val BASE = hostFor(op)
            var tok = token(false)
            val url = "$BASE/jobs?op=$op&ss=${"%.3f".format(java.util.Locale.US, ssSec)}&dur=${"%.3f".format(java.util.Locale.US, durSec)}&factor=$factor"
            fun post(t: String) = client.newCall(
                Request.Builder().url(url).header("Authorization", "Bearer $t")
                    .post(Progress(input, "application/octet-stream".toMediaType()) { p -> status("Uploading $p%") }).build()
            ).execute()
            status("Uploading 0%")
            var r = try { post(tok) } catch (e: java.io.IOException) { throw IllegalStateException("No connection to the AI server. Check the internet.") }
            if (r.code == 401) { r.close(); tok = token(true); r = post(tok) }
            val id = r.use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException(error(body, resp.code))
                JSONObject(body).getString("id")
            }
            // wait for the server
            var fails = 0
            while (true) {
                ensureActive()
                delay(2000)
                val res = try {
                    client.newCall(Request.Builder().url("$BASE/jobs/$id").header("Authorization", "Bearer $tok").build()).execute()
                } catch (e: java.io.IOException) { if (++fails > 15) throw IllegalStateException("Lost the connection to the AI server."); continue }
                val (code, body) = res.use { it.code to (it.body?.string().orEmpty()) }
                if (code == 401) { tok = token(true); continue }
                if (code != 200) throw IllegalStateException(error(body, code))
                val j = JSONObject(body)
                when (j.optString("state")) {
                    "queued" -> status("Waiting in line (${j.optInt("ahead")} ahead)")
                    "running" -> status("Working ${j.optInt("progress")}%")
                    "done" -> break
                    else -> throw IllegalStateException(j.optString("error").ifBlank { "The AI server could not do it." })
                }
            }
            status("Downloading...")
            client.newCall(Request.Builder().url("$BASE/jobs/$id/result").header("Authorization", "Bearer $tok").build()).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException(error(resp.body?.string().orEmpty(), resp.code))
                out.parentFile?.mkdirs()
                resp.body!!.byteStream().use { i -> out.outputStream().use { o -> i.copyTo(o) } }
            }
            if (out.length() < 1000L) { out.delete(); throw IllegalStateException("The AI server sent an empty file.") }
        }

    /** A copy of [uri] in [dir] (content:// files from the gallery / music picker need a real file to upload). */
    fun toFile(ctx: Context, uri: Uri, dir: File): File {
        if (uri.scheme == "file") return File(uri.path!!)
        val f = File(dir.apply { mkdirs() }, "src_${System.currentTimeMillis()}")
        ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return f
    }

    /** Width x height as shown (rotation applied) and length in ms of a video file. */
    fun videoInfo(f: File): Triple<Int, Int, Long> {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.absolutePath)
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            return if (rot == 90 || rot == 270) Triple(h, w, d) else Triple(w, h, d)
        } finally { runCatching { r.release() } }
    }
}

/**
 * Cuts [startMs]..[endMs] out of a video WITHOUT re-encoding (from the key frame before [startMs]), so only that part is uploaded.
 * Returns where [startMs] is inside the new file (ms), or null when the phone could not cut it (then the whole file is sent).
 */
object SegmentCut {
    fun cut(ctx: Context, uri: Uri, startMs: Long, endMs: Long, out: File): Long? = runCatching {
        val ex = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            ex.setDataSource(ctx, uri, null)
            muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val r = MediaMetadataRetriever()
            val rot = try { r.setDataSource(ctx, uri); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0 } finally { runCatching { r.release() } }
            muxer.setOrientationHint(rot)
            val map = HashMap<Int, Int>()
            var maxSize = 1 shl 20
            var hasV = false
            var hasA = false
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                val video = mime.startsWith("video/")
                if (!video && !mime.startsWith("audio/")) continue
                if (if (video) hasV else hasA) continue          // only the first video and the first sound track
                if (video) hasV = true else hasA = true
                ex.selectTrack(i)
                map[i] = muxer.addTrack(f)
                if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) maxSize = maxOf(maxSize, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            }
            if (map.isEmpty()) return null
            muxer.start()
            ex.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val buf = ByteBuffer.allocate(maxOf(maxSize, 4 shl 20))
            val info = MediaCodec.BufferInfo()
            var base = -1L
            val endUs = endMs * 1000L + 300_000L
            while (true) {
                val track = ex.sampleTrackIndex
                if (track < 0) break
                val t = ex.sampleTime
                if (t > endUs) break
                if (base < 0) base = t
                if (t >= base) {
                    val n = ex.readSampleData(buf, 0)
                    if (n > 0) {
                        info.set(0, n, t - base, if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        muxer.writeSampleData(map.getValue(track), buf, info)
                    }
                }
                ex.advance()
            }
            muxer.stop()
            if (base < 0) null else (startMs - base / 1000L).coerceAtLeast(0L)
        } finally {
            runCatching { muxer?.release() }
            ex.release()
        }
    }.getOrNull().also { if (it == null) out.delete() }
}
