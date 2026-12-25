package com.clipverse.app.feature.upload

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.camera.core.ImageProxy

/** A photo from the camera as a bitmap that stands upright. */
internal object CameraPhoto {
    private const val MAX = 2560

    /** [mirror] = the front camera: the photo looks like the picture on the screen */
    fun read(image: ImageProxy, mirror: Boolean): Bitmap? {
        val raw = if (image.planes.size == 1) { val b = image.planes[0].buffer; val a = ByteArray(b.remaining()); b.get(a); decode(a) } else image.toBitmap()
        return raw?.let { upright(it, image.imageInfo.rotationDegrees, mirror) }
    }

    private fun decode(jpeg: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
        var s = 1; while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= MAX) s *= 2
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = s })
    }

    /** turned, not bigger than needed, and cut to 9:16 (or 16:9) when the camera gives another shape */
    fun upright(b: Bitmap, degrees: Int, mirror: Boolean): Bitmap {
        val long = maxOf(b.width, b.height); val short = minOf(b.width, b.height)
        val keep = if (long * 9 > short * 16) short * 16 / 9 to short else long to minOf(short, long * 9 / 16)
        val w = if (b.width >= b.height) keep.first else keep.second; val h = if (b.width >= b.height) keep.second else keep.first
        val k = minOf(1f, MAX / maxOf(w, h).toFloat())
        val m = Matrix().apply { postScale(k, k); postRotate(degrees.toFloat()); if (mirror) postScale(-1f, 1f) }
        return Bitmap.createBitmap(b, (b.width - w) / 2, (b.height - h) / 2, w, h, m, true)
    }
}
