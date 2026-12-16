package com.clipverse.app.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.feature.home.ChannelAvatar

/** Keys of the rail items. */
object RailKey {
    const val EXPLORE = "explore"
    const val SUBS = "subs"
    const val LIBRARY = "library"
    const val HISTORY = "history"
    const val MINE = "mine"
    const val LATER = "later"
    const val LIKED = "liked"
    const val EARN = "earn"
    const val LIVE = "live"
    const val PRO = "pro"   // the VEXORA editor app button
}

private data class RailItem(val key: String, val icon: String, val label: String)

private val RAIL_ITEMS = listOf(
    RailItem(RailKey.EXPLORE, "🧭", "Explore"),
    RailItem(RailKey.SUBS, "▶️", "Verscribes"),
    RailItem(RailKey.LIBRARY, "📚", "Library"),
    RailItem(RailKey.HISTORY, "🕘", "History"),
    RailItem(RailKey.MINE, "🎬", "Your Videos"),
    RailItem(RailKey.LATER, "⏰", "Watch Later"),
    RailItem(RailKey.LIKED, "👍", "Liked Videos"),
    RailItem(RailKey.EARN, "💲", "Earnings"),
    RailItem(RailKey.LIVE, "🔴", "LIVE")
)

/** The left side bar of "My Verse" (same items as the website). */
@Composable
fun SideRail(uid: String, selected: String?, onSelect: (String) -> Unit) {
    Column(
        modifier = Modifier
            .width(76.dp)
            .fillMaxHeight()
            .background(CvColors.Surface)
            .statusBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.padding(vertical = 12.dp).border(2.dp, CvColors.Gradient, CircleShape).padding(3.dp)) {
            ChannelAvatar(uid = uid, name = "", size = 44)
        }
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            RAIL_ITEMS.forEach { item ->
                val on = item.key == selected
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (on) Color(0x338B3DF0) else Color.Transparent)
                        .clickable { onSelect(item.key) }
                        .padding(vertical = 8.dp)
                ) {
                    Text(item.icon, fontSize = 20.sp)
                    Text(
                        item.label,
                        color = if (on) CvColors.TextPrimary else CvColors.TextSecondary,
                        fontSize = 9.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        textAlign = TextAlign.Center
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onSelect(RailKey.PRO) }
                .padding(vertical = 10.dp)
        ) {
            // the editor app (VEXORA Creative Studio): opens it, or its Play Store page
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(com.clipverse.app.R.drawable.vexora_mark), "VEXORA editor",
                modifier = Modifier.height(26.dp)
            )
            Text("VEXORA", color = Color(0xFFC58BFF), fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text("Editor", color = Color(0xFFB8B9BE), fontSize = 9.sp, maxLines = 1)
        }
    }
}
