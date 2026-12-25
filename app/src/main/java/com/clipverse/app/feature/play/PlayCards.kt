package com.clipverse.app.feature.play

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.clipverse.app.core.navigation.Routes
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.feature.home.CreateDoor
import com.clipverse.app.feature.wish.rememberResumed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/* The doors to Catch It, One Roof and Living Shadow: wide cards on Home and in Edit, small ones on the Upload page. */

@Composable
private fun Banner(title: String, sub: String, button: String, ink: Color, back: List<Color>, modifier: Modifier, onClick: () -> Unit, art: @Composable () -> Unit) {
    val small = LocalConfiguration.current.screenWidthDp < 350
    Row(modifier.height(148.dp).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(back)).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).zIndex(1f).padding(start = if (small) 14.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            // a long title may reach a little into the picture
            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Color.White, fontSize = if (small) 15.sp else 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
                Text("NEW", color = ink, fontSize = 9.5.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 7.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFFFD54A)).padding(horizontal = 6.dp, vertical = 1.dp))
            }
            Text(sub, color = Color.White.copy(alpha = .94f), fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 3)
            Text(button, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp).clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = 14.dp, vertical = 6.dp))
        }
        Box(Modifier.width(if (small) 112.dp else 148.dp).fillMaxHeight(), contentAlignment = Alignment.Center) { art() }
    }
}

@Composable
fun CatchBanner(modifier: Modifier = Modifier) = Banner("🎯 Catch It", "Throw a slipper or a rose out of your video. Your friend catches it by hand", "Throw it", Color(0xFF1B3E9C), listOf(Color(0xFF10226B), Color(0xFF2C5FDB), Color(0xFF7FA8FF)), modifier, { CreateDoor.route = Routes.catchIt() }) {
    ThingIcon(Thing.ROSE, Modifier.offset((-34).dp, (-26).dp).size(78.dp).rotate(-16f)); ThingShow(Thing.SLIPPER, Modifier.offset(10.dp, 8.dp).size(132.dp))
}

@Composable
internal fun roomSmall(r: Room): Bitmap? { val ctx = LocalContext.current; val b by produceState<Bitmap?>(null, r) { value = withContext(Dispatchers.IO) { runCatching { ctx.assets.open("play/room_${r.id}_small.webp").use { BitmapFactory.decodeStream(it) } }.getOrNull() } }; return b }

@Composable
fun RoofBanner(modifier: Modifier = Modifier) = Banner("🏠 One Roof", "Family in different cities? Seat them all at one table", "Seat them", Color(0xFF0F4A44), listOf(Color(0xFF0B332F), Color(0xFF14695F), Color(0xFFE0A84A)), modifier, { CreateDoor.route = Routes.roof() }) {
    Box(Modifier.offset((-26).dp, (-5).dp).rotate(-7f).width(76.dp).height(104.dp).clip(RoundedCornerShape(13.dp)).background(Color(0x55000000)).border(2.dp, Color.White, RoundedCornerShape(13.dp))) { roomSmall(Room.BIRTHDAY)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
    Box(Modifier.offset(26.dp, 5.dp).rotate(5f).width(86.dp).height(116.dp).clip(RoundedCornerShape(13.dp)).background(Color(0x55000000)).border(2.dp, Color.White, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
        roomSmall(Room.EID)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }; Text("+", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.offset(y = 4.dp).size(28.dp).clip(CircleShape).background(Color(0xFFD13FC8)).padding(start = 8.dp))
    }
}

@Composable
fun ShadowBanner(modifier: Modifier = Modifier) = Banner("🕺 Living Shadow", "You stand still. Your shadow dances, waves or walks away", "Try it", Color(0xFF8A3B08), listOf(Color(0xFF6B2A06), Color(0xFFD9762A), Color(0xFFFFC36B)), modifier, { CreateDoor.route = Routes.SHADOW }) { DancingShadow(Modifier.fillMaxSize()) }

/** Three small doors next to each other (Upload page). */
@Composable
fun PlayCards() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SmallDoor("Catch It", listOf(Color(0xFF4A7BF0), Color(0xFF14286E)), Modifier.weight(1f), { CreateDoor.route = Routes.catchIt() }) { ThingIcon(Thing.SLIPPER, Modifier.padding(bottom = 16.dp).fillMaxSize(.78f)) }
        SmallDoor("One Roof", listOf(Color(0xFF14695F), Color(0xFF0B332F)), Modifier.weight(1f), { CreateDoor.route = Routes.roof() }) { roomSmall(Room.EID)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
        SmallDoor("Living Shadow", listOf(Color(0xFFFFC36B), Color(0xFFC8641C)), Modifier.weight(1f), { CreateDoor.route = Routes.SHADOW }) { DancingShadow(Modifier.fillMaxSize()) }
    }
}
@Composable
private fun SmallDoor(title: String, back: List<Color>, modifier: Modifier, onClick: () -> Unit, art: @Composable () -> Unit) {
    Box(modifier.aspectRatio(.86f).clip(RoundedCornerShape(18.dp)).background(Brush.radialGradient(back)).border(1.dp, CvColors.Outline, RoundedCornerShape(18.dp)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        art(); Text("NEW", color = Color(0xFF3B2000), fontSize = 9.sp, fontWeight = FontWeight.Black, modifier = Modifier.align(Alignment.TopEnd).padding(7.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFFFD54A)).padding(horizontal = 6.dp, vertical = 1.dp))
        Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE60B0614)))).padding(start = 9.dp, end = 4.dp, top = 24.dp, bottom = 9.dp))
    }
}

// ------------------------------------------------------------------------------------------------ a drawn shadow that dances

/** The dance of the feature itself, drawn as a shadow behind a person who stands still. Nobody real. */
@Composable
internal fun DancingShadow(modifier: Modifier = Modifier) {
    var t by remember { mutableFloatStateOf(1.7f) }; val on = rememberResumed()
    LaunchedEffect(on) { var last = 0L; var from = -1L; val at = t; while (on) withFrameNanos { n -> if (from < 0) from = n; if (n - last > 40_000_000L) { last = n; t = at + (n - from) / 1e9f } } }
    Canvas(modifier) {
        val w = size.height * .115f; drawCircle(Brush.radialGradient(listOf(Color(0x66FFF2D0), Color.Transparent), Offset(size.width * .55f, size.height * .45f), size.height * .62f), size.height * .62f, Offset(size.width * .55f, size.height * .45f))
        val p = ShadowMind.poses(ShadowMove.BHANGRA, t)[0]; figure(p, Offset(size.width * .62f, size.height * .36f), w * 1.12f, Color(0xB3331003), true)
        figure(ShadowPose(0f, 0f, 1f, 1f), Offset(size.width * .36f, size.height * .46f), w, Color.White, false)
    }
}

private fun DrawScope.figure(p: ShadowPose, at: Offset, w: Float, color: Color, shadow: Boolean) {
    fun pt(x: Float, u: Float) = Offset(at.x + (x + ShadowMind.bendX(p, u)) * w, at.y + (u + ShadowMind.bendY(p, u)) * w)
    fun line(ax: Float, ay: Float, bx: Float, by: Float, r1: Float, r2: Float, c: Color) { val n = (kotlin.math.hypot(bx - ax, by - ay) / r2 * 4).toInt().coerceIn(6, 60); for (i in 0..n) { val k = i / n.toFloat(); drawCircle(c, mixf(r1, r2, k) * w, Offset(at.x + mixf(ax, bx, k) * w, at.y + mixf(ay, by, k) * w)) } }
    if (shadow) drawIntoLayer { body(::pt, w, color.copy(alpha = 1f), null); for ((a, s) in listOf(p.left to -1, p.right to 1)) if (a != null) { val l = ShadowMind.arm(p, a, s); for (i in 0 until l.size / 6) line(l[6 * i], l[6 * i + 1], l[6 * i + 2], l[6 * i + 3], l[6 * i + 4], l[6 * i + 5], color.copy(alpha = 1f)) } }
    else body(::pt, w, Color(0xFF6A2BD8), Color(0xFFF0C39A))
}
/** everything that is drawn inside becomes one flat shape, so places where two parts meet are not darker */
private fun DrawScope.drawIntoLayer(block: DrawScope.() -> Unit) { val c = drawContext.canvas; c.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero, size), androidx.compose.ui.graphics.Paint().apply { alpha = .62f }); block(); c.restore() }
private fun DrawScope.body(pt: (Float, Float) -> Offset, w: Float, cloth: Color, skin: Color?) {
    val c = skin ?: cloth; val neck = pt(0f, .9f); drawCircle(c, .27f * w, neck); drawCircle(c, .27f * w, pt(0f, .75f))
    // both sides of the body as one soft line
    val edge = listOf(.26f to 1.00f, .80f to 1.12f, 1.16f to 1.34f, 1.24f to 1.80f, 1.04f to 2.5f, .90f to 3.3f, 1.06f to 4.3f, 1.18f to 5.4f, 1.18f to 9f)
    val all = edge.map { (x, u) -> pt(x, u) } + edge.reversed().map { (x, u) -> pt(-x, u) }; val path = Path(); path.moveTo((all.last().x + all[0].x) / 2, (all.last().y + all[0].y) / 2)
    for (k in all.indices) { val a = all[k]; val b = all[(k + 1) % all.size]; path.quadraticTo(a.x, a.y, (a.x + b.x) / 2, (a.y + b.y) / 2) }; path.close(); drawPath(path, cloth)
    drawPath(path, cloth, style = androidx.compose.ui.graphics.drawscope.Stroke(.22f * w, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    val h = pt(0f, -.05f); if (skin != null) drawOval(Color(0xFF2B1609), Offset(h.x - .60f * w, h.y - .88f * w), Size(1.20f * w, 1.30f * w)); drawOval(c, Offset(h.x - .52f * w, h.y - (if (skin != null) .62f else .78f) * w), Size(1.04f * w, (if (skin != null) 1.28f else 1.46f) * w))
    if (skin != null) { for (s in listOf(-1, 1)) drawCircle(Color(0xFF2B1609), .062f * w, Offset(h.x + s * .20f * w, h.y - .06f * w)); drawArc(Color(0xFFB5493A), 20f, 140f, false, Offset(h.x - .20f * w, h.y + .04f * w), Size(.40f * w, .30f * w), style = androidx.compose.ui.graphics.drawscope.Stroke(.055f * w, cap = androidx.compose.ui.graphics.StrokeCap.Round)) }
}
