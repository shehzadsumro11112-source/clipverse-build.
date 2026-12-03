package com.clipverse.app.feature.pro

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.theme.CvColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** Photo Editor, Retouch and Cover Maker in one screen. */
enum class StudioMode { PHOTO, RETOUCH, COVER }

private data class PhotoParams(
    val filter: Int = 0,
    val brightness: Float = 0f,   // -1..1
    val contrast: Float = 1f,     // 0.5..1.5
    val saturation: Float = 1f,   // 0..2
    val smooth: Float = 0f,       // 0..1 (retouch)
    val aspect: Float = 0f,       // 0 = original
    val title: String = "",
    val titleSize: Float = 0.1f,
    val titleY: Float = 0.5f,
    val titleColor: Int = android.graphics.Color.WHITE
)

private val FILTER_NAMES = listOf("Original", "Warm", "Cool", "B&W", "Vivid", "Fade")

private fun colorMatrix(p: PhotoParams): ColorMatrix {
    val m = ColorMatrix()
    when (p.filter) {
        1 -> m.postConcat(ColorMatrix(floatArrayOf(1.12f, 0f, 0f, 0f, 8f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 0.88f, 0f, -8f, 0f, 0f, 0f, 1f, 0f)))
        2 -> m.postConcat(ColorMatrix(floatArrayOf(0.9f, 0f, 0f, 0f, -6f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1.12f, 0f, 10f, 0f, 0f, 0f, 1f, 0f)))
        3 -> m.postConcat(ColorMatrix().apply { setSaturation(0f) })
        4 -> m.postConcat(ColorMatrix().apply { setSaturation(1.45f) })
        5 -> m.postConcat(ColorMatrix(floatArrayOf(0.85f, 0f, 0f, 0f, 30f, 0f, 0.85f, 0f, 0f, 30f, 0f, 0f, 0.85f, 0f, 30f, 0f, 0f, 0f, 1f, 0f)))
    }
    m.postConcat(ColorMatrix().apply { setSaturation(p.saturation) })
    val c = p.contrast
    val b = p.brightness * 255f
    val t = (-0.5f * c + 0.5f) * 255f + b
    m.postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)))
    return m
}

private fun renderPhoto(src: Bitmap, p: PhotoParams): Bitmap {
    // centre crop to the wanted shape
    var x = 0; var y = 0; var w = src.width; var h = src.height
    if (p.aspect > 0f) {
        val cur = w.toFloat() / h
        if (cur > p.aspect) { val nw = (h * p.aspect).toInt(); x = (w - nw) / 2; w = nw }
        else { val nh = (w / p.aspect).toInt(); y = (h - nh) / 2; h = nh }
    }
    val out = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    paint.colorFilter = ColorMatrixColorFilter(colorMatrix(p))
    canvas.drawBitmap(src, android.graphics.Rect(x, y, x + w, y + h), android.graphics.Rect(0, 0, w, h), paint)
    if (p.smooth > 0.01f) {
        // soft-skin: blend a blurred copy over the picture
        val small = Bitmap.createScaledBitmap(out, (w / 8).coerceAtLeast(1), (h / 8).coerceAtLeast(1), true)
        val blur = Bitmap.createScaledBitmap(small, w, h, true)
        val bp = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (p.smooth * 200).toInt() }
        canvas.drawBitmap(blur, 0f, 0f, bp)
        small.recycle(); blur.recycle()
    }
    if (p.title.isNotBlank()) {
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = w * p.titleSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val cy = h * p.titleY + tp.textSize / 3
        tp.style = Paint.Style.STROKE; tp.strokeWidth = tp.textSize / 8; tp.color = android.graphics.Color.BLACK
        canvas.drawText(p.title, w / 2f, cy, tp)
        tp.style = Paint.Style.FILL; tp.color = p.titleColor
        canvas.drawText(p.title, w / 2f, cy, tp)
    }
    return out
}

private fun loadBitmap(ctx: Context, uri: Uri, max: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (bounds.outWidth / sample > max * 2 || bounds.outHeight / sample > max * 2) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
} catch (e: Exception) { null }

private fun saveJpeg(ctx: Context, bmp: Bitmap): Boolean = try {
    val name = "ClipVerse_${System.currentTimeMillis()}.jpg"
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/ClipVerse")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        uri != null && ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 94, it) } == true
    } else {
        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
        dir != null && FileOutputStream(File(dir, name)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 94, it) }
    }
} catch (e: Exception) { false }

@Composable
fun PhotoStudioScreen(mode: StudioMode, isPro: Boolean, onNeedPro: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var uri by remember { mutableStateOf<Uri?>(null) }
    var source by remember { mutableStateOf<Bitmap?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var p by remember { mutableStateOf(PhotoParams(aspect = if (mode == StudioMode.COVER) 9f / 16f else 0f)) }
    var tab by remember { mutableStateOf(if (mode == StudioMode.COVER) 3 else if (mode == StudioMode.RETOUCH) 2 else 0) }
    var saving by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) uri = u }
    LaunchedEffect(Unit) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    LaunchedEffect(uri) {
        val u = uri ?: return@LaunchedEffect
        source = withContext(Dispatchers.IO) { loadBitmap(ctx, u, 1600) }
        if (source == null) Toast.makeText(ctx, "The picture could not be opened.", Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(source, p) {
        val s = source ?: return@LaunchedEffect
        delay(60)
        preview = withContext(Dispatchers.Default) {
            val small = if (s.width > 900 || s.height > 900) {
                val f = 900f / maxOf(s.width, s.height)
                Bitmap.createScaledBitmap(s, (s.width * f).toInt(), (s.height * f).toInt(), true)
            } else s
            renderPhoto(small, p)
        }
    }

    Column(Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(CvColors.SurfaceHigh).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                Text("✕", color = CvColors.TextPrimary, fontSize = 14.sp)
            }
            Spacer(Modifier.size(12.dp))
            Text(
                when (mode) { StudioMode.PHOTO -> "Photo editor"; StudioMode.RETOUCH -> "Retouch"; StudioMode.COVER -> "Cover maker" },
                color = CvColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
            )
            Text(
                if (saving) "Saving..." else "Save",
                color = Color.White, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(CvColors.Gradient)
                    .clickable(enabled = source != null && !saving) {
                        val s = source ?: return@clickable
                        saving = true
                        scope.launch {
                            val ok = withContext(Dispatchers.Default) { saveJpeg(ctx, renderPhoto(s, p)) }
                            saving = false
                            Toast.makeText(ctx, if (ok) "Saved to your gallery (Pictures/ClipVerse)" else "The picture could not be saved.", Toast.LENGTH_LONG).show()
                        }
                    }.padding(horizontal = 18.dp, vertical = 9.dp)
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            val bmp = preview
            if (bmp != null) {
                Image(bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            } else {
                Text(
                    if (uri == null) "Tap here to choose a picture" else "Loading...",
                    color = CvColors.TextSecondary,
                    modifier = Modifier.clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                )
            }
        }

        // tabs
        val tabs = listOf("Filters", "Adjust", if (isPro) "Retouch" else "🔒 Retouch", "Cover text", "Shape")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tabs.forEachIndexed { i, t ->
                Text(
                    t, color = Color.White, fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (tab == i) CvColors.Purple else CvColors.SurfaceHigh)
                        .clickable { if (i == 2 && !isPro) onNeedPro() else tab = i }.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
        Column(Modifier.fillMaxWidth().height(150.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center) {
            when (tab) {
                0 -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FILTER_NAMES.forEachIndexed { i, n ->
                        Text(
                            n, color = Color.White, fontSize = 13.sp,
                            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (p.filter == i) CvColors.Pink else CvColors.Surface)
                                .clickable { p = p.copy(filter = i) }.padding(horizontal = 16.dp, vertical = 14.dp)
                        )
                    }
                }
                1 -> Column {
                    Labeled("Brightness", p.brightness, -0.5f..0.5f) { p = p.copy(brightness = it) }
                    Labeled("Contrast", p.contrast, 0.6f..1.5f) { p = p.copy(contrast = it) }
                    Labeled("Colour", p.saturation, 0f..2f) { p = p.copy(saturation = it) }
                }
                2 -> Column {
                    Labeled("Smooth skin", p.smooth, 0f..1f) { p = p.copy(smooth = it) }
                    Labeled("Brightness", p.brightness, -0.5f..0.5f) { p = p.copy(brightness = it) }
                }
                3 -> Column {
                    OutlinedTextField(
                        value = p.title, onValueChange = { p = p.copy(title = it.take(40)) }, singleLine = true,
                        label = { Text("Title on the cover") }, modifier = Modifier.fillMaxWidth()
                    )
                    Labeled("Text size", p.titleSize, 0.04f..0.2f) { p = p.copy(titleSize = it) }
                    Labeled("Text position", p.titleY, 0.1f..0.9f) { p = p.copy(titleY = it) }
                }
                else -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Original" to 0f, "9:16" to 9f / 16f, "1:1" to 1f, "4:5" to 0.8f, "16:9" to 16f / 9f).forEach { (n, a) ->
                        Text(
                            n, color = Color.White, fontSize = 13.sp,
                            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (p.aspect == a) CvColors.Pink else CvColors.Surface)
                                .clickable { p = p.copy(aspect = a) }.padding(horizontal = 16.dp, vertical = 14.dp)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun Labeled(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = CvColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.size(width = 96.dp, height = 20.dp))
        Slider(value = value, onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
    }
}
