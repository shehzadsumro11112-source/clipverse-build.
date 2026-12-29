package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.clipverse.app.core.ui.betweenBars
import androidx.core.view.WindowInsetsControllerCompat
import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Version 32.1: ClipVerse's own media picker for "Add clip": VIDEOS and PHOTOS are two separate tabs (like CapCut),
 * an album menu ("Recent"), a numbered circle on every picked item (the number is the order the clips are added in),
 * and the picks stay when you switch tab. Needs photo / video access; if the person says no, "Use the phone's picker" still works.
 */
internal class PickItem(val uri: Uri, val durationMs: Long, val album: String)

private val PickCyan = Color(0xFF9378FF)

private fun requestList(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, "android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun hasAccess(ctx: Context): Boolean {
    fun ok(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    return when {
        Build.VERSION.SDK_INT >= 33 -> (ok(Manifest.permission.READ_MEDIA_IMAGES) && ok(Manifest.permission.READ_MEDIA_VIDEO)) ||
            (Build.VERSION.SDK_INT >= 34 && ok("android.permission.READ_MEDIA_VISUAL_USER_SELECTED"))   // Android 14: "only some photos and videos"
        else -> ok(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}

internal fun queryMedia(ctx: Context, video: Boolean): List<PickItem> {
    val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val idCol = MediaStore.MediaColumns._ID
    val bucketCol = if (video) MediaStore.Video.Media.BUCKET_DISPLAY_NAME else MediaStore.Images.Media.BUCKET_DISPLAY_NAME
    val proj = if (video) arrayOf(idCol, bucketCol, MediaStore.Video.Media.DURATION) else arrayOf(idCol, bucketCol)
    val out = ArrayList<PickItem>()
    try {
        ctx.contentResolver.query(base, proj, null, null, MediaStore.MediaColumns.DATE_ADDED + " DESC")?.use { c ->
            val iId = c.getColumnIndexOrThrow(idCol)
            val iB = c.getColumnIndexOrThrow(bucketCol)
            val iD = if (video) c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION) else -1
            while (c.moveToNext() && out.size < 3000) {
                out += PickItem(ContentUris.withAppendedId(base, c.getLong(iId)), if (iD >= 0) c.getLong(iD) else 0L, c.getString(iB) ?: "")
            }
        }
    } catch (_: Exception) { /* no access / no media: the list stays empty */ }
    return out
}

private fun clock(ms: Long): String {
    val s = (ms + 500L) / 1000L
    return String.format("%02d:%02d", s / 60, s % 60)
}

@Composable
fun MediaPickerSheet(
    onPicked: (List<Uri>) -> Unit,
    onDismiss: () -> Unit,
    onSystemPicker: () -> Unit,
    maxItems: Int = 20,
    // Studio editor: full screen, and nothing under the phone's back / home buttons (they sit at the side in landscape)
    fullScreen: Boolean = false
) {
    val ctx = LocalContext.current
    var access by remember { mutableStateOf(hasAccess(ctx)) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { access = hasAccess(ctx) }
    LaunchedEffect(Unit) { if (!access) askPermission.launch(requestList()) }

    var tabVideos by remember { mutableStateOf(true) }
    var album by remember { mutableStateOf<String?>(null) }          // null = Recent (everything)
    var menu by remember { mutableStateOf(false) }
    var videos by remember { mutableStateOf<List<PickItem>>(emptyList()) }
    var photos by remember { mutableStateOf<List<PickItem>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    val picked = remember { mutableStateListOf<Uri>() }
    val byUri = remember(videos, photos) { (videos + photos).associateBy { it.uri } }
    // video thumbnails need the video frame decoder
    val loader = remember { ImageLoader.Builder(ctx).components { add(VideoFrameDecoder.Factory()) }.build() }

    LaunchedEffect(access) {
        if (access) {
            val both = withContext(Dispatchers.IO) { queryMedia(ctx, true) to queryMedia(ctx, false) }
            videos = both.first; photos = both.second; loaded = true
        }
    }
    val current = if (tabVideos) videos else photos
    val albums = remember(videos, photos) { (videos + photos).map { it.album }.filter { it.isNotEmpty() }.distinct().sorted() }
    val shown = if (album == null) current else current.filter { it.album == album }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)
    ) {
        val land = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val dialogView = LocalView.current
        if (fullScreen) LaunchedEffect(Unit) {
            (dialogView.parent as? DialogWindowProvider)?.window?.let { w ->
                WindowCompat.setDecorFitsSystemWindows(w, false)
                WindowCompat.getInsetsController(w, w.decorView).apply {
                    hide(WindowInsetsCompat.Type.systemBars())
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
        }
        Column(
            Modifier.fillMaxSize().background(Color(0xFF0B0B0F))
                .then(if (fullScreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)) else Modifier.betweenBars())
        ) {
            // landscape: ONE slim bar (close, album, Videos / Photos, Add) so the grid gets almost the whole screen
            if (land) Row(
                Modifier.fillMaxWidth().statusBarsPadding().height(48.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White) }
                Box {
                    Row(Modifier.clickable { menu = true }.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(album ?: "Recent", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(" \u25BE", color = Color.White, fontSize = 14.sp)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Recent") }, onClick = { album = null; menu = false })
                        albums.forEach { a -> DropdownMenuItem(text = { Text(a) }, onClick = { album = a; menu = false }) }
                    }
                }
                Spacer(Modifier.width(12.dp))
                listOf("Videos" to true, "Photos" to false).forEach { (t, v) ->
                    val on = tabVideos == v
                    Text(
                        t, color = if (on) PickCyan else Color(0xFF8A8A94), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) PickCyan.copy(alpha = 0.15f) else Color.Transparent)
                            .clickable { tabVideos = v }.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(if (picked.isEmpty()) "Select videos and photos" else "${picked.size} selected", color = Color(0xFFB0B0BA), fontSize = 13.sp, maxLines = 1)
                Spacer(Modifier.width(10.dp))
                Button(onClick = { onPicked(picked.toList()) }, enabled = picked.isNotEmpty(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), modifier = Modifier.height(36.dp)) {
                    Text(if (picked.isEmpty()) "Add" else "Add (${picked.size})")
                }
            }
            // top bar: close + album menu
            if (!land) Box(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp)) {
                IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterStart)) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
                }
                Box(Modifier.align(Alignment.Center)) {
                    Row(Modifier.clickable { menu = true }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(album ?: "Recent", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("  \u25BE", color = Color.White, fontSize = 18.sp)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Recent") }, onClick = { album = null; menu = false })
                        albums.forEach { a -> DropdownMenuItem(text = { Text(a) }, onClick = { album = a; menu = false }) }
                    }
                }
            }
            // the two tabs
            if (!land) Row(Modifier.fillMaxWidth()) {
                TabLabel("Videos", tabVideos, Modifier.weight(1f)) { tabVideos = true }
                TabLabel("Photos", !tabVideos, Modifier.weight(1f)) { tabVideos = false }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    !access -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Allow access to your photos and videos to pick them here.", color = Color.White, fontSize = 16.sp)
                        Button(onClick = { askPermission.launch(requestList()) }, modifier = Modifier.padding(top = 16.dp)) { Text("Allow access") }
                        TextButton(onClick = onSystemPicker) { Text("Use the phone's picker") }
                    }
                    loaded && shown.isEmpty() -> Text(
                        if (tabVideos) "No videos found" else "No photos found",
                        color = Color(0xFF8A8A94), fontSize = 16.sp, modifier = Modifier.align(Alignment.Center)
                    )
                    else -> LazyVerticalGrid(
                        // small tiles: 3 across in portrait, 6-8 across in landscape (no big empty black area)
                        columns = if (land) GridCells.Adaptive(118.dp) else GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(1.dp),
                        horizontalArrangement = Arrangement.spacedBy(1.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        items(shown, key = { it.uri.toString() }) { item ->
                            val number = picked.indexOf(item.uri) + 1
                            PickCell(item, number, loader) {
                                val at = picked.indexOf(item.uri)
                                when {
                                    at >= 0 -> picked.removeAt(at)
                                    picked.size >= maxItems -> Toast.makeText(ctx, "You can add up to $maxItems at a time", Toast.LENGTH_SHORT).show()
                                    else -> picked.add(item.uri)
                                }
                            }
                        }
                    }
                }
            }
            // bottom: the picked clips as a small strip (the order = the order they are added in), then "n selected" + Add (n)
            // the Add button is the FIRST thing in this bar, so it can never be hidden behind the phone's navigation bar
            if (!land || picked.isNotEmpty()) Column(Modifier.fillMaxWidth().background(Color(0xFF14141A)).navigationBarsPadding().padding(bottom = if (land) 0.dp else if (android.os.Build.VERSION.SDK_INT >= 35) 10.dp else 44.dp)) {
                if (!land) Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (picked.isEmpty()) "Select videos and photos" else "${picked.size} selected",
                        color = Color(0xFFB0B0BA), fontSize = 15.sp, modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { onPicked(picked.toList()) }, enabled = picked.isNotEmpty()) {
                        Text(if (picked.isEmpty()) "Add" else "Add (${picked.size})")
                    }
                }
                if (picked.isNotEmpty()) LazyRow(
                    Modifier.fillMaxWidth().padding(top = if (land) 4.dp else 0.dp, bottom = 4.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems(picked.toList(), key = { it.toString() }) { u ->
                        Box(Modifier.size(64.dp)) {
                            AsyncImage(
                                model = ImageRequest.Builder(ctx).data(u).size(200).build(),
                                imageLoader = loader, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)).background(Color(0xFF1B1B22))
                            )
                            byUri[u]?.durationMs?.takeIf { it > 0L }?.let { d ->
                                Text(clock(d), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp))
                            }
                            Box(
                                Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(Color(0xCC000000))
                                    .clickable { picked.remove(u) },
                                contentAlignment = Alignment.Center
                            ) { Text("\u2212", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabLabel(text: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text, color = if (on) PickCyan else Color(0xFF8A8A94), fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(vertical = 12.dp)
        )
        Box(Modifier.fillMaxWidth().height(3.dp).background(if (on) PickCyan else Color.Transparent))
    }
}

@Composable
private fun PickCell(item: PickItem, number: Int, loader: ImageLoader, onTap: () -> Unit) {
    val ctx = LocalContext.current
    Box(Modifier.aspectRatio(1f).clickable(onClick = onTap)) {
        AsyncImage(
            model = ImageRequest.Builder(ctx).data(item.uri).size(300).build(),
            imageLoader = loader,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().background(Color(0xFF1B1B22))
        )
        if (number > 0) Box(Modifier.fillMaxSize().background(Color(0x55000000)))            // picked: a little darker, like CapCut
        Box(
            Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp).clip(CircleShape)
                .then(if (number > 0) Modifier.background(PickCyan) else Modifier.border(2.dp, Color.White, CircleShape)),
            contentAlignment = Alignment.Center
        ) {
            if (number > 0) Text(number.toString(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        if (item.durationMs > 0L) Text(
            clock(item.durationMs), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
        )
    }
}
