@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.feature.watch

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.feature.join.JoinDoor
import com.clipverse.app.feature.join.JoinWhy
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.Fmt
import com.clipverse.app.core.util.VideoUrls
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.feature.home.ChannelAvatar
import com.clipverse.app.feature.home.VideoThumb
import com.clipverse.app.feature.shorts.CommentIcon
import com.clipverse.app.feature.shorts.CommentsSheet
import kotlinx.coroutines.delay

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Slice 1F: full player (play, pause, seek, full screen) + Like / Subscribe / Share / Save / Comments + Up Next. */
@Composable
fun WatchScreen(
    id: String,
    onBack: () -> Unit,
    onOpenVideo: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onTag: (String) -> Unit = {},
    onOpenUpload: () -> Unit = {},
    vm: WatchViewModel = viewModel()
) {
    val ctx = LocalContext.current
    LaunchedEffect(id) {
        vm.load(id)
        com.clipverse.app.core.util.LocalLists.addHistory(ctx, ServiceLocator.auth.user.value?.uid, id)
    }
    LaunchedEffect(vm.message) {
        vm.message?.let {
            Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
            vm.consumeMessage()
        }
    }
    val v = vm.video
    if (v == null) {
        Column(
            Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = CvColors.TextPrimary)
                }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (vm.error != null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                        Text(vm.error.orEmpty(), color = CvColors.TextSecondary, textAlign = TextAlign.Center)
                        TextButton(onClick = { vm.load(id) }) { Text("Retry", color = CvColors.Pink) }
                    }
                } else {
                    CircularProgressIndicator(color = CvColors.Pink)
                }
            }
        }
    } else {
        WatchContent(v, vm, onBack, onOpenVideo, onOpenUser, onTag, onOpenUpload)
    }
}

@Composable
private fun WatchContent(
    v: ShortVideo,
    vm: WatchViewModel,
    onBack: () -> Unit,
    onOpenVideo: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onTag: (String) -> Unit = {},
    onOpenUpload: () -> Unit = {}
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val me by ServiceLocator.auth.user.collectAsState() // recompose when someone logs in / out
    val loggedIn = me != null
    // somebody without an account is asked first; what was wanted is done right after joining
    fun join(why: JoinWhy, then: () -> Unit) = JoinDoor.member(why, v.user, v.uid, then)

    // ---------------- player ----------------
    // the player can come from the mini player (then it keeps playing where it was)
    val acquired = remember(v.id) { WatchPlayerHolder.acquire(ctx, v) }
    val exo = acquired.first
    val reused = acquired.second
    val candidates = remember(v.id) { VideoUrls.candidates(v.url) }
    var attempt by remember(v.id) { mutableIntStateOf(0) }
    var failed by remember(v.id) { mutableStateOf(false) }
    var isPlaying by remember(v.id) { mutableStateOf(false) }
    var buffering by remember(v.id) { mutableStateOf(true) }
    var pos by remember(v.id) { mutableLongStateOf(0L) }
    var dur by remember(v.id) { mutableLongStateOf(0L) }

    DisposableEffect(exo) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
            }

            override fun onPlayerError(error: PlaybackException) {
                val next = attempt + 1
                if (next < candidates.size) { // try the next quality / link from where we were
                    attempt = next
                    val at = exo.currentPosition
                    exo.setMediaItem(MediaItem.fromUri(candidates[next]), at)
                    exo.prepare()
                } else {
                    failed = true
                }
            }
        }
        exo.addListener(l)
        isPlaying = exo.isPlaying
        buffering = exo.playbackState == Player.STATE_BUFFERING
        if (!reused) {
            exo.setMediaItem(MediaItem.fromUri(candidates[0]))
            exo.prepare()
        }
        exo.volume = com.clipverse.app.core.util.CopyrightMute.volume(v)
        exo.playWhenReady = true
        onDispose {
            exo.removeListener(l)
            WatchPlayerHolder.disposed(exo) // released, unless it became the mini player
        }
    }
    LaunchedEffect(exo) {
        while (true) {
            pos = exo.currentPosition
            dur = exo.duration.coerceAtLeast(0L)
            delay(250)
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, exo) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) exo.pause() }
        lifecycleOwner.lifecycle.addObserver(o)
        onDispose { lifecycleOwner.lifecycle.removeObserver(o) }
    }

    // the video waits while somebody joins
    val asking = JoinDoor.ask != null || JoinDoor.welcoming || com.clipverse.app.core.ads.AdConsent.open
    var waits by remember(exo) { mutableStateOf(false) }
    LaunchedEffect(asking, exo) { if (asking) { if (exo.playWhenReady) { waits = true; exo.pause() } } else if (waits) { waits = false; exo.play() } }

    // ---------------- full screen ----------------
    var fs by remember { mutableStateOf(false) }
    val activity = remember(ctx) { ctx.findActivity() }
    fun applyFs(on: Boolean) {
        fs = on
        val a = activity ?: return
        a.requestedOrientation =
            if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val c = WindowCompat.getInsetsController(a.window, view)
        if (on) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    BackHandler(enabled = fs) { applyFs(false) }
    DisposableEffect(Unit) {
        onDispose { // leaving the screen always gives the phone its normal look back
            activity?.let { a ->
                a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(a.window, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // ---------------- controls ----------------
    var controls by remember { mutableStateOf(true) }
    var touch by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var dragPos by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(controls, isPlaying, touch) {
        if (controls && isPlaying) {
            delay(3000)
            controls = false
        }
    }

    var showComments by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }; var speed by remember(v.id) { mutableStateOf(1f) }
    LaunchedEffect(exo, speed) { exo.setPlaybackSpeed(speed) }
    val bookmark = { if (loggedIn) vm.toggleSave() else join(JoinWhy.SAVE) { if (!vm.isSaved()) vm.toggleSave() } }

    // drag the player down = mini player (the video keeps playing)
    fun minimize() {
        WatchPlayerHolder.keep = true
        WatchPlayerHolder.mini = true
        onBack()
    }
    var seekHint by remember { mutableStateOf<String?>(null) }
    var seekBack by remember { mutableStateOf(false) }
    LaunchedEffect(seekHint) {
        if (seekHint != null) {
            delay(700)
            seekHint = null
        }
    }

    Column(Modifier.fillMaxSize().background(CvColors.Background)) {
        // ---- the player box ----
        val outer = if (fs) Modifier.fillMaxSize() else Modifier.fillMaxWidth()
        Box(outer.background(Color.Black)) {
            val inner = if (fs) Modifier.fillMaxSize()
            else Modifier.fillMaxWidth().statusBarsPadding().aspectRatio(16f / 9f)
            Box(
                inner
                    .pointerInput(v.id) {
                        detectTapGestures(
                            onTap = {
                                controls = !controls
                                touch++
                            },
                            // double tap: left half = back 10 s, right half = forward 10 s
                            onDoubleTap = { o ->
                                val back = o.x < size.width / 2f
                                val max = if (exo.duration > 0) exo.duration else Long.MAX_VALUE
                                exo.seekTo((exo.currentPosition + if (back) -10_000L else 10_000L).coerceIn(0L, max))
                                seekBack = back
                                seekHint = if (back) "⏪ 10 s" else "10 s ⏩"
                            }
                        )
                    }
                    .pointerInput(v.id, fs) {
                        if (!fs) {
                            var total = 0f
                            detectVerticalDragGestures(
                                onDragStart = { total = 0f },
                                onDragEnd = { if (total > 90.dp.toPx()) minimize() },
                                onVerticalDrag = { change, dy ->
                                    total += dy
                                    change.consume()
                                }
                            )
                        }
                    }
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { c ->
                        PlayerView(c).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            player = exo
                        }
                    },
                    update = { pv -> if (pv.player !== exo) pv.player = exo },
                    onRelease = { it.player = null }
                )
                seekHint?.let { hint ->
                    Text(
                        hint,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(if (seekBack) Alignment.CenterStart else Alignment.CenterEnd)
                            .padding(horizontal = 28.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0x88000000))
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
                if (buffering && !failed) {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center).size(40.dp),
                        color = Color.White,
                        strokeWidth = 3.dp
                    )
                }
                if (failed) {
                    Text(
                        "This video can't be played right now.",
                        color = Color.White,
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        textAlign = TextAlign.Center
                    )
                }
                if (controls) {
                    Box(Modifier.fillMaxSize().background(Color(0x66000000)))
                    IconButton(
                        onClick = { if (fs) applyFs(false) else onBack() },
                        modifier = Modifier.align(Alignment.TopStart).padding(4.dp)
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White) }

                    Box(
                        Modifier.align(Alignment.Center).size(64.dp).clip(CircleShape)
                            .background(Color(0x88000000))
                            .clickable {
                                if (exo.isPlaying) exo.pause() else {
                                    if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0)
                                    exo.play()
                                }
                                touch++
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isPlaying) PauseIcon() else Icon(
                            Icons.Filled.PlayArrow, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(40.dp)
                        )
                    }

                    Row(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(Fmt.clock(if (dragging) (dragPos * dur).toLong() else pos), color = Color.White, fontSize = 12.sp)
                        Slider(
                            value = if (dragging) dragPos else if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
                            onValueChange = {
                                dragging = true
                                dragPos = it
                                touch++
                            },
                            onValueChangeFinished = {
                                exo.seekTo((dragPos * dur).toLong())
                                dragging = false
                            },
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = CvColors.Pink,
                                activeTrackColor = CvColors.Pink,
                                inactiveTrackColor = Color(0x66FFFFFF)
                            )
                        )
                        Text(Fmt.clock(dur), color = Color.White, fontSize = 12.sp)
                        IconButton(onClick = { applyFs(!fs); touch++ }) { FullscreenIcon(exit = fs) }
                    }
                }
            }
        }

        // ---- details + Up Next (hidden in full screen) ----
        if (!fs) {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Text(
                            com.clipverse.app.feature.shorts.withTags(v.headline.ifBlank { "Untitled video" }, onTag),
                            color = CvColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (com.clipverse.app.core.util.CopyrightMute.silent(v)) {
                            Text(com.clipverse.app.core.util.CopyrightMute.LABEL, color = CvColors.TextSecondary, fontSize = 12.sp)
                        }
                        Spacer(Modifier.height(4.dp))
                        val ago = Fmt.ago(v.createdAt)
                        Text(
                            Fmt.count(v.views) + " views" + if (ago.isNotBlank()) " · $ago" else "",
                            color = CvColors.TextSecondary,
                            fontSize = 13.sp
                        )
                        if (v.title.isNotBlank() && v.caption.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(com.clipverse.app.feature.shorts.withTags(v.caption, onTag), color = CvColors.TextPrimary, fontSize = 14.sp)
                        }

                        // channel + Subscribe
                        Spacer(Modifier.height(14.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ChannelAvatar(v.uid, v.user, 40, Modifier.clickable { if (v.uid.isNotBlank()) onOpenUser(v.uid) })
                            Spacer(Modifier.width(10.dp))
                            Text(
                                v.user,
                                color = CvColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).clickable { if (v.uid.isNotBlank()) onOpenUser(v.uid) }
                            )
                            if (vm.canFollow()) {
                                val subscribed = vm.isFollowing()
                                Text(
                                    if (subscribed) "Subscribed" else "Subscribe",
                                    color = CvColors.TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (subscribed) CvColors.SurfaceHigh else CvColors.Pink)
                                        .clickable { if (loggedIn) vm.toggleFollow() else join(JoinWhy.FOLLOW) { if (!vm.isFollowing()) vm.toggleFollow() } }
                                        .padding(horizontal = 18.dp, vertical = 9.dp)
                                )
                            }
                        }

                        // Like / Share / Save / Comments
                        Spacer(Modifier.height(14.dp))
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ActionPill(
                                label = Fmt.count(v.likedBy.size.toLong()),
                                onClick = { if (loggedIn) vm.toggleLike() else join(JoinWhy.LIKE) { if (!vm.isLiked()) vm.toggleLike() } }
                            ) {
                                Icon(
                                    Icons.Filled.Favorite,
                                    contentDescription = "Like",
                                    tint = if (vm.isLiked()) CvColors.Pink else Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            if (!v.isPublic) com.clipverse.app.feature.safe.AudienceBadge(v.audience)
                            if (v.isPublic) ActionPill(
                                label = "Share",
                                onClick = { sheet = true }
                            ) { Icon(Icons.Filled.Share, contentDescription = "Share", tint = Color.White, modifier = Modifier.size(20.dp)) }
                            if (v.isPublic) ActionPill(
                                label = if (vm.isSaved()) "Saved" else "Save",
                                onClick = { if (loggedIn) vm.toggleSave() else join(JoinWhy.SAVE) { if (!vm.isSaved()) vm.toggleSave() } }
                            ) {
                                Icon(
                                    Icons.Filled.Star,
                                    contentDescription = "Save",
                                    tint = if (vm.isSaved()) CvColors.Pink else Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            ActionPill(label = Fmt.count(v.comments.size.toLong()), onClick = { showComments = true }) {
                                Box(Modifier.size(20.dp)) { CommentIcon() }
                            }
                        }
                    }
                }

                item {
                    Text(
                        "Up Next",
                        color = CvColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
                items(vm.upNext, key = { it.id }) { n ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenVideo(n.id) }.padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        VideoThumb(n, Modifier.width(160.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                n.headline.ifBlank { "Untitled video" },
                                color = CvColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(n.user, color = CvColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(Fmt.count(n.views) + " views", color = CvColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp).navigationBarsPadding()) }
            }
        }
    }

    if (sheet) com.clipverse.app.feature.shorts.VideoSheet(v, com.clipverse.app.feature.shorts.VideoActs(
        saved = vm.isSaved(), onBookmark = bookmark, speed = speed, onSpeed = { speed = it },
        onDuet = { com.clipverse.app.feature.shorts.UseVideo.duet(ctx, v); onOpenUpload() }, onUseSound = { com.clipverse.app.feature.shorts.UseVideo.sound(ctx, v); onOpenUpload() },
        onReport = { vm.report(it) }, beforeReport = { go -> join(JoinWhy.REPORT, go) }, onBlock = { join(JoinWhy.BLOCK) { vm.block(onBack) } }, onGone = onBack
    ), onDismiss = { sheet = false })
    if (showComments) {
        CommentsSheet(
            video = v,
            canComment = loggedIn,
            myUid = vm.me?.uid.orEmpty(),
            onSend = { text, re -> vm.comment(text, re) },
            onLikeComment = { vm.likeComment(it) },
            onLogin = {
                showComments = false
                join(JoinWhy.COMMENT) { showComments = true }
            },
            onDismiss = { showComments = false },
            follower = vm.isFollowing(),
            onDeleted = { vm.commentDeleted(it) }
        )
    }
    com.clipverse.app.core.safe.NoScreenshots(!v.isPublic)
}

@Composable
private fun ActionPill(label: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(CvColors.SurfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon()
        Spacer(Modifier.width(7.dp))
        Text(label, color = CvColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PauseIcon() {
    Canvas(Modifier.size(30.dp)) {
        val w = size.width
        drawRoundRect(Color.White, Offset(w * 0.20f, w * 0.12f), Size(w * 0.20f, w * 0.76f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.05f))
        drawRoundRect(Color.White, Offset(w * 0.60f, w * 0.12f), Size(w * 0.20f, w * 0.76f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.05f))
    }
}

/** Four corner brackets: pointing outwards = go full screen, pointing inwards = leave full screen. */
@Composable
private fun FullscreenIcon(exit: Boolean) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val l = w * 0.30f
        val st = Stroke(width = w * 0.11f, cap = StrokeCap.Round)
        val inset = if (exit) w * 0.28f else w * 0.06f
        val flip = if (exit) -1f else 1f
        fun corner(x: Float, y: Float, dx: Float, dy: Float) {
            drawLine(Color.White, Offset(x, y + dy * l * flip), Offset(x, y), strokeWidth = st.width, cap = st.cap)
            drawLine(Color.White, Offset(x, y), Offset(x + dx * l * flip, y), strokeWidth = st.width, cap = st.cap)
        }
        corner(inset, inset, 1f, 1f)
        corner(w - inset, inset, -1f, 1f)
        corner(inset, w - inset, 1f, -1f)
        corner(w - inset, w - inset, -1f, -1f)
    }
}
