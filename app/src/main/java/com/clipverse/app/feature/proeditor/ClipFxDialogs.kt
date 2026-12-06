package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun FxChip(label: String, on: Boolean, onClick: () -> Unit) = Text(
    label, color = Color.White, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Color(0xFF7C5CFF) else Color(0xFF34344A)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp)
)

@Composable
private fun FxLabel(text: String, hint: String? = null) {
    Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    if (hint != null) Text(hint, fontSize = 12.sp, color = Color(0xFF9A98B5))
}

/** Voice effects, noise reduction, speed curve and camera motion for one clip (and the voice-over effect). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClipFxDialog(
    clip: Clip,
    hasVoiceOver: Boolean,
    voiceOverFx: Int,
    onVoiceFx: (Int) -> Unit,
    onVoiceOverFx: (Int) -> Unit,
    onDenoise: () -> Unit,
    onCurve: (SpeedCurve?) -> Unit,
    onMotion: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Clip effects") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FxLabel("Voice effect (video sound)")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    voiceFxNames.forEachIndexed { i, n -> FxChip(n, clip.voiceFx == i) { onVoiceFx(i) } }
                }
                if (hasVoiceOver) {
                    FxLabel("Voice effect (voice-over)")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        voiceFxNames.forEachIndexed { i, n -> FxChip(n, voiceOverFx == i) { onVoiceOverFx(i) } }
                    }
                }
                FxLabel("Noise reduction", "Removes background hiss and rumble from the video sound. Heard in the exported video.")
                FxChip(if (clip.denoise) "On" else "Off", clip.denoise, onDenoise)
                FxLabel("Speed curve", "Cuts this clip into parts with different speeds.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FxChip("Normal", false) { onCurve(null) }
                    speedCurves.forEach { c -> FxChip(c.name, false) { onCurve(c) } }
                }
                FxLabel("Camera motion", "A slow zoom / pan over the clip. Seen in the exported video.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    motionNames.forEachIndexed { i, n -> FxChip(n, clip.motion == i) { onMotion(i) } }
                }
            }
        }
    )
}

/** Beat sync: choose how often the video is cut. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BeatSyncDialog(onApply: (every: Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Beat sync") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("The beat of your music is found on the phone and the video is cut on it.", fontSize = 13.sp)
                FxLabel("Cut on every...")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("beat" to 1, "2nd beat" to 2, "4th beat" to 4, "8th beat" to 8).forEach { (n, v) -> FxChip(n, false) { onApply(v) } }
                }
            }
        }
    )
}
