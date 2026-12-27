package com.clipverse.app.feature.people

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.clipverse.app.R
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.find.Person
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.feature.chat.ChatHub
import com.clipverse.app.feature.home.ChannelAvatar
import com.clipverse.app.feature.join.JoinDoor
import com.clipverse.app.feature.join.JoinWhy
import kotlinx.coroutines.launch

/** The round picture of somebody whose photo is already here (else it is asked for once). */
@Composable
fun PersonPhoto(p: Person, size: Int) = if (p.photo.isBlank()) ChannelAvatar(p.uid, p.name, size) else Box(Modifier.size(size.dp).clip(CircleShape).background(CvColors.SurfaceHigh)) {
    AsyncImage(p.photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, error = painterResource(R.drawable.default_avatar))
}

/** One person in a list: picture, name, a few words, and the button to follow. */
@Composable
fun PersonRow(p: Person, onOpen: () -> Unit, modifier: Modifier = Modifier, under: String = p.bio, back: Boolean = false, end: @Composable () -> Unit = { FollowPill(p, back) }) = Row(
    modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically
) {
    PersonPhoto(p, 52); Spacer(Modifier.width(13.dp))
    Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.name.ifBlank { "ClipVerse user" }, color = CvColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (p.verified) Text("✓", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp).clip(CircleShape).background(CvColors.Purple).padding(horizontal = 5.dp, vertical = 1.dp))
        }
        if (under.isNotBlank()) Text(under.replace('\n', ' '), color = CvColors.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Spacer(Modifier.width(10.dp)); end()
}

/** Follow / Following (nothing next to myself). [back] = this person follows me. */
@Composable
fun FollowPill(p: Person, back: Boolean = false) {
    val me by ServiceLocator.auth.user.collectAsState(); val following by ChatHub.following.collectAsState(); val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    if (p.uid == me?.uid) { Text("You", color = CvColors.TextSecondary, fontSize = 13.sp); return }
    val on = p.uid in following
    fun set(want: Boolean) {
        val u = ServiceLocator.auth.user.value ?: return; ChatHub.followed(p.uid, want)
        scope.launch {
            ServiceLocator.videos.setFollow(u.uid, p.uid, want).onFailure { ChatHub.followed(p.uid, !want); Toast.makeText(ctx, "Could not update follow. Try again.", Toast.LENGTH_SHORT).show() }
                .onSuccess { if (want) ServiceLocator.videos.notify(p.uid, u.uid, u.name.ifBlank { "User" }, "follow", "", "") }
        }
    }
    Text(if (on) "Following" else if (back) "Follow back" else "Follow", color = if (on) CvColors.TextSecondary else Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) SolidColor(CvColors.SurfaceHigh) else CvColors.Gradient).clickable { if (me != null) set(!on) else JoinDoor.open(JoinWhy.FOLLOW, p.name, p.uid) { set(true) } }.padding(horizontal = 16.dp, vertical = 8.dp))
}
