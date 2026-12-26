@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clipverse.app.feature.profile

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.feature.join.JoinDoor
import com.clipverse.app.feature.join.JoinWhy
import com.clipverse.app.data.model.CvComment
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.feature.shorts.CommentOps
import com.clipverse.app.feature.shorts.CommentsSheet
import com.clipverse.app.feature.shorts.ShortPage
import com.clipverse.app.feature.shorts.ShortsPlayerPool
import kotlinx.coroutines.launch

/** Plays one video full screen (opened from a profile grid) with the same player, like and comments as the Shorts feed. */
@Composable
fun VideoViewerDialog(video: ShortVideo, onDismiss: () -> Unit, follower: Boolean = false, onMore: ((ShortVideo) -> Unit)? = null, onOpenUser: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val repo = ServiceLocator.videos
    val me by ServiceLocator.auth.user.collectAsState()
    val scope = rememberCoroutineScope()

    var v by remember { mutableStateOf(video) }
    var paused by remember { mutableStateOf(false) }
    var showComments by remember { mutableStateOf(false) }

    val pool = remember { ShortsPlayerPool(ctx) }
    DisposableEffect(Unit) { onDispose { pool.release() } }
    val asking = JoinDoor.ask != null || JoinDoor.welcoming        // the video waits while somebody joins
    LaunchedEffect(paused, asking) { pool.sync(0, listOf(v), !paused && !asking) }

    fun like(toggle: Boolean) {
        val u = me ?: return
        val liked = u.uid in v.likedBy
        val want = if (toggle) !liked else true
        if (want == liked) return
        fun set(on: Boolean) {
            v = v.copy(likedBy = if (on) (v.likedBy - u.uid) + u.uid else v.likedBy - u.uid)
        }
        set(want)
        scope.launch { repo.setLike(v.id, u.uid, want).onFailure { set(!want) } }
    }

    fun sendComment(text: String, replyTo: CvComment?) {
        val u = me ?: return
        if (text.isBlank()) return
        scope.launch {
            val name = repo.loadProfileName(u.uid).ifBlank { u.name }.ifBlank { "User" }
            val c = CommentOps.build(u.uid, name, text, replyTo)
            v = v.copy(comments = v.comments + c)
            CommentOps.send(repo, v, c, replyTo).onFailure { v = v.copy(comments = v.comments - c) }
        }
    }

    fun likeComment(c: CvComment) {
        val u = me ?: return
        val on = u.uid !in c.lk
        v = v.copy(comments = CommentOps.withLike(v.comments, c.cid, u.uid, on))
        scope.launch {
            val name = repo.loadProfileName(u.uid).ifBlank { u.name }.ifBlank { "User" }
            CommentOps.like(repo, v, c, u.uid, name, on).onFailure {
                v = v.copy(comments = CommentOps.withLike(v.comments, c.cid, u.uid, !on))
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        com.clipverse.app.core.safe.NoScreenshots(!v.isPublic)
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            ShortPage(
                video = v,
                player = if (pool.boundPage[0] == 0) pool.playerFor(0) else null,
                isCurrent = true,
                portrait = pool.portrait[0],
                buffering = pool.buffering[0],
                failed = pool.failed[0] == true,
                paused = paused,
                liked = me?.let { it.uid in v.likedBy } == true,
                likeCount = v.likedBy.size,
                commentCount = v.comments.size,
                canFollow = false,
                isFollowing = false,
                onTogglePause = { paused = !paused },
                onDoubleTapLike = { JoinDoor.member(JoinWhy.LIKE, v.user, v.uid) { like(false) } },
                onLikeButton = { if (me != null) like(true) else JoinDoor.open(JoinWhy.LIKE, v.user, v.uid) { like(false) } },
                onFollow = {},
                onComments = { showComments = true },
                // on a profile this page closes and the person is there again, or somebody else's profile opens
                onUserClick = { onDismiss(); if (v.uid.isNotBlank()) onOpenUser(v.uid) },
                onMore = { onMore?.invoke(v) },
                onShare = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, com.clipverse.app.core.util.ShareLinks.video(v.id))
                    }
                    ctx.startActivity(Intent.createChooser(send, "Share"))
                }
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
        }
    }

    if (showComments) {
        CommentsSheet(
            video = v,
            canComment = me != null,
            myUid = me?.uid.orEmpty(),
            onSend = { text, re -> sendComment(text, re) },
            onLikeComment = { likeComment(it) },
            onLogin = {
                showComments = false
                JoinDoor.open(JoinWhy.COMMENT, v.user, v.uid) { showComments = true }
            },
            onDismiss = { showComments = false },
            follower = follower,
            onDeleted = { cid -> v = v.copy(comments = v.comments.filterNot { c -> c.cid == cid || c.re == cid }) }
        )
    }
}
