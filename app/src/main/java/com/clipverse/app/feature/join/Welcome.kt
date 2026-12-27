package com.clipverse.app.feature.join

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil.imageLoader
import coil.request.ImageRequest
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.ShareLinks
import com.clipverse.app.data.model.CvUser
import com.clipverse.app.feature.wish.BigButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/** The first thing a new member sees: the own card with the own number, the gift, and what to do next. [posting] = the video that was made before is on its way. */
@Composable
internal fun Welcome(me: CvUser, posting: Boolean, onClose: () -> Unit, onMake: () -> Unit) {
    val owner = rememberOwner(me)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { com.clipverse.app.core.ui.WholeScreen(); WelcomePage(me.name.substringBefore(' '), owner, Gift.until(), posting, onClose, onMake) }
}

/** the new member's number (the profile is made first, if the app has not done it yet) and photo */
@Composable
private fun rememberOwner(me: CvUser): CardOwner? {
    val ctx = LocalContext.current.applicationContext
    val m by produceState<Member?>(null, me.uid) {
        for (i in 0 until 4) {
            try { delay(600L * i); ServiceLocator.profiles.ensureProfile(me.uid) } catch (e: CancellationException) { throw e } catch (e: Exception) { }
            value = Members.of(me.uid, mine = true); if (value != null) break
        }
    }
    val photo by produceState<Bitmap?>(null, me.photoUrl) { value = me.photoUrl?.let { loadPhoto(ctx, it) } }
    return m?.let { CardOwner(me.name, it, photo) }
}

internal suspend fun loadPhoto(ctx: Context, from: String): Bitmap? = if (from.isBlank()) null else try {
    withContext(Dispatchers.IO) { (ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(from.replace(Regex("=s\\d+-c$"), "=s256-c")).size(300).allowHardware(false).build()).drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap }
} catch (e: CancellationException) { throw e } catch (e: Exception) { null }

@Composable
internal fun WelcomePage(name: String, owner: CardOwner?, giftUntil: Long, posting: Boolean, onClose: () -> Unit, onMake: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val card = if (owner != null) rememberCard(owner) else null
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF3A1670), Night, Color(0xFF0B0614))))) {
        Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(if (name.isBlank()) "Welcome!" else "Welcome, $name!", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, lineHeight = 36.sp)
            Spacer(Modifier.height(6.dp))
            Text(when { owner == null -> "Your member card is being made…"; owner.member.founding -> "You are founding member No. ${owner.member.number}. This number is yours forever."; else -> "You are member No. " + String.format(Locale.US, "%,d", owner.member.number) + "." }, color = CvColors.TextSecondary, fontSize = 16.sp, textAlign = TextAlign.Center, lineHeight = 21.sp)
            Spacer(Modifier.height(24.dp)); CardInHand(card); Spacer(Modifier.height(26.dp))
            if (giftUntil > System.currentTimeMillis()) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF22113F)).border(1.5.dp, GoldBrush, RoundedCornerShape(18.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("🎁", fontSize = 26.sp); Column { Text("No ads until " + SimpleDateFormat("d MMMM", Locale.US).format(Date(giftUntil)), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold); Text("Your welcome gift starts now.", color = CvColors.TextSecondary, fontSize = 13.sp) }
            }
            Spacer(Modifier.height(18.dp))
            if (posting) BigButton("See my video go up", Icons.Filled.VideoCall, CvColors.Gradient, onClick = onClose) else BigButton("Make my first video", Icons.Filled.VideoCall, CvColors.Gradient, onClick = onMake)
            Spacer(Modifier.height(10.dp))
            if (owner != null && card != null) BigButton("Share my card", Icons.Filled.Share, Brush.linearGradient(listOf(Color(0xFF2B1A4A), Color(0xFF2B1A4A)))) { scope.launch { shareCard(ctx, owner, card) } }
            TextButton(onClick = onClose) { Text(if (posting) "Close" else "Keep watching", color = CvColors.TextSecondary) }
        }
        Confetti(Modifier.fillMaxSize())
    }
}

/** The card turns in once, and follows the finger a little. */
@Composable
internal fun CardInHand(card: Bitmap?) {
    val turn = remember { Animatable(-115f) }; val lean = remember { Animatable(0f) }; val scope = rememberCoroutineScope()
    LaunchedEffect(card != null) { if (card != null) turn.animateTo(0f, spring(dampingRatio = .55f, stiffness = Spring.StiffnessVeryLow)) }
    Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(MemberCard.W / MemberCard.H.toFloat())
        .pointerInput(Unit) { detectDragGestures(onDragEnd = { scope.launch { lean.animateTo(0f, spring(dampingRatio = .4f, stiffness = Spring.StiffnessLow)) } }) { ch, d -> ch.consume(); scope.launch { lean.snapTo((lean.value + d.x * .16f).coerceIn(-32f, 32f)) } } }) {
        if (card == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Gold)
        else Image(card.asImageBitmap(), "Member card", Modifier.fillMaxSize().graphicsLayer { rotationY = turn.value + lean.value; rotationX = lean.value * -.12f; cameraDistance = 14f * density; alpha = if (turn.value < -92f) 0f else 1f })
    }
}

private class Bit(val x: Float, val speed: Float, val sway: Float, val phase: Float, val spin: Float, val size: Float, val late: Float, val colour: Color)

/** paper falls once, about four seconds */
@Composable
private fun Confetti(modifier: Modifier) {
    val bits = remember { val r = Random(5); val c = listOf(Color(0xFFF7CF78), Color(0xFFD13FC8), Color(0xFF8B3DF0), Color.White, Color(0xFF4AD6C8)); List(80) { Bit(r.nextFloat(), .28f + r.nextFloat() * .32f, .01f + r.nextFloat() * .03f, r.nextFloat() * 6f, 60f + r.nextFloat() * 260f, 7f + r.nextFloat() * 8f, r.nextFloat() * .9f, c[it % c.size]) } }
    var t by remember { mutableLongStateOf(0L) }; LaunchedEffect(Unit) { val a = withFrameNanos { it }; while (t < 5_000_000_000L) withFrameNanos { t = it - a } }
    val s = t / 1e9f; if (s >= 5f) return
    Canvas(modifier) { for (b in bits) { val q = s - b.late; if (q > 0f) { val y = (-.04f + q * b.speed) * size.height; val x = (b.x + b.sway * kotlin.math.sin(q * 3f + b.phase)) * size.width; if (y < size.height) rotate(q * b.spin, Offset(x, y)) { drawRect(b.colour, Offset(x - b.size * density / 6, y - b.size * density / 6), Size(b.size * density / 3 * 1.6f, b.size * density / 3), alpha = (1.2f - q * b.speed).coerceIn(0f, 1f)) } } } }
}

/** the golden line on a profile; a tap shows the card */
@Composable
fun FounderPill(uid: String, name: String, photo: String?, mine: Boolean, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current; val m by produceState<Member?>(null, uid) { value = Members.of(uid, mine) }; var open by remember { mutableStateOf(false) }
    val member = m?.takeIf { it.founding } ?: return
    Text("★ Founding member No. ${member.number}", color = Color(0xFF3A2407), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false, modifier = modifier.clip(RoundedCornerShape(50)).background(GoldBrush).clickable { open = true }.padding(horizontal = 11.dp, vertical = 5.dp))
    if (open) {
        val pic by produceState<Bitmap?>(null, photo) { value = photo?.let { loadPhoto(ctx.applicationContext, it) } }
        Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) { CardPage(CardOwner(name, member, pic), mine) { open = false } }
    }
}

@Composable
internal fun CardPage(owner: CardOwner, mine: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val card = rememberCard(owner)
    Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CardInHand(card)
        if (mine && card != null) BigButton("Share my card", Icons.Filled.Share, CvColors.Gradient) { scope.launch { shareCard(ctx, owner, card) } }
        TextButton(onClick = onClose) { Text("Close", color = Color.White) }
    }
}

/** The card as a picture, with the link of the own profile: friends who tap it land there, or on Google Play first. */
internal suspend fun shareCard(ctx: Context, owner: CardOwner, card: Bitmap) {
    val f = try {
        withContext(Dispatchers.IO) { val dir = File(ctx.cacheDir, "wish").apply { mkdirs() }; val f = File(dir, "clipverse-member-${owner.member.number}.jpg"); val p = MemberCard.poster(ctx, card, owner.member); f.outputStream().use { p.compress(Bitmap.CompressFormat.JPEG, 92, it) }; p.recycle(); f }
    } catch (e: CancellationException) { throw e } catch (e: Throwable) { Toast.makeText(ctx, "The card could not be saved. Please free some space and try again.", Toast.LENGTH_LONG).show(); return }
    val uid = ServiceLocator.auth.user.value?.uid.orEmpty(); val slug = owner.name.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "user" }
    val text = (if (owner.member.founding) "I am founding member No. ${owner.member.number} of ClipVerse. Get your own number and follow me: " else "I am on ClipVerse. Follow me: ") + ShareLinks.user(uid, slug)
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
    val send = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TEXT, text).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri("", uri) }
    try { ctx.startActivity(Intent.createChooser(send, "Share my card")) } catch (e: ActivityNotFoundException) { Toast.makeText(ctx, "No app to share with was found.", Toast.LENGTH_SHORT).show() }
}
