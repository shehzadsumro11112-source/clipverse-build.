package com.clipverse.app.feature.glam

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.theme.CvColors

/** A card on Home or in Edit was tapped: the Upload page opens the camera with this. */
object GlamDoor {
    var open by androidx.compose.runtime.mutableStateOf<GlamSheet?>(null)
    /** the camera opens with this filter */
    var filter by androidx.compose.runtime.mutableStateOf<String?>(null)
    /** ... and in Photo mode */
    var photo = false
}

/** The two doors to the new camera: on the Upload page and in the editor's start page. */
@Composable
fun GlamCards(onOpen: (GlamSheet) -> Unit) {
    LaunchedEffect(Unit) {
        GlamThumbs.load("card_glam") { GlamArt.lookThumb(Glam.look("bridal"), 420) }
        GlamThumbs.load("card_hide") { GlamArt.hideThumb(HideStyle.FLOWERS, 420) }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Card("card_glam", "Glam Camera", "Makeup and jewellery", Modifier.weight(1f)) { onOpen(GlamSheet.GLAM) }
        Card("card_hide", "Hide My Face", "Record without your face", Modifier.weight(1f)) { onOpen(GlamSheet.HIDE) }
    }
}

@Composable
private fun Card(key: String, title: String, sub: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(18.dp)).background(CvColors.SurfaceHigh).border(1.dp, CvColors.Outline, RoundedCornerShape(18.dp)).clickable(onClick = onClick)) {
        GlamThumbs[key]?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE60B0614)))).padding(start = 12.dp, end = 12.dp, top = 34.dp, bottom = 10.dp)) {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(sub, color = Color(0xE6FFFFFF), fontSize = 12.sp, maxLines = 1)
        }
    }
}
