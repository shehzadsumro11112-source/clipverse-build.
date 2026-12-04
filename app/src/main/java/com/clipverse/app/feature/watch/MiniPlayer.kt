@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.feature.watch

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.clipverse.app.data.model.ShortVideo
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Keeps the long-video player alive when the person drags the player down (mini player),
 * so the video continues to play while they browse.
 */
object WatchPlayerHolder {
    var player: ExoPlayer? = null
        private set
    private var videoId: String? = null
    var video by mutableStateOf<ShortVideo?>(null)
        private set

    /** true = show the small floating player */
    var mini by mutableStateOf(false)

    /** set just before leaving the Watch screen by a drag-down: the player must NOT be released */
    var keep = false

    /** Returns the player for this video and whether it was already playing (came from the mini player). */
    fun acquire(ctx: Context, v: ShortVideo): Pair<ExoPlayer, Boolean> {
        val p = player
        if (p != null && videoId == v.id) {
            mini = false
            keep = false
            return p to true
        }
        release()
        val n = com.clipverse.app.core.util.PlayerFactory.build(ctx)
        player = n
        videoId = v.id
        video = v
        mini = false
        keep = false
        return n to false
    }

    /** The Watch screen was left: release, unless it turned into the mini player. */
    fun disposed(p: ExoPlayer) {
        if (player === p && !keep) release()
    }

    fun release() {
        try { player?.release() } catch (e: Exception) { }
        player = null
        videoId = null
        video = null
        mini = false
        keep = false
    }
}

/** The floating mini player: drag it, it springs to the nearest left / right edge. Tap = open full player. */
@Composable
fun MiniPlayerOverlay(
    onWatchScreen: Boolean,
    suspended: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onOpen: (String) -> Unit
) {
    val exo = WatchPlayerHolder.player
    val v = WatchPlayerHolder.video
    if (!WatchPlayerHolder.mini || exo == null || v == null) return
    if (onWatchScreen) return // the full player is opening: it takes the video over

    // pause while Shorts / Upload / login are open (they have their own sound), and in the background
    LaunchedEffect(suspended) { if (suspended) exo.pause() }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, exo) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) exo.pause() }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    if (suspended) return

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val ax = remember { Animatable(0f) }
    val ay = remember { Animatable(0f) }
    var right by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(exo.isPlaying) }
    DisposableEffect(exo) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        exo.addListener(l)
        playing = exo.isPlaying
        onDispose { exo.removeListener(l) }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wPx = with(density) { maxWidth.toPx() }
        val boxW = with(density) { 176.dp.toPx() }
        val margin = with(density) { 12.dp.toPx() }
        fun centerX(isRight: Boolean) = if (isRight) wPx - margin - boxW / 2f else margin + boxW / 2f

        Box(
            modifier = Modifier
                .align(if (right) Alignment.BottomEnd else Alignment.BottomStart)
                .padding(12.dp)
                .padding(bottom = bottomPadding)
                .offset { IntOffset(ax.value.roundToInt(), ay.value.roundToInt()) }
                .size(176.dp, 99.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black)
                .pointerInput(Unit) { detectTapGestures { onOpen(v.id) } }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragEnd = {
                            // released: go to the nearest edge, never stay in the middle
                            val nowX = centerX(right) + ax.value
                            val toRight = nowX > wPx / 2f
                            val diff = nowX - centerX(toRight)
                            right = toRight
                            scope.launch {
                                ax.snapTo(diff)
                                ax.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
                            }
                            scope.launch { ay.animateTo(0f, spring()) }
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            scope.launch {
                                ax.snapTo(ax.value + amount.x)
                                ay.snapTo(ay.value + amount.y)
                            }
                        }
                    )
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
            Text(
                if (playing) "❚❚" else "▶",
                color = Color.White,
                fontSize = 14.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000))
                    .clickable { if (exo.isPlaying) exo.pause() else exo.play() }
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            )
            Text(
                "✕",
                color = Color.White,
                fontSize = 14.sp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000))
                    .clickable { WatchPlayerHolder.release() }
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            )
        }
    }
}
