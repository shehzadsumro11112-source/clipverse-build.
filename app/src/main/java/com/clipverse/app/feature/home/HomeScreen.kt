package com.clipverse.app.feature.home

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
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
import com.clipverse.app.data.model.ProfileUser
import com.clipverse.app.data.model.ShortVideo

/** Slice 1F: Home with the Long videos list (thumbnail, title, channel, views). Tap = full player. */
@Composable
fun HomeScreen(
    onOpenVideo: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    modifier: Modifier = Modifier,
    vm: HomeViewModel = viewModel()
) {
    Column(modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding()) {
        Text(
            "ClipVerse",
            color = CvColors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        )
        val items = vm.items
        when {
            items.isNotEmpty() -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                itemsIndexed(items, key = { _, v -> v.id }) { index, v ->
                    LaunchedEffect(v.id) { if (index >= items.size - 3) vm.loadMore() }
                    VideoCard(v, onClick = { onOpenVideo(v.id) }, onChannel = { if (v.uid.isNotBlank()) onOpenUser(v.uid) })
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
    }
}

@Composable
fun VideoThumb(v: ShortVideo, modifier: Modifier) {
    Box(modifier.background(CvColors.Surface)) {
        val thumb = VideoUrls.thumbnail(v.url)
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
        if (v.duration > 0) {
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
@Composable
fun ChannelAvatar(uid: String, name: String, size: Int, modifier: Modifier = Modifier) {
    val u by produceState<ProfileUser?>(null, uid) { value = UserCache.get(uid) }
    Box(
        modifier.size(size.dp).clip(CircleShape).background(CvColors.SurfaceHigh),
        contentAlignment = Alignment.Center
    ) {
        val photo = u?.photo.orEmpty()
        if (photo.isNotBlank()) {
            AsyncImage(model = photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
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

@Composable
private fun VideoCard(v: ShortVideo, onClick: () -> Unit, onChannel: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        VideoThumb(v, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            ChannelAvatar(v.uid, v.user, 38, Modifier.clickable(onClick = onChannel))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    v.headline.ifBlank { "Untitled video" },
                    color = CvColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                val ago = Fmt.ago(v.createdAt)
                Text(
                    v.user + " · " + Fmt.count(v.views) + " views" + if (ago.isNotBlank()) " · $ago" else "",
                    color = CvColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
