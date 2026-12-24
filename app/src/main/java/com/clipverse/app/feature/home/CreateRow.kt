package com.clipverse.app.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.feature.glam.Glam
import com.clipverse.app.feature.glam.GlamArt
import com.clipverse.app.feature.glam.GlamSheet
import com.clipverse.app.feature.glam.GlamThumbs
import com.clipverse.app.feature.glam.HideStyle
import com.clipverse.app.feature.style.StyleBanner
import com.clipverse.app.feature.wish.WishBanner

/** What can be made in ClipVerse, one card after the other (swipe): wish videos, Glam Camera, style videos, Hide My Face. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CreateRow(onWish: () -> Unit, onStyle: () -> Unit, onCamera: (GlamSheet) -> Unit, modifier: Modifier = Modifier, side: Dp = 14.dp, list: LazyListState = rememberLazyListState()) {
    val wide = LocalConfiguration.current.screenWidthDp
    val card = Modifier.width(minOf(wide - 2 * side.value.toInt() - 26, 420).dp)       // the next card looks out a little at the right side
    LazyRow(modifier, state = list, contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(10.dp), flingBehavior = rememberSnapFlingBehavior(list)) {
        item(key = "wish") { WishBanner(onWish, card) }
        item(key = "glam") {
            FaceBanner("💄 Glam Camera", "Makeup, jhumke and tikka on your face while you record", "Try it", Color(0xFFB0215E), listOf(Color(0xFF8E1650), Color(0xFFD63C7E), Color(0xFFF7A35C)),
                listOf("glam_doll" to { GlamArt.lookThumb(Glam.look("doll"), 300) }, "glam_bridal" to { GlamArt.lookThumb(Glam.look("bridal"), 300) }), card) { onCamera(GlamSheet.GLAM) }
        }
        item(key = "style") { StyleBanner(onStyle, card) }
        item(key = "hide") {
            FaceBanner("🌸 Hide My Face", "Make videos without showing your face. You can change your voice too", "Try it", Color(0xFF1F6B5C), listOf(Color(0xFF0E4A40), Color(0xFF1F8A74), Color(0xFF7CC68D)),
                listOf("hide_kitty" to { GlamArt.hideThumb(HideStyle.KITTY, 300) }, "hide_flowers" to { GlamArt.hideThumb(HideStyle.FLOWERS, 300) }), card) { onCamera(GlamSheet.HIDE) }
        }
    }
}

@Composable
private fun FaceBanner(title: String, sub: String, button: String, ink: Color, back: List<Color>, faces: List<Pair<String, () -> android.graphics.Bitmap>>, modifier: Modifier, onClick: () -> Unit) {
    val small = LocalConfiguration.current.screenWidthDp < 350
    LaunchedEffect(Unit) { faces.forEach { GlamThumbs.load(it.first, it.second) } }
    Row(modifier.height(148.dp).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(back)).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = if (small) 14.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = Color.White, fontSize = if (small) 15.sp else 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2)
            Text(sub, color = Color.White.copy(alpha = .92f), fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 4)
            Text(button, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp).clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = 14.dp, vertical = 6.dp))
        }
        val shown = if (small) faces.takeLast(1) else faces
        Box(Modifier.width(if (small) 112.dp else 148.dp).fillMaxHeight()) {
            shown.forEachIndexed { i, f ->
                Box(Modifier.align(Alignment.Center).offset(x = ((i - (shown.size - 1) / 2f) * 50).dp, y = (if (i == 0 && shown.size > 1) -10 else 8).dp).rotate(if (shown.size == 1) 4f else if (i == 0) -8f else 6f).size(86.dp).clip(RoundedCornerShape(18.dp)).background(Color(0x55000000)).border(2.dp, Color.White.copy(alpha = .9f), RoundedCornerShape(18.dp))) {
                    GlamThumbs[f.first]?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
            }
        }
    }
}
