package com.clipverse.app.feature.profile

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.theme.CvColors

/** The messages, 🔔 and ⋮ buttons on top of my own profile. */
@Composable
internal fun ProfileTopButtons(unread: Int, onBell: () -> Unit, onMore: () -> Unit, modifier: Modifier = Modifier, onInbox: () -> Unit = {}) {
    Row(modifier = modifier, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        com.clipverse.app.feature.chat.InboxButton(onInbox, size = 40.dp, back = Color(0x66000000))
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Color(0x66000000)).clickable(onClick = onBell),
            contentAlignment = Alignment.Center
        ) {
            Text("🔔", fontSize = 18.sp)
            if (unread > 0) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(10.dp).clip(CircleShape).background(CvColors.Pink)
                )
            }
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Color(0x66000000)).clickable(onClick = onMore),
            contentAlignment = Alignment.Center
        ) {
            Text("⋮", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
internal fun MenuLine(text: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(
        text,
        color = if (danger) CvColors.Error else CvColors.TextPrimary,
        fontSize = 16.sp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp)
    )
}

/** Same list as the website's profile menu: Creator Dashboard, Public/Private, Blocked users, Invite Friends. */
@Composable
internal fun ProfileMoreDialog(
    isPrivate: Boolean,
    isAdmin: Boolean,
    onAdmin: () -> Unit,
    onDashboard: () -> Unit,
    onTogglePrivate: () -> Unit,
    onBlocked: () -> Unit,
    onInvite: () -> Unit,
    onLogout: () -> Unit,
    onClose: () -> Unit,
    onSettings: () -> Unit = {},
    onSafe: () -> Unit = {}
) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = CvColors.Surface,
        confirmButton = { TextButton(onClick = onClose) { Text("Close", color = CvColors.TextSecondary) } },
        text = {
            Column {
                MenuLine("📊  Creator Dashboard") { onClose(); onDashboard() }
                if (isAdmin) MenuLine("🗂️  Admin Panel") { onClose(); onAdmin() }
                MenuLine("🛡️  Safe Mode") { onClose(); onSafe() }
                MenuLine(if (isPrivate) "🔒  Profile: Private (tap to make Public)" else "🌐  Profile: Public (tap to make Private)") { onTogglePrivate() }
                MenuLine("🚫  Blocked users") { onClose(); onBlocked() }
                MenuLine("🔗  Invite Friends") { onClose(); onInvite() }
                MenuLine("⚙️  Settings") { onClose(); onSettings() }
                MenuLine("Log out", danger = true) { onClose(); onLogout() }
            }
        }
    )
}

internal fun inviteFriends(ctx: Context) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "Join me on ClipVerse - upload videos for FREE 👇 https://clipverse.click/install?from=invite")
    }
    ctx.startActivity(Intent.createChooser(send, "Invite friends"))
}

@Composable
internal fun NotificationsDialog(vm: ProfileViewModel, onOpenVideo: (String) -> Unit, onClose: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadNotifs() }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = CvColors.Surface,
        title = { Text("🔔 Notifications", color = CvColors.TextPrimary) },
        confirmButton = { TextButton(onClick = onClose) { Text("Close", color = CvColors.TextSecondary) } },
        dismissButton = { TextButton(onClick = { vm.markAllRead() }) { Text("Mark all as read", color = CvColors.Pink) } },
        text = {
            if (vm.notifs.isEmpty()) {
                Text("No notifications yet.", color = CvColors.TextSecondary)
            } else {
                LazyColumn(Modifier.fillMaxWidth().height(360.dp)) {
                    items(vm.notifs, key = { it.id }) { n ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                vm.markRead(n.id)
                                if (n.videoId.isNotBlank() && !n.type.startsWith("copyright")) { onClose(); onOpenVideo(n.videoId) }
                            }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(8.dp).clip(CircleShape).background(if (n.read) Color.Transparent else CvColors.Pink)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "@" + n.name + " " + n.message + if ((n.type == "comment" || n.type.startsWith("copyright")) && n.text.isNotBlank()) " (" + n.text + ")" else "",
                                color = if (n.read) CvColors.TextSecondary else CvColors.TextPrimary,
                                fontSize = 14.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    )
}

@Composable
internal fun BlockedDialog(vm: ProfileViewModel, onClose: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadBlockedList() }
    val list = vm.blockedNames
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = CvColors.Surface,
        title = { Text("🚫 Blocked users", color = CvColors.TextPrimary) },
        confirmButton = { TextButton(onClick = onClose) { Text("Close", color = CvColors.TextSecondary) } },
        text = {
            when {
                list == null -> Text("Loading...", color = CvColors.TextSecondary)
                list.isEmpty() -> Text("You have not blocked anyone.", color = CvColors.TextSecondary)
                else -> Column {
                    list.forEach { (uid, name) ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("@$name", color = CvColors.TextPrimary, modifier = Modifier.weight(1f))
                            TextButton(onClick = { vm.unblock(uid) }) { Text("Unblock", color = CvColors.Pink) }
                        }
                    }
                }
            }
        }
    )
}

@Composable
internal fun DashboardDialog(vm: ProfileViewModel, onClose: () -> Unit) {
    val v = vm.videos
    val shorts = v.count { it.type == "short" }
    val views = v.sumOf { it.views }
    val likes = v.sumOf { it.likedBy.size }
    val comments = v.sumOf { it.comments.size }
    val top = v.maxByOrNull { it.views }
    fun line(a: String, b: String): @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Text(a, color = CvColors.TextSecondary, modifier = Modifier.weight(1f))
            Text(b, color = CvColors.TextPrimary, fontWeight = FontWeight.Bold)
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = CvColors.Surface,
        title = { Text("📊 Creator Dashboard", color = CvColors.TextPrimary) },
        confirmButton = { TextButton(onClick = onClose) { Text("Close", color = CvColors.TextSecondary) } },
        text = {
            Column {
                line("Verscribers", vm.followers.toString())()
                line("Total views", views.toString())()
                line("Videos", "${v.size} ($shorts shorts, ${v.size - shorts} long)")()
                line("Total likes", likes.toString())()
                line("Total comments", comments.toString())()
                line("Top video", top?.let { it.headline.take(24).ifBlank { "Video" } + " (" + it.views + " views)" } ?: "-")()
            }
        }
    )
}
