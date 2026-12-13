package com.clipverse.app.feature.pro

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.clipverse.app.feature.proeditor.ProjectStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The saved projects, read again every time the Edit home comes back on screen. [version] changes after a remove. */
@Composable
fun rememberProjects(version: Int): List<ProjectStore.Meta> {
    val ctx = LocalContext.current
    var resumes by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) resumes++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val list by produceState(initialValue = emptyList<ProjectStore.Meta>(), resumes, version) {
        value = withContext(Dispatchers.IO) { runCatching { ProjectStore.list(ctx) }.getOrDefault(emptyList()) }
    }
    return list
}

private fun mmss(ms: Long): String { val s = (ms / 1000L).coerceAtLeast(0L); return "%d:%02d".format(s / 60, s % 60) }

/** One project card (CapCut style): thumbnail, ✂ name, length, ✕ to remove. */
@Composable
private fun ProjectCard(m: ProjectStore.Meta, size: androidx.compose.ui.unit.Dp, onOpen: () -> Unit, onRemove: () -> Unit, onBackup: () -> Unit = {}) {
    Column(Modifier.width(size)) {
        Box(
            Modifier.size(size).clip(RoundedCornerShape(14.dp)).background(Color(0xFF2A2540)).clickable(onClick = onOpen)
        ) {
            val bmp by produceState<android.graphics.Bitmap?>(null, m.thumb?.absolutePath, m.savedAt) {
                value = withContext(Dispatchers.IO) { m.thumb?.let { runCatching { android.graphics.BitmapFactory.decodeFile(it.absolutePath) }.getOrNull() } }
            }
            bmp?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                ?: Icon(Icons.Filled.Videocam, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.align(Alignment.Center).size(28.dp))
            Box(
                Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp).clip(CircleShape).background(Color(0x99000000)).clickable(onClick = onRemove),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.Close, "Remove", tint = Color.White, modifier = Modifier.size(14.dp)) }
            Box(
                Modifier.align(Alignment.TopStart).padding(4.dp).size(22.dp).clip(CircleShape).background(Color(0x99000000)).clickable(onClick = onBackup),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.CloudUpload, "Backup", tint = Color.White, modifier = Modifier.size(13.dp)) }
            Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0x66000000)).padding(horizontal = 5.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.ContentCut, null, tint = Color.White, modifier = Modifier.size(11.dp))
                Spacer(Modifier.width(3.dp))
                Text(m.name, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                Text(mmss(m.durationMs), color = Color.White, fontSize = 9.sp, maxLines = 1)
            }
        }
    }
}

/**
 * Edit home > Projects: every saved edit; tap = open it where it was left, ✕ = remove (asks first).
 * [compact] = the horizontal row under the big cards; otherwise a wrapped grid.
 */
@Composable
fun ProjectsStrip(
    projects: List<ProjectStore.Meta>, onOpen: (String) -> Unit, onRemoved: () -> Unit,
    ink: Color, muted: Color, compact: Boolean
) {
    val ctx = LocalContext.current
    var ask by remember { mutableStateOf<ProjectStore.Meta?>(null) }
    var backup by remember { mutableStateOf<ProjectStore.Meta?>(null) }
    backup?.let { BackupDialog(it) { backup = null } }
    if (compact) {
        if (projects.isEmpty()) return
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            projects.take(12).forEach { m -> ProjectCard(m, 74.dp, { onOpen(m.id) }, { ask = m }, { backup = m }) }
        }
    } else {
        if (projects.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No projects yet", color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Every video you edit is saved here by itself", color = muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            }
        } else {
            projects.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { m ->
                        Column(Modifier.weight(1f)) {
                            androidx.compose.foundation.layout.BoxWithConstraints { ProjectCard(m, maxWidth, { onOpen(m.id) }, { ask = m }, { backup = m }) }
                            Text(
                                java.text.SimpleDateFormat("dd MMM, HH:mm", java.util.Locale.US).format(java.util.Date(m.savedAt)),
                                color = muted, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 3.dp)
                            )
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    ask?.let { m ->
        AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text("Remove project ${m.name}?") },
            text = { Text("The edit is deleted from ClipVerse. Your videos in the gallery are not touched.") },
            confirmButton = {
                TextButton(onClick = {
                    ask = null
                    kotlin.concurrent.thread { ProjectStore.delete(ctx, m.id); android.os.Handler(android.os.Looper.getMainLooper()).post(onRemoved) }
                }) { Text("Remove", color = Color(0xFFE5484D)) }
            },
            dismissButton = { TextButton(onClick = { ask = null }) { Text("Cancel") } }
        )
    }
}

/** ☁ on a project card: makes one backup file (edit + all its videos / photos / sounds) and opens Share, so it can be saved to Google Drive. */
@Composable
private fun BackupDialog(m: ProjectStore.Meta, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var progress by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(m.id) {
        val f = withContext(Dispatchers.IO) { ProjectStore.exportBackup(ctx, m.id) { p -> progress = p } }
        if (f == null) { failed = true; return@LaunchedEffect }
        runCatching {
            val u = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(android.content.Intent.EXTRA_STREAM, u)
                putExtra(android.content.Intent.EXTRA_SUBJECT, "ClipVerse project ${m.name}")
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(android.content.Intent.createChooser(send, "Save backup to (Google Drive...)").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { failed = true; return@LaunchedEffect }
        onClose()
    }
    AlertDialog(
        onDismissRequest = { if (failed) onClose() },
        title = { Text(if (failed) "Backup failed" else "Making backup...") },
        text = {
            Text(
                if (failed) "The backup could not be made. Some videos of this project may be gone from the phone."
                else "Project ${m.name}: $progress%\nNext, choose Google Drive to keep it safe. Restore it on any phone with \"Restore\"."
            )
        },
        confirmButton = { if (failed) TextButton(onClick = onClose) { Text("OK") } }
    )
}

/** "Restore" pill (Projects title row): opens a backup .zip from Drive / Files and adds it as a project. */
@Composable
fun RestoreBackupButton(onRestored: (String) -> Unit) {
    val ctx = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { u ->
        if (u == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val id = withContext(Dispatchers.IO) { ProjectStore.importBackup(ctx, u) }
            busy = false
            if (id == null) android.widget.Toast.makeText(ctx, "This is not a ClipVerse backup file.", android.widget.Toast.LENGTH_LONG).show()
            else { android.widget.Toast.makeText(ctx, "Project restored", android.widget.Toast.LENGTH_SHORT).show(); onRestored(id) }
        }
    }
    Row(
        Modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xFF6C4CF1)).clickable(enabled = !busy) { pick.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.CloudDownload, null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(5.dp))
        Text(if (busy) "Restoring..." else "Restore", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
