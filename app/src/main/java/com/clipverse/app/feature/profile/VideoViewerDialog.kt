package com.clipverse.app.feature.profile

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import com.clipverse.app.core.find.VideoPool
import com.clipverse.app.core.util.LocalLists
import com.clipverse.app.data.model.CvComment
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.data.model.SoundRef
import com.clipverse.app.feature.chat.ChatHub
import com.clipverse.app.feature.join.JoinDoor
import com.clipverse.app.feature.join.JoinWhy
import com.clipverse.app.feature.shorts.CommentOps
import com.clipverse.app.feature.shorts.CommentsSheet
import com.clipverse.app.feature.shorts.SavePill
import com.clipverse.app.feature.shorts.ShortPage
import com.clipverse.app.feature.shorts.ShortsPlayerPool
import com.clipverse.app.feature.shorts.UseVideo
import com.clipverse.app.feature.shorts.VideoActs
import com.clipverse.app.feature.shorts.VideoSheet
import com.clipverse.app.feature.sounds.SoundHub
import kotlinx.coroutines.launch

/**
 * Plays a video full screen (opened from a profile, a list, Search, a hashtag or a message) with the same player, like, comments and menu as My World.
 * With [list] the next and the last videos of that list are one swipe away.
 */
@Composable
fun VideoViewerDialog(
    video: ShortVideo, onDismiss: () -> Unit, follower: Boolean = false, onOpenUser: (String) -> Unit = {}, list: List<ShortVideo> = emptyList(),
    onTag: ((String) -> Unit)? = null, onOpenUpload: (() -> Unit)? = null, onPrivacy: ((ShortVideo) -> Unit)? = null, onDelete: ((ShortVideo) -> Unit)? = null
) {
    val ctx = LocalContext.current; val repo = ServiceLocator.videos; val me by ServiceLocator.auth.user.collectAsState(); val scope = rememberCoroutineScope()
    val all = remember { mutableStateListOf<ShortVideo>().apply { val l = list.filter { it.type != "long" || it.id == video.id }; if (l.any { it.id == video.id }) addAll(l.distinctBy { it.id }) else add(video) } }
    val pager = rememberPagerState(remember { all.indexOfFirst { it.id == video.id }.coerceAtLeast(0) }) { all.size }; val current = pager.currentPage.coerceAtMost(all.lastIndex); val now = all[current]
    var paused by remember(current) { mutableStateOf(false) }; var showComments by remember { mutableStateOf(false) }; var menu by remember { mutableStateOf(false) }
    var chosen by remember(current) { mutableStateOf(1f) }; var fast by remember(current) { mutableStateOf(false) }; val speed = if (fast) 2f else chosen
    val following by ChatHub.following.collectAsState()

    val pool = remember { ShortsPlayerPool(ctx) }
    DisposableEffect(Unit) { onDispose { pool.release() } }
    val asking = JoinDoor.ask != null || JoinDoor.welcoming || com.clipverse.app.core.ads.AdConsent.open        // the video waits while somebody joins
    LaunchedEffect(current, now.id, paused, asking) { pool.sync(current, all, !paused && !asking) }
    LaunchedEffect(current, speed) { pool.players.forEachIndexed { i, p -> p.setPlaybackSpeed(if (i == current % pool.size) speed else 1f) } }
    LaunchedEffect(now.id) { LocalLists.addHistory(ctx, ServiceLocator.auth.user.value?.uid, now.id); if (now.isPublic && com.clipverse.app.core.util.ViewTracker.seen.add(now.id)) scope.launch { repo.countView(now.id) } }

    fun set(id: String, change: (ShortVideo) -> ShortVideo) { val i = all.indexOfFirst { it.id == id }; if (i >= 0) all[i] = change(all[i]); VideoPool.change(id, change) }
    suspend fun myName(): String = me?.let { u -> repo.loadProfileName(u.uid).ifBlank { u.name } }.orEmpty().ifBlank { "User" }

    fun like(v: ShortVideo, toggle: Boolean) {
        val u = me ?: return
        val liked = u.uid in v.likedBy
        val want = if (toggle) !liked else true
        if (want == liked) return
        fun put(on: Boolean) = set(v.id) { it.copy(likedBy = if (on) (it.likedBy - u.uid) + u.uid else it.likedBy - u.uid) }
        put(want)
        scope.launch { repo.setLike(v.id, u.uid, want).onFailure { put(!want) }.onSuccess { if (want && v.uid != u.uid) repo.notify(v.uid, u.uid, myName(), "like", v.id, "") } }
    }
    fun follow(v: ShortVideo) {
        val u = me ?: return; if (v.uid.isBlank() || v.uid == u.uid) return; val want = v.uid !in following; ChatHub.followed(v.uid, want)
        scope.launch { repo.setFollow(u.uid, v.uid, want).onFailure { ChatHub.followed(v.uid, !want); Toast.makeText(ctx, "Could not update follow. Try again.", Toast.LENGTH_SHORT).show() }.onSuccess { if (want) repo.notify(v.uid, u.uid, myName(), "follow", "", "") } }
    }
    fun bookmark(v: ShortVideo) {
        val u = me ?: return; val want = u.uid !in v.savedBy
        fun put(on: Boolean) = set(v.id) { it.copy(savedBy = if (on) it.savedBy + u.uid else it.savedBy - u.uid) }
        put(want)
        Toast.makeText(ctx, if (want) "Added to your saved videos" else "Removed from saved", Toast.LENGTH_SHORT).show(); scope.launch { repo.setSave(v.id, u.uid, want).onFailure { put(!want) } }
    }
    fun sound(v: ShortVideo) { val u = me ?: return; scope.launch { val on = runCatching { SoundHub.toggleSaved(u.uid, SoundRef.of(v)) }.getOrNull(); Toast.makeText(ctx, when (on) { true -> "Sound saved. You find it under Add sound > Saved."; false -> "Sound removed from saved sounds"; else -> "Could not update your saved sounds." }, Toast.LENGTH_SHORT).show() } }
    fun away(id: String) { val i = all.indexOfFirst { it.id == id }; if (all.size <= 1) onDismiss() else if (i >= 0) all.removeAt(i) }
    fun report(v: ShortVideo, reason: String) { val u = me ?: return; Toast.makeText(ctx, "Thanks. We will review this video.", Toast.LENGTH_SHORT).show(); scope.launch { repo.reportVideo(v.id, v.uid, u.uid, reason) }; VideoPool.drop(v.id); away(v.id) }
    fun block(v: ShortVideo) {
        val u = me ?: return; ChatHub.blocked(v.uid)
        scope.launch { repo.setBlocked(u.uid, v.uid, true).onSuccess { Toast.makeText(ctx, "@${v.user} is blocked. You can undo it in your profile: Safe Mode > Blocked users.", Toast.LENGTH_LONG).show(); onDismiss() }.onFailure { ChatHub.blocked(v.uid, false); Toast.makeText(ctx, "Could not block this creator. Try again.", Toast.LENGTH_SHORT).show() } }
    }

    fun sendComment(v: ShortVideo, text: String, replyTo: CvComment?) {
        val u = me ?: return
        if (text.isBlank()) return
        scope.launch {
            val c = CommentOps.build(u.uid, myName(), text, replyTo)
            set(v.id) { it.copy(comments = it.comments + c) }
            CommentOps.send(repo, v, c, replyTo).onFailure { set(v.id) { x -> x.copy(comments = x.comments - c) } }
        }
    }

    fun likeComment(v: ShortVideo, c: CvComment) {
        val u = me ?: return
        val on = u.uid !in c.lk
        set(v.id) { it.copy(comments = CommentOps.withLike(it.comments, c.cid, u.uid, on)) }
        scope.launch { CommentOps.like(repo, v, c, u.uid, myName(), on).onFailure { set(v.id) { x -> x.copy(comments = CommentOps.withLike(x.comments, c.cid, u.uid, !on)) } } }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        com.clipverse.app.core.safe.NoScreenshots(!now.isPublic); com.clipverse.app.core.ui.WholeScreen()
        BackHandler { onDismiss() }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            VerticalPager(
                pager, Modifier.fillMaxSize(), beyondViewportPageCount = if (all.size > 1) 1 else 0, key = { all.getOrNull(it)?.id ?: it },
                flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = spring(stiffness = Spring.StiffnessMedium), snapPositionalThreshold = .2f)
            ) { page ->
                val v = all.getOrNull(page) ?: return@VerticalPager; val slot = page % pool.size; val mine = v.uid.isNotBlank() && v.uid == me?.uid
                ShortPage(
                    video = v,
                    player = if (pool.boundPage[slot] == page) pool.playerFor(page) else null,
                    isCurrent = page == current,
                    portrait = pool.portrait[slot],
                    buffering = pool.buffering[slot] && pool.boundPage[slot] == page,
                    failed = pool.failed[page] == true,
                    paused = paused && page == current,
                    liked = me?.let { it.uid in v.likedBy } == true,
                    likeCount = v.likedBy.size,
                    commentCount = v.comments.size,
                    canFollow = !mine && v.uid.isNotBlank() && list.isNotEmpty(),
                    isFollowing = v.uid in following,
                    onTogglePause = { paused = !paused },
                    onDoubleTapLike = { JoinDoor.member(JoinWhy.LIKE, v.user, v.uid) { like(v, false) } },
                    onLikeButton = { if (me != null) like(v, true) else JoinDoor.open(JoinWhy.LIKE, v.user, v.uid) { like(v, false) } },
                    onFollow = { JoinDoor.member(JoinWhy.FOLLOW, v.user, v.uid) { if (v.uid !in following) follow(v) } },
                    onComments = { showComments = true },
                    // on a profile this page closes and the person is there again, or somebody else's profile opens
                    onUserClick = { onDismiss(); if (v.uid.isNotBlank()) onOpenUser(v.uid) },
                    onMore = { menu = true },
                    onShare = { menu = true },
                    onTag = onTag?.let { go -> { t -> onDismiss(); go(t) } },
                    onHold = { menu = true },
                    onFast = { fast = it },
                    speed = if (page == current) speed else 1f
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            SavePill(Modifier.align(Alignment.TopCenter))
        }
        // both lie over this page, so they belong into its window
        if (menu) VideoSheet(now, VideoActs(
            saved = me?.let { it.uid in now.savedBy } == true,
            onBookmark = { if (me != null) bookmark(now) else JoinDoor.open(JoinWhy.SAVE, now.user, now.uid) { bookmark(now) } },
            soundSaved = SoundHub.isSaved(SoundRef.of(now)),
            onSaveSound = { if (me != null) sound(now) else JoinDoor.open(JoinWhy.SOUND, now.user, now.uid) { sound(now) } },
            speed = chosen, onSpeed = { chosen = it },
            onDuet = onOpenUpload?.let { go -> { UseVideo.duet(ctx, now); onDismiss(); go() } },
            onUseSound = onOpenUpload?.let { go -> { UseVideo.sound(ctx, now); onDismiss(); go() } },
            onReport = { r -> report(now, r) }, beforeReport = { go -> JoinDoor.member(JoinWhy.REPORT, now.user, now.uid, go) },
            onBlock = { JoinDoor.member(JoinWhy.BLOCK, now.user, now.uid) { block(now) } },
            onPrivacy = onPrivacy?.let { go -> { go(now) } }, onDelete = onDelete?.let { go -> { go(now) } }, onGone = { away(now.id) }
        ), onDismiss = { menu = false })
        if (showComments) CommentsSheet(
            video = now,
            canComment = me != null,
            myUid = me?.uid.orEmpty(),
            onSend = { text, re -> sendComment(now, text, re) },
            onLikeComment = { likeComment(now, it) },
            onLogin = {
                showComments = false
                JoinDoor.open(JoinWhy.COMMENT, now.user, now.uid) { showComments = true }
            },
            onDismiss = { showComments = false },
            follower = follower || now.uid in following,
            onDeleted = { cid -> set(now.id) { x -> x.copy(comments = x.comments.filterNot { c -> c.cid == cid || c.re == cid }) } }
        )
    }
}
