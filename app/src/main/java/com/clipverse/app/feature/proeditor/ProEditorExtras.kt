package com.clipverse.app.feature.proeditor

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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropSheet(current: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Panel, contentColor = Color.White) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
            Text("The picture is cut from the centre.", color = Muted, fontSize = 12.sp)
        }
    }
}

/** 15 Trending Templates. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplatesSheet(onPick: (EditorTemplate) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Panel, contentColor = Color.White) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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

/** After export: post to My World (Shorts feed / Home) or keep it only in the gallery. */
@Composable
fun PostToMyWorldDialog(onPost: () -> Unit, onSaveOnly: () -> Unit) {
    AlertDialog(
        onDismissRequest = {}, containerColor = Panel, titleContentColor = Color.White, textContentColor = Color.White,
        title = { Text("Post to My World?") },
        text = { Text("Your video is ready. Post it now, or just save it to your phone.", color = Muted) },
        confirmButton = { TextButton(onClick = onPost) { Text("Yes, post", color = Accent, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onSaveOnly) { Text("Save only") } }
    )
}
