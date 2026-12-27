package com.clipverse.app.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.data.model.Chat
import com.clipverse.app.feature.join.JoinDoor
import com.clipverse.app.feature.join.JoinWhy
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** The two speech bubbles with the number of new messages; it opens the inbox (somebody without an account is asked to join first). */
@Composable
fun InboxButton(onOpen: () -> Unit, modifier: Modifier = Modifier, size: Dp = 46.dp, back: Color = Color.Transparent) {
    val box by ChatHub.box.collectAsState()
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        // the number lies over the edge of the round button, so only the button itself is cut round
        Box(Modifier.size(size).clip(CircleShape).background(back).clickable(onClickLabel = "Open messages") { JoinDoor.member(JoinWhy.CHAT, then = onOpen) }, contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.Chat, "Messages", tint = Color.White, modifier = Modifier.size(size * .54f))
        }
        if (box.unread > 0) Text(if (box.unread > 9) "9+" else box.unread.toString(), color = Color.White, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = size * .06f, end = size * .02f).clip(RoundedCornerShape(50)).background(Color.Black).padding(1.5.dp).clip(RoundedCornerShape(50)).background(CvColors.Pink).padding(horizontal = 4.5.dp))
        else if (box.news) Box(Modifier.align(Alignment.TopEnd).padding(9.dp).size(9.dp).clip(CircleShape).background(CvColors.Pink))
    }
}

internal object ChatTime {
    private fun day(ms: Long): Long { val c = Calendar.getInstance(); c.timeInMillis = ms; c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0); return c.timeInMillis }
    private fun f(p: String, ms: Long) = SimpleDateFormat(p, Locale.US).format(ms)
    fun sameDay(a: Long, b: Long) = day(a) == day(b)
    fun clock(ms: Long): String = f("h:mm a", ms).lowercase(Locale.US)
    /** in the list of chats */
    fun short(ms: Long, now: Long = System.currentTimeMillis()): String = when {
        ms <= 0 -> ""; now - ms < 60_000 -> "now"; now - ms < 3600_000 -> "${(now - ms) / 60_000}m"; sameDay(ms, now) -> clock(ms); day(now) - day(ms) in 1..86_400_000L + 3_700_000 -> "Yesterday"; now - ms < 6 * 86_400_000L -> f("EEE", ms); else -> f("d MMM", ms)
    }
    /** between the messages of two days */
    fun dayName(ms: Long, now: Long = System.currentTimeMillis()): String = when { sameDay(ms, now) -> "Today"; day(now) - day(ms) in 1..86_400_000L + 3_700_000 -> "Yesterday"; now - ms < 300L * 86_400_000 -> f("EEEE, d MMMM", ms); else -> f("d MMMM yyyy", ms) }
}

/** "You: hello", "Sent a video" ... in the list of chats */
internal fun lastWords(c: Chat, me: String): String {
    val mine = c.lastBy == me
    return when (c.lastKind) { "v" -> if (mine) "You sent a video" else "Sent you a video"; "x" -> "Message deleted"; else -> (if (mine) "You: " else "") + c.lastText.replace('\n', ' ') }
}

private val LINK = Regex("^(?:https?://)?(?:v\\.)?clipverse\\.click/(?:s|v|watch)/([A-Za-z0-9_-]{4,64})/?$")
/** somebody pasted only the link of a ClipVerse video: it is sent as the video itself */
internal fun videoLink(text: String): String? = LINK.find(text.trim())?.groupValues?.get(1)

/** only one to four emoji and nothing else: they are shown large */
internal fun onlyEmoji(text: String): Boolean {
    val t = text.trim(); if (t.isEmpty() || t.length > 24) return false; var n = 0; var i = 0; var joined = false
    while (i < t.length) {
        val c = t.codePointAt(i); i += Character.charCount(c)
        when { c == 0x200D -> joined = true; c in 0xFE00..0xFE0F || c in 0x1F3FB..0x1F3FF || c == 0x20E3 || c == ' '.code -> Unit; c >= 0x1F000 || c in 0x2600..0x27BF || c in 0x2B00..0x2BFF || c == 0x2764 || c in 0x2190..0x21FF -> { if (!joined) n++; joined = false }; else -> return false }
    }
    return n in 1..4 || (n in 5..8 && t.codePoints().allMatch { it in 0x1F1E6..0x1F1FF })
}
