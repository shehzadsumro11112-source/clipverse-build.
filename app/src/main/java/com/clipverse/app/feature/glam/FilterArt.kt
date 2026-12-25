package com.clipverse.app.feature.glam

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory

/** The pictures the camera needs: jewellery and masks are drawn by code, flowers and glasses are our own 3D models (assets/filters). */
object FilterArt {
    private fun stored(id: String) = id.startsWith("fl_") || id.startsWith("gl_")

    fun bitmap(ctx: Context, id: String): Bitmap =
        if (!stored(id)) GlamArt.bitmap(id)
        else ctx.assets.open("filters/$id.webp").use { BitmapFactory.decodeStream(it) } ?: Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
}
