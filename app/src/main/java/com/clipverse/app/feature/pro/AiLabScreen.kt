package com.clipverse.app.feature.pro

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.clipverse.app.core.pro.PendingVideo
import com.clipverse.app.feature.editor.EditorFiles
import com.clipverse.app.feature.proeditor.ExportManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private val LabBg = Color(0xFFF7F5FF)
private val LabInk = Color(0xFF14102B)
private val LabMuted = Color(0xFF6B6784)
private val LabPurple = Color(0xFF6A38F0)
private val LabTile = Color(0xFFDCCFFF)
private val LabGradient = Brush.linearGradient(listOf(Color(0xFF6A38F0), Color(0xFF9B3FE8), Color(0xFFD65BC2)))

private const val MAX_PHOTOS = 8
private const val MAX_TOTAL_SEC = 30f

/** Shrinks a picked photo (max 1920 px side) into the cache so big camera photos cannot run the phone out of memory. */
private fun shrinkToCache(ctx: android.content.Context, uri: Uri, index: Int): File? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (bounds.outWidth / sample > 3840 || bounds.outHeight / sample > 3840) sample *= 2
    val bmp = ctx.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    }
    if (bmp == null) null else {
        val f = maxOf(bmp.width, bmp.height).toFloat()
        val scaled = if (f > 1920f) Bitmap.createScaledBitmap(bmp, (bmp.width * 1920f / f).toInt(), (bmp.height * 1920f / f).toInt(), true) else bmp
        val out = File(ctx.cacheDir, "ailab_${System.currentTimeMillis()}_$index.jpg")
        FileOutputStream(out).use { scaled.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        out
    }
} catch (e: Throwable) { null }

/**
 * AI Lab: "Photo to video". Free, runs fully on the phone (no server, no cost): photos become a 9:16 video
 * with a slow zoom / pan. The video can be opened in the Editor to add music, text and filters, then posted.
 */
@OptIn(UnstableApi::class)
@Composable
fun AiLabScreen(isPro: Boolean, onNeedPro: () -> Unit, onOpenInEditor: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val exporter = remember { ExportManager(ctx.applicationContext) }

    var photos by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var secPer by remember { mutableStateOf(3f) }
    var mode by remember { mutableIntStateOf(3) }
    var progress by remember { mutableIntStateOf(0) }
    var working by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<File?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS)) { list ->
        if (list.isNotEmpty()) photos = list.take(MAX_PHOTOS)
    }

    val total = photos.size * secPer
    val tooLong = total > MAX_TOTAL_SEC

    fun generate() {
        if (photos.isEmpty()) { Toast.makeText(ctx, "Choose your photos first", Toast.LENGTH_SHORT).show(); return }
        if (tooLong) { Toast.makeText(ctx, "Maximum video length is ${MAX_TOTAL_SEC.toInt()} seconds. Use fewer photos or fewer seconds.", Toast.LENGTH_LONG).show(); return }
        working = true; progress = 0
        job = scope.launch {
            try {
                val files = withContext(Dispatchers.IO) { photos.mapIndexedNotNull { i, u -> shrinkToCache(ctx, u, i) } }
                if (files.isEmpty()) throw IllegalStateException("no photos")
                val out = EditorFiles.newFile(ctx, "ailab", "mp4")
                exporter.photosToVideo(files, secPer, mode, out) { progress = it }
                withContext(Dispatchers.IO) { files.forEach { it.delete() } }
                result = out
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Toast.makeText(ctx, "The video could not be made. Please try other photos.", Toast.LENGTH_LONG).show()
            } finally {
                working = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(LabBg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0xFFEFEBFA)).clickable(onClick = { if (!working) onClose() }), contentAlignment = Alignment.Center) {
                Text("←", color = LabInk, fontSize = 18.sp)
            }
            Spacer(Modifier.size(12.dp))
            Text("AI Lab", color = LabInk, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
        }

        val done = result
        if (done != null) {
            ResultView(done, isPro, exporter, onNeedPro,
                onEdit = { PendingVideo.uri = Uri.fromFile(done); onOpenInEditor() },
                onAgain = { result = null })
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(LabGradient).padding(18.dp)) {
                    Text("Photo to video", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Turn your photos into a moving 9:16 video with smooth zoom and pan. Free. It is made on your phone.",
                        color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)
                    )
                }

                Text("1. Choose photos (up to $MAX_PHOTOS)", color = LabInk, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                if (photos.isEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFFEFEBFA))
                            .clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        contentAlignment = Alignment.Center
                    ) { Text("＋  Tap to choose photos", color = LabPurple, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        photos.forEach { u ->
                            AsyncImage(u, null, contentScale = ContentScale.Crop, modifier = Modifier.size(width = 78.dp, height = 104.dp).clip(RoundedCornerShape(12.dp)))
                        }
                    }
                    Text(
                        "Change photos", color = LabPurple, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        modifier = Modifier.clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    )
                }

                Text("2. Seconds per photo", color = LabInk, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2f, 3f, 4f, 5f).forEach { v -> Chip("${v.toInt()}s", secPer == v) { secPer = v } }
                }

                Text("3. Motion", color = LabInk, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Mixed" to 3, "Zoom in" to 0, "Zoom out" to 1, "Pan" to 2).forEach { (n, m) -> Chip(n, mode == m) { mode = m } }
                }

                if (photos.isNotEmpty()) {
                    Text(
                        "Video length: ${total.toInt()} seconds" + if (tooLong) " (maximum ${MAX_TOTAL_SEC.toInt()})" else "",
                        color = if (tooLong) Color(0xFFD33A5A) else LabMuted, fontSize = 13.sp
                    )
                }
                Text(
                    "This is not an AI video model: it animates your own photos. Real text-to-video AI is not part of the free tools.",
                    color = LabMuted, fontSize = 12.sp
                )

                if (working) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Making your video... $progress%", color = LabInk, fontWeight = FontWeight.Bold)
                        Text("Cancel", color = LabPurple, modifier = Modifier.padding(top = 8.dp).clickable { job?.cancel(); working = false })
                    }
                } else {
                    Text(
                        "Make video", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(LabGradient).clickable { generate() }.padding(vertical = 15.dp)
                    )
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text, color = if (selected) Color.White else LabInk, fontSize = 14.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (selected) LabPurple else LabTile).clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp)
    )
}

@OptIn(UnstableApi::class)
@Composable
private fun ResultView(file: File, isPro: Boolean, exporter: ExportManager, onNeedPro: () -> Unit, onEdit: () -> Unit, onAgain: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            repeatMode = Player.REPEAT_MODE_ALL
            prepare(); playWhenReady = true
        }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { c ->
                    (android.view.LayoutInflater.from(c).inflate(com.clipverse.app.R.layout.editor_player, null) as PlayerView).apply {
                        useController = false; this.player = player
                    }
                },
                onRelease = { it.player = null },
                modifier = Modifier.aspectRatio(9f / 16f).fillMaxSize()
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Edit & Post", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(LabGradient).clickable(onClick = onEdit).padding(vertical = 14.dp)
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (isPro) "Save to gallery" else "🔒 Save to gallery", color = LabPurple, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(LabTile).clickable {
                    if (!isPro) { Toast.makeText(ctx, "Go Pro required", Toast.LENGTH_SHORT).show(); onNeedPro() }
                    else scope.launch {
                        val ok = try { exporter.saveToGallery(file) != null } catch (e: Exception) { false }
                        Toast.makeText(ctx, if (ok) "Saved to your gallery (Movies/ClipVerse)" else "The video could not be saved.", Toast.LENGTH_LONG).show()
                    }
                }.padding(vertical = 13.dp)
            )
            Text(
                "Make another", color = LabInk, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(LabTile).clickable(onClick = onAgain).padding(vertical = 13.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}
