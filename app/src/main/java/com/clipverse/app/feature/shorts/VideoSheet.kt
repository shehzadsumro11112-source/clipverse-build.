package com.clipverse.app.feature.shorts

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.HeartBroken
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.pro.ProAccess
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.Gallery
import com.clipverse.app.core.util.ShareLinks
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.feature.admin.RemoveVideo
import com.clipverse.app.feature.chat.ChatHub
import com.clipverse.app.feature.home.ChannelAvatar
import kotlinx.coroutines.launch

/** What the page that shows the video can do with it. A thing that is null is not offered. */
class VideoActs(
    val saved: Boolean = false,
    val onBookmark: (() -> Unit)? = null,
    val soundSaved: Boolean = false,
    val onSaveSound: (() -> Unit)? = null,
    val speed: Float = 1f,
    val onSpeed: ((Float) -> Unit)? = null,
    val onNotInterested: (() -> Unit)? = null,
    val onDuet: (() -> Unit)? = null,
    val onUseSound: (() -> Unit)? = null,
    val onReport: ((String) -> Unit)? = null,
    /** asked before the reasons are shown (somebody without an account joins first) */
    val beforeReport: (() -> Unit) -> Unit = { it() },
    val onBlock: (() -> Unit)? = null,
    val onPrivacy: (() -> Unit)? = null,
    val onDelete: (() -> Unit)? = null,
    /** an admin took the video away: the page goes on without it */
    val onGone: () -> Unit = {},
    val onShared: () -> Unit = {}
)

val REPORT_REASONS = listOf("Spam or scam", "Nudity or sexual content", "Violence or dangerous acts", "Hate or harassment", "Copyright", "Other")

/** The sheet of one video (Share, the three dots, or a finger that stays on it): send it to a friend, share it, save it, speed, "Not interested" and the rest. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoSheet(v: ShortVideo, acts: VideoActs, onDismiss: () -> Unit) {
    val ctx = LocalContext.current; val me by ServiceLocator.auth.user.collectAsState(); val mine = v.uid.isNotBlank() && v.uid == me?.uid
    var report by remember { mutableStateOf(false) }; var delete by remember { mutableStateOf(false) }; var logo by remember { mutableStateOf(true) }
    val admin by ProAccess.admin.collectAsState(); var remove by remember { mutableStateOf(false) }
    fun save(withLogo: Boolean) { if (!VideoSaver.start(ctx, v, withLogo)) Toast.makeText(ctx, "Another video is being saved. Please wait a moment.", Toast.LENGTH_LONG).show(); acts.onShared(); onDismiss() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) save(logo) else Toast.makeText(ctx, "Allow storage, so the video can go into your gallery.", Toast.LENGTH_LONG).show() }
    fun saveIt(withLogo: Boolean) { logo = withLogo; val p = Gallery.needsPermission; if (p != null && !Gallery.allowed(ctx)) ask.launch(p) else save(withLogo) }
    if (remove) return RemoveVideo(v, onDismiss, acts.onGone)
    if (report) return Reasons({ r -> onDismiss(); acts.onReport?.invoke(r) }, onDismiss)
    if (delete) return AlertDialog(
        onDismissRequest = onDismiss, containerColor = CvColors.Surface, title = { Text("Delete this video?", color = CvColors.TextPrimary) },
        text = { Text("This cannot be undone. The video will also disappear from the website.", color = CvColors.TextSecondary) },
        confirmButton = { TextButton(onClick = { onDismiss(); acts.onDelete?.invoke() }) { Text("Delete", color = CvColors.Error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = CvColors.TextSecondary) } }
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = CvColors.Surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 14.dp)) {
            // a video that is not public cannot be shared, saved or used by others
            if (v.isPublic) { if (me != null) SendTo(v, acts.onShared); ShareRow(v) { acts.onShared(); onDismiss() } }
            acts.onSpeed?.let { set ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Speed", color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(66.dp))
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(50)).background(CvColors.SurfaceHigh)) {
                        listOf(.5f, 1f, 1.5f, 2f).forEach { x ->
                            val on = x == acts.speed
                            Text(speedLabel(x), color = Color.White, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) CvColors.Gradient else SolidColor(Color.Transparent)).clickable { set(x); onDismiss() }.semantics { selected = on }.padding(vertical = 9.dp))
                        }
                    }
                }
            }
            val all = ArrayList<@Composable (Modifier) -> Unit>()
            fun add(icon: ImageVector, label: String, back: Brush = SolidColor(CvColors.SurfaceHigh), tint: Color = Color.White, turn: Float = 0f, go: () -> Unit) { all += { m -> Act(icon, label, m, back, tint, turn, go) } }
            if (VideoSaver.allowed(v, me?.uid)) add(Icons.Filled.Download, "Save video", CvColors.Gradient) { saveIt(true) }
            if (mine) add(Icons.Filled.Download, "Save without logo") { saveIt(false) }
            if (!mine) acts.onNotInterested?.let { go -> add(Icons.Filled.HeartBroken, "Not interested") { onDismiss(); go() } }
            if (v.isPublic) acts.onBookmark?.let { go -> add(if (acts.saved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, if (acts.saved) "Remove from saved" else "Add to saved") { onDismiss(); go() } }
            if (v.isPublic && (!v.noDuet || mine)) acts.onDuet?.let { go -> add(Icons.Filled.Splitscreen, "Duet", turn = 90f) { onDismiss(); go() } }
            if (v.isPublic && (v.soundOpen || mine)) acts.onUseSound?.let { go -> add(Icons.Filled.MusicNote, "Use this sound") { onDismiss(); go() } }
            if (v.isPublic && (v.soundOpen || mine)) acts.onSaveSound?.let { go -> add(Icons.Filled.LibraryMusic, if (acts.soundSaved) "Remove sound" else "Save sound") { onDismiss(); go() } }
            if (mine) acts.onPrivacy?.let { go -> add(Icons.Filled.Lock, "Privacy: " + v.audience.label) { onDismiss(); go() } }
            if (mine) acts.onDelete?.let { add(Icons.Filled.Delete, "Delete video", tint = CvColors.Error) { delete = true } }
            if (!mine) acts.onReport?.let { add(Icons.Filled.Flag, "Report") { acts.beforeReport { report = true } } }
            if (!mine && v.uid.isNotBlank()) acts.onBlock?.let { go -> add(Icons.Filled.Block, "Block") { onDismiss(); go() } }
            if (admin && !mine) add(Icons.Filled.Gavel, "Remove (admin)", tint = CvColors.Error) { remove = true }
            Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) { all.chunked(4).forEach { l -> Row(Modifier.fillMaxWidth().padding(top = 12.dp)) { l.forEach { it(Modifier.weight(1f)) }; repeat(4 - l.size) { Spacer(Modifier.weight(1f)) } } } }
        }
    }
}

@Composable
fun Reasons(onPick: (String) -> Unit, onDismiss: () -> Unit, title: String = "Report this video", reasons: List<String> = REPORT_REASONS) = AlertDialog(
    onDismissRequest = onDismiss, containerColor = CvColors.Surface, title = { Text(title, color = CvColors.TextPrimary) },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = CvColors.TextSecondary) } },
    text = { Column { reasons.forEach { r -> Text(r, color = CvColors.TextPrimary, fontSize = 16.sp, modifier = Modifier.fillMaxWidth().clickable { onPick(r) }.padding(vertical = 12.dp)) } } }
)

@Composable
private fun Act(icon: ImageVector, label: String, modifier: Modifier, back: Brush, tint: Color, turn: Float, onClick: () -> Unit) = Column(modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(54.dp).clip(CircleShape).background(back), contentAlignment = Alignment.Center) { Icon(icon, null, tint = tint, modifier = Modifier.size(25.dp).rotate(turn)) }
    Text(label, color = CvColors.TextPrimary, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 3.dp, end = 3.dp, top = 6.dp))
}

@Composable
private fun Head(t: String) = Text(t, color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp))

/** one tap sends the video as a message */
@Composable
private fun SendTo(v: ShortVideo, onSent: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val box by ChatHub.box.collectAsState(); val following by ChatHub.following.collectAsState()
    val people = remember(box.chats, following) { ChatHub.friends().take(40) }; val state = remember { mutableStateMapOf<String, Int>() }     // 1 = on its way, 2 = sent
    if (people.isEmpty()) return
    Head("Send to")
    LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(people, key = { it }) { uid ->
            val name by produceState("", uid) { value = ChatHub.name(uid) }; val s = state[uid] ?: 0
            Column(Modifier.width(74.dp).clip(RoundedCornerShape(14.dp)).clickable(enabled = s == 0) {
                state[uid] = 1
                scope.launch { ChatHub.send(uid, "", v.id).onSuccess { state[uid] = 2; onSent() }.onFailure { state.remove(uid); Toast.makeText(ctx, it.message ?: "Could not send it. Try again.", Toast.LENGTH_LONG).show() } }
            }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                    ChannelAvatar(uid, name, 54)
                    if (s > 0) Box(Modifier.size(54.dp).clip(CircleShape).background(if (s == 2) Color(0xCCD13FC8) else Color(0x99000000)), contentAlignment = Alignment.Center) { if (s == 2) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(30.dp)) else CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.5.dp) }
                }
                Text(if (s == 2) "Sent" else name, color = if (s == 2) CvColors.Pink else CvColors.TextPrimary, fontSize = 12.sp, fontWeight = if (s == 2) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
            }
        }
    }
    Spacer(Modifier.height(14.dp))
}

private val APPS = listOf("com.whatsapp" to "WhatsApp", "com.whatsapp.w4b" to "WA Business", "com.facebook.katana" to "Facebook", "com.facebook.orca" to "Messenger", "com.instagram.android" to "Instagram", "com.imo.android.imoim" to "imo", "com.snapchat.android" to "Snapchat", "org.telegram.messenger" to "Telegram")

/** the link of the video: the apps that are on this phone, with their own pictures */
@Composable
private fun ShareRow(v: ShortVideo, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val here = remember { APPS.mapNotNull { (p, n) -> runCatching { Triple(p, n, ctx.packageManager.getApplicationIcon(p) as Drawable) }.getOrNull() }.take(6) }
    fun intent(p: String?) = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, ShareLinks.video(v.id)); if (p != null) setPackage(p) }
    Head("Share")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        @Composable fun one(label: String, go: () -> Unit, pic: @Composable () -> Unit) = Column(Modifier.width(74.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = go).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(54.dp).clip(CircleShape).background(CvColors.SurfaceHigh), contentAlignment = Alignment.Center) { pic() }
            Text(label, color = CvColors.TextPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
        }
        here.forEach { (p, n, icon) ->
            one(n, { if (runCatching { ctx.startActivity(intent(p)) }.isFailure) ctx.startActivity(Intent.createChooser(intent(null), "Share")); onDone() }) { Image(remember(p) { icon.toBitmap(150, 150).asImageBitmap() }, null, Modifier.size(54.dp).clip(CircleShape)) }
        }
        one("Copy link", {
            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText("ClipVerse", ShareLinks.video(v.id))); Toast.makeText(ctx, "Link copied", Toast.LENGTH_SHORT).show(); onDone()
        }) { Icon(Icons.Filled.Link, null, tint = Color.White, modifier = Modifier.size(26.dp)) }
        one("More", { ctx.startActivity(Intent.createChooser(intent(null), "Share")); onDone() }) { Icon(Icons.Filled.MoreHoriz, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
    }
    Spacer(Modifier.height(8.dp))
}
