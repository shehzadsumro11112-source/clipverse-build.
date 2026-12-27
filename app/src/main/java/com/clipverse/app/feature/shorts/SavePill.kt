package com.clipverse.app.feature.shorts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.theme.CvColors
import kotlinx.coroutines.delay

/** How far "Save video" is; it lies over the page while the person goes on watching. */
@Composable
fun SavePill(modifier: Modifier = Modifier) {
    val s by VideoSaver.state.collectAsState(); val ctx = LocalContext.current
    var last by remember { mutableStateOf<VideoSaver.State>(VideoSaver.State.None) }; if (s !is VideoSaver.State.None) last = s
    LaunchedEffect(s is VideoSaver.State.Done, s is VideoSaver.State.Failed) { if (s is VideoSaver.State.Done) { delay(6000); VideoSaver.close() } else if (s is VideoSaver.State.Failed) { delay(9000); VideoSaver.close() } }
    AnimatedVisibility(s !is VideoSaver.State.None, modifier.statusBarsPadding().padding(top = 8.dp, start = 14.dp, end = 14.dp), enter = slideInVertically { -it * 2 }, exit = slideOutVertically { -it * 2 }) {
        Row(Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(50)).background(Color(0xF21E1730)).border(1.dp, CvColors.Outline, RoundedCornerShape(50)).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable fun word(t: String, go: () -> Unit) = Text(t, color = CvColors.Pink, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = go).padding(horizontal = 12.dp, vertical = 10.dp))
            when (val x = last) {
                is VideoSaver.State.Busy -> { CircularProgressIndicator({ x.percent / 100f }, Modifier.size(24.dp), color = CvColors.Pink, trackColor = CvColors.Outline, strokeWidth = 3.dp); Text("Saving video  ${x.percent}%", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp, end = 8.dp)); Close { VideoSaver.cancel() } }
                is VideoSaver.State.Done -> { Icon(Icons.Filled.CheckCircle, null, tint = Color(0xFF5BE49B), modifier = Modifier.size(24.dp)); Text("Saved to your gallery", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp, end = 2.dp)); word("Share") { ctx.startActivity(VideoSaver.shareIntent(x.uri)) }; Close { VideoSaver.close() } }
                is VideoSaver.State.Failed -> { Icon(Icons.Filled.ErrorOutline, null, tint = CvColors.Error, modifier = Modifier.size(24.dp)); Text(x.text, color = Color.White, fontSize = 13.5.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f, fill = false).padding(start = 10.dp, end = 2.dp)); word("Again") { VideoSaver.close(); VideoSaver.start(ctx, x.again, x.logo) }; Close { VideoSaver.close() } }
                else -> Spacer(Modifier.width(1.dp))
            }
        }
    }
}

@Composable
private fun Close(go: () -> Unit) = Icon(Icons.Filled.Close, "Close", tint = CvColors.TextSecondary, modifier = Modifier.clip(CircleShape).clickable(onClick = go).padding(9.dp).size(20.dp))
