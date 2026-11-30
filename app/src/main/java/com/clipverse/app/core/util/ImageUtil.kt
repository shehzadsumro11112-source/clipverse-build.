package com.clipverse.app.core.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Makes profile pictures exactly like the website: avatar 160x160 and cover 1000x340, JPEG, saved as a data URL. */
object ImageUtil {

    suspend fun toAvatar(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        toDataUrl(cropScale(decode(ctx, uri), 160, 160), 80)
    }

    suspend fun toCover(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        toDataUrl(cropScale(decode(ctx, uri), 1000, 340), 78)
    }

    private fun decode(ctx: Context, uri: Uri): Bitmap {
        val maxSide = 1600
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { dec, info, _ ->
                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val big = maxOf(info.size.width, info.size.height)
                if (big > maxSide) {
                    val k = maxSide.toFloat() / big
                    dec.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
                }
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw UploadException("This picture could not be opened.")
    }

    private fun cropScale(src: Bitmap, tw: Int, th: Int): Bitmap {
        val k = maxOf(tw.toFloat() / src.width, th.toFloat() / src.height)
        val w = (tw / k).toInt().coerceIn(1, src.width)
        val h = (th / k).toInt().coerceIn(1, src.height)
        val x = (src.width - w) / 2
        val y = (src.height - h) / 2
        val cropped = Bitmap.createBitmap(src, x, y, w, h)
        return Bitmap.createScaledBitmap(cropped, tw, th, true)
    }

    private fun toDataUrl(b: Bitmap, quality: Int): String {
        val out = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}
