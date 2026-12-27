package com.clipverse.app.feature.pro

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.clipverse.app.core.pro.rememberIsPro

// ---- light "Edit" home (follows the design image)
private val HubBg = Color(0xFFF7F5FF)
private val HubInk = Color(0xFF14102B)
private val HubMuted = Color(0xFF6B6784)
private val HubPurple = Color(0xFF6A38F0)
private val HubTile = Color(0xFFDCCFFF)
private val HubCard = Color(0xFFEFEBFA)
private val HubGradient = Brush.linearGradient(listOf(Color(0xFF6A38F0), Color(0xFF9B3FE8), Color(0xFFD65BC2)))

private class HubTool(
    val icon: ImageVector, val label: String, val pro: Boolean,
    val soon: Boolean = false, val studio: StudioMode? = null, val sub: String? = null, val live: Boolean = false, val ailab: Boolean = false
)

// the 8 tools of the design, in the same order
private val HOME_TOOLS = listOf(
    HubTool(Icons.Filled.ContentCut, "AutoCut", true),
    HubTool(Icons.Filled.AutoFixHigh, "Retouch", true, studio = StudioMode.RETOUCH),
    HubTool(Icons.Filled.AutoAwesome, "AI generator", false, ailab = true),
    HubTool(Icons.Filled.ClosedCaption, "Auto captions", true, sub = "Urdu, English and more"),
    HubTool(Icons.Filled.Image, "Photo editor", false, studio = StudioMode.PHOTO),
    HubTool(Icons.Filled.Crop, "Cover maker", false, studio = StudioMode.COVER),
    HubTool(Icons.Filled.GraphicEq, "Extract Audio", true)
)

// shown under "All tools" / "See all"
private val MORE_TOOLS = listOf(
    HubTool(Icons.Filled.ContentCut, "Trim / Split", false),
    HubTool(Icons.Filled.Videocam, "720p Export", false),
    HubTool(Icons.Filled.GraphicEq, "Voiceover", false),
    HubTool(Icons.Filled.Edit, "Filters & Text", false),
    HubTool(Icons.Filled.AutoAwesome, "Trending Templates", true),
    HubTool(Icons.Filled.Crop, "Auto Reframe 9:16", true),
    HubTool(Icons.Filled.Image, "Background Remove", true),
    HubTool(Icons.Filled.PlayArrow, "1080p / 4K Export", true),
    HubTool(Icons.Filled.Layers, "No Watermark", true),
    HubTool(Icons.Filled.Videocam, "LIVE", false, live = true)
)

/** "Edit" home: New video, Prime Live Beta (Live), Edit photo, the tools grid, projects and the Edit / My World / Templates / AI Lab / Me bar. */
@Composable
fun ProHubScreen(onBack: () -> Unit, onNewVideo: () -> Unit, onMyWorld: () -> Unit, onLive: () -> Unit, onWish: () -> Unit = {}, onStyle: () -> Unit = {}, onCamera: (com.clipverse.app.feature.glam.GlamSheet) -> Unit = {}, onOpenProject: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    var projectsVersion by remember { mutableStateOf(0) }
    val projects = rememberProjects(projectsVersion)
    val pro = rememberIsPro()
    var paywall by remember { mutableStateOf(false) }
    var studio by remember { mutableStateOf<StudioMode?>(null) }
    var showAll by remember { mutableStateOf(false) }
    var templates by remember { mutableStateOf(false) }
    var aiLab by remember { mutableStateOf(false) }

    fun soon(name: String) = Toast.makeText(ctx, "$name is coming soon", Toast.LENGTH_SHORT).show()
    fun needPro() { Toast.makeText(ctx, "Go Pro required", Toast.LENGTH_SHORT).show(); paywall = true }

    fun tap(t: HubTool) {
        when {
            t.live -> onLive()
            t.ailab -> aiLab = true
            t.label == "Trending Templates" && pro -> templates = true
            t.pro && !pro -> needPro()
            t.label.startsWith("Auto captions") -> { com.clipverse.app.core.pro.PendingAuto.action = "captions"; onNewVideo() }
            t.label == "AutoCut" -> { com.clipverse.app.core.pro.PendingAuto.action = "autocut"; onNewVideo() }
            t.label == "Background Remove" -> { com.clipverse.app.core.pro.PendingAuto.action = "bgremove"; onNewVideo() }
            t.soon -> soon(t.label)
            t.studio != null -> studio = t.studio
            else -> onNewVideo()
        }
    }

    Column(Modifier.fillMaxSize().background(HubBg).statusBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            // header
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(HubCard).clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) { Text("←", color = HubInk, fontSize = 18.sp) }
                Spacer(Modifier.size(10.dp))
                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(28.dp).rotate(45f).clip(RoundedCornerShape(8.dp)).background(HubGradient))
                    Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.size(8.dp))
                Text("ClipVerse", color = HubInk, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(HubGradient).clickable { paywall = true }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) { Text("👑 Go Pro", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
            }

            com.clipverse.app.studio.StudioCard(Modifier.padding(bottom = 12.dp))

            // three big cards
            Row(Modifier.fillMaxWidth().height(190.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // New video
                Column(
                    Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(24.dp)).background(HubGradient)
                        .clickable(onClick = onNewVideo).padding(12.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.28f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    Column {
                        Text("New video", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text("Create from scratch", color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, maxLines = 1)
                    }
                }
                // Prime Live Beta (opens Live)
                Column(
                    Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(24.dp))
                        .background(Brush.verticalGradient(listOf(Color(0xFF2A1748), Color(0xFF1B1830))))
                        .clickable(onClick = onLive).padding(10.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFFF3B5C)).padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(Color.White))
                            Spacer(Modifier.width(4.dp))
                            Text("LIVE", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        Box(
                            Modifier.size(52.dp).clip(RoundedCornerShape(16.dp))
                                .background(Brush.linearGradient(listOf(Color(0xFF8B5CFF), Color(0xFFE040A0)))),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Filled.Sensors, null, tint = Color.White, modifier = Modifier.size(30.dp)) }
                    }
                    Column {
                        Text("Prime Live", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "BETA", color = Color(0xFF1B1830), fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                                modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xFFFFC83D)).padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("Go live", color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
                // Edit photo
                Column(
                    Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(24.dp)).background(HubTile)
                        .clickable { studio = StudioMode.PHOTO }.padding(12.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Landscape, null, tint = HubPurple, modifier = Modifier.size(28.dp))
                    }
                    Column {
                        Text("Edit photo", color = HubInk, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text("Enhance & retouch", color = HubMuted, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }

            com.clipverse.app.feature.home.CreateRow(onWish, onStyle, onCamera, Modifier.padding(top = 14.dp), side = 0.dp)

            // saved projects right under the big cards (CapCut style): tap = open in the editor, ✕ = remove
            ProjectsStrip(projects, onOpen = onOpenProject, onRemoved = { projectsVersion++ }, ink = HubInk, muted = HubMuted, compact = true)

            // tools
            Row(Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Tools", color = HubInk, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("See all", color = HubPurple, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { showAll = !showAll })
            }
            val first = HOME_TOOLS + HubTool(Icons.Filled.GridView, "All tools", false)
            first.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { t ->
                        ToolTile(t, locked = t.pro && !pro, modifier = Modifier.weight(1f)) {
                            if (t.label == "All tools") showAll = !showAll else tap(t)
                        }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }

            if (showAll) {
                Text("All tools", color = HubInk, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
                MORE_TOOLS.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { t -> ToolTile(t, locked = t.pro && !pro, modifier = Modifier.weight(1f)) { tap(t) } }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (pro) Text("Free trial is ON: every Go Pro tool is unlocked for you.", color = HubMuted, fontSize = 12.sp)
            }

            // projects (CapCut style): every edit is saved by itself; tap = open where you left it, ✕ = remove
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Projects (${projects.size})", color = HubInk, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                RestoreBackupButton { projectsVersion++ }
            }
            ProjectsStrip(projects, onOpen = onOpenProject, onRemoved = { projectsVersion++ }, ink = HubInk, muted = HubMuted, compact = false)
            Spacer(Modifier.height(20.dp))
        }

        // bottom bar
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(30.dp)).background(Color.White).padding(6.dp)
        ) {
            NavItem(Icons.Filled.Edit, "Edit", true, Modifier.weight(1f)) {}
            NavItem(Icons.Filled.Public, "My World", false, Modifier.weight(1f)) { onMyWorld() }
            NavItem(Icons.Filled.Layers, "Templates", false, Modifier.weight(1f)) { templates = true }
            NavItem(Icons.Filled.AutoAwesome, "AI Lab", false, Modifier.weight(1f)) { aiLab = true }
            NavItem(Icons.Filled.Person, "Me", false, Modifier.weight(1f)) { onBack() }
        }
    }

    if (aiLab) {
        Dialog(onDismissRequest = { aiLab = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            com.clipverse.app.core.ui.WholeScreen()
            AiLabScreen(
                isPro = pro,
                onNeedPro = { paywall = true },
                onOpenInEditor = { aiLab = false; onNewVideo() },
                onClose = { aiLab = false }
            )
        }
    }
    if (templates) {
        Dialog(onDismissRequest = { templates = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            com.clipverse.app.core.ui.WholeScreen()
            TemplatesScreen(
                isPro = pro,
                onPick = { t -> com.clipverse.app.core.pro.PendingTemplate.template = t; templates = false; onNewVideo() },
                onNeedPro = { Toast.makeText(ctx, "Go Pro required", Toast.LENGTH_SHORT).show(); paywall = true },
                onEdit = { templates = false },
                onMe = { templates = false; onBack() },
                onSoon = { if (it == "AI Lab") { templates = false; aiLab = true } else soon(it) }
            )
        }
    }
    studio?.let { m ->
        Dialog(onDismissRequest = { studio = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            com.clipverse.app.core.ui.WholeScreen()
            PhotoStudioScreen(m, pro, onNeedPro = { paywall = true }, onClose = { studio = null })
        }
    }
    if (paywall) {
        Dialog(onDismissRequest = { paywall = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            com.clipverse.app.core.ui.WholeScreen()
            PaywallScreen(onClose = { paywall = false })
        }
    }
}

@Composable
private fun ToolTile(t: HubTool, locked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(18.dp)).background(HubTile), contentAlignment = Alignment.Center) {
            Icon(t.icon, null, tint = HubPurple, modifier = Modifier.size(32.dp))
            if (locked) Text("🔒", fontSize = 12.sp, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp))
        }
        Text(
            t.label, color = HubInk, fontSize = 12.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
            maxLines = 2, modifier = Modifier.padding(top = 6.dp)
        )
        if (t.sub != null) Text(t.sub, color = HubMuted, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1)
        else if (t.soon) Text("Soon", color = HubMuted, fontSize = 10.sp)
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(22.dp)).background(if (selected) HubTile.copy(alpha = 0.6f) else Color.Transparent)
            .clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, tint = if (selected) HubPurple else HubMuted, modifier = Modifier.size(26.dp))
        Text(label, color = if (selected) HubPurple else HubMuted, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1, softWrap = false)
    }
}
