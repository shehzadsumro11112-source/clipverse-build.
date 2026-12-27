@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.feature.shorts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.feature.home.ChannelAvatar
import kotlinx.coroutines.delay

private val BottomBarHeight = 60.dp

/** One full-screen Short: video + gestures + TikTok-style overlay. */
@Composable
fun ShortPage(
    video: ShortVideo,
    player: Player?,
    isCurrent: Boolean,
    portrait: Boolean,
    buffering: Boolean,
    failed: Boolean,
    failedInfo: String = "",
    paused: Boolean,
    liked: Boolean,
    likeCount: Int,
    commentCount: Int,
    canFollow: Boolean,
    isFollowing: Boolean,
    onTogglePause: () -> Unit,
    onDoubleTapLike: () -> Unit,
    onLikeButton: () -> Unit,
    onFollow: () -> Unit,
    onComments: () -> Unit,
    onShare: () -> Unit,
    onMore: () -> Unit = {},
    onSound: () -> Unit = {},
    onUserClick: () -> Unit = {},
    /** true = an ad and the menu are below this page; else the menu lies over its lower end */
    adBelow: Boolean = false,
    onTag: ((String) -> Unit)? = null,
    /** the finger stays on the middle of the video: the menu; on the left or right edge: twice as fast until it is lifted */
    onHold: () -> Unit = {},
    onFast: (Boolean) -> Unit = {},
    speed: Float = 1f
) {
    val tapNow by rememberUpdatedState(onTogglePause); val likeNow by rememberUpdatedState(onDoubleTapLike); val holdNow by rememberUpdatedState(onHold); val fastNow by rememberUpdatedState(onFast)
    val touch = androidx.compose.ui.platform.LocalHapticFeedback.current
    val bottomInset = if (adBelow) 0.dp else BottomBarHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // big heart that pops up on double tap
    var heartTick by remember { mutableIntStateOf(0) }
    val heart = remember { Animatable(0f) }
    LaunchedEffect(heartTick) {
        if (heartTick > 0) {
            heart.snapTo(0f)
            heart.animateTo(1f, tween(650))
            heart.snapTo(0f)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(video.id) {
                var fast = false
                detectTapGestures(
                    onPress = { tryAwaitRelease(); if (fast) { fast = false; fastNow(false) } },
                    onLongPress = { p ->
                        touch.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        if (p.x < size.width * .2f || p.x > size.width * .8f) { fast = true; fastNow(true) } else holdNow()
                    },
                    onTap = { tapNow() },
                    onDoubleTap = {
                        heartTick++
                        likeNow()
                    }
                )
            }
    ) {
        // ---- video ----
        AndroidView(
            // "zoom" makes the picture larger than the page; without the cut the next video would lie on the lower end of this one
            modifier = Modifier.fillMaxSize().clipToBounds(),
            factory = { c ->
                // TextureView surface: a SurfaceView inside a pager often stays black
                (android.view.LayoutInflater.from(c).inflate(com.clipverse.app.R.layout.editor_player, null) as PlayerView).apply {
                    useController = false
                }
            },
            update = { v ->
                if (v.player !== player) v.player = player
                v.resizeMode =
                    if (portrait) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
            },
            onRelease = { it.player = null }
        )

        // ---- dark gradient at the bottom so the text is readable ----
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(280.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
        )

        // ---- states in the middle ----
        if (buffering && isCurrent && !failed) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center).size(36.dp),
                color = Color.White,
                strokeWidth = 3.dp
            )
        }
        if (paused && isCurrent) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = "Paused",
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.align(Alignment.Center).size(84.dp)
            )
        }
        if (failed) {
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text = "This video can't be played right now.", color = Color.White)
                if (failedInfo.isNotBlank()) Text(text = failedInfo, color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp)
            }
        }
        if (heart.value > 0f) {
            val v = heart.value
            Icon(
                Icons.Filled.Favorite,
                contentDescription = null,
                tint = CvColors.Pink,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(110.dp)
                    .scale(0.6f + 0.6f * v)
                    .alpha(if (v < 0.7f) 1f else (1f - v) / 0.3f)
            )
        }

        // ---- right column: the person who made it (with a plus to follow), Like, Comment, Share ----
        val gap = if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 700) 9.dp else 16.dp
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = bottomInset + 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CreatorPhoto(video.uid, video.user, canFollow, isFollowing, onUserClick, onFollow)
            Spacer(Modifier.height(gap - 4.dp))
            ActionButton(count = likeCount, onClick = onLikeButton) {
                Icon(
                    imageVector = if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (liked) CvColors.Pink else Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }
            Spacer(Modifier.height(gap))
            ActionButton(count = commentCount, onClick = onComments) { CommentIcon() }
            Spacer(Modifier.height(gap))
            // Safe Mode: a video that is not public has no link that others could open
            if (video.isPublic) ActionButton(count = null, label = "Share", onClick = onShare) {
                Icon(
                    Icons.Filled.Share,
                    contentDescription = "Share",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            // three dots: Save, Report, Block, Delete (my own video)
            ActionButton(count = null, onClick = onMore) {
                Text("⋮", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(14.dp))
            // round turning disc (like the website): tap = use this video's sound on my own video
            SoundDisc(onClick = onSound)
        }

        // ---- bottom left: username, title, music ----
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.76f)
                .padding(start = 14.dp, bottom = bottomInset + 20.dp)
        ) {
            Text(
                text = "@" + video.user,
                modifier = Modifier.clickable(onClick = onUserClick),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!video.isPublic) {
                Spacer(Modifier.height(5.dp))
                com.clipverse.app.feature.safe.AudienceBadge(video.audience)
            }
            if (video.pro) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "\uD83D\uDC51 Go Pro",
                    color = Color(0xFFFFC83D),
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }
            if (video.headline.isNotBlank()) VideoWords(video, onTag, Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(6.dp))
            Text(
                text = "\uD83D\uDC97 " + com.clipverse.app.core.util.Fmt.count(video.likedBy.size.toLong()) + " Likes \u2022 \uD83D\uDC41 " +
                    com.clipverse.app.core.util.Fmt.count(video.views) + " Views \u2022 \uD83D\uDCAC " +
                    com.clipverse.app.core.util.Fmt.count(video.comments.size.toLong()) + " Comments",
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (com.clipverse.app.core.util.CopyrightMute.silent(video)) com.clipverse.app.core.util.CopyrightMute.LABEL
                else "♪ " + video.soundBy.ifBlank { "Original audio · " + video.user },
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(onClick = onSound)
            )
        }

        // ---- not the normal speed (on the left: the season button is on the right) ----
        if (isCurrent && speed != 1f) Text(
            "▶▶ " + speedLabel(speed), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 14.dp, top = 56.dp).clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 14.dp, vertical = 6.dp)
        )

        // ---- thin progress bar just above the bottom bar ----
        if (isCurrent && player != null) {
            ProgressLine(
                player = player,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset)
            )
        }
    }
}

/** The turning colourful disc at the bottom of the right column. Tap = the sound sheet (Use this sound / Save sound / Duet). */
@Composable
private fun SoundDisc(onClick: () -> Unit) {
    val turn = androidx.compose.animation.core.rememberInfiniteTransition(label = "disc")
    val angle by turn.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(4000, easing = androidx.compose.animation.core.LinearEasing)
        ),
        label = "discAngle"
    )
    Box(
        Modifier
            .size(46.dp)
            .rotate(angle)
            .clip(CircleShape)
            .background(Color(0xFF111111))
            .padding(6.dp)
            .clip(CircleShape)
            .background(Brush.sweepGradient(listOf(Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF06B6D4), Color(0xFF8B5CF6))))
            .clickable(onClick = onClick)
    )
}

@Composable
private fun ProgressLine(player: Player, modifier: Modifier) {
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(player) {
        while (true) {
            val d = player.duration
            progress = if (d > 0) (player.currentPosition.toFloat() / d).coerceIn(0f, 1f) else 0f
            delay(250)
        }
    }
    Box(modifier.fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = 0.25f))) {
        Box(Modifier.fillMaxWidth(progress).height(2.dp).background(Color.White))
    }
}

/**
 * The round photo of the person who made the video, above all other buttons. A tap opens the profile. The small plus follows:
 * then a tick is there for a moment and goes away (to stop following: the button on the profile).
 */
@Composable
private fun CreatorPhoto(uid: String, name: String, canFollow: Boolean, isFollowing: Boolean, onOpen: () -> Unit, onFollow: () -> Unit) {
    // only after a tap here: people I follow already get no tick when the list of them arrives
    var tapped by remember(uid) { mutableStateOf(false) }
    LaunchedEffect(uid, isFollowing) { if (isFollowing && tapped) delay(1300); tapped = false }
    Box(Modifier.size(56.dp, 61.dp), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier.size(50.dp).clip(CircleShape).background(Color.White).clickable(onClickLabel = "Open the profile", onClick = onOpen)
                .semantics { contentDescription = "Profile of $name" }.padding(1.5.dp)
        ) { ChannelAvatar(uid, name, 47) }
        AnimatedVisibility(canFollow && (!isFollowing || tapped), Modifier.align(Alignment.BottomCenter), enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
            // the finger may land a little beside it
            Box(
                Modifier.size(38.dp, 24.dp).clickable(remember { MutableInteractionSource() }, null) { if (!isFollowing) { tapped = true; onFollow() } },
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(23.dp).clip(CircleShape).background(if (isFollowing) Color.White else CvColors.Pink), contentAlignment = Alignment.Center) {
                    Icon(if (isFollowing) Icons.Filled.Check else Icons.Filled.Add, if (isFollowing) "Following" else "Follow", tint = if (isFollowing) CvColors.Pink else Color.White, modifier = Modifier.size(17.dp))
                }
            }
        }
    }
}

@Composable
private fun ActionButton(
    count: Int?,
    onClick: () -> Unit,
    label: String? = null,
    icon: @Composable () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick).padding(4.dp)
    ) {
        icon()
        val text = if (count != null) formatCount(count) else label.orEmpty()
        if (text.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(text = text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Speech-bubble icon drawn by hand (the small built-in icon set has no comment icon). */
@Composable
internal fun CommentIcon() {
    Canvas(Modifier.size(32.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.09f)
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.08f, h * 0.10f),
            size = Size(w * 0.84f, h * 0.62f),
            cornerRadius = CornerRadius(w * 0.18f),
            style = stroke
        )
        val tail = Path().apply {
            moveTo(w * 0.30f, h * 0.70f)
            lineTo(w * 0.28f, h * 0.92f)
            lineTo(w * 0.52f, h * 0.72f)
        }
        drawPath(tail, Color.White, style = stroke)
    }
}

/** 1.5 -> "1.5x", 2.0 -> "2x" */
internal fun speedLabel(x: Float) = (if (x == x.toInt().toFloat()) x.toInt().toString() else x.toString()) + "x"

private fun formatCount(n: Int): String = when {
    n >= 1_000_000 -> String.format("%.1fM", n / 1_000_000f)
    n >= 1_000 -> String.format("%.1fK", n / 1_000f)
    else -> n.toString()
}
