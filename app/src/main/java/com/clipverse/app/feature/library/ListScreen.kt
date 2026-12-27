package com.clipverse.app.feature.library

import android.content.Intent
import android.widget.Toast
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.feature.join.JoinDoor
import com.clipverse.app.feature.join.JoinWhy
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.Fmt
import com.clipverse.app.core.util.LocalLists
import com.clipverse.app.core.util.VideoUrls
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.feature.profile.VideoViewerDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

private val TITLES = mapOf(
    RailKey.SUBS to "Verscribes",
    RailKey.LIBRARY to "Library",
    RailKey.HISTORY to "History",
    RailKey.MINE to "Your Videos",
    RailKey.LATER to "Watch Later",
    RailKey.LIKED to "Liked Videos"
)

private val EMPTY = mapOf(
    RailKey.SUBS to "Verscribe to creators and their videos will show up here.",
    RailKey.LIBRARY to "Videos you save will show up here.",
    RailKey.HISTORY to "Videos you watch will show up here.",
    RailKey.MINE to "You haven't uploaded any videos yet.",
    RailKey.LATER to "Tap ⋯ on a video and choose Watch later.",
    RailKey.LIKED to "Videos you like will show up here."
)

private suspend fun loadKind(ctx: android.content.Context, kind: String, uid: String): List<ShortVideo> {
    val profiles = ServiceLocator.profiles
    val videos = ServiceLocator.videos
    suspend fun byIds(ids: List<String>): List<ShortVideo> = coroutineScope {
        ids.take(40).map { id -> async { try { videos.getVideo(id) } catch (e: CancellationException) { throw e } catch (e: Exception) { null } } }
            .awaitAll().filterNotNull()
    }
    return when (kind) {
        RailKey.SUBS -> coroutineScope {
            videos.loadFollowing(uid).take(30)
                .map { f -> async { try { profiles.videosBy(f) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() } } }
                .awaitAll().flatten().sortedByDescending { it.createdAt }
        }
        RailKey.LIBRARY -> profiles.savedBy(uid)
        RailKey.LIKED -> profiles.likedBy(uid)
        RailKey.MINE -> profiles.videosBy(uid)
        RailKey.HISTORY -> byIds(LocalLists.history(ctx, uid))
        RailKey.LATER -> byIds(LocalLists.later(ctx, uid))
        else -> emptyList()
    }
}

private fun agoShort(ms: Long): String {
    if (ms <= 0) return ""
    val s = (System.currentTimeMillis() - ms) / 1000
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60}m ago"
        s < 86400 -> "${s / 3600}h ago"
        s < 86400L * 30 -> "${s / 86400}d ago"
        s < 86400L * 365 -> "${s / (86400L * 30)}mo ago"
        else -> "${s / (86400L * 365)}y ago"
    }
}

/** One of the side bar lists (Verscribes, Library, History, Your Videos, Watch Later, Liked Videos). */
@Composable
fun ListScreen(
    kind: String,
    onSelect: (String) -> Unit,
    onOpenWatch: (String) -> Unit,
    onOpenUser: (String) -> Unit = {},
    onTag: (String) -> Unit = {},
    onOpenUpload: () -> Unit = {}
) {
    val ctx = LocalContext.current
    val me by ServiceLocator.auth.user.collectAsState()
    val uid = me?.uid
    var items by remember(kind, uid) { mutableStateOf<List<ShortVideo>?>(null) }
    var failed by remember(kind, uid) { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<ShortVideo?>(null) }
    var viewing by remember { mutableStateOf<ShortVideo?>(null) }

    LaunchedEffect(kind, uid) {
        if (uid == null) { items = emptyList(); return@LaunchedEffect }
        try {
            items = loadKind(ctx, kind, uid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
            items = emptyList()
        }
    }

    Row(Modifier.fillMaxSize().background(CvColors.Background)) {
        SideRail(uid = uid.orEmpty(), selected = kind, onSelect = onSelect)
        Column(Modifier.weight(1f).fillMaxSize().statusBarsPadding()) {
            Text(
                TITLES[kind].orEmpty(), color = CvColors.TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 10.dp)
            )
            val list = items
            when {
                uid == null -> Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("This list belongs to your account.", color = CvColors.TextSecondary)
                    TextButton(onClick = { JoinDoor.open(JoinWhy.SPACE) }) { Text("Join or log in", color = CvColors.Pink) }
                }
                list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CvColors.Pink)
                }
                list.isEmpty() -> Text(
                    if (failed) "Could not load. Check your internet and try again." else EMPTY[kind].orEmpty(),
                    color = CvColors.TextSecondary, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(32.dp)
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(list, key = { it.id }) { v ->
                        ListCard(v, onMore = { menuFor = v }) { if (v.type == "long") onOpenWatch(v.id) else viewing = v }
                    }
                    item(span = { GridItemSpan(2) }) { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }

    menuFor?.let { v ->
        val onLater = LocalLists.isLater(ctx, uid, v.id)
        AlertDialog(
            onDismissRequest = { menuFor = null },
            containerColor = CvColors.Surface,
            confirmButton = { TextButton(onClick = { menuFor = null }) { Text("Close", color = CvColors.TextSecondary) } },
            text = {
                Column {
                    MenuLine(if (onLater) "✖  Remove from Watch later" else "🕒  Watch later") {
                        menuFor = null
                        if (uid == null) JoinDoor.open(JoinWhy.SAVE, v.user, v.uid) else {
                            val on = LocalLists.toggleLater(ctx, uid, v.id)
                            Toast.makeText(ctx, if (on) "Added to Watch later" else "Removed from Watch later", Toast.LENGTH_SHORT).show()
                            if (kind == RailKey.LATER && !on) items = items?.filter { it.id != v.id }
                        }
                    }
                    MenuLine("↗  Share") {
                        menuFor = null
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, com.clipverse.app.core.util.ShareLinks.video(v.id))
                        }
                        ctx.startActivity(Intent.createChooser(send, "Share"))
                    }
                }
            }
        )
    }
    viewing?.let { VideoViewerDialog(video = it, onDismiss = { viewing = null }, onOpenUser = onOpenUser, list = items.orEmpty(), onTag = onTag, onOpenUpload = onOpenUpload) }
}

@Composable
private fun MenuLine(text: String, onClick: () -> Unit) {
    Text(
        text, color = CvColors.TextPrimary, fontSize = 16.sp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp)
    )
}

@Composable
private fun ListCard(v: ShortVideo, onMore: () -> Unit, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.78f).clip(RoundedCornerShape(16.dp)).background(CvColors.Surface)) {
            val thumb = VideoUrls.thumbnail(v.url, v.thumbAt)
            if (thumb != null) {
                AsyncImage(model = thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (v.duration > 0) {
                Text(
                    Fmt.duration(v.duration), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .clip(RoundedCornerShape(8.dp)).background(Color(0xCC000000)).padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    v.headline.ifBlank { "Video" }, color = CvColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Text(
                    Fmt.count(v.views) + " views • " + agoShort(v.createdAt),
                    color = CvColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Text("⋯", color = Color(0xFF9CA3AF), fontSize = 22.sp, modifier = Modifier.clickable(onClick = onMore).padding(start = 6.dp))
        }
    }
}
