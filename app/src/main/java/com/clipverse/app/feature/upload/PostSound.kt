package com.clipverse.app.feature.upload

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.feature.editor.EditProject
import com.clipverse.app.feature.editor.EditorPlayback
import com.clipverse.app.feature.editor.EditorViewModel
import com.clipverse.app.feature.sounds.SoundSheet
import kotlinx.coroutines.delay

/** The line "Add sound" of the post page: the chosen song, how loud it and the video are, or what went wrong. */
@Composable
internal fun PostSound(vm: EditorViewModel, p: EditProject) {
    var pick by remember { mutableStateOf(false) }
    if (pick) SoundSheet({ s, _ -> pick = false; vm.useSound(s) }, { pick = false })
    val made = p.musicPath == null && p.soundBy.isNotBlank()                              // the song is already inside the video (made in the editor)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CvColors.SurfaceHigh)) {
        Row(Modifier.fillMaxWidth().clickable(enabled = !made && !vm.soundBusy) { pick = true }.padding(start = 13.dp, end = 5.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(CvColors.Gradient), contentAlignment = Alignment.Center) { Icon(Icons.Filled.MusicNote, null, tint = Color.White, modifier = Modifier.size(19.dp)) }
            Text(when { vm.soundBusy -> "Adding the sound..."; made -> p.soundBy; p.musicPath != null -> p.musicName; else -> "Add sound" }, color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 11.dp))
            when {
                vm.soundBusy -> CircularProgressIndicator(Modifier.padding(end = 10.dp).size(20.dp), color = CvColors.Pink, strokeWidth = 2.dp)
                made -> Unit
                p.musicPath != null -> Icon(Icons.Filled.Close, "Remove the sound", tint = CvColors.TextSecondary, modifier = Modifier.clip(CircleShape).clickable { vm.clearMusic() }.padding(11.dp).size(20.dp))
                else -> Icon(Icons.Filled.ChevronRight, null, tint = CvColors.TextSecondary, modifier = Modifier.padding(9.dp).size(24.dp))
            }
        }
        vm.soundError?.let { e ->
            Text(e, color = CvColors.Error, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 14.dp))
            Row(Modifier.padding(horizontal = 4.dp)) { TextButton({ vm.soundAgain() }) { Text("Try again", color = CvColors.Pink, fontWeight = FontWeight.Bold) }; TextButton({ vm.soundGiveUp() }) { Text("Post without it", color = CvColors.TextSecondary) } }
        }
        if (p.musicPath != null && p.soundId.isBlank() && !vm.soundBusy) Text("A famous song can make your video silent for others. The songs in \"Add sound\" are free to use.", color = CvColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp))
        if (p.musicPath != null && !vm.soundBusy) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp)) { Loud("Song", p.musicVolume) { vm.setMusicVolume(it) }; Loud("Video", p.videoVolume) { vm.setVideoVolume(it) } }
    }
}

@Composable
private fun Loud(name: String, v: Float, set: (Float) -> Unit) = Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(name, color = CvColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.width(48.dp))
    Slider(v.coerceIn(0f, 1f), set, Modifier.weight(1f).semantics { contentDescription = "$name volume" }, colors = SliderDefaults.colors(thumbColor = CvColors.Pink, activeTrackColor = CvColors.Pink, inactiveTrackColor = CvColors.Outline))
    Text("${(v.coerceIn(0f, 1f) * 100).toInt()}%", color = CvColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp).width(36.dp))
}

/** The video as people will see and hear it, with the song. */
@Composable
internal fun PostPreview(p: EditProject, onClose: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    com.clipverse.app.core.ui.WholeScreen()
    val ctx = LocalContext.current; val pb = remember { EditorPlayback(ctx) }; val now = androidx.compose.runtime.rememberUpdatedState(p)
    DisposableEffect(Unit) { onDispose { pb.release() } }
    LaunchedEffect(p.videoPath, p.musicPath) {
        pb.loadVideo(p.videoPath, p.segments.first().startMs); pb.loadMusic(p.musicPath); pb.loadVoice(p.voicePath); pb.applyLevels(p); pb.setPlaying(p, true)
        while (true) { delay(40); if (pb.playing && pb.tick(now.value)) pb.setPlaying(now.value, true) }      // at the end from the beginning again
    }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) { val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) pb.setPlaying(now.value, false) }; owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) } }
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(remember { MutableInteractionSource() }, null) { pb.setPlaying(now.value, !pb.playing) }) {
        AndroidView({ c -> androidx.media3.ui.PlayerView(c).apply { useController = false; player = pb.main; isClickable = false; setShutterBackgroundColor(android.graphics.Color.BLACK) } }, Modifier.fillMaxSize())
        if (!pb.playing) Box(Modifier.align(Alignment.Center).size(72.dp).clip(CircleShape).background(Color(0x88000000)), contentAlignment = Alignment.Center) { Icon(Icons.Filled.PlayArrow, "Play", tint = Color.White, modifier = Modifier.size(42.dp)) }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Close, "Close", tint = Color.White, modifier = Modifier.clip(CircleShape).background(Color(0x77000000)).clickable(onClick = onClose).padding(10.dp).size(24.dp)); Spacer(Modifier.width(10.dp)); Text("Preview", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        val line = if (p.musicPath != null) p.musicName else p.soundBy
        if (line.isNotBlank()) Text("♪ $line", color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(16.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x77000000)).padding(horizontal = 12.dp, vertical = 7.dp))
    }
}
