package com.clipverse.app.feature.profile

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.res.painterResource
import com.clipverse.app.R
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.feature.join.JoinDoor
import com.clipverse.app.feature.join.JoinWhy
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.ui.GradientButton
import com.clipverse.app.core.util.VideoUrls
import com.clipverse.app.core.util.WebLauncher
import com.clipverse.app.data.model.ShortVideo
import java.util.Locale

/**
 * Slice 1E: Premium Profile. [uid] = null shows MY profile (edit); a uid shows that person's profile (follow).
 * All data comes from the website's Firestore (users/{uid} and videos).
 */
@Composable
fun ProfileScreen(
    modifier: Modifier = Modifier,
    uid: String? = null,
    onLogin: () -> Unit = {},
    onBack: (() -> Unit)? = null,
    onOpenWatch: (String) -> Unit = {},
    onOpenAdmin: () -> Unit = {},
    onRail: (String) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenUser: (String) -> Unit = {},
    onInbox: () -> Unit = {},
    onChat: (String) -> Unit = {},
    onPeople: (String, String) -> Unit = { _, _ -> },
    onTag: (String) -> Unit = {},
    onOpenUpload: () -> Unit = {},
    vm: ProfileViewModel = viewModel(key = "profile_${uid ?: "me"}")
) {
    val ctx = LocalContext.current
    val me by ServiceLocator.auth.user.collectAsState()
    val target = uid ?: me?.uid

    Box(modifier = modifier.fillMaxSize().background(CvColors.Background)) {
        if (target == null) {
            com.clipverse.app.feature.join.GuestPage(onEmail = { new -> JoinDoor.signUp = new; onLogin() }, onSettings = onOpenSettings)
        } else {
            LaunchedEffect(target) { vm.load(target) }
            LaunchedEffect(vm.message) {
                vm.message?.let {
                    Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
                    vm.consumeMessage()
                }
            }
            ProfileBody(vm = vm, target = target, onBack = onBack, onOpenWatch = onOpenWatch, onOpenAdmin = onOpenAdmin, onRail = onRail, onOpenSettings = onOpenSettings, onOpenUser = onOpenUser, onInbox = onInbox, onChat = onChat, onPeople = onPeople, onTag = onTag, onOpenUpload = onOpenUpload)
        }
    }
}

private fun handleOf(s: String): String =
    s.lowercase(Locale.US).replace(Regex("[^a-z0-9._]+"), "_").trim('_').ifBlank { "user" }

private fun count(n: Long): String = when {
    n >= 1_000_000 -> String.format(Locale.US, "%.1fM", n / 1_000_000f)
    n >= 1_000 -> String.format(Locale.US, "%.1fK", n / 1_000f)
    else -> n.toString()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileBody(
    vm: ProfileViewModel,
    target: String,
    onBack: (() -> Unit)?,
    onOpenWatch: (String) -> Unit,
    onOpenAdmin: () -> Unit,
    onRail: (String) -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenUser: (String) -> Unit = {},
    onInbox: () -> Unit = {},
    onChat: (String) -> Unit = {},
    onPeople: (String, String) -> Unit = { _, _ -> },
    onTag: (String) -> Unit = {},
    onOpenUpload: () -> Unit = {}
) {
    val ctx = LocalContext.current
    val me by ServiceLocator.auth.user.collectAsState()
    val isMe = me?.uid == target
    val u = vm.user

    val name = (u?.name?.ifBlank { null } ?: if (isMe) me?.name else null)?.ifBlank { null } ?: "ClipVerse user"
    val handle = if (isMe && !me?.email.isNullOrBlank()) handleOf(me!!.email.substringBefore("@")) else handleOf(name)
    val photo = u?.photo?.ifBlank { null } ?: if (isMe) me?.photoUrl else null

    var editing by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var askLogout by remember { mutableStateOf(false) }
    var showBell by remember { mutableStateOf(false) }
    var showBlocked by remember { mutableStateOf(false) }
    var showSafe by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<ShortVideo?>(null) }
    var privacyFor by remember { mutableStateOf<ShortVideo?>(null) }
    var deleteFor by remember { mutableStateOf<ShortVideo?>(null) }
    var showDash by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<ShortVideo?>(null) }

    val tabs = if (isMe) listOf("▶ Videos", "⚡ Shorts", "♥ Liked", "🔖 Saved") else listOf("▶ Videos", "⚡ Shorts")
    val list: List<ShortVideo>? = when (vm.tab) {
        0 -> vm.videos // ALL videos: Long + Shorts
        1 -> vm.videos.filter { it.type == "short" }
        2 -> vm.liked
        else -> vm.saved
    }
    val hidden = u?.isPrivate == true && !isMe

    Row(Modifier.fillMaxSize()) {
    if (isMe) com.clipverse.app.feature.library.SideRail(uid = target, selected = null, onSelect = onRail)
    Box(Modifier.weight(1f).fillMaxHeight()) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // ---------------- header ----------------
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().aspectRatio(2.5f)) {
                    val cover = u?.cover.orEmpty()
                    if (cover.isNotBlank()) {
                        AsyncImage(
                            model = cover,
                            contentDescription = "Cover photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        // same default banner as the website
                        Image(
                            painter = painterResource(R.drawable.default_cover),
                            contentDescription = "Cover photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(listOf(Color(0x33000000), Color.Transparent, Color(0x99000000)))
                        )
                    )
                    if (isMe) {
                        ProfileTopButtons(
                            unread = vm.unread,
                            onBell = { showBell = true },
                            onMore = { showMore = true },
                            onInbox = onInbox,
                            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(10.dp)
                        )
                    }
                    if (onBack != null) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.statusBarsPadding().padding(6.dp)
                        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White) }
                    }
                }
                // round avatar overlapping the cover
                Box(
                    modifier = Modifier
                        .padding(start = 16.dp)
                        .offset(y = (-48).dp)
                        .size(104.dp)
                        .border(3.dp, CvColors.Gradient, CircleShape)
                        .padding(4.dp)
                        .clip(CircleShape)
                        .background(CvColors.SurfaceHigh),
                    contentAlignment = Alignment.Center
                ) {
                    if (!photo.isNullOrBlank()) {
                        AsyncImage(
                            model = photo,
                            contentDescription = "Profile photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        // same default picture as the website
                        Image(
                            painter = painterResource(R.drawable.default_avatar),
                            contentDescription = "Profile photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Column(Modifier.offset(y = (-36).dp).padding(horizontal = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            name,
                            color = CvColors.TextPrimary,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (u?.verified == true) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "✓",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clip(CircleShape).background(CvColors.Purple).padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text("@$handle", color = CvColors.TextSecondary, fontSize = 14.sp)
                    com.clipverse.app.feature.join.FounderPill(target, name, photo, isMe, Modifier.padding(top = 8.dp))
                    if (!u?.bio.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(u!!.bio, color = CvColors.TextPrimary, fontSize = 14.sp)
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Stat(count(vm.videos.size.toLong()), "Videos", Modifier.weight(1f))
                        // the lists of a private profile are only for its owner
                        Stat(count(vm.followers), "Followers", Modifier.weight(1f), if (hidden) null else ({ onPeople(target, "followers") }))
                        Stat(count((u?.following?.size ?: 0).toLong()), "Following", Modifier.weight(1f), if (hidden) null else ({ onPeople(target, "following") }))
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (isMe) {
                            ActionPill("Edit Profile", filled = true, modifier = Modifier.weight(1f)) { editing = true }
                        } else {
                            ActionPill(
                                text = if (vm.iFollow) "Following" else "Follow",
                                filled = !vm.iFollow,
                                modifier = Modifier.weight(1f)
                            ) { if (me != null) vm.toggleFollow() else JoinDoor.open(JoinWhy.FOLLOW, name, target) { if (!vm.iFollow) vm.toggleFollow() } }
                            ActionPill("Message", filled = vm.iFollow, modifier = Modifier.weight(1f)) { JoinDoor.member(JoinWhy.CHAT, name, target) { onChat(target) } }
                        }
                        ActionPill(if (isMe) "Share Profile" else "Share", filled = false, modifier = Modifier.weight(if (isMe) 1f else .7f)) {
                            val slug = name.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "user" }
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, com.clipverse.app.core.util.ShareLinks.user(target, slug))
                            }
                            ctx.startActivity(Intent.createChooser(send, "Share profile"))
                        }
                    }
                    if (isMe) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = { WebLauncher.openWebApp(ctx) }) { Text("Open ClipVerse web", color = CvColors.Pink, fontSize = 13.sp) }
                            // Log out is in Settings now
                            TextButton(onClick = onOpenSettings) { Text("⚙️ Settings", color = CvColors.TextSecondary, fontSize = 13.sp) }
                        }
                    }

                    // tabs
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth()) {
                        tabs.forEachIndexed { i, label ->
                            val on = vm.tab == i
                            Column(
                                modifier = Modifier.weight(1f).clickable { vm.selectTab(i) }.padding(top = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    label,
                                    color = if (on) CvColors.TextPrimary else CvColors.TextSecondary,
                                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 13.sp,
                                    maxLines = 1
                                )
                                Spacer(Modifier.height(8.dp))
                                Box(
                                    Modifier.fillMaxWidth().height(2.dp)
                                        .background(if (on) CvColors.Pink else Color.Transparent)
                                )
                            }
                        }
                    }
                }
            }
        }

        // ---------------- states ----------------
        if (vm.loading && u == null && vm.videos.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CvColors.Pink)
                }
            }
        } else if (vm.error != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(vm.error.orEmpty(), color = CvColors.TextSecondary, textAlign = TextAlign.Center)
                    TextButton(onClick = { vm.reload() }) { Text("Retry", color = CvColors.Pink) }
                }
            }
        } else if (hidden) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "This profile is private.",
                    color = CvColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(32.dp)
                )
            }
        } else if (list == null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CvColors.Pink, modifier = Modifier.size(28.dp))
                }
            }
        } else if (list.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    when (vm.tab) {
                        2 -> "Videos you like will show here."
                        3 -> "Videos you save will show here."
                        else -> if (isMe) "No videos yet. Tap + to upload." else "No videos yet."
                    },
                    color = CvColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(32.dp)
                )
            }
        } else {
            items(list, key = { it.id }) { v ->
                Column {
                    VideoTile(v, if (isMe && (vm.tab == 0 || vm.tab == 1)) ({ menuFor = v }) else null) { if (v.type == "long") onOpenWatch(v.id) else viewing = v }
                    if (isMe && v.isPublic) MonetizeToggle(vm.monetizationApproved, v.monetized) { vm.setMonetized(v.id, it) }
                }
            }
        }
        // ---------------- hidden by the copyright check (only you see this part) ----------------
        val mine = if (isMe && (vm.tab == 0 || vm.tab == 1)) vm.hiddenVideos.filter { vm.tab == 0 || it.video.type == "short" } else emptyList()
        if (mine.isNotEmpty() && !vm.loading && vm.error == null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)
                        .background(CvColors.Pink.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Text("🔒 Hidden: copyright (${mine.size})", color = CvColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "These videos look like copyrighted content (a film, TV, a song video or another app's video). Only you can see them. Upload videos you made yourself to reach everyone.",
                        color = CvColors.TextSecondary, fontSize = 12.sp
                    )
                }
            }
            items(mine, key = { "hidden_" + it.video.id }) { h ->
                Box {
                    VideoTile(h.video) { viewing = h.video }
                    Text(
                        "🔒 Only you",
                        color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.TopStart).padding(4.dp)
                            .background(Color(0xCC000000), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(24.dp).navigationBarsPadding()) }
    }
    }
    }

    if (showMore && isMe) {
        ProfileMoreDialog(
            isPrivate = u?.isPrivate == true,
            isAdmin = vm.isAdmin,
            onAdmin = onOpenAdmin,
            onDashboard = { showDash = true },
            onTogglePrivate = { vm.togglePrivate() },
            onBlocked = { showBlocked = true },
            onInvite = { inviteFriends(ctx) },
            onLogout = { askLogout = true },
            onClose = { showMore = false },
            onSettings = onOpenSettings,
            onSafe = { showSafe = true }
        )
    }
    if (askLogout) androidx.compose.material3.AlertDialog(
        onDismissRequest = { askLogout = false },
        containerColor = CvColors.Surface,
        title = { Text("Log out?", color = CvColors.TextPrimary) },
        text = { Text("You will need your email and password (or Google) to log in again.", color = CvColors.TextSecondary) },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { askLogout = false; ServiceLocator.auth.signOut() }) { Text("Log out", color = CvColors.Pink) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { askLogout = false }) { Text("Cancel", color = CvColors.TextSecondary) } }
    )
    if (showBell && isMe) NotificationsDialog(vm = vm, onOpenVideo = onOpenWatch, onClose = { showBell = false })
    if (showBlocked && isMe && !showSafe) BlockedDialog(vm = vm, onClose = { showBlocked = false })
    if (showDash && isMe) DashboardDialog(vm = vm, onClose = { showDash = false })

    viewing?.let {
        VideoViewerDialog(
            video = it, onDismiss = { viewing = null }, follower = vm.iFollow, onOpenUser = { x -> if (x != target) onOpenUser(x) }, list = list.orEmpty(), onTag = onTag, onOpenUpload = onOpenUpload,
            onPrivacy = { v -> viewing = null; privacyFor = v }, onDelete = { v -> viewing = null; vm.deleteVideo(v) }
        )
    }

    // ---- menu of my own video: Privacy, Delete ----
    menuFor?.let { v ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { menuFor = null }, containerColor = CvColors.Surface,
            confirmButton = { androidx.compose.material3.TextButton(onClick = { menuFor = null }) { Text("Close", color = CvColors.TextSecondary) } },
            text = {
                Column {
                    MenuLine("🔒  Privacy: " + v.audience.label) { menuFor = null; viewing = null; privacyFor = v }
                    MenuLine("🗑  Delete video", danger = true) { menuFor = null; viewing = null; deleteFor = v }
                }
            }
        )
    }
    privacyFor?.let { v -> com.clipverse.app.feature.safe.VideoPrivacySheet(v, onChanged = { privacyFor = null; vm.privacyChanged() }, onDismiss = { privacyFor = null }) }
    deleteFor?.let { v ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleteFor = null }, containerColor = CvColors.Surface,
            title = { Text("Delete this video?", color = CvColors.TextPrimary) },
            text = { Text("This cannot be undone.", color = CvColors.TextSecondary) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { deleteFor = null; vm.deleteVideo(v) }) { Text("Delete", color = CvColors.Error) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { deleteFor = null }) { Text("Cancel", color = CvColors.TextSecondary) } }
        )
    }
    if (showSafe && isMe) androidx.compose.ui.window.Dialog(onDismissRequest = { showSafe = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        com.clipverse.app.core.ui.WholeScreen()
        com.clipverse.app.feature.safe.SafeModeScreen(vm.user?.uid.orEmpty().ifBlank { ServiceLocator.auth.user.value?.uid.orEmpty() }, u?.isPrivate, { vm.togglePrivate() }, { showBlocked = true }, { showSafe = false })
        if (showBlocked) BlockedDialog(vm = vm, onClose = { showBlocked = false })
    }

    if (editing && isMe) {
        EditProfileSheet(
            vm = vm,
            currentPhoto = photo,
            currentCover = u?.cover.orEmpty(),
            currentBio = u?.bio.orEmpty(),
            currentName = u?.name.orEmpty(),
            onClose = { editing = false }
        )
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(CvColors.Surface)
            .border(1.dp, CvColors.Outline, RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClickLabel = "Show $label", onClick = onClick) else Modifier)
            .padding(vertical = 10.dp)
    ) {
        Text(value, color = CvColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(label, color = CvColors.TextSecondary, fontSize = 12.sp)
    }
}

@Composable
private fun ActionPill(text: String, filled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(21.dp))
            .then(if (filled) Modifier.background(CvColors.Gradient) else Modifier.border(1.dp, CvColors.Outline, RoundedCornerShape(21.dp)))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = CvColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

/**
 * Monetization under one of your videos.
 * Not approved yet: grey "Monetization Locked" (no $ badge). Approved: green $ = ON, grey $ = OFF (OFF is the default).
 */
@Composable
private fun MonetizeToggle(approved: Boolean, on: Boolean, onChange: (Boolean) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Row(
        Modifier.fillMaxWidth().clickable {
            if (approved) onChange(!on)
            else android.widget.Toast.makeText(ctx, "Monetization Locked: reach 500 Verscribers + 5000 Views, apply in Earnings and wait for approval.", android.widget.Toast.LENGTH_LONG).show()
        }.padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!approved) {
            Text("🔒", fontSize = 14.sp)
        } else {
            Box(
                Modifier.size(20.dp).clip(CircleShape).background(if (on) Color(0xFF22C55E) else Color(0xFF4B4B55)),
                contentAlignment = Alignment.Center
            ) { Text("$", color = if (on) Color.Black else Color(0xFFB5B5BD), fontWeight = FontWeight.Bold, fontSize = 12.sp) }
        }
        Spacer(Modifier.width(5.dp))
        Text(
            if (!approved) "Monetization\nLocked" else if (on) "Monetization\nON" else "Monetization\nOFF",
            color = if (approved && on) Color(0xFF22C55E) else CvColors.TextSecondary,
            fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2
        )
    }
}

@Composable
private fun VideoTile(v: ShortVideo, onMore: (() -> Unit)? = null, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(if (v.type == "short") 0.62f else 1.2f)
            .background(CvColors.Surface)
            .clickable(onClick = onClick)
    ) {
        val thumb = VideoUrls.thumbnail(v.url, v.thumbAt)
        if (thumb != null) {
            AsyncImage(model = thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = CvColors.TextSecondary,
                modifier = Modifier.align(Alignment.Center).size(36.dp)
            )
        }
        Box(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000))))
                .padding(6.dp)
        ) {
            Text("▶ ${count(v.views)}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        if (!v.isPublic) Box(Modifier.align(Alignment.TopStart).padding(5.dp)) { com.clipverse.app.feature.safe.AudienceBadge(v.audience, small = true) }
        if (onMore != null) Text("⋮", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(32.dp).clip(CircleShape).background(Color(0x66000000)).clickable(onClickLabel = "Privacy and delete", onClick = onMore).padding(top = 2.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditProfileSheet(
    vm: ProfileViewModel,
    currentPhoto: String?,
    currentCover: String,
    currentBio: String,
    currentName: String,
    onClose: () -> Unit
) {
    var bio by remember { mutableStateOf(currentBio) }
    var name by remember { mutableStateOf(currentName) }
    var newPhoto by remember { mutableStateOf<Uri?>(null) }
    var newCover by remember { mutableStateOf<Uri?>(null) }
    var removePhoto by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) {
            newPhoto = u
            removePhoto = false
        }
    }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) newCover = u
    }
    val imageOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

    ModalBottomSheet(onDismissRequest = { if (!vm.saving) onClose() }, containerColor = CvColors.Surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Text("Edit Profile", color = CvColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))

            // cover
            Box(
                Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(14.dp)).background(CvColors.SurfaceHigh)
            ) {
                val model: Any? = newCover ?: currentCover.ifBlank { null }
                if (model != null) {
                    AsyncImage(model = model, contentDescription = "Cover", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            TextButton(onClick = { coverPicker.launch(imageOnly) }) { Text("Change cover photo", color = CvColors.Pink) }

            // photo
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(72.dp).clip(CircleShape).background(CvColors.SurfaceHigh),
                    contentAlignment = Alignment.Center
                ) {
                    val model: Any? = if (removePhoto) null else (newPhoto ?: currentPhoto)
                    if (model != null) {
                        AsyncImage(model = model, contentDescription = "Photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
                Column(Modifier.padding(start = 12.dp)) {
                    TextButton(onClick = { photoPicker.launch(imageOnly) }) { Text("Change profile photo", color = CvColors.Pink) }
                    TextButton(onClick = {
                        removePhoto = true
                        newPhoto = null
                    }) { Text("Remove photo", color = CvColors.TextSecondary) }
                }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                label = { Text("Name") },
                singleLine = true,
                supportingText = { Text("${name.trim().length}/40", color = CvColors.TextSecondary) },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = CvColors.TextPrimary,
                    unfocusedTextColor = CvColors.TextPrimary,
                    focusedBorderColor = CvColors.Pink,
                    unfocusedBorderColor = CvColors.Outline,
                    cursorColor = CvColors.Pink,
                    focusedLabelColor = CvColors.Pink,
                    unfocusedLabelColor = CvColors.TextSecondary
                )
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = bio,
                onValueChange = { bio = it.take(200) },
                label = { Text("Bio") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = CvColors.TextPrimary,
                    unfocusedTextColor = CvColors.TextPrimary,
                    focusedBorderColor = CvColors.Pink,
                    unfocusedBorderColor = CvColors.Outline,
                    cursorColor = CvColors.Pink,
                    focusedLabelColor = CvColors.Pink,
                    unfocusedLabelColor = CvColors.TextSecondary
                )
            )
            Spacer(Modifier.height(18.dp))
            if (vm.saving) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CvColors.Pink)
                }
            } else {
                GradientButton(
                    text = "Save",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { vm.saveProfile(name, bio, newPhoto, newCover, removePhoto) { onClose() } }
                )
                TextButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Cancel", color = CvColors.TextSecondary)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

/** Slim icon bar on the left of my own profile (same list as the website). */
@Composable
private fun ProfileRail(onTab: (Int) -> Unit, onSoon: (String) -> Unit) {
    val items = listOf(
        Triple("🧭", "Explore", -1),
        Triple("⚡", "Shorts", 1),
        Triple("👥", "Subs", -1),
        Triple("📚", "Library", 3),
        Triple("🕘", "History", -1),
        Triple("▶", "Videos", 0),
        Triple("⏰", "Later", 3),
        Triple("👍", "Liked", 2)
    )
    Column(
        modifier = Modifier
            .width(58.dp)
            .fillMaxHeight()
            .background(CvColors.Surface)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items.forEach { (icon, label, tab) ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { if (tab >= 0) onTab(tab) else onSoon("$label is available on the ClipVerse website.") }
                    .padding(vertical = 6.dp)
            ) {
                Text(icon, fontSize = 20.sp)
                Text(label, color = CvColors.TextSecondary, fontSize = 9.sp, maxLines = 1)
            }
        }
        Spacer(Modifier.height(6.dp))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CvColors.Gradient)
                .clickable { onSoon("Go Pro is coming soon.") }
                .padding(vertical = 8.dp, horizontal = 6.dp)
        ) {
            Text("👑", fontSize = 18.sp)
            Text("Go Pro", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}
