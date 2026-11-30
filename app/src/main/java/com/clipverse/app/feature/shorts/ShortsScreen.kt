package com.clipverse.app.feature.shorts

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.VerticalPager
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
import com.clipverse.app.data.model.ShortVideo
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

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        when {
            items.isNotEmpty() -> key(vm.tab) {
                FeedPager(
                    items = items,
                    vm = vm,
                    loggedIn = me != null,
                    onOpenUser = onOpenUser,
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
    }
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
    onLogin: () -> Unit
) {
    val ctx = LocalContext.current
    val pool = remember { ShortsPlayerPool(ctx) }
    DisposableEffect(Unit) { onDispose { pool.release() } }

    val pager = rememberPagerState { items.size }
    val current = pager.settledPage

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

    LaunchedEffect(current) {
        userPaused = false
        vm.onPageSettled(current)
    }
    LaunchedEffect(current, items.size, resumed, userPaused) {
        pool.sync(current, items, resumed && !userPaused)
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
        key = { items[it].id }
    ) { page ->
        val video = items[page]
        val slot = page % 3
        ShortPage(
            video = video,
            player = if (pool.boundPage[slot] == page) pool.playerFor(page) else null,
            isCurrent = page == current,
            portrait = pool.portrait[slot],
            buffering = pool.buffering[slot] && pool.boundPage[slot] == page,
            failed = pool.failed[page] == true,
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
            onShare = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "https://clipverse.click/s/${video.id}")
                }
                ctx.startActivity(Intent.createChooser(send, "Share"))
            }
        )
    }

    commentsFor?.let { v ->
        // always show the freshest copy of this video
        val fresh = items.firstOrNull { it.id == v.id } ?: v
        CommentsSheet(
            video = fresh,
            canComment = loggedIn,
            onSend = { vm.comment(fresh, it) },
            onLogin = {
                commentsFor = null
                onLogin()
            },
            onDismiss = { commentsFor = null }
        )
    }
}
