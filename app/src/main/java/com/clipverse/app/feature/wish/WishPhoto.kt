package com.clipverse.app.feature.wish

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.clipverse.app.core.theme.CvColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/** The friend's photo: read small, turned the right way up, and cut by hand (drag, two fingers = size). It never leaves the phone. */
internal object WishPhoto {
    const val SIDE = 640

    fun read(ctx: Context, uri: Uri, max: Int = 1600): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > max * 1.4) s *= 2
        val b = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) } ?: return null
        val e = runCatching { ctx.contentResolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } }.getOrNull() ?: 1
        val m = Matrix()
        when (e) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f); ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f); ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f); ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }; ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
        }
        if (m.isIdentity) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    }.getOrNull()

    /** the square that the person sees in the window: zoom 1 = the photo just fills it; dx, dy = moved by this part of the window */
    fun cut(b: Bitmap, zoom: Float, dx: Float, dy: Float, side: Int = SIDE): Bitmap {
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val s = max(side / b.width.toFloat(), side / b.height.toFloat()) * zoom
        val m = Matrix().apply { setTranslate(-b.width / 2f, -b.height / 2f); postScale(s, s); postTranslate(side / 2f + dx * side, side / 2f + dy * side) }
        Canvas(out).drawBitmap(b, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    /** how far a photo may move so that the window stays full */
    fun room(b: Bitmap, zoom: Float): Pair<Float, Float> {
        val small = minOf(b.width, b.height).toFloat()
        return max(0f, (b.width / small * zoom - 1) / 2) to max(0f, (b.height / small * zoom - 1) / 2)
    }
}

@Composable
internal fun WishPhotoDialog(uri: Uri, onDone: (Bitmap) -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var dx by remember { mutableFloatStateOf(0f) }
    var dy by remember { mutableFloatStateOf(0f) }
    var side by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(uri) {
        val b = withContext(Dispatchers.IO) { WishPhoto.read(ctx, uri) }
        if (b == null) failed = true else { photo = b; dy = if (b.height > b.width) WishPhoto.room(b, 1f).second * .5f else 0f }   // faces are in the upper part
    }
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxWidth().padding(18.dp).clip(RoundedCornerShape(26.dp)).background(Color(0xFF1A1129)).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Move the photo", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("Drag to move, two fingers to zoom", color = CvColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp, bottom = 14.dp))
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(Color(0xFF2A1F40)).onSizeChanged { side = it.width.toFloat().coerceAtLeast(1f) }
                    .pointerInput(photo) {
                        val b = photo ?: return@pointerInput
                        detectTransformGestures { _, pan, z, _ ->
                            zoom = (zoom * z).coerceIn(1f, 5f)
                            val (rx, ry) = WishPhoto.room(b, zoom)
                            dx = (dx + pan.x / side).coerceIn(-rx, rx); dy = (dy + pan.y / side).coerceIn(-ry, ry)
                        }
                    }.border(3.dp, CvColors.Gradient, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                val b = photo
                when {
                    failed -> Text("This photo cannot be opened", color = CvColors.TextSecondary)
                    b == null -> CircularProgressIndicator(color = CvColors.Pink)
                    else -> Image(b.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer {
                        // ContentScale.Crop fills the window; a long photo may also show its other part
                        scaleX = zoom; scaleY = zoom; translationX = dx * size.width; translationY = dy * size.height
                        clip = false
                    }.fillSquare(b), contentScale = ContentScale.FillBounds)
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Cancel", color = CvColors.TextSecondary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onCancel).padding(horizontal = 24.dp, vertical = 13.dp))
                Text("Use this photo", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(50)).background(CvColors.Gradient)
                    .clickable { photo?.let { onDone(WishPhoto.cut(it, zoom, dx, dy)) } }.padding(horizontal = 26.dp, vertical = 13.dp))
            }
        }
    }
}

/** lays the photo out in its own shape, so large that it fills the square window (the window cuts the rest) */
private fun Modifier.fillSquare(b: Bitmap): Modifier = layout { m, c ->
    val side = c.maxWidth; val small = minOf(b.width, b.height).toFloat()
    val w = (side * b.width / small).toInt(); val h = (side * b.height / small).toInt()
    val p = m.measure(Constraints.fixed(w, h))
    layout(side, side) { p.place((side - w) / 2, (side - h) / 2) }
}
