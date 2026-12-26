package com.clipverse.app.feature.community

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.feature.join.JoinDoor
import com.clipverse.app.feature.join.JoinWhy
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.Fmt
import com.clipverse.app.feature.home.ChannelAvatar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val imageCache = object : LruCache<String, Bitmap>(12) {}

/** Slice 1I: Verse Book (the website's community). Same `community_posts` collection. */
@Composable
fun CommunityScreen(
    onOpenUser: (String) -> Unit,
    vm: CommunityViewModel = viewModel()
) {
    val ctx = LocalContext.current
    val me by ServiceLocator.auth.user.collectAsState()
    var text by remember { mutableStateOf("") }
    var openComments by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(vm.message) {
        vm.message?.let {
            Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
            if (it == "Posted") text = ""
            vm.consumeMessage()
        }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) vm.pickPhoto(u)
    }

    Column(Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "ClipVerse Community",
                color = CvColors.Pink,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { vm.load() }) { Text("Refresh", color = CvColors.TextSecondary) }
        }

        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // ---------------- composer ----------------
            item {
                Column(Modifier.fillMaxWidth().background(CvColors.Surface).padding(14.dp)) {
                    val u = me
                    if (u == null) {
                        Text("What is on your mind?", color = CvColors.TextSecondary, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CvColors.SurfaceHigh).clickable { JoinDoor.open(JoinWhy.BOOK) }.padding(horizontal = 14.dp, vertical = 16.dp))
                    } else {
                        Row(verticalAlignment = Alignment.Top) {
                            ChannelAvatar(u.uid, u.name, 40)
                            Spacer(Modifier.width(10.dp))
                            OutlinedTextField(
                                value = text,
                                onValueChange = { text = it.take(1000) },
                                placeholder = { Text("What is on your mind?", color = CvColors.TextSecondary) },
                                minLines = 2,
                                modifier = Modifier.weight(1f),
                                colors = fieldColors()
                            )
                        }
                        vm.photoPreview?.let { bmp ->
                            Spacer(Modifier.height(10.dp))
                            Box {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp))
                                )
                                Text(
                                    "✕",
                                    color = Color.White,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(8.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color(0x99000000))
                                        .clickable { vm.removePhoto() }
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "📷 Photo",
                                color = CvColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable {
                                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                            Spacer(Modifier.weight(1f))
                            val can = (text.isNotBlank() || vm.photoPreview != null) && !vm.posting
                            Text(
                                if (vm.posting) "Posting..." else "Post",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (can) CvColors.Gradient else androidx.compose.ui.graphics.SolidColor(Color(0x55FFFFFF)))
                                    .clickable(enabled = can) { vm.post(text) }
                                    .padding(horizontal = 22.dp, vertical = 9.dp)
                            )
                        }
                    }
                }
            }

            // ---------------- states ----------------
            if (vm.loading && vm.posts.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = CvColors.Pink)
                    }
                }
            } else if (vm.posts.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            vm.error ?: "No posts yet. Be the first to post!",
                            color = CvColors.TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        TextButton(onClick = { vm.load() }) { Text("Retry", color = CvColors.Pink) }
                    }
                }
            }

            // ---------------- posts ----------------
            items(vm.posts, key = { it.id }) { p ->
                PostCard(
                    p = p,
                    liked = vm.isLiked(p),
                    mine = me?.uid == p.uid && p.uid.isNotBlank(),
                    commentsOpen = openComments == p.id,
                    onOpenUser = { if (p.uid.isNotBlank()) onOpenUser(p.uid) },
                    onLike = { if (me != null) vm.toggleLike(p) else JoinDoor.open(JoinWhy.LIKE, p.name, p.uid) { if (!vm.isLiked(p)) vm.toggleLike(p) } },
                    onToggleComments = { openComments = if (openComments == p.id) null else p.id },
                    onSendComment = { t -> JoinDoor.member(JoinWhy.COMMENT, p.name, p.uid) { vm.comment(p, t) } },
                    onShare = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, (p.text.take(120) + "\n\nhttps://clipverse.click").trim())
                        }
                        ctx.startActivity(Intent.createChooser(send, "Share"))
                    },
                    onDelete = { vm.delete(p) }
                )
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun PostCard(
    p: CPost,
    liked: Boolean,
    mine: Boolean,
    commentsOpen: Boolean,
    onOpenUser: () -> Unit,
    onLike: () -> Unit,
    onToggleComments: () -> Unit,
    onSendComment: (String) -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(CvColors.Surface).padding(vertical = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChannelAvatar(p.uid, p.name, 42, Modifier.clickable(onClick = onOpenUser))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    p.name,
                    color = CvColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    modifier = Modifier.clickable(onClick = onOpenUser)
                )
                Text(Fmt.ago(p.createdAt), color = CvColors.TextSecondary, fontSize = 12.sp)
            }
            if (mine) {
                Text(
                    if (confirmDelete) "Tap again to delete" else "Delete",
                    color = CvColors.TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            if (confirmDelete) onDelete() else confirmDelete = true
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
        if (p.text.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(p.text, color = CvColors.TextPrimary, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 14.dp))
        }
        p.img?.let { PostImage(p.id, it) }

        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
            Text("${p.likedBy.size} likes", color = CvColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text("${p.comments.size} comments", color = CvColors.TextSecondary, fontSize = 13.sp)
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            PostAction(if (liked) "♥ Like" else "♡ Like", if (liked) CvColors.Pink else CvColors.TextPrimary, onLike)
            PostAction("💬 Comment", CvColors.TextPrimary, onToggleComments)
            PostAction("↗ Share", CvColors.TextPrimary, onShare)
        }

        if (commentsOpen) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                p.comments.forEach { c ->
                    Row {
                        Text(c.name + "  ", color = CvColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(c.text, color = CvColors.TextPrimary, fontSize = 13.sp)
                    }
                }
                var draft by remember { mutableStateOf("") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(200) },
                        placeholder = { Text("Write a comment...", color = CvColors.TextSecondary) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = fieldColors()
                    )
                    TextButton(onClick = {
                        onSendComment(draft)
                        draft = ""
                    }) { Text("Send", color = CvColors.Pink) }
                }
            }
        }
    }
}

@Composable
private fun PostAction(label: String, color: Color, onClick: () -> Unit) {
    Text(
        label,
        color = color,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

/** The website saves photos as data urls (small JPEG) inside the post. */
@Composable
private fun PostImage(key: String, img: String) {
    if (!img.startsWith("data:")) {
        AsyncImage(
            model = img,
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
        )
        return
    }
    val bmp by produceState<Bitmap?>(imageCache.get(key), key) {
        if (value == null) {
            value = withContext(Dispatchers.Default) {
                try {
                    val bytes = Base64.decode(img.substringAfter("base64,"), Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { imageCache.put(key, it) }
                } catch (e: Exception) {
                    null
                }
            }
        }
    }
    val b = bmp
    if (b != null) {
        Image(
            bitmap = b.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
        )
    } else {
        Box(Modifier.fillMaxWidth().height(180.dp).padding(top = 10.dp).background(CvColors.SurfaceHigh))
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = CvColors.TextPrimary,
    unfocusedTextColor = CvColors.TextPrimary,
    focusedBorderColor = CvColors.Pink,
    unfocusedBorderColor = CvColors.Outline,
    cursorColor = CvColors.Pink
)
