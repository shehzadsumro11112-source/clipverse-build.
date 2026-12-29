package com.clipverse.app.feature.admin

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.find.VideoPool
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.feature.home.VideoThumb
import com.clipverse.app.feature.shorts.REPORT_REASONS
import com.clipverse.app.feature.upload.UploadManager
import kotlinx.coroutines.launch

private const val RULES = "It breaks the rules of ClipVerse"
internal fun nameOf(v: ShortVideo) = v.title.ifBlank { v.caption }.replace(Regex("\\s+"), " ").trim().ifBlank { "(no caption)" }

/**
 * An admin takes somebody's video away: choose why, then "Remove". Nobody sees the video any more, the uploader gets a note with the reason, and
 * nothing is destroyed: Admin Panel > Taken away > Put back.
 */
@Composable
fun RemoveVideo(v: ShortVideo, onDismiss: () -> Unit, onGone: () -> Unit = {}) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var why by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    fun go() {
        val r = why ?: return; busy = true
        scope.launch {
            AdminApi.remove(v.id, v.uid, r).onSuccess {
                VideoPool.drop(v.id); UploadManager.bump(); Toast.makeText(ctx, "Removed. You can put it back in the Admin Panel.", Toast.LENGTH_LONG).show(); onGone(); onDismiss()
            }.onFailure { busy = false; Toast.makeText(ctx, it.message ?: "Could not remove it. Try again.", Toast.LENGTH_LONG).show() }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() }, containerColor = CvColors.Surface, title = { Text("Remove this video?", color = CvColors.TextPrimary) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("@${v.user.ifBlank { "User" }}: ${nameOf(v)}", color = CvColors.TextPrimary, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("Nobody sees it any more, and the uploader gets a note with the reason. You can put it back later.", color = CvColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
                (REPORT_REASONS.filter { it != "Other" } + RULES).forEach { r ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = !busy) { why = r }.semantics { selected = why == r; role = Role.RadioButton }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(why == r, null, Modifier.padding(8.dp), colors = RadioButtonDefaults.colors(selectedColor = CvColors.Pink, unselectedColor = CvColors.TextSecondary)); Text(r, color = CvColors.TextPrimary, fontSize = 15.sp)
                    }
                }
            }
        },
        confirmButton = {
            if (busy) CircularProgressIndicator(Modifier.padding(12.dp).size(22.dp), color = CvColors.Pink, strokeWidth = 2.5.dp)
            else TextButton(onClick = ::go, enabled = why != null) { Text("Remove", color = if (why != null) CvColors.Error else CvColors.TextSecondary, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel", color = CvColors.TextSecondary) } }
    )
}

@Composable
internal fun Small(text: String, color: Color = CvColors.TextPrimary, onClick: () -> Unit) =
    Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(CvColors.SurfaceHigh).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp))

/** a small picture of the video, its name and two more lines; a tap opens it */
@Composable
internal fun VideoRow(v: ShortVideo?, title: String, second: String, third: String = "", onOpen: (() -> Unit)?, end: @Composable () -> Unit = {}) =
    Row((if (onOpen != null) Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpen) else Modifier).fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp, 58.dp).clip(RoundedCornerShape(8.dp)).background(CvColors.SurfaceHigh), Alignment.Center) { if (v != null && v.url.isNotBlank()) VideoThumb(v, Modifier.size(44.dp, 58.dp), showDuration = false) else Text("–", color = CvColors.TextSecondary) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = CvColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(second, color = CvColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (third.isNotBlank()) Text(third, color = CvColors.TextSecondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        end()
    }

/** Admin > Reports: what people reported, the newest first. One video that many reported is one line. */
@Composable
internal fun Reports(repo: AdminRepository, look: Int, onOpen: (String) -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<AdminReport>?>(null) }; var bad by remember { mutableStateOf(false) }; var again by remember { mutableIntStateOf(0) }; var all by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<ShortVideo?>(null) }
    LaunchedEffect(look, again) { val l = repo.reports(); bad = l == null; if (l != null) list = l }
    fun act(what: String, f: suspend () -> Result<Unit>) { scope.launch { f().onSuccess { Toast.makeText(ctx, what, Toast.LENGTH_SHORT).show(); again++ }.onFailure { Toast.makeText(ctx, "Could not do it. Check your internet and try again.", Toast.LENGTH_LONG).show() } } }
    Section("Reports", list?.size?.takeIf { it > 0 }?.let { "$it to look at" }.orEmpty()) {
        val l = list
        if (l == null) Note(if (bad) "Cannot read the reports." else "Loading...", bad)
        else if (l.isEmpty()) Note("Nothing was reported. When somebody reports a video, a comment or a chat, it stands here.")
        else (if (all) l else l.take(5)).forEach { r ->
            Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                val v = r.video
                val times = if (r.ids.size > 1) "  ·  ${r.ids.size} reports" else ""
                VideoRow(v, when (r.kind) { "comment" -> "Comment: ${r.words.ifBlank { "(empty)" }}"; "chat" -> "Chat with @${r.ownerName.ifBlank { "User" }}"; else -> v?.let(::nameOf) ?: "This video is gone already" },
                    "⚑ " + r.reasons.joinToString(", ") + times, if (r.kind == "chat") r.words else (v?.let { "@${it.user.ifBlank { "User" }}  ·  " } ?: "") + ago(r.last), onOpen = v?.let { { onOpen(it.id) } })
                Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (v != null) Small("Watch") { onOpen(v.id) }
                    if (r.kind == "comment" && v != null) Small("Remove comment", CvColors.Error) { act("Comment removed") { repo.removeComment(r) } }
                    if (r.kind == "video" && v != null) Small("Remove", CvColors.Error) { remove = v }
                    Small(if (r.kind == "video" && v != null) "It is fine" else "Done") { act("Done") { repo.settle(r) } }
                }
            }
        }
        if (!all && (l?.size ?: 0) > 5) Small("Show all ${l?.size}") { all = true }
    }
    remove?.let { v -> RemoveVideo(v, onDismiss = { remove = null }, onGone = { again++; onChanged() }) }
}

/** Admin > Taken away: videos that an admin or the copyright check removed, with "Put back". */
@Composable
internal fun TakenAway(look: Int) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<GoneVideo>?>(null) }; var bad by remember { mutableStateOf<String?>(null) }; var again by remember { mutableIntStateOf(0) }; var all by remember { mutableStateOf(false) }; var busy by remember { mutableStateOf("") }
    LaunchedEffect(look, again) { AdminApi.removed().onSuccess { list = it; bad = null }.onFailure { bad = it.message } }
    Section("Taken away", "nobody sees these") {
        val l = list
        if (bad != null) Note(bad.orEmpty(), true)
        else if (l == null) Note("Loading...")
        else if (l.isEmpty()) Note("No video was taken away.")
        else (if (all) l else l.take(5)).forEach { g ->
            VideoRow(g.video, nameOf(g.video), "@${g.video.user.ifBlank { "User" }}  ·  ${ago(g.at)}", (if (g.byAdmin) "You: " else "Copyright check: ") + g.reason, onOpen = null) {
                Spacer(Modifier.width(8.dp))
                if (busy == g.video.id) CircularProgressIndicator(Modifier.padding(horizontal = 20.dp).size(22.dp), color = CvColors.Pink, strokeWidth = 2.5.dp)
                else Small("Put back") {
                    if (busy.isBlank()) { busy = g.video.id; scope.launch {
                        AdminApi.restore(g.video.id).onSuccess { Toast.makeText(ctx, "It is back", Toast.LENGTH_SHORT).show(); UploadManager.bump(); again++ }.onFailure { Toast.makeText(ctx, it.message ?: "Try again.", Toast.LENGTH_LONG).show() }
                        busy = ""
                    } }
                }
            }
        }
        if (!all && (l?.size ?: 0) > 5) { Spacer(Modifier.height(6.dp)); Small("Show all ${l?.size}") { all = true } }
    }
}
