package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Panel = Color(0xFF1B1B27)
private val Accent = Color(0xFF7C5CFF)
private val Muted = Color(0xFF9A9AAE)

/** Crop shape of the finished video. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CropSheet(current: String, onPick: (String) -> Unit, onDismiss: () -> Unit, fit: Int = 0, onFit: (Int) -> Unit = {}) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Panel, contentColor = Color.White) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Crop", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cropOptions.forEach { (id, label) ->
                    Text(
                        label, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(if (id == current) Accent else Color(0xFF26263A))
                            .clickable { onPick(id) }.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }
            if (current != "orig") {
                Text("Picture inside the frame", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    fitNames.forEachIndexed { i, label ->
                        Text(
                            label, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.clip(RoundedCornerShape(50))
                                .background(if (i == fit) Accent else Color(0xFF26263A))
                                .clickable { onFit(i) }.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
            }
            Text(if (fit == 0) "The picture is cut from the centre." else "The whole picture is shown; the rest of the frame gets the background.", color = Muted, fontSize = 12.sp)
        }
    }
}

/** 15 Trending Templates. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplatesSheet(onPick: (EditorTemplate) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Panel, contentColor = Color.White) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Trending Templates", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("One tap adds a filter, a title and a sticker.", color = Muted, fontSize = 12.sp)
            editorTemplates.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { t ->
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color(0xFF26263A))
                                .clickable { onPick(t) }.padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(t.emoji, fontSize = 28.sp)
                            Text(t.name, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    repeat(3 - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Voice-over: record while the video plays. */
@Composable
fun VoiceDialog(recording: Boolean, hasVoice: Boolean, onStart: () -> Unit, onStop: () -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!recording) onDismiss() }, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text("Voiceover") },
        text = {
            Text(
                if (recording) "Recording... speak now. Tap Stop when you are done."
                else if (hasVoice) "A voice-over is already added. Record again to replace it."
                else "Your video plays from the start while you record your voice. Use headphones for the best sound.",
                color = Muted
            )
        },
        confirmButton = {
            TextButton(onClick = if (recording) onStop else onStart) {
                Text(if (recording) "Stop" else "Record", color = if (recording) Color(0xFFFF6B6B) else Accent)
            }
        },
        dismissButton = {
            Row {
                if (hasVoice && !recording) TextButton(onClick = onRemove) { Text("Remove", color = Color(0xFFFF6B6B)) }
                if (!recording) TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

/** After export: post to My World, save to the phone, or share to another app. The editor works for any project, not only ClipVerse posts. */
@Composable
fun ExportDoneDialog(isPro: Boolean, onPost: () -> Unit, onSave: () -> Unit, onShare: () -> Unit, onClose: () -> Unit, onGif: (() -> Unit)? = null) {
    AlertDialog(
        onDismissRequest = onClose, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text("Your video is ready") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (isPro) "Post it to My World, or take it out of ClipVerse for your own project." else "Post it to My World. Saving or sharing outside ClipVerse is for Go Pro.", color = Muted)
                ExportChoice("\uD83C\uDF0D  Post to My World", true, onPost)
                ExportChoice((if (isPro) "" else "\uD83D\uDD12 ") + "\uD83D\uDCBE  Save to gallery", false, onSave)
                ExportChoice((if (isPro) "" else "\uD83D\uDD12 ") + "\uD83D\uDCE4  Share to another app", false, onShare)
                onGif?.let { ExportChoice((if (isPro) "" else "\uD83D\uDD12 ") + "\uD83C\uDF9E  Save as GIF", false, it) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text("Close") } }
    )
}

@Composable
private fun ExportChoice(label: String, main: Boolean, onClick: () -> Unit) {
    Text(
        label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (main) Accent else Color(0xFF26263A)).clickable(onClick = onClick).padding(14.dp)
    )
}
