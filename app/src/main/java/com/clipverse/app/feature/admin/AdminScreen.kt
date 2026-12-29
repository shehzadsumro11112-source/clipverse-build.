package com.clipverse.app.feature.admin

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.data.model.ShortVideo
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private fun fmt(n: Long?): String = if (n == null) "-" else String.format(Locale.US, "%,d", n)

internal fun ago(ms: Long): String {
    if (ms <= 0) return ""
    val s = ((System.currentTimeMillis() - ms) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60} min ago"
        s < 86400 -> "${s / 3600} h ago"
        s < 86400L * 30 -> "${s / 86400} d ago"
        else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms))
    }
}

private fun countryName(code: String): String {
    if (code.length != 2 || code == "??") return "Unknown"
    val name = Locale("", code).getDisplayCountry(Locale.ENGLISH)
    val flag = String(Character.toChars(0x1F1E6 + (code[0].uppercaseChar() - 'A'))) + String(Character.toChars(0x1F1E6 + (code[1].uppercaseChar() - 'A')))
    return "$flag  ${name.ifBlank { code }}"
}

@Composable
fun AdminScreen(onBack: () -> Unit, onOpenVideo: (String) -> Unit = {}, vm: AdminViewModel = viewModel()) {
    Column(Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("←", color = CvColors.TextPrimary, fontSize = 24.sp, modifier = Modifier.clickable(onClick = onBack).padding(horizontal = 8.dp))
            Column(Modifier.weight(1f)) {
                Text("ClipVerse Admin", color = CvColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text("Private", color = CvColors.TextSecondary, fontSize = 11.sp)
            }
            if (vm.phase == "ready") {
                Text(
                    if (vm.refreshing) "..." else "Refresh",
                    color = CvColors.TextPrimary, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(CvColors.SurfaceHigh).clickable { vm.refresh() }.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
        when (vm.phase) {
            "loading" -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                if (vm.error != null) Text(vm.error.orEmpty(), color = CvColors.Error, modifier = Modifier.padding(24.dp))
                else CircularProgressIndicator(color = CvColors.Pink)
            }
            "denied" -> Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("This page is private", color = CvColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("This account is not an admin.", color = CvColors.TextSecondary, fontSize = 14.sp)
            }
            else -> vm.stats?.let { Dashboard(it, vm.error, vm.repo, onOpenVideo, onChanged = { vm.refresh() }) }
        }
    }
}

@Composable
internal fun Dashboard(s: AdminStats, error: String?, repo: AdminRepository, onOpenVideo: (String) -> Unit = {}, onChanged: () -> Unit = {}) {
    var remove by remember { mutableStateOf<ShortVideo?>(null) }; var gone by remember { mutableStateOf(emptySet<String>()) }; var all by remember { mutableStateOf(false) }
    remove?.let { v -> RemoveVideo(v, onDismiss = { remove = null }, onGone = { gone = gone + v.id; onChanged() }) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        if (error != null) item { Text(error, color = CvColors.Error, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp)) }
        item {
            StatGrid(
                listOf(
                    Triple(fmt(s.totalMembers), "Total members", ""),
                    Triple(fmt(s.joinedToday), "Joined today", ""),
                    Triple(fmt(s.joined7), "Last 7 days", ""),
                    Triple(fmt(s.joined30), "Last 30 days", ""),
                    Triple(fmt(s.totalVideos), "Videos", if (s.totalVideos != null && s.shorts != null) "${fmt(s.shorts)} shorts - ${fmt(s.totalVideos - s.shorts)} long" else ""),
                    Triple(fmt(s.totalViews), "Total views", "all videos"),
                    Triple(fmt(s.likes), "Likes", if (s.sample > 0) "latest ${s.sample} videos" else ""),
                    Triple(fmt(s.comments), "Comments", if (s.sample > 0) "latest ${s.sample} videos" else ""),
                    Triple(fmt(s.live), "Live now", "")
                )
            )
        }
        item { Reports(repo, System.identityHashCode(s), onOpenVideo, onChanged) }
        item { TakenAway(System.identityHashCode(s) + gone.size) }
        item { CreatorEarnings() }
        item { Visitors(s.visits) }
        item { Section("New members", "last 14 days") { Bars(s.signups) } }
        item {
            Section("Newest members", "") {
                val list = s.newMembers
                if (list == null) Note("Cannot read users.", true)
                else if (list.isEmpty()) Note("No members yet.")
                else list.forEach { m ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(m.photo, m.name)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(m.name + (if (m.verified) "  (verified)" else "") + (if (m.isPrivate) "  (private)" else ""), color = CvColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(m.contact, color = CvColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(ago(m.joined), color = CvColors.TextSecondary, fontSize = 12.sp)
                    }
                }
            }
        }
        item {
            Section("Top videos", "by views") {
                val list = s.topVideos
                if (list == null) Note("Cannot read videos.", true)
                else if (list.isEmpty()) Note("No videos yet.")
                else list.filter { it.id !in gone }.forEachIndexed { i, v -> VideoLine((i + 1).toString(), v, showViews = true, onOpen = { onOpenVideo(v.id) }) }
            }
        }
        item {
            Section("Top creators", "latest 200 videos") {
                if (s.topCreators.isEmpty()) Note("No data.")
                else s.topCreators.forEachIndexed { i, c ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Rank((i + 1).toString())
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, color = CvColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${c.videos} video${if (c.videos == 1) "" else "s"}", color = CvColors.TextSecondary, fontSize = 12.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(fmt(c.views), color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("views", color = CvColors.TextSecondary, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        item {
            Section("Latest uploads", "tap one to watch it") {
                val list = s.latest
                if (list == null) Note("Cannot read videos.", true)
                else if (list.isEmpty()) Note("No videos yet.")
                else {
                    val l = list.filter { it.id !in gone }
                    (if (all) l else l.take(10)).forEach { v ->
                        VideoRow(v.video, v.caption.ifBlank { "(no caption)" }, "@${v.user.ifBlank { "User" }}  ·  ${if (v.type == "short") "short" else "long"}", "${fmt(v.views)} views  ·  ${ago(v.createdAt)}", onOpen = { onOpenVideo(v.id) }) {
                            v.video?.let { x -> Spacer(Modifier.width(8.dp)); Small("Remove", CvColors.Error) { remove = x } }
                        }
                    }
                    if (!all && l.size > 10) Small("Show all ${l.size}") { all = true }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Visitors(v: VisitStats?) {
    Section("App visitors", "real people, you not included") {
        if (v == null) {
            Note("No visit data yet. If this stays empty, publish the new database rules (see README) and open the app once.")
            return@Section
        }
        StatGrid(
            listOf(
                Triple(fmt(v.today.toLong()), "Visitors today", "${fmt(v.guestsToday.toLong())} without account"),
                Triple(fmt(v.week.toLong()), "Last 7 days", "${fmt(v.guestsWeek.toLong())} without account"),
                Triple(fmt(v.month.toLong()), "Last 30 days", "${fmt(v.guestsMonth.toLong())} without account")
            ),
            columns = 3
        )
        Text(
            "A member counts once (all phones and re-installs). A guest counts once per phone." +
                (if (v.mineLeftOut > 0) " Your own ${v.mineLeftOut} visit days are left out." else "") +
                if (v.testsLeftOut > 0) " ${v.testsLeftOut} test phones (checks of new versions, no people) are left out too." else "",
            color = CvColors.TextSecondary, fontSize = 11.sp
        )
        Spacer(Modifier.height(10.dp))
        Text("Countries (last 30 days)", color = CvColors.TextSecondary, fontSize = 12.sp)
        if (v.countries.isEmpty()) Note("No visits yet.")
        v.countries.forEach { c ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Text(countryName(c.code), color = CvColors.TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Text(c.visitors.toString(), color = CvColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (v.sources.isNotEmpty()) {
            Text("Came from (last 30 days, as far as a link told it)", color = CvColors.TextSecondary, fontSize = 12.sp)
            v.sources.forEach { (name, n) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Text(name.replaceFirstChar { it.uppercase() }, color = CvColors.TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(n.toString(), color = CvColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        Text("Recent visits", color = CvColors.TextSecondary, fontSize = 12.sp)
        v.recent.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(countryName(r.country) + " - " + if (r.guest) "guest" else "member", color = CvColors.TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(r.model + (if (r.app.isNotBlank()) "  v" + r.app else "") + if (r.from.isNotBlank()) "  ·  from " + r.from else "", color = CvColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(ago(r.last), color = CvColors.TextSecondary, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun StatGrid(items: List<Triple<String, String, String>>, columns: Int = 2) {
    Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (big, label, sub) ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(CvColors.Surface).padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Text(big, color = CvColors.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Text(label, color = CvColors.TextSecondary, fontSize = 12.sp)
                        if (sub.isNotBlank()) Text(sub, color = CvColors.TextSecondary, fontSize = 11.sp)
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun Section(title: String, sub: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(14.dp)).background(CvColors.Surface).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            if (sub.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(sub, color = CvColors.TextSecondary, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
internal fun Note(text: String, bad: Boolean = false) {
    Text(text, color = if (bad) Color(0xFFFFB74D) else CvColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(vertical = 4.dp))
}

@Composable
private fun Bars(values: List<Int>?) {
    if (values == null) { Note("Cannot read users.", true); return }
    val max = (values.maxOrNull() ?: 1).coerceAtLeast(1)
    val cal = Calendar.getInstance()
    Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { i, n ->
            cal.timeInMillis = System.currentTimeMillis() - (13 - i) * 86_400_000L
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Text(if (n > 0) n.toString() else "", color = CvColors.TextSecondary, fontSize = 10.sp)
                Box(
                    Modifier.fillMaxWidth().height((2 + 70f * n / max).dp).clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                        .background(if (i == 13) Color(0xFF3DDC97) else CvColors.Purple)
                )
                Text(cal.get(Calendar.DAY_OF_MONTH).toString(), color = CvColors.TextSecondary, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun Rank(text: String) {
    Box(Modifier.size(34.dp).clip(CircleShape).background(CvColors.SurfaceHigh), Alignment.Center) {
        Text(text, color = CvColors.TextSecondary, fontSize = 13.sp)
    }
}

@Composable
private fun Avatar(photo: String, name: String) {
    if (photo.startsWith("http") || photo.startsWith("data:image")) {
        AsyncImage(model = photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(36.dp).clip(CircleShape).background(CvColors.SurfaceHigh))
    } else {
        Rank(name.trim().take(1).uppercase().ifBlank { "?" })
    }
}

@Composable
private fun VideoLine(lead: String, v: AdminVideoRow, showViews: Boolean, onOpen: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().clickable(enabled = v.id.isNotBlank(), onClick = onOpen).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Rank(lead)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(v.caption.ifBlank { "(no caption)" }, color = CvColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("@${v.user.ifBlank { "User" }} - ${if (v.type == "short") "short" else "long"}" + if (showViews) " - " + ago(v.createdAt) else "", color = CvColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (showViews) {
                Text(fmt(v.views), color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text("views", color = CvColors.TextSecondary, fontSize = 11.sp)
            } else {
                Text(ago(v.createdAt), color = CvColors.TextSecondary, fontSize = 12.sp)
                Text(fmt(v.views), color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
