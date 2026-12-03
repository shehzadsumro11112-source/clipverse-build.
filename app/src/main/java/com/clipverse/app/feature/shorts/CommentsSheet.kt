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
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<CvComment?>(null) }
    val all = video.comments
    val ids = all.map { it.cid }.toSet()
    val kids = all.filter { it.re.isNotBlank() && it.re in ids }.groupBy { it.re }
    val roots = all.filter { !(it.re.isNotBlank() && it.re in ids) }.asReversed()
    val rows = buildList {
        roots.forEach { r ->
            add(r to false)
            (kids[r.cid] ?: emptyList()).sortedBy { it.time }.forEach { add(it to true) }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = CvColors.Surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (all.size == 1) "1 comment" else "${all.size} comments",
                    color = CvColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp
                )
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(CvColors.SurfaceHigh).clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) { Text("✕", color = CvColors.TextPrimary, fontSize = 14.sp) }
            }
            Spacer(Modifier.height(8.dp))
            if (rows.isEmpty()) {
                Text("No comments yet. Be the first!", color = CvColors.TextSecondary, modifier = Modifier.padding(20.dp))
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
                                        modifier = Modifier.clickable { if (canComment) replyTo = c else onLogin() }.padding(vertical = 4.dp)
                                    )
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
            if (canComment) {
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
                            onValueChange = { text = it.take(200) },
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
                                onSend(text, replyTo)
                                text = ""
                                replyTo = null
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
                TextButton(onClick = onLogin, modifier = Modifier.padding(horizontal = 12.dp)) {
                    Text("Log in to comment", color = CvColors.Pink)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
