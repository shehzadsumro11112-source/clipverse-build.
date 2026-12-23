package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.verticalScroll
import android.content.Context
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

private val RowBg = Color(0xFF1B1B27)
private val Accent = Color(0xFF7C5CFF)
private val RowText = Color(0xFFD9CCF2)

/** One dark rounded row: [purple icon]  label  [purple round button]. Used by both tracks. */
@Composable
fun TrackRow(
    leadingIcon: ImageVector,
    label: String,
    trailingIcon: ImageVector,
    onClick: () -> Unit,
    onTrailingClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(RowBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RoundIcon(leadingIcon, onClick = null)
        Spacer(Modifier.width(12.dp))
        Text(label, color = RowText, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        RoundIcon(trailingIcon, onClick = onTrailingClick)
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, onClick: (() -> Unit)?, size: Int = 40) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(Accent)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
}

/** Track 1: "Add audio track". Tap opens the Music Library. With music added it shows the name and an X. */
@Composable
fun AudioTrackRow(audio: AudioItem?, onOpenLibrary: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    if (audio == null) {
        TrackRow(Icons.Filled.MusicNote, "Add audio track", Icons.Filled.MusicNote, onOpenLibrary, onOpenLibrary, modifier)
    } else {
        TrackRow(Icons.Filled.MusicNote, "${audio.name} · ${formatTime(audio.durationMs)}", Icons.Filled.Close, onOpenLibrary, onRemove, modifier)
    }
}

/** Track 2: "Add text track". Tap + opens the text editor; added texts show as small chips you can tap to edit. */
@Composable
fun TextTrackRow(
    texts: List<TextItem>,
    selectedId: Long?,
    onAdd: () -> Unit,
    onEdit: (TextItem) -> Unit,
    modifier: Modifier = Modifier
) {
    if (texts.isEmpty()) {
        TrackRow(Icons.Filled.TextFields, "Add text track", Icons.Filled.Add, onAdd, onAdd, modifier)
        return
    }
    Row(
        modifier = modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(20.dp)).background(RowBg).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RoundIcon(Icons.Filled.TextFields, onClick = null)
        Row(Modifier.weight(1f).padding(horizontal = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            texts.forEach { t ->
                Text(
                    t.text, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (t.id == selectedId) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (t.id == selectedId) Accent else Color(0xFF34344A))
                        .clickable { onEdit(t) }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                        .width(76.dp)
                )
            }
        }
        RoundIcon(Icons.Filled.Add, onClick = onAdd)
    }
}

// ------------------------------------------------------------------ Music Library

data class LibraryTrack(val file: File, val name: String, val durationMs: Long)

/** Music Library = a folder in app storage (filesDir/music). Extracted audio and imported songs land here. */
object MusicLibrary {
    fun dir(context: Context): File = File(context.filesDir, "music").apply { mkdirs() }

    fun list(context: Context): List<LibraryTrack> =
        dir(context).listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }?.map { f ->
            LibraryTrack(f, f.nameWithoutExtension, durationOf(f))
        } ?: emptyList()

    fun durationOf(f: File): Long = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.absolutePath)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
        } finally { r.release() }
    }.getOrDefault(0L)
}

/**
 * Opens from the audio track row or Audio tab. Three things:
 *  - add music from the phone
 *  - extract audio from a gallery video
 *  - pick anything already in the library
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicLibrarySheet(
    tracks: List<LibraryTrack>,
    onDismiss: () -> Unit,
    onPickFromDevice: () -> Unit,
    onExtractFromVideo: () -> Unit,
    onUse: (LibraryTrack) -> Unit,
    onSafeMusic: () -> Unit = {}
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color(0xFF1B1B27), contentColor = Color.White) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Music Library", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Accent.copy(alpha = 0.18f)).clickable(onClick = onSafeMusic).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.MusicNote, null, tint = Accent, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    val ai = com.clipverse.app.feature.sounds.rememberAiSongsOn()
                    Text(if (ai) "✓ Safe music + ✨ AI song" else "✓ Safe music", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(if (ai) "Free songs, or make your own with AI. Never muted." else "Free songs for your videos. Never muted.", color = Color(0xFFB9B9CC), fontSize = 12.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LibraryButton(Icons.Filled.UploadFile, "Music from phone", onPickFromDevice, Modifier.weight(1f))
                LibraryButton(Icons.Filled.GraphicEq, "Audio from a video", onExtractFromVideo, Modifier.weight(1f))
            }
            if (tracks.isEmpty()) {
                Text("Your library is empty. Add music from your phone or extract audio from a video.", color = Color(0xFF9A9AAE), fontSize = 14.sp)
            } else {
                LazyColumn(Modifier.height(260.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tracks, key = { it.file.absolutePath }) { t ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF26263A)).clickable { onUse(t) }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RoundIcon(Icons.Filled.MusicNote, null, size = 34)
                            Spacer(Modifier.width(10.dp))
                            Text(t.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(formatTime(t.durationMs), color = Color(0xFF9A9AAE), fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xFF26263A)).clickable(onClick = onClick).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, null, tint = Accent, modifier = Modifier.size(28.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
