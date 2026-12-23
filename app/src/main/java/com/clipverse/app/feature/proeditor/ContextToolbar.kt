@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.CenterFocusWeak
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Bar = Color(0xFF16161F)
private val Violet = Color(0xFF7C5CFF)
private val Danger = Color(0xFFFF6B6B)

/** One button of the context toolbar. */
data class CtxItem(val label: String, val icon: ImageVector, val danger: Boolean = false, val onClick: () -> Unit)

/**
 * Bottom toolbar that replaces the main tabs while a clip or a text is selected (like CapCut).
 * The round check button on the left deselects and brings the main tabs back.
 */
@Composable
fun ContextToolbar(items: List<CtxItem>, onDone: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Bar).padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Violet).clickable(onClick = onDone),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.Check, "Done", tint = Color.White, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(6.dp))
            val scroll = rememberScrollState()
            Box(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                items.forEach { item ->
                    val tint = if (item.danger) Danger else Color.White
                    Column(
                        Modifier.width(72.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = item.onClick).padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(item.icon, item.label, tint = tint, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.height(4.dp))
                        Text(item.label, color = tint, fontSize = 11.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
            // more buttons are hidden to the right: show an arrow so they are easy to find (swipe the bar)
            if (scroll.canScrollForward) {
                Box(
                    Modifier.align(Alignment.CenterEnd).size(28.dp).clip(CircleShape).background(Violet.copy(alpha = 0.9f)),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Filled.ChevronRight, "More", tint = Color.White, modifier = Modifier.size(20.dp)) }
            }
            }
        }
    }
}

/** Buttons shown while a video clip is selected. */
fun clipToolbarItems(clip: Clip, a: EditorActions): List<CtxItem> = listOf(
    CtxItem("Split", Icons.Filled.CallSplit) { a.split() },
    CtxItem("Animations", Icons.Filled.Animation) { a.animations() },
    CtxItem("Effects", Icons.Filled.AutoAwesome) { a.effects() },
    CtxItem("Mask", Icons.Filled.Crop) { a.mask() },
    CtxItem("Retouch", Icons.Filled.Face) { a.retouch() },
    CtxItem("Trim", Icons.Filled.ContentCut) { a.trim() },
    CtxItem("Freeze", Icons.Filled.PauseCircle) { a.freeze() },
    CtxItem("Speed", Icons.Filled.Speed) { a.speed() },
    CtxItem("Stabilize", Icons.Filled.CenterFocusWeak) { a.stabilize() },
    CtxItem("Slow-mo", Icons.Filled.SlowMotionVideo) { a.slowmo() },
    CtxItem("Voice only", Icons.Filled.RecordVoiceOver) { a.isolateVoice() },
    CtxItem("Clip FX", Icons.Filled.GraphicEq) { a.clipFx() },
    CtxItem("Volume", Icons.Filled.VolumeUp) { a.volume() },
    CtxItem(if (clip.volume == 0f) "Unmute" else "Mute", if (clip.volume == 0f) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff) { a.toggleMute() },
    CtxItem("Transform", Icons.Filled.Transform) { a.transform() },
    CtxItem("Crop", Icons.Filled.Crop) { a.crop() },
    CtxItem("Rotate", Icons.Filled.RotateRight) { a.rotate() },
    CtxItem("Duplicate", Icons.Filled.ContentCopy) { a.duplicate() },
    CtxItem("Delete", Icons.Filled.Delete, danger = true) { a.delete() }
)

/** Buttons shown while a text / caption / sticker is selected. */
fun textToolbarItems(
    onEdit: () -> Unit, onStyle: () -> Unit, onDuplicate: () -> Unit, onDelete: () -> Unit, onAnim: (() -> Unit)? = null,
    onTrack: (() -> Unit)? = null, onUntrack: (() -> Unit)? = null
): List<CtxItem> = listOfNotNull(
    CtxItem("Edit", Icons.Filled.Edit) { onEdit() },
    CtxItem("Style", Icons.Filled.Palette) { onStyle() },
    onAnim?.let { f -> CtxItem("Animation", Icons.Filled.Animation) { f() } },
    onTrack?.let { f -> CtxItem("Tracking", Icons.Filled.GpsFixed) { f() } },
    onUntrack?.let { f -> CtxItem("Stop tracking", Icons.Filled.GpsOff) { f() } },
    CtxItem("Duplicate", Icons.Filled.ContentCopy) { onDuplicate() },
    CtxItem("Delete", Icons.Filled.Delete, danger = true) { onDelete() }
)

/** Time + Play/Pause in the middle + Undo / Redo, between the preview and the timeline. */
@Composable
fun PlaybackRow(
    positionMs: () -> Long, totalMs: Long, isPlaying: Boolean, canUndo: Boolean, canRedo: Boolean,
    onPlay: () -> Unit, onUndo: () -> Unit, onRedo: () -> Unit, modifier: Modifier = Modifier,
    onPrev: (() -> Unit)? = null, onNext: (() -> Unit)? = null,
    compact: Boolean = false,     // landscape: time on the left, "100%" on the right (undo / redo are in the top bar)
    fullscreen: Boolean = false, onFullscreen: (() -> Unit)? = null,     // landscape: big preview on / off
    onPlayLong: (() -> Unit)? = null      // long press on Play: the player report (for finding a dead Play button)
) {
    // the text only changes once a second, so the row does not recompose on every video frame
    val label by remember(totalMs) { derivedStateOf { "${formatTime(positionMs())} / ${formatTime(totalMs)}" } }
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (compact) 2.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (compact) Text(label, color = Color(0xFFE0E0EE), fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, softWrap = false)
        else Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.AutoMirrored.Filled.Undo, "Undo", tint = Color(0xFFCFCFE2),
                modifier = Modifier.size(34.dp).alpha(if (canUndo) 1f else 0.3f).clickable(enabled = canUndo, onClick = onUndo).padding(5.dp)
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.AutoMirrored.Filled.Redo, "Redo", tint = Color(0xFFCFCFE2),
                modifier = Modifier.size(34.dp).alpha(if (canRedo) 1f else 0.3f).clickable(enabled = canRedo, onClick = onRedo).padding(5.dp)
            )
        }
        if (onPrev != null) {
            Icon(
                Icons.Filled.SkipPrevious, "Previous clip", tint = Color(0xFFCFCFE2),
                modifier = Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onPrev).padding(6.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Box(
            Modifier.size(if (compact) 36.dp else 48.dp).clip(CircleShape)
                .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF7C4DFF), Color(0xFF4F7CFF))))
                .then(if (onPlayLong != null) Modifier.combinedClickable(onClick = onPlay, onLongClick = onPlayLong) else Modifier.clickable(onClick = onPlay)),
            contentAlignment = Alignment.Center
        ) {
            Icon(if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (isPlaying) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(28.dp))
        }
        if (onNext != null) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Filled.SkipNext, "Next clip", tint = Color(0xFFCFCFE2),
                modifier = Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onNext).padding(6.dp)
            )
        }
        if (compact) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text("100%", color = Color(0xFFE0E0EE), fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1, softWrap = false)
            if (onFullscreen != null) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    if (fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, if (fullscreen) "Small preview" else "Big preview",
                    tint = Color(0xFFCFCFE2),
                    modifier = Modifier.size(34.dp).clip(CircleShape).clickable(onClick = onFullscreen).padding(5.dp)
                )
            }
        } else Text(
            label, color = Color(0xFFE0E0EE), fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.weight(1f), maxLines = 1, softWrap = false
        )
    }
}

/** Buttons shown while an overlay video is selected (the bar scrolls sideways). */
fun overlayToolbarItems(
    overlay: OverlayClip, onSplit: () -> Unit, onAdjust: () -> Unit, onSpeed: () -> Unit, onMask: () -> Unit,
    onChroma: () -> Unit, onAnim: () -> Unit, onKeyframe: () -> Unit, onRotate: () -> Unit, onFlip: () -> Unit,
    onMute: () -> Unit, onReplace: () -> Unit, onDuplicate: () -> Unit, onReset: () -> Unit, onDelete: () -> Unit,
    onExtractAudio: () -> Unit = {},
    onBlend: () -> Unit = {}
): List<CtxItem> = listOf(
    CtxItem("Split", Icons.Filled.CallSplit) { onSplit() },
    CtxItem("Blend", Icons.Filled.Palette) { onBlend() },
    CtxItem("Adjust", Icons.Filled.Tune) { onAdjust() },
    CtxItem("Speed", Icons.Filled.Speed) { onSpeed() },
    CtxItem("Mask", Icons.Filled.Crop) { onMask() },
    CtxItem("Chroma key", Icons.Filled.Colorize) { onChroma() },
    CtxItem("Animation", Icons.Filled.Animation) { onAnim() },
    CtxItem("Keyframe", if (overlay.keyframes.isEmpty()) Icons.Filled.StarBorder else Icons.Filled.Star) { onKeyframe() },
    CtxItem("Rotate", Icons.Filled.RotateRight) { onRotate() },
    CtxItem("Flip", Icons.Filled.Flip) { onFlip() },
    CtxItem(if (overlay.volume == 0f) "Unmute" else "Mute", if (overlay.volume == 0f) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff) { onMute() },
    CtxItem("Extract audio", Icons.Filled.GraphicEq) { onExtractAudio() },
    CtxItem("Replace", Icons.Filled.SwapHoriz) { onReplace() },
    CtxItem("Duplicate", Icons.Filled.ContentCopy) { onDuplicate() },
    CtxItem("Reset", Icons.Filled.CenterFocusStrong) { onReset() },
    CtxItem("Delete", Icons.Filled.Delete, danger = true) { onDelete() }
)

/** Buttons shown while the background music bar is selected. */
fun audioToolbarItems(
    onVolume: () -> Unit, onFade: () -> Unit, onCutStart: () -> Unit, onCutEnd: () -> Unit, onReplace: () -> Unit, onDelete: () -> Unit,
    onVocals: () -> Unit = {}, onRemoveVocals: () -> Unit = {}
): List<CtxItem> = listOf(
    CtxItem("Volume", Icons.Filled.VolumeUp) { onVolume() },
    CtxItem("Fade", Icons.Filled.Tune) { onFade() },
    CtxItem("Vocals only", Icons.Filled.RecordVoiceOver) { onVocals() },
    CtxItem("Remove vocals", Icons.Filled.MicOff) { onRemoveVocals() },
    CtxItem("Cut start", Icons.Filled.ContentCut) { onCutStart() },
    CtxItem("Cut end", Icons.Filled.ContentCut) { onCutEnd() },
    CtxItem("Replace", Icons.Filled.SwapHoriz) { onReplace() },
    CtxItem("Delete", Icons.Filled.Delete, danger = true) { onDelete() }
)

/** Buttons shown while a picture overlay is selected. */
fun imageToolbarItems(
    onSplit: () -> Unit, onAdjust: () -> Unit, onRotate: () -> Unit, onFlip: () -> Unit,
    onReplace: () -> Unit, onDuplicate: () -> Unit, onReset: () -> Unit, onDelete: () -> Unit,
    onBlend: () -> Unit = {}
): List<CtxItem> = listOf(
    CtxItem("Split", Icons.Filled.CallSplit) { onSplit() },
    CtxItem("Blend", Icons.Filled.Palette) { onBlend() },
    CtxItem("Opacity", Icons.Filled.Tune) { onAdjust() },
    CtxItem("Mask", Icons.Filled.Crop) { onAdjust() },
    CtxItem("Rotate", Icons.Filled.RotateRight) { onRotate() },
    CtxItem("Flip", Icons.Filled.Flip) { onFlip() },
    CtxItem("Replace", Icons.Filled.SwapHoriz) { onReplace() },
    CtxItem("Duplicate", Icons.Filled.ContentCopy) { onDuplicate() },
    CtxItem("Reset", Icons.Filled.CenterFocusStrong) { onReset() },
    CtxItem("Delete", Icons.Filled.Delete, danger = true) { onDelete() }
)
