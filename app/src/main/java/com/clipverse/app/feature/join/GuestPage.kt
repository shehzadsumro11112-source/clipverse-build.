package com.clipverse.app.feature.join

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.feature.auth.AuthViewModel
import kotlinx.coroutines.delay

/** "My Verse" for somebody without an account: what the page will be, and the shortest way to get it. */
@Composable
fun GuestPage(onEmail: (Boolean) -> Unit, onSettings: () -> Unit, vm: AuthViewModel = viewModel(key = "guest")) {
    val card = rememberCard(null)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF3A1670), Night, Color(0xFF0B0614))))) {
        Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Your place in ClipVerse", color = Color.White, fontSize = 25.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 40.dp))
            Spacer(Modifier.height(14.dp))
            Box(Modifier.widthIn(max = 330.dp).fillMaxWidth(.86f).aspectRatio(MemberCard.W / MemberCard.H.toFloat())) { if (card != null) Image(card.asImageBitmap(), "Member card with your name", Modifier.fillMaxSize().graphicsLayer { rotationZ = -3f }) }
            Spacer(Modifier.height(16.dp))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Good("Your new videos are shown first in My World"); Good("Your likes, saved videos and followers, safe on every phone"); Good("Follow people, comment and write to friends"); Good("A founding member card with your own number")
            }
            Spacer(Modifier.height(18.dp)); JoinButtons(vm, onEmail); Spacer(Modifier.height(10.dp))
        }
        Icon(Icons.Filled.Settings, "Settings", tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp).clip(CircleShape).clickable(onClick = onSettings).padding(10.dp).size(22.dp))
    }
}

@Composable
private fun Good(t: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Icon(Icons.Filled.CheckCircle, null, tint = Gold, modifier = Modifier.size(20.dp)); Text(t, color = Color(0xFFEDE6FA), fontSize = 15.sp, lineHeight = 19.sp) }

/** One line on Home for people without an account. */
@Composable
fun GuestStrip(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF22113F)).border(1.dp, GoldBrush, RoundedCornerShape(16.dp)).clickable { JoinDoor.open(JoinWhy.SPACE) }.padding(start = 12.dp, end = 10.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("🎁", fontSize = 20.sp)
        Column(Modifier.weight(1f)) { Text("Your own member card", color = Color.White, fontSize = 14.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis); Text("Join free, in a few seconds", color = CvColors.TextSecondary, fontSize = 12.sp, maxLines = 1) }
        Text("Join", color = Color(0xFF3A2407), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.clip(RoundedCornerShape(50)).background(GoldBrush).padding(horizontal = 18.dp, vertical = 8.dp))
    }
}

/** The very first start: one friendly line, so nobody thinks that an account is needed. It goes away by itself. */
@Composable
fun Hello(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current; val first = remember { JoinInvite.firstStart(ctx) }; if (!first) return
    var on by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { delay(1200); on = true; delay(8000); on = false }
    AnimatedVisibility(on, modifier, enter = slideInVertically { -it } + fadeIn(), exit = fadeOut()) {
        Row(Modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xE6241145)).border(1.dp, GoldBrush, RoundedCornerShape(18.dp)).clickable { on = false }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            Text("👋", fontSize = 24.sp)
            Column { Text("Welcome to ClipVerse", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold); Text("Watch everything without an account", color = Color(0xFFE0D4F5), fontSize = 13.sp) }
        }
    }
}
