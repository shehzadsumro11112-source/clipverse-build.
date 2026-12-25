package com.clipverse.app.feature.shorts

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.data.model.DuetRef
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.data.model.SoundRef
import com.clipverse.app.feature.sounds.SoundHub
import kotlinx.coroutines.delay

/**
 * Slice 1C: the native Shorts feed (full screen, swipe up/down, double tap = like).
 * [onLogin] opens the login screen when a logged-out person tries to like / follow.
 */
@Composable
fun ShortsScreen(
    modifier: Modifier = Modifier,
    onLogin: () -> Unit = {},
    onOpenUser: (String) -> Unit = {},
    onOpenUpload: () -> Unit = {},
    onWish: () -> Unit = {},
    vm: ShortsViewModel = viewModel()
) {
    val ctx = LocalContext.current
    val me by ServiceLocator.auth.user.collectAsState()
    val items = vm.items

    LaunchedEffect(vm.message) {
        vm.message?.let {
            Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
            vm.consumeMessage()
        }
    }

    // the banner only takes room once an ad has arrived; until then the video fills the screen as before
    var bannerShown by remember { mutableStateOf(false) }
    // the feed banner sits UNDER the videos (never on top of one)
    Column(modifier = modifier.fillMaxSize().background(Color.Black)) {
    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        when {
            items.isNotEmpty() -> key(vm.tab) {
                FeedPager(
                    items = items,
                    vm = vm,
                    loggedIn = me != null,
                    onOpenUser = onOpenUser,
                    onOpenUpload = onOpenUpload,
                    adBelow = bannerShown,
                    onLogin = {
                        Toast.makeText(ctx, "Log in to continue", Toast.LENGTH_SHORT).show()
                        onLogin()
                    }
                )
            }

            vm.loading -> CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = CvColors.Pink
            )

            else -> Column(
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = vm.error ?: when {
                        vm.tab != "following" -> "No Shorts yet."
                        me == null -> "Log in and follow creators to see their Shorts here."
                        else -> "No Shorts from the creators you follow yet."
                    },
                    color = CvColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { vm.load() }) { Text("Retry", color = CvColors.Pink) }
            }
        }

        // ---- top tabs: Following | For You (like TikTok) ----
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TopTab("Following", vm.tab == "following") { vm.selectTab("following") }
            Text("|", color = Color.White.copy(alpha = 0.4f), fontSize = 14.sp, modifier = Modifier.padding(horizontal = 14.dp))
            TopTab("For You", vm.tab == "foryou") { vm.selectTab("foryou") }
        }
        // on very low screens it would lie on the Follow button
        if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp >= 680) com.clipverse.app.feature.wish.WishPill(onWish, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 50.dp, end = 10.dp))
    }
    com.clipverse.app.core.ads.FeedBanner(onLoaded = { bannerShown = it })
    // the bottom bar lies over this screen: keep the banner just above it
    if (bannerShown) Spacer(Modifier.navigationBarsPadding().height(60.dp))
    }
}

@Composable
private fun MenuRow(text: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(
        text = text,
        color = if (danger) CvColors.Error else CvColors.TextPrimary,
        fontSize = 16.sp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp)
    )
}

@Composable
private fun TopTab(text: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = if (selected) 1f else 0.6f),
            fontSize = 17.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            style = androidx.compose.ui.text.TextStyle(
                shadow = androidx.compose.ui.graphics.Shadow(Color(0x99000000), androidx.compose.ui.geometry.Offset(0f, 2f), 6f)
            )
        )
        Spacer(Modifier.height(3.dp))
        Box(
            Modifier
                .width(24.dp)
                .height(2.dp)
                .background(if (selected) Color.White else Color.Transparent)
        )
    }
}

@Composable
private fun FeedPager(
    items: List<ShortVideo>,
    vm: ShortsViewModel,
    loggedIn: Boolean,
    onOpenUser: (String) -> Unit,
    onOpenUpload: () -> Unit = {},
    adBelow: Boolean = false,
    onLogin: () -> Unit
) {
    val ctx = LocalContext.current
    val pool = remember { ShortsPlayerPool(ctx) }
    DisposableEffect(Unit) { onDispose { pool.release() } }

    val pager = rememberPagerState { items.size }
    // TikTok-like: the next video becomes "current" as soon as the swipe passes halfway (not after the animation ends).
    val current = pager.currentPage
    // History list (My Verse side bar): remember each Short that is opened.
    LaunchedEffect(current) {
        items.getOrNull(current)?.let { com.clipverse.app.core.util.LocalLists.addHistory(ctx, ServiceLocator.auth.user.value?.uid, it.id) }
    }

    // Pause when the app goes to the background (or another screen), resume when it comes back.
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) resumed = false
            else if (event == Lifecycle.Event.ON_RESUME) resumed = true
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var userPaused by remember { mutableStateOf(false) }
    var commentsFor by remember { mutableStateOf<ShortVideo?>(null) }
    var menuFor by remember { mutableStateOf<ShortVideo?>(null) }
    var reportFor by remember { mutableStateOf<ShortVideo?>(null) }
    var deleteFor by remember { mutableStateOf<ShortVideo?>(null) }
    var privacyFor by remember { mutableStateOf<ShortVideo?>(null) }
    var soundFor by remember { mutableStateOf<ShortVideo?>(null) }

    // feed interstitial: after every 5 videos, when the person moves on (never in the middle of a video)
    var adPause by remember { mutableStateOf(false) }
    var lastPage by remember { mutableStateOf(current) }
    LaunchedEffect(current) {
        userPaused = false
        vm.onPageSettled(current)
        if (current != lastPage) {
            lastPage = current
            adPause = com.clipverse.app.core.ads.FeedAds.betweenVideos(com.clipverse.app.core.util.findActivity(ctx)) { adPause = false }
        }
    }
    LaunchedEffect(current, items.size, resumed, userPaused, adPause) {
        pool.sync(current, items, resumed && !userPaused && !adPause)
        // TikTok-like: the start of the next 3 videos is downloaded in the background, so a swipe plays at once
        com.clipverse.app.core.util.VideoPrefetch.ahead(ctx, items.drop(current + 1).take(3).map { it.url })
    }
    // A video that cannot be played on any link: show the message briefly, then go to the next one.
    LaunchedEffect(pool.failed[current]) {
        if (pool.failed[current] == true) {
            delay(1500)
            if (current + 1 < items.size) pager.animateScrollToPage(current + 1)
        }
    }

    VerticalPager(
        state = pager,
        modifier = Modifier.fillMaxSize(),
        beyondViewportPageCount = 1,
        // Light swipe is enough (20% of the screen) and the snap animation is fast.
        flingBehavior = PagerDefaults.flingBehavior(
            state = pager,
            snapAnimationSpec = spring(stiffness = Spring.StiffnessMedium),
            snapPositionalThreshold = 0.2f
        ),
        key = { items[it].id }
    ) { page ->
        val video = items[page]
        val slot = page % 3
        ShortPage(
            video = video,
            player = if (pool.boundPage[slot] == page) pool.playerFor(page) else null,
            isCurrent = page == current,
            adBelow = adBelow,
            portrait = pool.portrait[slot],
            buffering = pool.buffering[slot] && pool.boundPage[slot] == page,
            failed = pool.failed[page] == true,
            failedInfo = pool.failedInfo[page].orEmpty(),
            paused = userPaused && page == current,
            liked = vm.isLiked(video),
            likeCount = video.likedBy.size,
            commentCount = video.comments.size,
            canFollow = vm.canFollow(video),
            isFollowing = video.uid in vm.following,
            onTogglePause = { userPaused = !userPaused },
            onDoubleTapLike = { if (loggedIn) vm.like(video, toggle = false) else onLogin() },
            onLikeButton = { if (loggedIn) vm.like(video, toggle = true) else onLogin() },
            onFollow = { if (loggedIn) vm.toggleFollow(video) else onLogin() },
            onComments = { commentsFor = video },
            onUserClick = { if (video.uid.isNotBlank()) onOpenUser(video.uid) },
            onMore = { menuFor = video },
            onSound = { soundFor = video },
            onShare = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, com.clipverse.app.core.util.ShareLinks.video(video.id))
                }
                ctx.startActivity(Intent.createChooser(send, "Share"))
            }
        )
    }

    // ---- three-dots menu ----
    menuFor?.let { v ->
        val fresh = items.firstOrNull { it.id == v.id } ?: v
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { menuFor = null },
            confirmButton = { TextButton(onClick = { menuFor = null }) { Text("Close", color = CvColors.TextSecondary) } },
            containerColor = CvColors.Surface,
            text = {
                Column {
                    // a video that is not public cannot be shared, saved or used by others
                    if (vm.isMine(fresh)) MenuRow("🔒  Privacy: " + fresh.audience.label) { menuFor = null; privacyFor = fresh }
                    if (fresh.isPublic) MenuRow("↗  Share") {
                        menuFor = null
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, com.clipverse.app.core.util.ShareLinks.video(fresh.id))
                        }
                        ctx.startActivity(Intent.createChooser(send, "Share"))
                    }
                    if (fresh.isPublic && (!fresh.noDuet || vm.isMine(fresh))) MenuRow("🎭  Duet") {
                        menuFor = null
                        if (loggedIn) {
                            SoundHub.pending = null
                            SoundHub.duet = DuetRef(fresh.id, fresh.url, fresh.user)
                            Toast.makeText(ctx, "Record or choose your video for the Duet", Toast.LENGTH_LONG).show()
                            onOpenUpload()
                        } else onLogin()
                    }
                    if (fresh.isPublic) MenuRow("♪  Use this sound") {
                        menuFor = null
                        if (loggedIn) {
                            SoundHub.duet = null
                            SoundHub.pending = SoundRef.of(fresh)
                            Toast.makeText(ctx, "Sound selected. Record or choose your video.", Toast.LENGTH_LONG).show()
                            onOpenUpload()
                        } else onLogin()
                    }
                    if (fresh.isPublic) MenuRow(if (vm.isSoundSaved(fresh)) "♪  Remove saved sound" else "♪  Save sound") {
                        menuFor = null
                        if (loggedIn) vm.toggleSaveSound(fresh) else onLogin()
                    }
                    if (fresh.isPublic) MenuRow(if (vm.isSaved(fresh)) "🔖  Remove from saved" else "🔖  Save") {
                        menuFor = null
                        if (loggedIn) vm.toggleSave(fresh) else onLogin()
                    }
                    if (!vm.isMine(fresh)) {
                        MenuRow("🚩  Report") {
                            menuFor = null
                            if (loggedIn) reportFor = fresh else onLogin()
                        }
                        if (vm.canFollow(fresh)) {
                            MenuRow("🚫  Block @" + fresh.user) {
                                menuFor = null
                                if (loggedIn) vm.block(fresh) else onLogin()
                            }
                        }
                    } else {
                        MenuRow("🗑  Delete video", danger = true) {
                            menuFor = null
                            deleteFor = fresh
                        }
                    }
                }
            }
        )
    }
    privacyFor?.let { v -> com.clipverse.app.feature.safe.VideoPrivacySheet(v, onChanged = { now -> privacyFor = null; vm.privacyChanged(v, now) }, onDismiss = { privacyFor = null }) }
    com.clipverse.app.core.safe.NoScreenshots(items.getOrNull(current)?.isPublic == false)
    soundFor?.takeIf { it.isPublic }?.let { v ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { soundFor = null },
            confirmButton = { TextButton(onClick = { soundFor = null }) { Text("Close", color = CvColors.TextSecondary) } },
            containerColor = CvColors.Surface,
            title = { Text("♪ " + v.soundBy.ifBlank { "Original audio · " + v.user }, color = CvColors.TextPrimary, fontSize = 16.sp) },
            text = {
                Column {
                    MenuRow("♪  Use this sound") {
                        soundFor = null
                        if (loggedIn) {
                            SoundHub.duet = null
                            SoundHub.pending = SoundRef.of(v)
                            Toast.makeText(ctx, "Sound selected. Record or choose your video.", Toast.LENGTH_LONG).show()
                            onOpenUpload()
                        } else onLogin()
                    }
                    MenuRow(if (vm.isSoundSaved(v)) "♪  Remove saved sound" else "♪  Save sound") {
                        soundFor = null
                        if (loggedIn) vm.toggleSaveSound(v) else onLogin()
                    }
                }
            }
        )
    }
    reportFor?.let { v ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { reportFor = null },
            confirmButton = { TextButton(onClick = { reportFor = null }) { Text("Cancel", color = CvColors.TextSecondary) } },
            containerColor = CvColors.Surface,
            title = { Text("Report this video", color = CvColors.TextPrimary) },
            text = {
                Column {
                    listOf("Spam or scam", "Nudity or sexual content", "Violence or dangerous acts", "Hate or harassment", "Copyright", "Other")
                        .forEach { reason ->
                            MenuRow(reason) {
                                reportFor = null
                                vm.report(v, reason)
                            }
                        }
                }
            }
        )
    }
    deleteFor?.let { v ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleteFor = null },
            containerColor = CvColors.Surface,
            title = { Text("Delete this video?", color = CvColors.TextPrimary) },
            text = { Text("This cannot be undone. The video will also disappear from the website.", color = CvColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    deleteFor = null
                    vm.delete(v)
                }) { Text("Delete", color = CvColors.Error) }
            },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("Cancel", color = CvColors.TextSecondary) } }
        )
    }

    commentsFor?.let { v ->
        // always show the freshest copy of this video
        val fresh = items.firstOrNull { it.id == v.id } ?: v
        CommentsSheet(
            video = fresh,
            canComment = loggedIn,
            myUid = vm.user?.uid.orEmpty(),
            onSend = { text, re -> vm.comment(fresh, text, re) },
            onLikeComment = { vm.likeComment(fresh, it) },
            onLogin = {
                commentsFor = null
                onLogin()
            },
            onDismiss = { commentsFor = null },
            follower = fresh.uid in vm.following,
            onDeleted = { vm.commentDeleted(fresh.id, it) },
            onBlock = { vm.blockedPerson(it.uid) }
        )
    }
}
