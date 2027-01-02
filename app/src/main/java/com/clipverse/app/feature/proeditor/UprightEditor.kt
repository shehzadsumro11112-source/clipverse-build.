@file:OptIn(ExperimentalFoundationApi::class)

package com.clipverse.app.feature.proeditor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoAwesomeMosaic
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.CenterFocusWeak
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.CropPortrait
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GifBox
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.StayCurrentLandscape
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Texture
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The upright editor: what stands around the timeline.
 * People come from other phone editors, so everything is where they look for it: close and export on top, the video, time + play + undo, the tracks,
 * and ONE bar at the bottom. A tool of the bar opens its own tools in the same place, with an arrow back. The signs, colours and names are ClipVerse's own.
 */

/** Close, the landscape layout, the quality and Export. */
@Composable
fun UprightTopBar(quality: String, onClose: () -> Unit, onSwitchLayout: () -> Unit, onQuality: () -> Unit, onExport: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Close, "Close editor", tint = Color.White, modifier = Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onClose).padding(9.dp))
        Icon(Icons.Filled.StayCurrentLandscape, "Landscape editor", tint = Color(0xFFC9C9D6), modifier = Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onSwitchLayout).padding(10.dp))
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.clip(RoundedCornerShape(8.dp)).background(Up.Tile).clickable(onClick = onQuality).padding(start = 11.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(quality, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            Icon(Icons.Filled.ArrowDropDown, null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(
            "Export", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Brush.horizontalGradient(listOf(Color(0xFF7C4DFF), Color(0xFF4F7CFF)))).clickable(onClick = onExport).padding(horizontal = 16.dp, vertical = 7.dp)
        )
        Spacer(Modifier.width(6.dp))
    }
}

/** Time | play | undo, redo, big picture. */
@Composable
fun UprightPlayRow(
    positionMs: () -> Long, totalMs: Long, isPlaying: Boolean, canUndo: Boolean, canRedo: Boolean, big: Boolean,
    onPlay: () -> Unit, onPlayLong: () -> Unit, onUndo: () -> Unit, onRedo: () -> Unit, onBig: () -> Unit
) {
    val now by remember(totalMs) { derivedStateOf { formatTime(positionMs()) } }          // changes once a second, not with every picture
    Row(Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            buildAnnotatedString { append(now); withStyle(SpanStyle(color = Up.Soft)) { append(" / ${formatTime(totalMs)}") } },
            color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f).padding(start = 4.dp)
        )
        Box(Modifier.size(46.dp).clip(CircleShape).combinedClickable(onClick = onPlay, onLongClick = onPlayLong), contentAlignment = Alignment.Center) {
            Icon(if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (isPlaying) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(32.dp))
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Small(Icons.AutoMirrored.Filled.Undo, "Undo", canUndo, onUndo)
            Small(Icons.AutoMirrored.Filled.Redo, "Redo", canRedo, onRedo)
            Small(if (big) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, if (big) "Small preview" else "Big preview", true, onBig)
        }
    }
}

@Composable
private fun Small(icon: ImageVector, name: String, on: Boolean, onClick: () -> Unit) =
    Icon(icon, name, tint = Color.White, modifier = Modifier.size(38.dp).clip(CircleShape).alpha(if (on) 1f else 0.35f).clickable(enabled = on, onClick = onClick).padding(8.dp))

/** What the bar at the bottom shows now. [back] null = the first level. */
class UprightTools(val key: String, val items: List<CtxItem>, val back: (() -> Unit)? = null)

/** The one bar at the bottom. It scrolls sideways; a deeper level slides in at the same place. */
@Composable
fun UprightToolbar(tools: UprightTools, modifier: Modifier = Modifier) {
    val last = remember { HashMap<String, UprightTools>() }                  // the level that slides out still needs its tools
    last[tools.key] = tools
    // very big letters would not fit under the signs
    val scale = LocalDensity.current.fontScale
    val words = (10.5f * minOf(scale, 1.15f) / scale).sp
    AnimatedContent(
        tools.key, modifier.fillMaxWidth().background(Up.Panel).navigationBarsPadding(), label = "tools",
        transitionSpec = {
            val deeper = if (last[targetState]?.back != null) 1 else -1
            (fadeIn(tween(160)) + slideInHorizontally(tween(180)) { it / 5 * deeper }) togetherWith (fadeOut(tween(90)) + slideOutHorizontally(tween(180)) { -it / 5 * deeper })
        }
    ) { k ->
        val t = if (k == tools.key) tools else last[k] ?: tools
        Row(Modifier.fillMaxWidth().height(66.dp), verticalAlignment = Alignment.CenterVertically) {
            if (t.back != null) Box(
                Modifier.padding(start = 6.dp).width(30.dp).height(48.dp).clip(RoundedCornerShape(8.dp)).background(Up.Tile).clickable(onClick = t.back),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.ChevronLeft, "Done", tint = Color.White, modifier = Modifier.size(24.dp)) }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
                t.items.forEach { i ->
                    val tint = if (i.danger) Color(0xFFFF7A85) else Color.White
                    Column(
                        Modifier.width(66.dp).height(60.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = i.onClick),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                    ) {
                        Icon(i.icon, null, tint = tint, modifier = Modifier.size(23.dp))
                        Spacer(Modifier.height(5.dp))
                        Text(i.label, color = if (i.danger) tint else Color(0xFFD9D9E4), fontSize = words, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ the levels of the bar

/** First level. */
fun uprightRoot(
    onEdit: () -> Unit, onPart: (String) -> Unit, onCaptions: () -> Unit, onFilters: () -> Unit, onAdjust: () -> Unit, onStickers: () -> Unit, onRatio: () -> Unit, onStock: () -> Unit, onMovie: () -> Unit, onMyFx: () -> Unit
): List<CtxItem> = listOf(
    CtxItem("Edit", Icons.Filled.ContentCut, onClick = onEdit),
    CtxItem("Audio", Icons.Filled.MusicNote) { onPart("audio") },
    CtxItem("Text", Icons.Filled.TextFields) { onPart("text") },
    CtxItem("Overlay", Icons.Filled.Layers) { onPart("overlay") },
    CtxItem("Effects", Icons.Filled.AutoAwesome) { onPart("effects") },
    CtxItem("Captions", Icons.Filled.ClosedCaption, onClick = onCaptions),
    CtxItem("My effects", Icons.Filled.CreateNewFolder, onClick = onMyFx),
    CtxItem("Movie", Icons.Filled.Movie, onClick = onMovie),
    CtxItem("Filters", Icons.Filled.FilterVintage, onClick = onFilters),
    CtxItem("Adjust", Icons.Filled.Tune, onClick = onAdjust),
    CtxItem("Stickers", Icons.Filled.EmojiEmotions, onClick = onStickers),
    CtxItem("Ratio", Icons.Filled.AspectRatio, onClick = onRatio),
    CtxItem("AI tools", Icons.Filled.AutoFixHigh) { onPart("ai") },
    CtxItem("Stock", Icons.Filled.VideoLibrary, onClick = onStock)
)

fun uprightAudio(a: EditorActions): List<CtxItem> = listOf(
    CtxItem("Music", Icons.Filled.LibraryMusic) { a.musicLibrary() },
    CtxItem("Sound FX", Icons.Filled.GraphicEq) { a.soundEffects() },
    CtxItem("Record", Icons.Filled.Mic) { a.voiceover() },
    CtxItem("Text to voice", Icons.Filled.RecordVoiceOver) { a.textToSpeech() },
    CtxItem("Extract", Icons.Filled.VideoLibrary) { a.extractAudio() },
    CtxItem("Beat sync", Icons.Filled.MusicNote) { a.beatSync() }
)

fun uprightText(a: EditorActions, onStyles: () -> Unit, onCaptions: () -> Unit, onStickers: () -> Unit): List<CtxItem> = listOf(
    CtxItem("Add text", Icons.Filled.TextFields) { a.addText(TextKind.TEXT) },
    CtxItem("Templates", Icons.Filled.AutoAwesomeMosaic, onClick = onStyles),
    CtxItem("Auto captions", Icons.Filled.ClosedCaption, onClick = onCaptions),
    CtxItem("Stickers", Icons.Filled.EmojiEmotions, onClick = onStickers)
)

fun uprightOverlay(a: EditorActions, onAdd: () -> Unit, onStickers: () -> Unit): List<CtxItem> = listOf(
    CtxItem("Add overlay", Icons.Filled.AddPhotoAlternate, onClick = onAdd),
    CtxItem("Stickers", Icons.Filled.EmojiEmotions, onClick = onStickers),
    CtxItem("Add text", Icons.Filled.TextFields) { a.addText(TextKind.TEXT) },
    CtxItem("Add GIF", Icons.Filled.GifBox) { a.gifSticker() },
    CtxItem("Search GIFs", Icons.Filled.Search) { a.gifSearch() }
)

fun uprightEffects(a: EditorActions, mirror: Boolean): List<CtxItem> = listOf(
    CtxItem("Video effects", Icons.Filled.AutoAwesome) { a.effects() },
    CtxItem("Transitions", Icons.Filled.SwapHoriz) { a.transitions() },
    CtxItem("Animations", Icons.Filled.Animation) { a.animations() },
    CtxItem("Templates", Icons.Filled.AutoAwesomeMosaic) { a.templates() },
    CtxItem("Retouch", Icons.Filled.Face) { a.retouch() },
    CtxItem("Mask", Icons.Filled.Texture) { a.mask() },
    CtxItem("Clip FX", Icons.Filled.GraphicEq) { a.clipFx() },
    CtxItem(if (mirror) "Mirror: on" else "Mirror", Icons.Filled.Flip) { a.toggleMirror() }
)

fun uprightAi(a: EditorActions, onCaptions: () -> Unit, onAutoCut: () -> Unit): List<CtxItem> = listOf(
    CtxItem("Auto captions", Icons.Filled.ClosedCaption, onClick = onCaptions),
    CtxItem("AutoCut", Icons.Filled.ContentCut, onClick = onAutoCut),
    CtxItem("Remove BG", Icons.Filled.PersonOff) { a.backgroundRemove() },
    CtxItem("Enhance", Icons.Filled.Brightness6) { a.autoEnhance() },
    CtxItem("Reframe", Icons.Filled.CropPortrait) { a.autoReframe() },
    CtxItem("Photo video", Icons.Filled.PhotoLibrary) { a.generateMedia() }
)

/** The tools of the chosen clip: what is used most stands first. */
fun uprightClip(clip: Clip, a: EditorActions, onFilters: () -> Unit, onReplace: () -> Unit, onLayer: () -> Unit): List<CtxItem> {
    val silent = clip.volume == 0f
    return listOf(
        CtxItem("Split", Icons.Filled.CallSplit) { a.split() },
        CtxItem("Speed", Icons.Filled.Speed) { a.speed() },
        CtxItem("Volume", Icons.Filled.VolumeUp) { a.volume() },
        CtxItem("Animations", Icons.Filled.Animation) { a.animations() },
        CtxItem("Effects", Icons.Filled.AutoAwesome) { a.effects() },
        CtxItem("Delete", Icons.Filled.Delete, danger = true) { a.delete() },
        CtxItem("Filters", Icons.Filled.FilterVintage, onClick = onFilters),
        CtxItem("Retouch", Icons.Filled.Face) { a.retouch() },
        CtxItem("Mask", Icons.Filled.Texture) { a.mask() },
        CtxItem("Move & zoom", Icons.Filled.OpenWith) { a.transform() },
        CtxItem("To overlay", Icons.Filled.Layers, onClick = onLayer),
        CtxItem("Replace", Icons.Filled.SwapHoriz, onClick = onReplace),
        CtxItem("Copy", Icons.Filled.ContentCopy) { a.duplicate() },
        CtxItem("Reverse", Icons.Filled.Replay) { a.reverse() },
        CtxItem("Freeze", Icons.Filled.PauseCircle) { a.freeze() },
        CtxItem(if (silent) "Unmute" else "Mute", if (silent) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff) { a.toggleMute() },
        CtxItem("Voice only", Icons.Filled.RecordVoiceOver) { a.isolateVoice() },
        CtxItem("Slow-mo", Icons.Filled.SlowMotionVideo) { a.slowmo() },
        CtxItem("Stabilize", Icons.Filled.CenterFocusWeak) { a.stabilize() },
        CtxItem("Clip FX", Icons.Filled.GraphicEq) { a.clipFx() },
        CtxItem("Exact trim", Icons.Filled.Transform) { a.trim() }
    )
}
