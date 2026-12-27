package com.clipverse.app.feature.pro

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.feature.proeditor.EditorTemplate
import com.clipverse.app.feature.proeditor.editorTemplates

private val TBg = Color(0xFFF7F5FF)
private val TInk = Color(0xFF14102B)
private val TMuted = Color(0xFF6B6784)
private val TPurple = Color(0xFF5B3FE0)
private val TTile = Color(0xFFDCCFFF)

private val cardColors = listOf(
    listOf(Color(0xFF3F2B96), Color(0xFF8E5BEA)), listOf(Color(0xFFB4376B), Color(0xFFF08A5D)),
    listOf(Color(0xFF0F5C7A), Color(0xFF3DC6C0)), listOf(Color(0xFF2B2B3A), Color(0xFF6A38F0)),
    listOf(Color(0xFFC96A1B), Color(0xFFF6C453)), listOf(Color(0xFF1B6E4B), Color(0xFF7BD389))
)

/** Templates page: search, tabs, 2-column cards. Tap one -> choose a video -> the editor opens with the template applied. */
@Composable
fun TemplatesScreen(isPro: Boolean, onPick: (EditorTemplate) -> Unit, onNeedPro: () -> Unit, onEdit: () -> Unit, onMe: () -> Unit, onSoon: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("For You") }
    var sorted by remember { mutableStateOf(false) }
    val tabs = listOf("Following", "For You", "Go Pro", "Daily Life", "Selfie")

    var list = editorTemplates.filter { t ->
        (query.isBlank() || t.name.contains(query, ignoreCase = true)) && when (tab) {
            "Following" -> false
            "For You", "Go Pro" -> true
            else -> t.category == tab
        }
    }
    if (sorted) list = list.sortedBy { it.name }

    Column(Modifier.fillMaxSize().background(TBg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFFF1EEFB))
                    .border(1.5.dp, TPurple.copy(alpha = 0.6f), RoundedCornerShape(14.dp)).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Search, null, tint = TMuted, modifier = Modifier.size(24.dp))
                Spacer(Modifier.size(8.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search templates", color = TMuted, fontSize = 16.sp)
                    BasicTextField(value = query, onValueChange = { query = it.take(30) }, singleLine = true, textStyle = TextStyle(color = TInk, fontSize = 16.sp), modifier = Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.size(10.dp))
            Box(
                Modifier.size(50.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFFF1EEFB)).border(1.dp, TPurple.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                    .clickable { sorted = !sorted },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.SwapVert, "Sort A-Z", tint = if (sorted) TPurple else TMuted, modifier = Modifier.size(24.dp)) }
        }

        Row(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFFD9D6E4))
                .horizontalScroll(rememberScrollState()).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            tabs.forEach { t ->
                val sel = t == tab
                Column(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(if (sel) Color.White else Color.Transparent)
                        .clickable { tab = t }.padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(if (t == "Go Pro") "$t 👑" else t, color = if (sel) TPurple else TInk, fontSize = 15.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false)
                    Box(Modifier.padding(top = 3.dp).width(28.dp).height(2.dp).background(if (sel) TPurple else Color.Transparent))
                }
            }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (list.isEmpty()) {
                Text(
                    if (tab == "Following") "Templates from creators you follow will appear here soon." else "No templates found.",
                    color = TMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 40.dp)
                )
            }
            list.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEach { t ->
                        val i = editorTemplates.indexOf(t)
                        Column(Modifier.weight(1f).clickable { if (isPro) onPick(t) else onNeedPro() }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(22.dp))
                                    .background(Brush.linearGradient(cardColors[i.coerceAtLeast(0) % cardColors.size])),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(t.emoji, fontSize = 64.sp)
                                Text(
                                    t.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp)
                                )
                                Text(
                                    if (isPro) "Tap to use" else "\uD83D\uDD12 Go Pro", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).clip(RoundedCornerShape(8.dp)).background(TPurple).padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                            Text(t.name, color = TInk, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
                            Text("@clipverse", color = TMuted, fontSize = 13.sp)
                        }
                    }
                    repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp).clip(RoundedCornerShape(30.dp)).background(Color.White).padding(6.dp)) {
            TNav(Icons.Filled.Edit, "Edit", false, Modifier.weight(1f), onEdit)
            TNav(Icons.Filled.GridView, "Templates", true, Modifier.weight(1f)) {}
            TNav(Icons.Filled.AutoAwesome, "AI Lab", false, Modifier.weight(1f)) { onSoon("AI Lab") }
            TNav(Icons.Filled.FolderOpen, "Library", false, Modifier.weight(1f)) { onSoon("Library") }
            TNav(Icons.Filled.Person, "Me", false, Modifier.weight(1f), onMe)
        }
    }
}

@Composable
private fun TNav(icon: ImageVector, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(22.dp)).background(if (selected) TTile.copy(alpha = 0.6f) else Color.Transparent).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, tint = if (selected) TPurple else TMuted, modifier = Modifier.size(26.dp))
        Text(label, color = if (selected) TPurple else TMuted, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1, softWrap = false)
    }
}
