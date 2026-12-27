package com.clipverse.app.feature.home

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.Fmt
import com.clipverse.app.core.util.UserCache
import com.clipverse.app.core.util.VideoFrames
import com.clipverse.app.core.util.VideoUrls
import androidx.compose.ui.graphics.asImageBitmap
import com.clipverse.app.feature.join.JoinDoor
import com.clipverse.app.feature.join.JoinWhy
import com.clipverse.app.data.model.ProfileUser
import com.clipverse.app.data.model.ShortVideo

/** Home like the website: header, stories, Trending Clips, then the feed of Long videos. Tap a video = full player. */
@Composable
fun HomeScreen(
    onOpenVideo: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenUpload: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onLogin: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onWish: () -> Unit = {},
    onStyle: () -> Unit = {},
    onCamera: (com.clipverse.app.feature.glam.GlamSheet) -> Unit = {},
    onInbox: () -> Unit = {},
    vm: HomeViewModel = viewModel()
) {
    val ctx = LocalContext.current
    val me by com.clipverse.app.core.di.ServiceLocator.auth.user.collectAsState()
    val pvm: com.clipverse.app.feature.profile.ProfileViewModel = viewModel()
    LaunchedEffect(me?.uid) { me?.uid?.let { pvm.load(it) } }

    var menuFor by remember { mutableStateOf<ShortVideo?>(null) }
    var reportFor by remember { mutableStateOf<ShortVideo?>(null) }
    var showBell by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    LaunchedEffect(vm.message) {
        vm.message?.let {
            Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
            vm.consumeMessage()
        }
    }
    fun join(why: JoinWhy, v: ShortVideo, then: () -> Unit) = JoinDoor.member(why, v.user, v.uid, then)

    Column(modifier.fillMaxSize().background(Color.Black).statusBarsPadding()) {
        HomeHeader(
            unread = if (me != null) pvm.unread else 0,
            onInbox = onInbox,
            onBell = { JoinDoor.member(JoinWhy.SPACE) { showBell = true } },
            onMenu = { showMenu = true },
            onSettings = onOpenSettings
        )
        val feed = vm.feed
        when {
            feed.isNotEmpty() -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                item(key = "search") { SearchDoor(onOpenSearch) }
                if (!vm.seeAll) {
                    item(key = "stories") {
                        StoriesRow(vm.creators, onOpenUser = onOpenUser, onAdd = onOpenUpload)
                    }
                    if (me == null) item(key = "join") { com.clipverse.app.feature.join.GuestStrip(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp)) }
                    item(key = "create") { CreateRow(onWish, onStyle, onCamera, Modifier.padding(top = 12.dp)) }
                    item(key = "trendHead") { SectionHead("Trending Clips", "See All") { vm.seeAll = true } }
                    item(key = "trend") { TrendingRow(vm.trending, onOpenVideo) }
                } else {
                    item(key = "trendHead2") { SectionHead("Trending Clips", "‹ Back") { vm.seeAll = false } }
                }
                itemsIndexed(feed, key = { _, v -> v.id }) { index, v ->
                    LaunchedEffect(v.id) { if (index >= feed.size - 3) vm.loadMore() }
                    PostCard(
                        v = v,
                        mine = vm.isMine(v),
                        following = vm.iFollow(v),
                        liked = vm.isLiked(v),
                        saved = vm.isSaved(v),
                        onOpen = { onOpenVideo(v.id) },
                        onChannel = { if (v.uid.isNotBlank()) onOpenUser(v.uid) },
                        onFollow = { if (me != null) vm.toggleFollow(v) else join(JoinWhy.FOLLOW, v) { if (!vm.iFollow(v)) vm.toggleFollow(v) } },
                        onLike = { if (me != null) vm.like(v) else join(JoinWhy.LIKE, v) { if (!vm.isLiked(v)) vm.like(v) } },
                        onShare = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, com.clipverse.app.core.util.ShareLinks.video(v.id))
                            }
                            ctx.startActivity(Intent.createChooser(send, "Share"))
                        },
                        onSave = { if (me != null) vm.save(v) else join(JoinWhy.SAVE, v) { if (!vm.isSaved(v)) vm.save(v) } },
                        onMore = { menuFor = v }
                    )
                }
                item { Spacer(Modifier.height(16.dp)) }
            }

            vm.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = CvColors.Pink)
            }

            else -> Column(
                Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    vm.error ?: "No long videos yet.",
                    color = CvColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
                TextButton(onClick = { vm.load() }) { Text("Retry", color = CvColors.Pink) }
            }
        }
        // banner fixed under the feed
        if (feed.isNotEmpty()) com.clipverse.app.core.ads.FeedBanner()
    }

    menuFor?.let { v ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { menuFor = null },
            containerColor = CvColors.Surface,
            confirmButton = { TextButton(onClick = { menuFor = null }) { Text("Close", color = CvColors.TextSecondary) } },
            text = {
                Column {
                    HomeMenuRow(if (vm.isSaved(v)) "🔖  Remove from saved" else "🔖  Save") {
                        menuFor = null
                        if (me != null) vm.save(v) else join(JoinWhy.SAVE, v) { if (!vm.isSaved(v)) vm.save(v) }
                    }
                    if (!vm.isMine(v)) {
                        HomeMenuRow("🚩  Report") {
                            menuFor = null
                            join(JoinWhy.REPORT, v) { reportFor = v }
                        }
                        if (v.uid.isNotBlank()) HomeMenuRow("🚫  Block @" + v.user) {
                            menuFor = null
                            join(JoinWhy.BLOCK, v) { vm.block(v) }
                        }
                    }
                }
            }
        )
    }
    reportFor?.let { v ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { reportFor = null },
            containerColor = CvColors.Surface,
            confirmButton = { TextButton(onClick = { reportFor = null }) { Text("Cancel", color = CvColors.TextSecondary) } },
            title = { Text("Report this video", color = CvColors.TextPrimary) },
            text = {
                Column {
                    listOf("Spam or scam", "Nudity or sexual content", "Violence or dangerous acts", "Hate or harassment", "Copyright", "Other")
                        .forEach { r -> HomeMenuRow(r) { reportFor = null; vm.report(v, r) } }
                }
            }
        )
    }
    if (showBell) com.clipverse.app.feature.profile.NotificationsDialog(vm = pvm, onOpenVideo = onOpenVideo, onClose = { showBell = false })
    if (showMenu) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showMenu = false },
            containerColor = CvColors.Surface,
            confirmButton = { TextButton(onClick = { showMenu = false }) { Text("Close", color = CvColors.TextSecondary) } },
            text = {
                Column {
                    HomeMenuRow("👤  My profile") { showMenu = false; onOpenProfile() }
                    HomeMenuRow("🌐  Open ClipVerse website") { showMenu = false; com.clipverse.app.core.util.WebLauncher.openWebApp(ctx) }
                    HomeMenuRow("⚙️  Settings") { showMenu = false; onOpenSettings() }
                    if (me == null) HomeMenuRow("🔑  Join or log in") { showMenu = false; onLogin() }
                }
            }
        )
    }
}

@Composable
private fun HomeMenuRow(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = CvColors.TextPrimary,
        fontSize = 16.sp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp)
    )
}

@Composable
private fun HomeHeader(unread: Int, onInbox: () -> Unit, onBell: () -> Unit, onMenu: () -> Unit, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(CvColors.Gradient), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text("ClipVerse", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Spacer(Modifier.weight(1f))
        com.clipverse.app.feature.chat.InboxButton(onInbox, size = 40.dp)
        Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onBell), contentAlignment = Alignment.Center) {
            Text("🔔", fontSize = 20.sp)
            if (unread > 0) Box(Modifier.align(Alignment.TopEnd).padding(9.dp).size(9.dp).clip(CircleShape).background(CvColors.Pink))
        }
        Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onMenu), contentAlignment = Alignment.Center) {
            Text("☰", color = Color.White, fontSize = 22.sp)
        }
        // Settings (top right)
        Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onSettings), contentAlignment = Alignment.Center) {
            Text("⚙️", fontSize = 20.sp)
        }
    }
}

/** looks like the field of the search page and opens it */
@Composable
private fun SearchDoor(onSearch: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 6.dp).clip(RoundedCornerShape(50)).background(Color(0xFF262626)).clickable(onClickLabel = "Search", onClick = onSearch).padding(horizontal = 15.dp, vertical = 11.dp),
    verticalAlignment = Alignment.CenterVertically
) {
    Icon(Icons.Filled.Search, null, tint = Color(0xFF9CA3AF), modifier = Modifier.size(20.dp))
    Text("Search videos, people, #hashtags", color = Color(0xFF9CA3AF), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 9.dp))
}

@Composable
private fun StoriesRow(creators: List<HomeViewModel.Story>, onOpenUser: (String) -> Unit, onAdd: () -> Unit) {
    // LazyRow: only the circles on screen are drawn, so hundreds of users stay smooth
    androidx.compose.foundation.lazy.LazyRow(
        Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(creators, key = { it.uid }) { s ->
            Column(
                Modifier.width(66.dp).clickable { onOpenUser(s.uid) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.size(62.dp).border(3.dp, CvColors.Gradient, CircleShape).padding(5.dp)) {
                    StoryAvatar(s)
                }
                Spacer(Modifier.height(6.dp))
                Text(s.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        item(key = "addStory") {
            Column(Modifier.width(66.dp).clickable(onClick = onAdd), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(62.dp).border(2.dp, CvColors.Purple, CircleShape),
                    contentAlignment = Alignment.Center
                ) { Text("+", color = Color(0xFFC084FC), fontSize = 28.sp) }
                Spacer(Modifier.height(6.dp))
                Text("Add story", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SectionHead(title: String, action: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text(action, color = Color(0xFFA78BFA), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onAction))
    }
}

@Composable
private fun TrendingRow(list: List<ShortVideo>, onOpen: (String) -> Unit) {
    val screenW = LocalConfiguration.current.screenWidthDp
    val w = ((screenW - 48) / 3).dp
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        list.forEach { v ->
            Box(Modifier.width(w).height(190.dp).clip(RoundedCornerShape(15.dp)).background(Color(0xFF1A1A1A)).clickable { onOpen(v.id) }) {
                VideoThumb(v, Modifier.fillMaxSize(), showDuration = false)
                Text(
                    "▶ " + Fmt.count(v.views),
                    color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(8.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x8C000000)).padding(horizontal = 8.dp, vertical = 2.dp)
                )
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xE0000000))))
                        .padding(start = 9.dp, end = 9.dp, top = 30.dp, bottom = 9.dp)
                ) {
                    Text("@" + v.user, color = Color(0xFFD1D5DB), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(v.headline, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun PostCard(
    v: ShortVideo,
    mine: Boolean,
    following: Boolean,
    liked: Boolean,
    saved: Boolean,
    onOpen: () -> Unit,
    onChannel: () -> Unit,
    onFollow: () -> Unit,
    onLike: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onMore: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Box(Modifier.fillMaxWidth().height(8.dp).background(Color(0xFF0C0C0C)))
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelAvatar(v.uid, v.user, 40, Modifier.clickable(onClick = onChannel))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).clickable(onClick = onChannel)) {
                Text("@" + v.user, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(Fmt.ago(v.createdAt), color = Color(0xFF9CA3AF), fontSize = 12.sp)
            }
            if (!mine && v.uid.isNotBlank()) {
                Text(
                    if (following) "Following" else "Follow",
                    color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(16.dp))
                        .then(if (following) Modifier.border(1.dp, Color(0xFF3A3A3A), RoundedCornerShape(16.dp)) else Modifier.background(CvColors.Gradient))
                        .clickable(onClick = onFollow).padding(horizontal = 14.dp, vertical = 6.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                if (v.type == "short") "Short" else "Long",
                color = Color(0xFFC4B5FD), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF262626)).padding(horizontal = 9.dp, vertical = 3.dp)
            )
            Text("⋯", color = Color(0xFF9CA3AF), fontSize = 22.sp, modifier = Modifier.clickable(onClick = onMore).padding(horizontal = 8.dp))
        }
        Box(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
            VideoThumb(v, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            Box(
                Modifier.align(Alignment.Center).size(58.dp).clip(CircleShape).background(Color(0x80000000))
                    .border(2.dp, Color(0xE6FFFFFF), CircleShape),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(30.dp)) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (liked) "♥" else "♡", color = if (liked) Color(0xFFEC4899) else Color.White, fontSize = 28.sp, modifier = Modifier.clickable(onClick = onLike))
            Spacer(Modifier.width(18.dp))
            Text("💬", fontSize = 22.sp, modifier = Modifier.clickable(onClick = onOpen))
            Spacer(Modifier.width(18.dp))
            Text("➤", color = Color.White, fontSize = 22.sp, modifier = Modifier.clickable(onClick = onShare))
            Spacer(Modifier.weight(1f))
            Text("🔖", fontSize = 22.sp, modifier = Modifier.clickable(onClick = onSave).background(if (saved) Color(0x33A855F7) else Color.Transparent, CircleShape).padding(4.dp))
        }
        if (v.headline.isNotBlank()) {
            Text(v.headline, color = Color(0xFFE5E7EB), fontSize = 14.sp, modifier = Modifier.padding(horizontal = 14.dp))
        }
        Text(
            Fmt.count(v.likedBy.size.toLong()) + " likes · " + Fmt.count(v.views) + " views · " + Fmt.count(v.comments.size.toLong()) + " comments",
            color = Color(0xFF9CA3AF), fontSize = 12.sp,
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 6.dp)
        )
    }
}

@Composable
fun VideoThumb(v: ShortVideo, modifier: Modifier, showDuration: Boolean = true) {
    Box(modifier.background(CvColors.Surface)) {
        val thumb = VideoUrls.thumbnail(v.url, v.thumbAt)
        val ctx = androidx.compose.ui.platform.LocalContext.current
        if (thumb != null) {
            AsyncImage(model = thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            // old videos have no thumbnail file: take one picture from the video itself
            val frame by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, v.id) {
                value = VideoFrames.thumbnail(ctx, v)?.asImageBitmap()
            }
            val f = frame
            if (f != null) {
                androidx.compose.foundation.Image(
                    bitmap = f,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = CvColors.TextSecondary,
                    modifier = Modifier.align(Alignment.Center).size(44.dp)
                )
            }
        }
        if (showDuration && v.duration > 0) {
            Text(
                Fmt.duration(v.duration),
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xCC000000))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }
    }
}

/** Round channel picture: the person's photo, or the first letter of the name. */
/** Round picture of a person in the stories row (photo comes with the list, so nothing is loaded one by one). */
@Composable
private fun StoryAvatar(s: HomeViewModel.Story) {
    if (s.photo.isNotBlank()) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(CvColors.SurfaceHigh)) {
            AsyncImage(model = s.photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), error = androidx.compose.ui.res.painterResource(com.clipverse.app.R.drawable.default_avatar))
        }
    } else {
        ChannelAvatar(s.uid, s.name, 52)
    }
}

@Composable
fun ChannelAvatar(uid: String, name: String, size: Int, modifier: Modifier = Modifier) {
    val u by produceState<ProfileUser?>(null, uid) { value = UserCache.get(uid) }
    Box(
        modifier.size(size.dp).clip(CircleShape).background(CvColors.SurfaceHigh),
        contentAlignment = Alignment.Center
    ) {
        val photo = u?.photo.orEmpty()
        if (photo.isNotBlank()) {
            // a photo that cannot be loaded (old link, no internet): the default picture, not an empty circle
            AsyncImage(model = photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), error = androidx.compose.ui.res.painterResource(com.clipverse.app.R.drawable.default_avatar))
        } else {
            // same default picture as the website
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(com.clipverse.app.R.drawable.default_avatar),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
