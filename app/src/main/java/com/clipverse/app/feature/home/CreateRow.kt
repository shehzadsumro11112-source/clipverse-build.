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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.navigation.Routes
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.feature.glam.FilterArt
import com.clipverse.app.feature.glam.Glam
import com.clipverse.app.feature.glam.GlamArt
import com.clipverse.app.feature.glam.GlamDoor
import com.clipverse.app.feature.glam.GlamSheet
import com.clipverse.app.feature.glam.GlamThumbs
import com.clipverse.app.feature.glam.HideStyle
import com.clipverse.app.feature.photofx.PhotoFxKind
import com.clipverse.app.feature.photofx.rememberFxCover
import com.clipverse.app.feature.style.StyleBanner
import com.clipverse.app.feature.wish.WishBanner

/** A page that a card wants to open; the navigation takes it from here. */
object CreateDoor { var route by androidx.compose.runtime.mutableStateOf<String?>(null) }

/** What can be made in ClipVerse, one card after the other (swipe): Catch It, One Roof, Living Shadow, filters, wish videos, Glam Camera, style videos, Hide My Face. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CreateRow(onWish: () -> Unit, onStyle: () -> Unit, onCamera: (GlamSheet) -> Unit, modifier: Modifier = Modifier, side: Dp = 14.dp, list: LazyListState = rememberLazyListState()) {
    val wide = LocalConfiguration.current.screenWidthDp
    val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val card = Modifier.width(minOf(wide - 2 * side.value.toInt() - 26, 420).dp)       // the next card looks out a little at the right side
    LazyRow(modifier, state = list, contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(10.dp), flingBehavior = rememberSnapFlingBehavior(list)) {
        item(key = "catch") { com.clipverse.app.feature.play.CatchBanner(card) }
        item(key = "roof") { com.clipverse.app.feature.play.RoofBanner(card) }
        item(key = "shadow") { com.clipverse.app.feature.play.ShadowBanner(card) }
        item(key = "filters") {
            FaceBanner("✨ Filters", "Beauty, colours, flowers and glasses, live in the camera", "Open camera", Color(0xFF7A2BD0), listOf(Color(0xFF3B1478), Color(0xFF8B3DF0), Color(0xFFF06BA4)),
                listOf("flt_a" to { FilterPics.card(ctx, "fl_cosmos", 0xFFF9D5E4.toInt(), 0xFFE07AA8.toInt()) }, "flt_b" to { FilterPics.card(ctx, "gl_heart", 0xFFFFF0F6.toInt(), 0xFFF3A9C8.toInt()) }), card) { GlamDoor.filter = "porcelain"; CreateDoor.route = Routes.UPLOAD }
        }
        item(key = "photofx") {
            FxBanner(card) { CreateDoor.route = Routes.PHOTOFX }
        }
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

/** small pictures with one of our flowers or glasses */
internal object FilterPics {
    fun card(ctx: android.content.Context, id: String, light: Int, dark: Int): android.graphics.Bitmap {
        val o = android.graphics.Bitmap.createBitmap(300, 300, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(o); val b = FilterArt.bitmap(ctx, id)
        c.drawRect(0f, 0f, 300f, 300f, android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 300f, 300f, light, dark, android.graphics.Shader.TileMode.CLAMP) })
        val h = 264f * b.height / b.width; c.drawBitmap(b, null, android.graphics.RectF(18f, 150f - h / 2, 282f, 150f + h / 2), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)); b.recycle(); return o
    }
}

/** The way to the photo effects on Home and in Edit. */
@Composable
private fun FxBanner(modifier: Modifier, onClick: () -> Unit) {
    val small = LocalConfiguration.current.screenWidthDp < 350
    Row(modifier.height(148.dp).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color(0xFF5A0A2C), Color(0xFFD01C52), Color(0xFFFF8A6A)))).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = if (small) 14.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("🌹 Photo effects", color = Color.White, fontSize = if (small) 15.sp else 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            Text("Your photo dances with roses, hearts and frames", color = Color.White.copy(alpha = .92f), fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 3)
            Text("Make one", color = Color(0xFFB0123F), fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp).clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = 14.dp, vertical = 6.dp))
        }
        val kinds = if (small) listOf(PhotoFxKind.ROSES) else listOf(PhotoFxKind.FRAMES, PhotoFxKind.ROSES)
        Box(Modifier.width(if (small) 96.dp else 148.dp).fillMaxHeight()) {
            kinds.forEachIndexed { i, k -> Box(Modifier.align(Alignment.Center).offset(x = ((i - (kinds.size - 1) / 2f) * 58).dp, y = (if (i == 0 && kinds.size > 1) -5 else 5).dp).rotate(if (i == 0 && kinds.size > 1) -7f else 6f).width(70.dp).height(124.dp).clip(RoundedCornerShape(11.dp)).background(Color(0x55000000)).border(2.dp, Color.White, RoundedCornerShape(11.dp))) {
                rememberFxCover(k)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } } }
        }
    }
}

/** Two cards on the Upload page: filters for a photo, and photos as a moving video. */
@Composable
fun PhotoCards() {
    val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    LaunchedEffect(Unit) { GlamThumbs.load("card_photo") { FilterPics.card(ctx, "fl_frangipani", 0xFFCFEFE8.toInt(), 0xFF4DA39C.toInt()) } }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PhotoCard("Photo filters", "Beauty and colours", Modifier.weight(1f), { GlamThumbs["card_photo"] }) { CreateDoor.route = Routes.PHOTO }
        PhotoCard("Photo effects", "Roses, hearts, frames", Modifier.weight(1f), { rememberFxCover(PhotoFxKind.ROSES)?.asImageBitmap() }) { CreateDoor.route = Routes.PHOTOFX }
    }
}

@Composable
private fun PhotoCard(title: String, sub: String, modifier: Modifier, pic: @Composable () -> androidx.compose.ui.graphics.ImageBitmap?, onClick: () -> Unit) {
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(18.dp)).background(CvColors.SurfaceHigh).border(1.dp, CvColors.Outline, RoundedCornerShape(18.dp)).clickable(onClick = onClick)) {
        pic()?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE60B0614)))).padding(start = 12.dp, end = 12.dp, top = 34.dp, bottom = 10.dp)) {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1); Text(sub, color = Color(0xE6FFFFFF), fontSize = 12.sp, maxLines = 1)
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
