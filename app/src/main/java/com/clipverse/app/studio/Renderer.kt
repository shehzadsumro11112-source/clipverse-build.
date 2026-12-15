package com.clipverse.app.studio

import com.clipverse.app.feature.proeditor.GifFrames
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri

val FONTS = arrayOf("Sans", "Serif", "Mono", "Condensed", "Cursive")
val TRANSITIONS = arrayOf("Fade", "Dissolve", "Wipe", "Zoom", "Slide", "Push", "Iris", "Clock", "Barn Door", "Blinds",
    "Spin", "Flip", "Checkerboard", "White Flash")
val BLENDS = arrayOf("Normal", "Add", "Multiply", "Screen", "Overlay", "Darken", "Lighten")

fun typefaceFor(font: String): Typeface = Fonts.special(font, false) ?: when (font) {
    "Serif" -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
    "Mono" -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    "Condensed" -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
    "Cursive" -> Typeface.create("cursive", Typeface.BOLD)
    else -> Typeface.DEFAULT_BOLD
}

fun loadPhoto(context: Context, uri: String, maxSide: Int): Bitmap? {
    return try {
        val address = Uri.parse(uri)
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        context.contentResolver.openInputStream(address)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val options = BitmapFactory.Options()
        options.inSampleSize = 1
        while (Math.max(bounds.outWidth, bounds.outHeight) / (options.inSampleSize * 2) >= maxSide) options.inSampleSize *= 2
        var picture: Bitmap? = null
        context.contentResolver.openInputStream(address)?.use { picture = BitmapFactory.decodeStream(it, null, options) }
        val turned = picture
        val degrees = exifRotation(context, address)
        if (turned != null && degrees != 0) {
            val m = android.graphics.Matrix()
            m.postRotate(degrees.toFloat())
            Bitmap.createBitmap(turned, 0, 0, turned.width, turned.height, m, true)
        } else turned
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }
}

private fun exifRotation(context: Context, uri: Uri): Int {
    if (android.os.Build.VERSION.SDK_INT < 24) return 0
    return try {
        var degrees = 0
        context.contentResolver.openInputStream(uri)?.use {
            // reflection keeps this buildable against older SDKs; the constructor exists from Android 7
            val exif = android.media.ExifInterface::class.java
                .getConstructor(java.io.InputStream::class.java).newInstance(it)
            degrees = when (exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                3 -> 180
                6 -> 90
                8 -> 270
                else -> 0
            }
        }
        degrees
    } catch (e: Exception) {
        0
    }
}

/**
 * Draws one moment of the timeline. Preview and export both use it, so they look the same.
 * Use one instance per thread.
 */
class Renderer(private val context: Context, private val maxSide: Int) {
    private val readers = LinkedHashMap<Int, VideoReader>(8, 0.75f, true)
    private val used = HashSet<Int>()
    private val photos = HashMap<Int, Bitmap?>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    // scratch picture for clips with keys, filters or layout
    private var layer: Bitmap? = null
    private var pixels = IntArray(0)
    private var temp = IntArray(0)
    private var scratch = IntArray(0)   // second copy for masks, matte picture for track mattes
    private var matteLayer: Bitmap? = null
    private var gl: GlFx? = null
    private var fxBase: Bitmap? = null
    private var probe: Bitmap? = null
    private var probePixels = IntArray(0)
    private val gifs = HashMap<Int, GifFrames?>()
    private var fromLayer: Bitmap? = null
    private var toLayer: Bitmap? = null
    private val content = RectF()
    private var useProxy = false

    fun render(canvas: Canvas, frame: RectF, scene: Scene, time: Float) {
        used.clear()
        useProxy = scene.proxy
        paint.reset()
        paint.isAntiAlias = true
        paint.isFilterBitmap = true
        paint.color = -16777216
        canvas.drawRect(frame, paint)
        // an adjustment clip changes what is under it, so the tracks are first put together on one picture
        var adjusting = false
        for (track in 0..V1) {
            if (scene.hidden[track]) continue
            val c = scene.clipAt(track, time) ?: continue
            if (scene.assets[c.assetId]?.isAdjustment() == true) adjusting = true
        }
        if (adjusting) {
            val w = Math.max(2, Math.round(frame.width()))
            val h = Math.max(2, Math.round(frame.height()))
            var target = stack
            if (target == null || target.width != w || target.height != h) {
                target = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                stack = target
            }
            val picture: Bitmap = target
            picture.eraseColor(-16777216)
            currentStack = picture
            try {
                drawTracks(Canvas(picture), RectF(0f, 0f, w.toFloat(), h.toFloat()), scene, time)
            } finally {
                currentStack = null
            }
            canvas.drawBitmap(picture, null, frame, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            canvas.save()
            canvas.clipRect(frame)
            drawTracks(canvas, frame, scene, time)
            canvas.restore()
        }
        trimReaders()
    }

    /** Nested sequences are drawn by their own renderers (one per sequence). */
    private val nestedRenderers = HashMap<Int, Renderer>()
    private val nestedPictures = HashMap<Int, Bitmap?>()
    private var safeLayer: Bitmap? = null

    /** The picture the tracks under an adjustment clip have made so far (only while one is drawn). */
    private var currentStack: Bitmap? = null
    private var stack: Bitmap? = null

    private fun drawTracks(canvas: Canvas, frame: RectF, scene: Scene, time: Float) {
        // bottom track first, so V4 ends up on top
        for (track in V1 downTo 0) {
            if (scene.hidden[track]) continue
            val clip = scene.clipAt(track, time) ?: continue
            // a clip used as a matte is not shown itself
            if (track < V1 && scene.clipAt(track + 1, time)?.key == "Matte") continue
            val length = clip.transitionLength()
            val local = time - clip.start
            if (clip.transition == "None" || local >= length) {
                drawClip(canvas, frame, scene, clip, time, 1f)
                continue
            }
            val p = local / length
            val previous = scene.previous(clip)
            transition(canvas, frame, scene, clip, previous, time, p)
        }
    }

    /**
     * Where [clip] can be seen in a [w] x [h] frame at [time], in frame fractions; null when nothing of
     * it shows. Found by drawing it alone, so keyed, cropped, turned and text clips all work.
     */
    fun boundsOf(scene: Scene, clip: Clip, time: Float, w: Int, h: Int): RectF? {
        useProxy = scene.proxy
        paint.reset()
        paint.isAntiAlias = true
        paint.isFilterBitmap = true
        var target = probe
        if (target == null || target.width != w || target.height != h) {
            target = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            probe = target
        }
        val picture: Bitmap = target
        picture.eraseColor(0)
        // a see-through or blended picture still has a place on the screen
        val solid = clip.copy(blend = "Normal", opacity = 1f, shadow = false, mixKeys = emptyList(),
            keys = clip.keys.map { it.copy(opacity = 1f) })
        drawClip(Canvas(picture), RectF(0f, 0f, w.toFloat(), h.toFloat()), scene, solid, time, 1f)
        if (probePixels.size < w * h) probePixels = IntArray(w * h)
        picture.getPixels(probePixels, 0, w, 0, 0, w, h)
        val box = opaqueBox(probePixels, w, h) ?: return null
        return RectF(box[0] / w.toFloat(), box[1] / h.toFloat(), box[2] / w.toFloat(), box[3] / h.toFloat())
    }

    /** One of the app's GPU transitions; false when it cannot run here. */
    private fun glTransition(canvas: Canvas, frame: RectF, scene: Scene, clip: Clip, previous: Clip, time: Float, p: Float): Boolean {
        val w = Math.max(2, Math.round(frame.width()))
        val h = Math.max(2, Math.round(frame.height()))
        fun sized(old: Bitmap?) = if (old != null && old.width == w && old.height == h) old
            else Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val from = sized(fromLayer)
        val to = sized(toLayer)
        fromLayer = from
        toLayer = to
        val area = RectF(0f, 0f, w.toFloat(), h.toFloat())
        from.eraseColor(-16777216)
        to.eraseColor(-16777216)
        drawClip(Canvas(from), area, scene, previous, time, 1f)
        drawClip(Canvas(to), area, scene, clip, time, 1f)
        val result = engine().transition(clip.transition.removePrefix("gl:"), from, to, p) ?: return false
        canvas.drawBitmap(result, null, frame, Paint(Paint.FILTER_BITMAP_FLAG))
        return true
    }

    private fun engine(): GlFx = gl ?: GlFx(context).also { gl = it }

    private fun transition(canvas: Canvas, frame: RectF, scene: Scene, clip: Clip, previous: Clip?, time: Float, p: Float) {
        if (clip.transition.startsWith("gl:")) {
            // the GPU transitions replace the whole picture, so they belong to the main track; elsewhere they dissolve
            if (clip.track == V1 && previous != null && glTransition(canvas, frame, scene, clip, previous, time, p)) return
            if (previous != null) drawClip(canvas, frame, scene, previous, time, 1f)
            drawClip(canvas, frame, scene, clip, time, p)
            return
        }
        when (clip.transition) {
            "Fade" -> {
                if (p < 0.5f && previous != null) drawClip(canvas, frame, scene, previous, time, 1f - p * 2)
                else drawClip(canvas, frame, scene, clip, time, if (previous != null) p * 2 - 1f else p)
            }
            "Dissolve" -> {
                if (previous != null) drawClip(canvas, frame, scene, previous, time, 1f)
                drawClip(canvas, frame, scene, clip, time, p)
            }
            "White Flash" -> {
                if (p < 0.5f && previous != null) drawClip(canvas, frame, scene, previous, time, 1f)
                else drawClip(canvas, frame, scene, clip, time, 1f)
                val white = Paint()
                white.color = ((255 * (1f - Math.abs(p - 0.5f) * 2)).toInt() shl 24) or 0xFFFFFF
                canvas.drawRect(frame, white)
            }
            "Flip" -> {
                val first = p < 0.5f && previous != null
                canvas.save()
                canvas.scale(Math.max(0.02f, Math.abs(1f - p * 2)), 1f, frame.centerX(), frame.centerY())
                drawClip(canvas, frame, scene, if (first) previous ?: clip else clip, time, 1f)
                canvas.restore()
            }
            "Push" -> {
                if (previous != null) {
                    canvas.save()
                    canvas.translate(-frame.width() * p, 0f)
                    drawClip(canvas, frame, scene, previous, time, 1f)
                    canvas.restore()
                }
                canvas.save()
                canvas.translate(frame.width() * (1f - p), 0f)
                drawClip(canvas, frame, scene, clip, time, 1f)
                canvas.restore()
            }
            else -> {
                if (previous != null) drawClip(canvas, frame, scene, previous, time, 1f)
                canvas.save()
                val path = Path()
                val cx = frame.centerX()
                val cy = frame.centerY()
                val w = frame.width()
                val h = frame.height()
                when (clip.transition) {
                    "Wipe" -> canvas.clipRect(frame.left, frame.top, frame.left + w * p, frame.bottom)
                    "Slide" -> canvas.translate(w * (1f - p), 0f)
                    "Zoom" -> canvas.scale(0.2f + 0.8f * p, 0.2f + 0.8f * p, cx, cy)
                    "Iris" -> {
                        path.addCircle(cx, cy, Math.sqrt((w * w + h * h).toDouble()).toFloat() / 2 * p + 1f, Path.Direction.CW)
                        canvas.clipPath(path)
                    }
                    "Clock" -> {
                        path.moveTo(cx, cy)
                        path.arcTo(RectF(cx - w, cy - w, cx + w, cy + w), -90f, Math.min(359.9f, 360f * p))
                        path.close()
                        canvas.clipPath(path)
                    }
                    "Barn Door" -> canvas.clipRect(cx - w * p / 2, frame.top, cx + w * p / 2, frame.bottom)
                    "Spin" -> {
                        canvas.rotate(360f * p, cx, cy)
                        canvas.scale(Math.max(0.02f, p), Math.max(0.02f, p), cx, cy)
                    }
                    "Checkerboard" -> {
                        val cw = w / 8
                        val ch = h / 5
                        for (row in 0 until 5) for (col in 0 until 8) {
                            // every second square starts half a step later
                            val q = Math.max(0f, Math.min(1f, p * 2 - (row + col) % 2))
                            if (q <= 0f) continue
                            path.addRect(frame.left + col * cw, frame.top + row * ch,
                                frame.left + col * cw + cw * q + 0.5f, frame.top + row * ch + ch + 0.5f, Path.Direction.CW)
                        }
                        canvas.clipPath(path)
                    }
                    "Blinds" -> {
                        val band = h / 8
                        for (i in 0 until 8) {
                            path.addRect(frame.left, frame.top + i * band, frame.right,
                                frame.top + i * band + band * p + 0.5f, Path.Direction.CW)
                        }
                        canvas.clipPath(path)
                    }
                }
                drawClip(canvas, frame, scene, clip, time, if (clip.transition == "Zoom") p else 1f)
                canvas.restore()
            }
        }
    }

    private fun colorFilter(clip: Clip): ColorMatrixColorFilter? {
        if (clip.filter == "None" && clip.brightness == 0f && clip.contrast == 1f && clip.saturation == 1f &&
            clip.hue == 0f && clip.red == 1f && clip.green == 1f && clip.blue == 1f) return null
        val m = ColorMatrix()
        when (clip.filter) {
            "Black & White" -> m.setSaturation(0f)
            "Vivid" -> m.setSaturation(1.9f)
            "Sepia" -> {
                m.setSaturation(0f)
                val tone = ColorMatrix()
                tone.setScale(1.15f, 0.95f, 0.7f, 1f)
                m.postConcat(tone)
            }
            "Vintage" -> m.set(floatArrayOf(
                0.6f, 0.35f, 0.1f, 0f, 20f,
                0.2f, 0.7f, 0.1f, 0f, 12f,
                0.2f, 0.3f, 0.4f, 0f, 20f,
                0f, 0f, 0f, 1f, 0f))
            "Warm" -> m.setScale(1.2f, 1.0f, 0.8f, 1f)
            "Cold" -> m.setScale(0.8f, 1.0f, 1.25f, 1f)
            "Bright" -> m.setScale(1.3f, 1.3f, 1.3f, 1f)
        }
        if (clip.hue != 0f) m.postConcat(hueMatrix(clip.hue))
        val balance = ColorMatrix()
        balance.setScale(clip.red, clip.green, clip.blue, 1f)
        m.postConcat(balance)
        val saturation = ColorMatrix()
        saturation.setSaturation(clip.saturation)
        m.postConcat(saturation)
        val c = clip.contrast
        val shift = 128f * (1f - c) + clip.brightness * 255f
        m.postConcat(ColorMatrix(floatArrayOf(
            c, 0f, 0f, 0f, shift,
            0f, c, 0f, 0f, shift,
            0f, 0f, c, 0f, shift,
            0f, 0f, 0f, 1f, 0f)))
        return ColorMatrixColorFilter(m)
    }

    /** Rotates colours around the grey axis, keeping brightness. */
    private fun hueMatrix(degrees: Float): ColorMatrix {
        val a = degrees * Math.PI / 180
        val c = Math.cos(a).toFloat()
        val s = Math.sin(a).toFloat()
        val r = 0.213f
        val g = 0.715f
        val b = 0.072f
        return ColorMatrix(floatArrayOf(
            r + c * (1 - r) - s * r, g - c * g - s * g, b - c * b + s * (1 - b), 0f, 0f,
            r - c * r + s * 0.143f, g + c * (1 - g) + s * 0.140f, b - c * b - s * 0.283f, 0f, 0f,
            r - c * r - s * (1 - r), g - c * g + s * g, b + c * (1 - b) + s * b, 0f, 0f,
            0f, 0f, 0f, 1f, 0f))
    }

    private fun drawClip(canvas: Canvas, frame: RectF, scene: Scene, clip: Clip, time: Float, fullAlpha: Float) {
        // the opacity line (MIX) drawn on the timeline
        val alpha = fullAlpha * clip.mixAt(time - clip.start)
        if (alpha <= 0.001f) return
        val move = motionAt(clip, time)
        if (move.still) {
            drawStill(canvas, frame, scene, clip, time, alpha)
            return
        }
        val x = if (clip.assetId == -1) frame.left + frame.width() * clip.posX else frame.centerX()
        val y = if (clip.assetId == -1) frame.top + frame.height() * clip.posY else frame.centerY()
        canvas.save()
        canvas.translate(move.dx * frame.width(), move.dy * frame.height())
        canvas.rotate(move.turn, x, y)
        canvas.scale(move.scale, move.scale, x, y)
        drawStill(canvas, frame, scene, clip, time, alpha * move.alpha)
        canvas.restore()
    }

    private fun drawStill(canvas: Canvas, frame: RectF, scene: Scene, clip: Clip, time: Float, alpha: Float) {
        val amount = Math.max(0f, Math.min(1f, alpha))
        if (clip.assetId == -1) {
            val moved = clip.motion == "Fade"
            val local = time - clip.start
            var a = amount
            if (moved) a *= Math.max(0f, Math.min(1f, Math.min(local, clip.duration - local) / 0.5f))
            if (clip.hasEffects()) drawLayered(canvas, frame, scene, clip, time, a)
            else if (a >= 1f) drawTitle(canvas, frame, clip, time)
            else {
                val p = Paint()
                p.alpha = (a * 255).toInt()
                canvas.saveLayer(frame, p)
                drawTitle(canvas, frame, clip, time)
                canvas.restore()
            }
            return
        }
        val asset = scene.assets[clip.assetId] ?: return
        if (asset.type == AUDIO) return
        // an adjustment clip always goes through the effect steps, with the picture under it as its source
        if (asset.isAdjustment() || clip.hasEffects() || clip.animIn.isNotEmpty() || clip.animOut.isNotEmpty()) {
            drawLayered(canvas, frame, scene, clip, time, amount)
            return
        }
        // plain clip: draw straight to the screen
        if (asset.isNested()) {
            if (amount < 1f) {
                val p = Paint()
                p.alpha = (amount * 255).toInt()
                canvas.saveLayer(frame, p)
                drawMedia(canvas, frame, scene, clip, asset, time)
                canvas.restore()
            } else drawMedia(canvas, frame, scene, clip, asset, time)
        } else if (asset.uri == null) {
            if (amount < 1f) {
                val p = Paint()
                p.alpha = (amount * 255).toInt()
                canvas.saveLayer(frame, p)
                Art.draw(canvas, frame, asset, clip.sourceTime(time))
                canvas.restore()
            } else Art.draw(canvas, frame, asset, clip.sourceTime(time))
        } else {
            paint.alpha = (amount * 255).toInt()
            drawMedia(canvas, frame, scene, clip, asset, time)
            paint.alpha = 255
        }
    }

    /** Draws the source picture fitted into [frame] and remembers the area it covers. */
    private fun drawMedia(canvas: Canvas, frame: RectF, scene: Scene, clip: Clip, asset: Asset, time: Float) {
        content.set(frame)
        if (asset.isNested()) {
            // a nested sequence: its own timeline, drawn at the matching moment
            val inner = scene.nested[asset.sequence] ?: return
            val w = Math.max(2, Math.round(frame.width()))
            val h = Math.max(2, Math.round(frame.height()))
            var picture = nestedPictures[asset.sequence]
            if (picture == null || picture.width != w || picture.height != h) {
                picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                nestedPictures[asset.sequence] = picture
            }
            val target: Bitmap = picture ?: return
            val child = nestedRenderers.getOrPut(asset.sequence) { Renderer(context, maxSide) }
            child.render(Canvas(target), RectF(0f, 0f, w.toFloat(), h.toFloat()), inner,
                Math.max(0f, Math.min(clip.sourceTime(time), inner.length() - 0.001f)))
            canvas.drawBitmap(target, null, frame, Paint(Paint.FILTER_BITMAP_FLAG).also { it.alpha = paint.alpha })
        } else if (asset.isAdjustment()) {
            // the source of an adjustment clip is everything the tracks under it have drawn
            val under = currentStack ?: return
            canvas.drawBitmap(under, null, frame, Paint(Paint.FILTER_BITMAP_FLAG))
        } else if (asset.uri == null) {
            Art.draw(canvas, frame, asset, clip.sourceTime(time))
        } else if (asset.type == PHOTO) {
            val gif = gifOf(asset)
            if (gif != null) drawPicture(canvas, frame, gif.frameAt(Math.round((time - clip.start) * clip.speed * 1000).toLong(), maxSide), 0)
            else drawPicture(canvas, frame, photo(asset), 0)
        } else {
            val small = asset.proxy
            val uri = if (useProxy && small != null && java.io.File(small).exists())
                android.net.Uri.fromFile(java.io.File(small)).toString() else asset.uri ?: ""
            val reader = reader(clip, uri)
            drawPicture(canvas, frame, reader.frameAt(clip.sourceTime(time)), reader.rotation)
        }
    }

    /** The app's GPU effect and clip animations, applied to the finished layer [picture]. */
    private fun gpu(picture: Bitmap, clip: Clip, time: Float) {
        val local = time - clip.start
        // the bottom track covers the whole frame; layers above keep their see-through areas
        val opaque = clip.track == V1 && clip.key == "None" && clip.maskShape == "None"
        var base = fxBase
        if (base == null || base.width != picture.width || base.height != picture.height) {
            base = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
            fxBase = base
        }
        val input: Bitmap = base
        val target = Canvas(picture)
        val cut = Paint()
        cut.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        val mask = if (opaque || clip.assetId == -1) null else picture.copy(Bitmap.Config.ARGB_8888, false)
        fun step(run: (Bitmap) -> Bitmap?) {
            input.eraseColor(-16777216)
            Canvas(input).drawBitmap(picture, 0f, 0f, null)
            val result = run(input) ?: return
            picture.eraseColor(0)
            target.drawBitmap(result, 0f, 0f, null)
        }
        if (clip.fxLib.isNotEmpty()) step { engine().effect(clip.fxLib, it, local, clip.fxLibAmount) }
        val length = Math.min(ANIM_SECONDS, clip.duration / 2f)
        if (clip.animIn.isNotEmpty() && local < length) step { engine().anim(clip.animIn, it, Math.max(0f, local / length), false) }
        val left = clip.duration - local
        if (clip.animOut.isNotEmpty() && left < length) step { engine().anim(clip.animOut, it, Math.min(1f, Math.max(0f, 1f - left / length)), true) }
        if (mask != null) {
            target.drawBitmap(mask, 0f, 0f, cut)
            mask.recycle()
        }
    }

    /** Keys, filters, colour and layouter: render on a transparent picture first, then place it. */
    private fun drawLayered(canvas: Canvas, frame: RectF, scene: Scene, clip: Clip, time: Float, alpha: Float) {
        val w = Math.max(2, Math.round(frame.width()))
        val h = Math.max(2, Math.round(frame.height()))
        var target = layer
        if (target == null || target.width != w || target.height != h) {
            target = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            layer = target
        }
        val picture: Bitmap = target ?: return
        picture.eraseColor(0)
        val area = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val inner = Canvas(picture)
        content.set(area)
        if (clip.assetId == -1) drawTitle(inner, area, clip, time)
        else {
            val asset = scene.assets[clip.assetId] ?: return
            drawMedia(inner, area, scene, clip, asset, time)
        }
        val grade = clip.hasGrade()
        val beauty = clip.smooth > 0f || clip.bright > 0f || clip.rosy > 0f
        if (clip.key != "None" || clip.fx != "None" || clip.maskShape != "None" || grade || beauty || clip.grade.isNotEmpty()) {
            val n = w * h
            if (pixels.size < n) {
                pixels = IntArray(n)
                temp = IntArray(n)
            }
            if ((clip.maskShape != "None" || clip.key == "Matte") && scratch.size < n) scratch = IntArray(n)
            picture.getPixels(pixels, 0, w, 0, 0, w, h)
            if (clip.key == "Chroma") chromaKey(pixels, n, clip.keyColor, clip.keyTolerance, clip.keySoft, clip.keySpill)
            else if (clip.key == "Luma") lumaKey(pixels, n, clip.keyTolerance, clip.keySoft, clip.keyInvert)
            else if (clip.key == "Matte") matte(scene, clip, time, w, h)
            if (beauty) retouch(pixels, temp, w, h, clip.smooth, clip.bright, clip.rosy)
            if (grade) applyLut(pixels, n, gradeLut(clip))
            if (clip.grade.isNotEmpty()) StudioLooks.apply(clip.grade, clip.gradeAmount, pixels, w, h)
            if (clip.fx != "None") applyFx(clip.fx, clip.fxAmount, time - clip.start, pixels, temp, w, h)
            if (clip.maskShape != "None") {
                var mx = clip.maskX
                var my = clip.maskY
                if (clip.maskKeys.isNotEmpty()) {
                    val p = pointAt(clip.maskKeys, time - clip.start)
                    mx = p.x
                    my = p.y
                }
                val adjustment = scene.assets[clip.assetId]?.isAdjustment() == true
                // on an adjustment clip the mask is the area that changes
                if (!adjustment || clip.maskEffect != "Cut Out") applyMask(pixels, scratch, temp, w, h, clip, mx, my)
                if (adjustment) maskAlpha(pixels, w, h, clip, mx, my)
            }
            picture.setPixels(pixels, 0, w, 0, 0, w, h)
        }
        if (clip.fxLib.isNotEmpty() || clip.animIn.isNotEmpty() || clip.animOut.isNotEmpty()) gpu(picture, clip, time)

        val cw = content.width()
        val ch = content.height()
        val source = Rect(
            Math.round(content.left + cw * clip.cropL), Math.round(content.top + ch * clip.cropT),
            Math.round(content.right - cw * clip.cropR), Math.round(content.bottom - ch * clip.cropB))
        if (source.width() < 1 || source.height() < 1) return
        val place = RectF(frame.left + source.left, frame.top + source.top, frame.left + source.right, frame.top + source.bottom)

        val local = time - clip.start
        val look = clip.lookAt(local)
        var moveX = look.x
        var moveY = look.y
        if (clip.shake.isNotEmpty()) {
            val p = pointAt(clip.shake, local)
            moveX += p.x
            moveY += p.y
        }
        canvas.save()
        canvas.translate(frame.width() * moveX, frame.height() * moveY)
        canvas.rotate(look.rotation, frame.centerX(), frame.centerY())
        canvas.scale(look.scale, look.scale, frame.centerX(), frame.centerY())
        if (clip.tiltX != 0f || clip.tiltY != 0f) tilt(canvas, frame, clip)
        val a = (alpha * look.opacity * 255).toInt()
        if (clip.shadow) {
            val shade = Paint()
            shade.color = (a / 2) shl 24
            val d = frame.width() * 0.02f
            canvas.drawRect(place.left + d, place.top + d, place.right + d, place.bottom + d, shade)
        }
        var filter = colorFilter(clip)
        if (clip.safeColor) {
            // the colour correction first, then the TV-safe limit on the finished colours
            val n = picture.width * picture.height
            if (pixels.size < n) {
                pixels = IntArray(n)
                temp = IntArray(n)
            }
            if (filter != null) {
                var baked = safeLayer
                if (baked == null || baked.width != picture.width || baked.height != picture.height) {
                    baked = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
                    safeLayer = baked
                }
                val b: Bitmap = baked ?: return
                b.eraseColor(0)
                Canvas(b).drawBitmap(picture, 0f, 0f, Paint().also { it.colorFilter = filter })
                b.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
                filter = null
            } else picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
            safeColour(pixels, n)
            picture.setPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.colorFilter = filter
        p.alpha = a
        val mode = when (clip.blend) {
            "Add" -> PorterDuff.Mode.ADD
            "Multiply" -> PorterDuff.Mode.MULTIPLY
            "Screen" -> PorterDuff.Mode.SCREEN
            "Overlay" -> PorterDuff.Mode.OVERLAY
            "Darken" -> PorterDuff.Mode.DARKEN
            "Lighten" -> PorterDuff.Mode.LIGHTEN
            else -> null
        }
        if (mode != null) p.xfermode = PorterDuffXfermode(mode)
        canvas.drawBitmap(picture, source, place, p)
        if (clip.border > 0f) {
            val line = Paint(Paint.ANTI_ALIAS_FLAG)
            line.style = Paint.Style.STROKE
            line.strokeWidth = frame.width() * clip.border * 0.03f
            line.color = -1
            line.alpha = a
            canvas.drawRect(place, line)
        }
        canvas.restore()
    }

    /** 3D layouter: turns the picture around its horizontal and vertical axis, in perspective. */
    private fun tilt(canvas: Canvas, frame: RectF, clip: Clip) {
        val camera = android.graphics.Camera()
        camera.rotateX(clip.tiltX)
        camera.rotateY(clip.tiltY)
        val m = android.graphics.Matrix()
        camera.getMatrix(m)
        // the camera distance is in pixels, so work at one fixed width to look the same at any size
        val k = 500f / frame.width()
        m.preScale(k, k)
        m.preTranslate(-frame.centerX(), -frame.centerY())
        m.postScale(1f / k, 1f / k)
        m.postTranslate(frame.centerX(), frame.centerY())
        canvas.concat(m)
    }

    /** Cuts [pixels] to the shape of the clip on the track above. */
    private fun matte(scene: Scene, clip: Clip, time: Float, w: Int, h: Int) {
        val above = if (clip.track > 0) scene.clipAt(clip.track - 1, time) else null
        var target = matteLayer
        if (target == null || target.width != w || target.height != h) {
            target = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            matteLayer = target
        }
        val picture: Bitmap = target ?: return
        if (above == null || scene.hidden[above.track]) return
        picture.eraseColor(0)
        val area = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val keep = RectF(content)
        content.set(area)
        if (above.assetId == -1) drawTitle(Canvas(picture), area, above, time)
        else {
            val asset = scene.assets[above.assetId]
            if (asset != null) drawMedia(Canvas(picture), area, scene, above, asset, time)
        }
        content.set(keep)
        picture.getPixels(scratch, 0, w, 0, 0, w, h)
        applyMatte(pixels, scratch, w * h)
    }

    /** Fits the picture inside the frame without stretching. */
    private fun drawPicture(canvas: Canvas, frame: RectF, picture: Bitmap?, rotation: Int) {
        if (picture == null) return
        val sideways = rotation % 180 != 0
        val w = (if (sideways) picture.height else picture.width).toFloat()
        val h = (if (sideways) picture.width else picture.height).toFloat()
        val scale = Math.min(frame.width() / w, frame.height() / h)
        content.set(frame.centerX() - w * scale / 2, frame.centerY() - h * scale / 2,
            frame.centerX() + w * scale / 2, frame.centerY() + h * scale / 2)
        canvas.save()
        canvas.translate(frame.centerX(), frame.centerY())
        canvas.rotate(rotation.toFloat())
        val halfW = picture.width * scale / 2
        val halfH = picture.height * scale / 2
        canvas.drawBitmap(picture, null as Rect?, RectF(-halfW, -halfH, halfW, halfH), paint)
        canvas.restore()
    }

    private fun drawTitle(canvas: Canvas, frame: RectF, clip: Clip, time: Float) {
        // styled titles and captions with word highlight have their own drawing
        if (clip.look.isNotEmpty() || clip.wordTimes.isNotEmpty()) {
            drawStyledText(canvas, frame, clip, time)
            return
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG)
        text.typeface = typefaceFor(clip.font)
        text.textAlign = Paint.Align.CENTER
        text.textSize = frame.height() * clip.size
        var x = frame.left + frame.width() * clip.posX
        var y = frame.top + frame.height() * clip.posY
        val lines = clip.title.split("\n")
        val lineH = text.textSize * lineFactor(clip.font)
        var widest = 0f
        for (line in lines) widest = Math.max(widest, text.measureText(line))
        val progress = Math.max(0f, Math.min(1f, (time - clip.start) / clip.duration))
        if (clip.motion == "Roll Up") {
            val travel = frame.height() + lineH * lines.size
            y = frame.bottom + lineH * lines.size / 2 - travel * progress
        }
        if (clip.motion == "Crawl Left") {
            x = frame.right + widest / 2 - (frame.width() + widest) * progress
        }
        var baseline = y - lineH * (lines.size - 1) / 2 + text.textSize * riseFactor(clip.font)
        val top = baseline - text.textSize * boxTopFactor(clip.font)
        val bottom = baseline + lineH * (lines.size - 1) + text.textSize * boxBottomFactor(clip.font)
        if (clip.titleStyle == "Lower Third") {
            text.color = -872415232
            canvas.drawRect(frame.left, top, frame.right, bottom, text)
        }
        if (clip.boxed) {
            text.color = -1728053248
            val pad = text.textSize * 0.4f
            canvas.drawRoundRect(RectF(x - widest / 2 - pad, top, x + widest / 2 + pad, bottom), pad / 2, pad / 2, text)
        }
        if (clip.outline) {
            text.style = Paint.Style.STROKE
            text.strokeWidth = text.textSize * 0.1f
            text.color = if (clip.color == -16777216) -1 else -16777216
            var line = baseline
            for (l in lines) {
                canvas.drawText(l, x, line, text)
                line += lineH
            }
            text.style = Paint.Style.FILL
        }
        text.setShadowLayer(frame.height() * 0.015f, 0f, frame.height() * 0.006f, -16777216)
        text.color = clip.color
        for (line in lines) {
            canvas.drawText(line, x, baseline, text)
            baseline += lineH
        }
    }

    private fun photo(asset: Asset): Bitmap? {
        if (!photos.containsKey(asset.id)) photos[asset.id] = loadPhoto(context, asset.uri ?: "", maxSide)
        return photos[asset.id]
    }

    /** An animated GIF picture, or null for every other picture. */
    private fun gifOf(asset: Asset): GifFrames? {
        if (!gifs.containsKey(asset.id)) {
            val uri = asset.uri ?: ""
            gifs[asset.id] = if (uri.startsWith("file:") && uri.endsWith(".gif", true))
                android.net.Uri.parse(uri).path?.let { GifFrames.open(java.io.File(it)) } else null
        }
        return gifs[asset.id]
    }

    private fun reader(clip: Clip, uri: String): VideoReader {
        used.add(clip.id)
        var r = readers[clip.id]
        if (r != null && r.uri != uri) {
            r.release()
            r = null
        }
        if (r == null) {
            r = VideoReader(context, uri, maxSide)
            readers[clip.id] = r
        }
        return r
    }

    /** Phones only allow a few video decoders at once, so close the ones not in use. */
    private fun trimReaders() {
        val iterator = readers.entries.iterator()
        while (readers.size > 3 && iterator.hasNext()) {
            val entry = iterator.next()
            if (!used.contains(entry.key)) {
                entry.value.release()
                iterator.remove()
            }
        }
    }

    fun release() {
        for (r in readers.values) r.release()
        readers.clear()
        photos.clear()
        gifs.clear()
        layer = null
        stack = null
        matteLayer = null
        fxBase = null
        fromLayer = null
        toLayer = null
        gl?.release()
        gl = null
        for (r in nestedRenderers.values) r.release()
        nestedRenderers.clear()
        nestedPictures.clear()
    }
}
