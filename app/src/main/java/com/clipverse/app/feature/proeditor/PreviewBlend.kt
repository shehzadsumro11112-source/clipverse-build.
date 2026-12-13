package com.clipverse.app.feature.proeditor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.Image
import android.media.ImageReader
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.HandlerThread
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.max
import kotlin.math.min

/**
 * Blend modes in the PREVIEW: a blended layer is not drawn by Compose; its picture is handed to the same GPU
 * [BlendEffect] the export uses, which mixes it into the main video. [now] = the playhead (timeline ms).
 */

/** A picture / GIF layer. */
@UnstableApi
class PreviewImageBlend(@Volatile var layer: ImageLayer, private val now: () -> Long) : BlendSource {
    override val mode: Int get() = layer.blend

    private var stillKey = ""
    private var still: Bitmap? = null
    private var gif: GifFrames? = null
    private var gifPath = ""
    private var gifIdx = -1L
    private var gifBmp: Bitmap? = null

    override fun frame(presentationTimeUs: Long): Bitmap? {
        val l = layer
        return if (l.animated) gifFrame(l) else stillFrame(l)
    }

    private fun stillFrame(l: ImageLayer): Bitmap? {
        val key = "${l.uri}:${l.mask}:${l.flipH}"
        if (key != stillKey) {
            stillKey = key
            still = runCatching {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(l.uri.path, opts)
                val sample = max(1, opts.outWidth / 720)
                val src = BitmapFactory.decodeFile(l.uri.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return@runCatching null
                shape(src, l.mask, l.flipH)
            }.getOrNull()
        }
        return still
    }

    private fun gifFrame(l: ImageLayer): Bitmap? {
        val path = l.uri.path ?: return null
        if (path != gifPath) { gifPath = path; gif = GifFrames.open(java.io.File(path)); gifIdx = -1L }
        val g = gif ?: return null
        val idx = (now() - l.startMs).coerceAtLeast(0L) / 40L
        if (idx != gifIdx || gifBmp == null) {
            gifIdx = idx
            val raw = g.frameAt(idx * 40L, 360).copy(Bitmap.Config.ARGB_8888, false)
            gifBmp = shape(raw, l.mask, l.flipH)
        }
        return gifBmp
    }

    override fun place(presentationTimeUs: Long): BlendPlace? {
        val l = layer
        val t = now()
        if (t < l.startMs || t >= l.endMs) return null
        return BlendPlace(l.x, l.y, 1f, l.rotation, l.opacity, widthFrac = l.scale)
    }

    companion object {
        /** Flip and mask applied to a picture (same look as the export). */
        fun shape(src: Bitmap, mask: Int, flip: Boolean): Bitmap {
            if (mask == 0 && !flip) return src
            val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            if (mask != 0) {
                val p = Path()
                val r = RectF(0f, 0f, src.width.toFloat(), src.height.toFloat())
                if (mask == 1) p.addOval(r, Path.Direction.CW) else { val rad = 0.2f * min(src.width, src.height); p.addRoundRect(r, rad, rad, Path.Direction.CW) }
                c.clipPath(p)
            }
            if (flip) { c.scale(-1f, 1f, src.width / 2f, src.height / 2f) }
            c.drawBitmap(src, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            return out
        }
    }
}

/** A video layer: its player draws into an ImageReader and the newest frame is the layer's picture. */
@UnstableApi
class PreviewVideoBlend(
    @Volatile var clip: OverlayClip,
    private val now: () -> Long,
    private val player: ExoPlayer,
    private val appContext: android.content.Context
) : BlendSource {
    override val mode: Int get() = clip.blend

    // Version 22.1: the green-screen key of this layer is done on the CPU in convert() (ChromaCpu), so the GPU blend only
    // sees a normal picture with alpha. (The BlendSource.chroma shader path stays for the export.)
    /** called (any thread) when a new picture of this layer is ready */
    @Volatile var onFrame: (() -> Unit)? = null
    @Volatile var lastFrameAt: Long = 0L
    @Volatile var frameCount: Int = 0
    fun liveFrame(): Bitmap? = latest

    @Volatile private var latest: Bitmap? = null
    @Volatile private var reader: ImageReader? = null
    private var readerW = 0
    private var readerH = 0
    private val thread = HandlerThread("blend-grab").apply { start() }
    private val handler = Handler(thread.looper)
    private val fileRotation: Int = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(appContext, clip.uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        } finally { runCatching { r.release() } }
    }.getOrDefault(0)

    private val listener = object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) ensureReader(videoSize.width, videoSize.height)
        }
    }

    init {
        player.addListener(listener)
        val vs = player.videoSize
        if (vs.width > 0 && vs.height > 0) ensureReader(vs.width, vs.height)
        else ensureReader(min(max(clip.width, 16), 1280), min(max(clip.height, 16), 1280))   // a first guess; the real size replaces it
    }

    @Synchronized
    private fun ensureReader(w: Int, h: Int) {
        if (reader != null && readerW == w && readerH == h) return
        // The old reader is closed on the grab thread, AFTER a picture it may be reading: closing it from here while convert()
        // reads its planes was a native crash (SIGSEGV in DirectByteBuffer.get, phone report: transition helper switched).
        reader?.let { old -> runCatching { player.clearVideoSurface(old.surface) }; closeLater(old) }
        val r = ImageReader.newInstance(w, h, android.graphics.ImageFormat.YUV_420_888, 3)
        r.setOnImageAvailableListener({ rd ->
            if (rd !== reader || released) return@setOnImageAvailableListener   // an old or closed reader: never touch its pictures
            val img = try { rd.acquireLatestImage() } catch (_: Exception) { null }
            if (img != null) {
                try {
                    latest = convert(img)
                    lastFrameAt = android.os.SystemClock.uptimeMillis()
                    frameCount++
                    onFrame?.invoke()
                } catch (_: Exception) {} finally { img.close() }
            }
        }, handler)
        reader = r; readerW = w; readerH = h
        player.setVideoSurface(r.surface)
    }

    override fun frame(presentationTimeUs: Long): Bitmap? = latest

    override fun place(presentationTimeUs: Long): BlendPlace? {
        val o = clip
        val t = now()
        if (t < o.timelineStartMs || t >= o.timelineEndMs) return null
        val l = o.lookAt(t)
        return BlendPlace(l.x, l.y, 1f, l.rotation, l.opacity, widthFrac = l.scale)
    }

    /** YUV_420_888 -> a small ARGB picture: upright, flipped and masked like the layer. */
    private fun convert(img: Image): Bitmap {
        val o = clip
        val sw = img.width; val sh = img.height
        // the codec gives the frame as stored; turn it upright when the layer is portrait but the frame is landscape (or the reverse)
        val srcPortrait = sw < sh
        val wantPortrait = o.width < o.height
        val rot = if (sw != sh && srcPortrait != wantPortrait) (if (fileRotation == 270) 270 else 90) else 0
        val upW = if (rot == 90 || rot == 270) sh else sw
        val upH = if (rot == 90 || rot == 270) sw else sh
        val step = if (o.chroma) max(1, kotlin.math.ceil(upW / 480.0).toInt()) else max(1, upW / 360)   // a keyed layer gets a finer picture, so hair stays sharp
        val ow = max(1, upW / step); val oh = max(1, upH / step)
        val yP = img.planes[0]; val uP = img.planes[1]; val vP = img.planes[2]
        val yB = yP.buffer; val uB = uP.buffer; val vB = vP.buffer
        val px = IntArray(ow * oh)
        val flip = o.flipH
        val mask = o.mask
        for (oy in 0 until oh) {
            for (ox in 0 until ow) {
                val ux = (if (flip) (ow - 1 - ox) else ox) * step          // x in the upright picture
                val uy = oy * step
                val sx: Int; val sy: Int
                when (rot) {
                    90 -> { sx = uy; sy = sh - 1 - ux }
                    270 -> { sx = sw - 1 - uy; sy = ux }
                    else -> { sx = ux; sy = uy }
                }
                val xx = sx.coerceIn(0, sw - 1); val yy = sy.coerceIn(0, sh - 1)
                val y = yB.get(yy * yP.rowStride + xx * yP.pixelStride).toInt() and 0xFF
                val u = (uB.get((yy / 2) * uP.rowStride + (xx / 2) * uP.pixelStride).toInt() and 0xFF) - 128
                val v = (vB.get((yy / 2) * vP.rowStride + (xx / 2) * vP.pixelStride).toInt() and 0xFF) - 128
                var r = (y + 1.402f * v).toInt(); var g = (y - 0.344f * u - 0.714f * v).toInt(); var b = (y + 1.772f * u).toInt()
                r = r.coerceIn(0, 255); g = g.coerceIn(0, 255); b = b.coerceIn(0, 255)
                var a = 255
                if (mask == 1) {
                    val dx = (ox + 0.5f) / ow * 2f - 1f; val dy = (oy + 0.5f) / oh * 2f - 1f
                    if (dx * dx + dy * dy > 1f) a = 0
                } else if (mask == 2) {
                    val rad = 0.2f * min(ow, oh)
                    val cx = ox + 0.5f; val cy = oy + 0.5f
                    val qx = kotlin.math.abs(cx - ow / 2f) - (ow / 2f - rad); val qy = kotlin.math.abs(cy - oh / 2f) - (oh / 2f - rad)
                    val d = kotlin.math.sqrt(max(qx, 0f) * max(qx, 0f) + max(qy, 0f) * max(qy, 0f)) + min(max(qx, qy), 0f) - rad
                    if (d > 0f) a = 0
                }
                px[oy * ow + ox] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        if (o.chroma) {                                           // green screen: the removed colour becomes transparent (colour 0)
            val fx = overlayFxFor(o, withMask = false)
            if (fx != null) ChromaCpu.keyInPlace(px, ow, oh, fx)
        }
        val bmp = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
        bmp.setPixels(px, 0, ow, 0, 0, ow, oh)
        return bmp
    }

    @Volatile private var released = false

    private fun closeLater(r: ImageReader) {
        if (!handler.post { runCatching { r.close() } }) runCatching { r.close() }
    }

    fun release() {
        released = true
        onFrame = null
        runCatching { player.removeListener(listener) }
        val r: ImageReader?
        synchronized(this) { r = reader; reader = null }
        r?.let { runCatching { player.clearVideoSurface(it.surface) }; closeLater(it) }
        thread.quitSafely()          // runs the close above first, then ends the thread
    }
}
