package com.clipverse.app.feature.shorts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.data.model.CvComment
import com.clipverse.app.data.model.ShortVideo
import kotlinx.coroutines.launch
import com.clipverse.app.feature.home.ChannelAvatar

private val QUICK_EMOJI = listOf("❤️", "😂", "🎉", "😢", "😮", "😅", "😊")

private fun commentAgo(ms: Long): String {
    if (ms <= 0) return ""
    val s = (System.currentTimeMillis() - ms) / 1000
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60}m ago"
        s < 86400 -> "${s / 3600}h ago"
        s < 86400L * 30 -> "${s / 86400}d ago"
        s < 86400L * 365 -> "${s / (86400L * 30)}mo ago"
        else -> "${s / (86400L * 365)}y ago"
    }
}

/** Website-style comments panel: avatars, @name, time, Reply, comment likes, quick emoji, input with my avatar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(
    video: ShortVideo,
    canComment: Boolean,
    myUid: String,
    onSend: (String, CvComment?) -> Unit,
    onLikeComment: (CvComment) -> Unit,
    onLogin: () -> Unit,
    onDismiss: () -> Unit,
    follower: Boolean = false,
    onDeleted: (String) -> Unit = {},
    onBlock: (CvComment) -> Unit = {}
) {
    var text by remember { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<CvComment?>(null) }
    // Safe Mode: rude comments (and what the owner does not want) are left out; only the owner can look at them
    val mine = myUid.isNotBlank() && video.uid == myUid
    val split by com.clipverse.app.core.safe.rememberSplit(video, myUid)
    var showHidden by remember { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<CvComment?>(null) }
    var unkind by remember { mutableStateOf(false) }
    val mayWrite = com.clipverse.app.core.safe.SafeMode.mayComment(video, myUid, follower)
    val off = video.commentRule == com.clipverse.app.data.model.CommentRule.OFF
    val hiddenCount = split?.hidden?.size ?: 0
    val all = if (off && !mine) emptyList() else if (mine && showHidden) split?.hidden ?: emptyList() else split?.shown ?: emptyList()
    val ids = all.map { it.cid }.toSet()
    val kids = all.filter { it.re.isNotBlank() && it.re in ids }.groupBy { it.re }
    val roots = all.filter { !(it.re.isNotBlank() && it.re in ids) }.asReversed()
    val rows = buildList {
        roots.forEach { r ->
            add(r to false)
            (kids[r.cid] ?: emptyList()).sortedBy { it.time }.forEach { add(it to true) }
        }
    }

    actionsFor?.let { c -> CommentActions(video, c, myUid, onDeleted, onBlock) { actionsFor = null } }
    // open at full height at once: otherwise the line to write in lies below the screen
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = CvColors.Surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (mine && showHidden) "Hidden comments" else if (all.size == 1) "1 comment" else "${all.size} comments",
                    color = CvColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp
                )
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(CvColors.SurfaceHigh).clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) { Text("✕", color = CvColors.TextPrimary, fontSize = 14.sp) }
            }
            Spacer(Modifier.height(8.dp))
            if (mine && (hiddenCount > 0 || showHidden)) Text(
                if (showHidden) "‹ Back to all comments" else if (hiddenCount == 1) "1 comment is hidden. Only you can look at it ›" else "$hiddenCount comments are hidden. Only you can look at them ›",
                color = CvColors.Pink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().clickable { showHidden = !showHidden }.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            if (off) Text(if (mine) "Comments are turned off. Nobody else sees them." else "Comments are turned off for this video.", color = CvColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
            if (rows.isEmpty()) {
                if (!off && split != null && !showHidden) Text(if (mayWrite) "No comments yet. Be the first!" else "No comments yet.", color = CvColors.TextSecondary, modifier = Modifier.padding(20.dp))
            } else {
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 460.dp).padding(horizontal = 20.dp)) {
                    items(rows, key = { it.first.cid + (if (it.second) "r" else "") }) { (c, isReply) ->
                        val liked = myUid.isNotBlank() && myUid in c.lk
                        Row(
                            Modifier.fillMaxWidth().padding(start = if (isReply) 44.dp else 0.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            ChannelAvatar(uid = c.uid, name = c.user, size = if (isReply) 28 else 36)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("@" + c.user.ifBlank { "user" }, color = CvColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(c.text, color = CvColors.TextPrimary, fontSize = 14.sp)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(commentAgo(c.time), color = CvColors.TextSecondary, fontSize = 12.sp)
                                    Spacer(Modifier.width(14.dp))
                                    Text(
                                        "Reply", color = CvColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clickable { if (!canComment) onLogin() else if (mayWrite) replyTo = c }.padding(vertical = 4.dp)
                                    )
                                    if (canComment) {
                                        Spacer(Modifier.width(14.dp))
                                        Text("•••", color = CvColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.clickable(onClickLabel = "More about this comment") { actionsFor = c }.padding(horizontal = 6.dp, vertical = 4.dp))
                                    }
                                }
                            }
                            Column(
                                Modifier.clickable { if (canComment) onLikeComment(c) else onLogin() }.padding(start = 8.dp, top = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(if (liked) "♥" else "♡", color = if (liked) CvColors.Pink else CvColors.TextSecondary, fontSize = 20.sp)
                                if (c.lk.isNotEmpty()) Text(c.lk.size.toString(), color = CvColors.TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
            if (canComment && !mayWrite) {
                if (!off) Text("Only followers can comment on this video.", color = CvColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
            } else if (canComment) {
                if (unkind) Text("Please be kind. This comment has words that are not allowed on ClipVerse.", color = CvColors.Error, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    QUICK_EMOJI.forEach { e ->
                        Text(e, fontSize = 24.sp, modifier = Modifier.clickable { text = (text + e).take(200) }.padding(4.dp))
                    }
                }
                replyTo?.let { r ->
                    Text(
                        "Replying to @${r.user}  ✕",
                        color = CvColors.TextSecondary, fontSize = 12.sp,
                        modifier = Modifier.fillMaxWidth().clickable { replyTo = null }.padding(horizontal = 20.dp, vertical = 4.dp)
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ChannelAvatar(uid = myUid, name = "", size = 36)
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(CvColors.SurfaceHigh)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        if (text.isEmpty()) {
                            Text(if (replyTo != null) "Write a reply..." else "Add comment...", color = CvColors.TextSecondary, fontSize = 14.sp)
                        }
                        BasicTextField(
                            value = text,
                            onValueChange = { text = it.take(200); unkind = false },
                            singleLine = true,
                            textStyle = TextStyle(color = CvColors.TextPrimary, fontSize = 14.sp),
                            cursorBrush = SolidColor(CvColors.Pink),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier.size(42.dp).clip(CircleShape).background(CvColors.Gradient)
                            .clickable(enabled = text.isNotBlank()) {
                                if (com.clipverse.app.core.safe.SafeText.rude(text)) unkind = true
                                else {
                                    onSend(text, replyTo)
                                    text = ""
                                    replyTo = null
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send, contentDescription = "Send",
                            tint = if (text.isNotBlank()) Color.White else Color.White.copy(alpha = 0.5f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            } else {
                // the same field as for members; a tap asks to join first
                Text(
                    "Add comment...", color = CvColors.TextSecondary, fontSize = 15.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).clip(RoundedCornerShape(50)).background(CvColors.SurfaceHigh).clickable(onClick = onLogin).padding(horizontal = 18.dp, vertical = 14.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/** Delete, report or block: the menu of one comment. Works on the server itself and tells the page what changed. */
@Composable
private fun CommentActions(video: ShortVideo, c: CvComment, myUid: String, onDeleted: (String) -> Unit, onBlock: (CvComment) -> Unit, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var report by remember { mutableStateOf(false) }
    val repo = com.clipverse.app.core.di.ServiceLocator.videos
    fun say(t: String) = android.widget.Toast.makeText(ctx, t, android.widget.Toast.LENGTH_SHORT).show()
    @Composable fun line(t: String, danger: Boolean = false, onClick: () -> Unit) =
        Text(t, color = if (danger) CvColors.Error else CvColors.TextPrimary, fontSize = 16.sp, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp))
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose, containerColor = CvColors.Surface,
        confirmButton = { TextButton(onClick = onClose) { Text("Close", color = CvColors.TextSecondary) } },
        title = { Text(if (report) "Report this comment" else "@" + c.user.ifBlank { "user" }, color = CvColors.TextPrimary, fontSize = 17.sp) },
        text = {
            Column {
                if (report) listOf("Hate or harassment", "Sexual words", "Threat", "Spam or scam", "Other").forEach { r ->
                    line(r) { onClose(); scope.launch { repo.reportComment(video.id, c, myUid, r) }; say("Thanks. We will review this comment.") }
                } else {
                    if (c.uid == myUid || video.uid == myUid) line("Delete comment", danger = true) {
                        onClose()
                        com.clipverse.app.core.safe.SafeWork.run { repo.deleteComment(video.id, c.cid).onSuccess { onDeleted(c.cid); say("Comment deleted") }.onFailure { say("Could not delete this comment. Try again.") } }
                    }
                    if (c.uid != myUid) {
                        line("Report comment") { report = true }
                        line("Block @" + c.user.ifBlank { "user" }) {
                            onClose()
                            com.clipverse.app.core.safe.SafeWork.run { repo.setBlocked(myUid, c.uid, true).onSuccess { onBlock(c); say("@" + c.user + " is blocked. Undo it in Safe Mode > Blocked users.") }.onFailure { say("Could not block this person. Try again.") } }
                        }
                    }
                }
            }
        }
    )
}
