package com.clipverse.app.feature.wish

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.clipverse.app.core.theme.CvColors

/** The way to the wish videos on Home and in Edit: a card with three designs of the season. */
@Composable
fun WishBanner(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val o = remember { WishDesigns.occasions().first() }
    val shown = remember { (WishDesigns.all.filter { it.occasion == o } + WishDesigns.all.filter { it.occasion != o }).take(3) }
    val small = LocalConfiguration.current.screenWidthDp < 350
    Row(modifier.fillMaxWidth().height(148.dp).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color(0xFF4A1690), Color(0xFF8B2FC9), Color(0xFFD13F9E)))).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = if (small) 14.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(if (o == WishOccasion.NEW_YEAR) "${o.emoji} New Year videos" else "🎁 Wish videos", color = Color.White, fontSize = if (small) 15.sp else 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2)
            Text("Put your friend's name in a beautiful video and send it", color = Color.White.copy(alpha = .88f), fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 3)
            Text("Make one", color = Color(0xFF6A1FB0), fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp).clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = 14.dp, vertical = 6.dp))
        }
        // three designs like cards in a hand (two on very narrow phones)
        val cards = if (small) shown.take(2) else shown
        Box(Modifier.width(if (small) 112.dp else 152.dp).fillMaxHeight()) {
            cards.forEachIndexed { i, d ->
                AsyncImage(posterAsset(d.id), d.name, contentScale = ContentScale.Crop, modifier = Modifier.align(Alignment.Center).offset(x = ((i - (cards.size - 1) / 2f) * 38).dp, y = (if (i == 1 && !small) 0 else 8).dp).rotate((i - (cards.size - 1) / 2f) * 9f)
                    .width(66.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(9.dp)).border(1.5.dp, Color.White.copy(alpha = .85f), RoundedCornerShape(9.dp)))
            }
        }
    }
}

/** small button on the video feed (upper right corner) */
@Composable
fun WishPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val season = remember { WishDesigns.occasions().first() == WishOccasion.NEW_YEAR }
    Row(modifier.clip(RoundedCornerShape(50)).background(CvColors.Gradient).clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (season) "🎆 ${WishDesigns.year()}" else "🎁 Wish", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
