package com.clipverse.app.feature.pro

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.clipverse.app.core.pro.ProAccess
import com.clipverse.app.core.pro.rememberIsPro
import com.clipverse.app.core.theme.CvColors

private class HubTool(val emoji: String, val label: String, val pro: Boolean, val soon: Boolean = false, val studio: StudioMode? = null)

private val FREE_TOOLS = listOf(
    HubTool("✂️", "Trim / Split", false),
    HubTool("🎞️", "720p Export", false),
    HubTool("🎙️", "Voiceover", false),
    HubTool("🎨", "Filters & Text", false),
    HubTool("🖼️", "Photo editor", false, studio = StudioMode.PHOTO),
    HubTool("📷", "Cover maker", false, studio = StudioMode.COVER)
)

private val PRO_TOOLS = listOf(
    HubTool("💬", "Auto Captions (Urdu)", true, soon = true),
    HubTool("🧑‍🎤", "Background Remove", true, soon = true),
    HubTool("✨", "Trending Templates", true),
    HubTool("📱", "Auto Reframe 9:16", true),
    HubTool("🎵", "Extract Audio", true),
    HubTool("🎬", "1080p / 4K Export", true),
    HubTool("💧", "No Watermark", true),
    HubTool("🪄", "Retouch", true, studio = StudioMode.RETOUCH),
    HubTool("✂️", "AutoCut", true, soon = true),
    HubTool("🤖", "AI generator", true, soon = true)
)

/**
 * Go Pro studio: New video (opens the Pro Editor), My World, LIVE, and the full list of editor tools with their locks.
 */
@Composable
fun ProHubScreen(onBack: () -> Unit, onNewVideo: () -> Unit, onMyWorld: () -> Unit, onLive: () -> Unit) {
    val ctx = LocalContext.current
    val pro = rememberIsPro()
    var paywall by remember { mutableStateOf(false) }
    var studio by remember { mutableStateOf<StudioMode?>(null) }

    Column(Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding()) {
        // fixed top bar
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(CvColors.SurfaceHigh).clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) { Text("←", color = CvColors.TextPrimary, fontSize = 18.sp) }
            Spacer(Modifier.size(12.dp))
            Text("Editor & Go Pro", color = CvColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(CvColors.Gradient).clickable { paywall = true }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) { Text("👑 Go Pro", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (ProAccess.FREE_TRIAL_FOR_ALL) {
                Text(
                    "🎁 Free trial is ON: every Pro tool below is unlocked for you.",
                    color = Color(0xFF5CFF8A), fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                )
            }
            // three big cards
            Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigCard("➕", "New video", "Open the Editor", Modifier.weight(1f), true, onNewVideo)
                BigCard("🌍", "My World", "Short videos feed", Modifier.weight(1f), false, onMyWorld)
                BigCard("🔴", "LIVE", "Watch lives", Modifier.weight(1f), false, onLive)
            }

            Text("Free tools", color = CvColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("Free = trim/split, 720p export, with ClipVerse watermark.", color = CvColors.TextSecondary, fontSize = 12.sp)
            ToolGrid(FREE_TOOLS, pro) { t -> if (t.studio != null) studio = t.studio else onNewVideo() }

            Text("Go Pro tools", color = CvColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                if (pro) "Unlocked for you right now." else "Locked. Tap a tool to see Go Pro.",
                color = CvColors.TextSecondary, fontSize = 12.sp
            )
            ToolGrid(PRO_TOOLS, pro) { t ->
                when {
                    !pro -> { Toast.makeText(ctx, "Go Pro required", Toast.LENGTH_SHORT).show(); paywall = true }
                    t.soon -> Toast.makeText(ctx, "${t.label} is coming soon", Toast.LENGTH_SHORT).show()
                    t.studio != null -> studio = t.studio
                    else -> onNewVideo()
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    studio?.let { m ->
        Dialog(onDismissRequest = { studio = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            PhotoStudioScreen(m, pro, onNeedPro = { paywall = true }, onClose = { studio = null })
        }
    }
    if (paywall) {
        Dialog(onDismissRequest = { paywall = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            PaywallScreen(onClose = { paywall = false })
        }
    }
}

@Composable
private fun BigCard(emoji: String, title: String, sub: String, modifier: Modifier, highlighted: Boolean, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(20.dp))
            .background(if (highlighted) CvColors.Gradient else androidx.compose.ui.graphics.SolidColor(CvColors.Surface))
            .clickable(onClick = onClick).padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(emoji, fontSize = 28.sp)
        Column {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(sub, color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
        }
    }
}

@Composable
private fun ToolGrid(tools: List<HubTool>, pro: Boolean, onTap: (HubTool) -> Unit) {
    tools.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { t ->
                val locked = t.pro && !pro
                Column(Modifier.weight(1f).clickable { onTap(t) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(CvColors.Surface)
                            .then(if (t.pro) Modifier.border(BorderStroke(1.dp, Color(0xFFFFC83D).copy(alpha = if (locked) 0.9f else 0.4f)), RoundedCornerShape(18.dp)) else Modifier),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(t.emoji, fontSize = 28.sp)
                        if (t.pro) {
                            Text(
                                if (locked) "🔒" else "🔓",
                                fontSize = 13.sp, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                            )
                        }
                    }
                    Text(
                        t.label, color = CvColors.TextPrimary, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 2,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    if (t.soon) Text("Soon", color = CvColors.TextSecondary, fontSize = 10.sp)
                }
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
