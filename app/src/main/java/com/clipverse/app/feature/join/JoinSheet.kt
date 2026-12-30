package com.clipverse.app.feature.join

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCardOff
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.clipverse.app.R
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.UserCache
import com.clipverse.app.core.util.findActivity
import com.clipverse.app.feature.auth.AuthViewModel
import com.clipverse.app.feature.settings.AppPrefs
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal val Night = Color(0xFF140A24)
internal val GoldBrush = Brush.linearGradient(listOf(Color(0xFFFFEDB5), Color(0xFFE0A94A), Color(0xFFFFF3C4), Color(0xFFB87A2A)))
internal val Gold = Color(0xFFF7CF78)

/**
 * Stands once in the app, above every page: shows the sheet when somebody without an account wants more than watching, does what they wanted right
 * after the login, and says welcome to a new member. [onEmail] opens the login page (true = a new account), [onMake] the page for a new video.
 */
@Composable
fun JoinHost(onEmail: (Boolean) -> Unit, onMake: () -> Unit) {
    val ctx = LocalContext.current; val me by ServiceLocator.auth.user.collectAsState(); val vm: AuthViewModel = viewModel(key = "join")
    var before by rememberSaveable { mutableStateOf(me?.uid) }; var fresh by rememberSaveable { mutableStateOf(false) }; var posting by rememberSaveable { mutableStateOf(false) }
    var after by remember { mutableStateOf<(() -> Unit)?>(null) }
    LaunchedEffect(me?.uid) {
        val uid = me?.uid; if (uid != null) JoinInvite.remember(ctx)
        val changed = uid != null && uid != before; before = uid; if (!changed) return@LaunchedEffect
        val why = JoinDoor.wanted; val new = Gift.justJoined() && JoinInvite.firstWelcome(ctx, uid!!); if (new) JoinDoor.welcoming = true
        JoinDoor.close(keep = true); val act = JoinDoor.take()
        if (new) {
            posting = why == JoinWhy.POST; fresh = true  // the welcome opens at once, the card turns in when the number is known
            // "Sign up" with e-mail saves the name a moment later. The profile is made with it before anything is done in that name.
            withTimeoutOrNull(3500) { while (FirebaseAuth.getInstance().currentUser?.displayName.isNullOrBlank()) delay(120) }
            try { withTimeoutOrNull(5000) { if (ServiceLocator.profiles.ensureProfile(uid!!)) UserCache.forget(uid) } } catch (e: CancellationException) { throw e } catch (e: Exception) { }
            // what opens a page of its own (the comments, a report) waits until the welcome is closed
            if (fresh && (why == JoinWhy.COMMENT || why == JoinWhy.REPORT || why == JoinWhy.SPACE)) after = act else act?.invoke()
        } else {
            delay(700)                                   // follows and likes of an old account are loaded in this time
            act?.invoke(); Toast.makeText(ctx, "Welcome back" + me?.name?.substringBefore(' ').orEmpty().let { if (it.isBlank()) "" else ", $it" }, Toast.LENGTH_SHORT).show()
        }
    }
    fun closed() { fresh = false; JoinDoor.welcoming = false }
    val owner = LocalLifecycleOwner.current
    // the page was made again (another language, dark mode): nothing may wait for a sheet or a welcome that is not there any more
    DisposableEffect(Unit) { JoinDoor.welcoming = fresh; onDispose { JoinDoor.close(); JoinDoor.welcoming = false } }
    DisposableEffect(owner) { val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) JoinDoor.here = true else if (e == Lifecycle.Event.ON_PAUSE) JoinDoor.here = false }; owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o); JoinDoor.here = false } }
    val ask = JoinDoor.ask
    if (ask != null && me == null) JoinSheet(ask, vm, onEmail = { new -> JoinDoor.close(keep = true); onEmail(new) }, onClose = { JoinDoor.close() })
    if (fresh) me?.let { Welcome(it, posting, onClose = { closed(); after?.invoke(); after = null }, onMake = { closed(); after = null; onMake() }) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JoinSheet(ask: JoinAsk, vm: AuthViewModel, onEmail: (Boolean) -> Unit, onClose: () -> Unit) {
    LaunchedEffect(ask) { vm.fresh() }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Night, contentColor = Color.White, dragHandle = null, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        JoinWords(ask, vm, onEmail, onClose)
    }
}

@Composable
internal fun JoinWords(ask: JoinAsk, vm: AuthViewModel, onEmail: (Boolean) -> Unit, onClose: () -> Unit) {
    val low = LocalConfiguration.current.screenHeightDp < 820; val gap = if (low) 10.dp else 16.dp       // on low phones everything moves closer, so nothing hides below
    Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF3A1670), Color(0x003A1670)), endY = 620f))) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.padding(top = 10.dp).size(40.dp, 4.dp).clip(CircleShape).background(Color(0x55FFFFFF)))
            Spacer(Modifier.height(gap)); Hero(ask, if (low) .8f else 1f); Spacer(Modifier.height(gap - 4.dp))
            Text(ask.title, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, lineHeight = 28.sp)
            Spacer(Modifier.height(4.dp)); Text(ask.text, color = CvColors.TextSecondary, fontSize = 15.sp, textAlign = TextAlign.Center, lineHeight = 20.sp)
            Spacer(Modifier.height(gap)); GiftBox(); Spacer(Modifier.height(gap))
            JoinButtons(vm, onEmail)
            TextButton(onClick = onClose) { Text("Not now", color = CvColors.TextSecondary, fontSize = 14.sp) }
        }
        // always in sight: nobody is kept here
        Icon(Icons.Filled.Close, "Close", tint = Color(0xCCFFFFFF), modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).clip(CircleShape).clickable(onClick = onClose).padding(9.dp).size(22.dp))
    }
}

/** Google first (nothing to type), e-mail below, then what people want to know before they join. The same block stands on every page that asks. */
@Composable
internal fun ColumnScope.JoinButtons(vm: AuthViewModel, onEmail: ((Boolean) -> Unit)?) {
    GoogleBlock(vm)
    if (onEmail != null) Row(Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onEmail(true) }) { Text("Use e-mail", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        Box(Modifier.size(3.dp).clip(CircleShape).background(CvColors.TextSecondary))
        TextButton(onClick = { onEmail(false) }) { Text("I have an account", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
    }
    Spacer(Modifier.height(if (onEmail != null) 4.dp else 16.dp)); Trust()
}

/** The Google button with everything that belongs to it: what it is doing, a way out, what went wrong, and another way when Google's window did not open. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun GoogleBlock(vm: AuthViewModel) {
    val ctx = LocalContext.current; val s = vm.state
    DisposableEffect(vm) { onDispose { vm.cancelGoogle() } }          // the page is left: nobody waits for Google any more
    // on a low phone the words below the button would be out of sight
    val here = remember { BringIntoViewRequester() }; LaunchedEffect(s.error, s.closed) { if (s.error != null || s.closed) { delay(120); here.bringIntoView() } }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(here)) {
        GoogleButton(s.google, enabled = !s.loading, onCancel = vm::cancelGoogle) { vm.signInWithGoogle(findActivity(ctx) ?: ctx) }
        s.error?.let { Text(it, color = CvColors.Error, fontSize = 14.sp, lineHeight = 18.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) }
        if (s.closed && !s.loading) Text("Google's window did not open? Try another way", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, textDecoration = TextDecoration.Underline,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(10.dp)).clickable { vm.signInWithGoogle(findActivity(ctx) ?: ctx, another = true) }.padding(10.dp))
    }
}

/** [doing] = what happens now ("Opening Google…"); null = nothing, it can be tapped. */
@Composable
internal fun GoogleButton(doing: String?, enabled: Boolean, onCancel: () -> Unit, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(27.dp)).background(Color.White).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (doing != null) CircularProgressIndicator(Modifier.size(21.dp), color = CvColors.Purple, strokeWidth = 2.5.dp) else Image(painterResource(R.drawable.ic_google_g), null, Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp)); Text(doing ?: "Continue with Google", color = Color(0xFF1F1F1F), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        if (doing != null) Icon(Icons.Filled.Close, "Cancel", tint = Color(0xFF5F6368), modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp).clip(CircleShape).clickable(onClick = onCancel).padding(11.dp).size(20.dp))
    }
}

/** the picture of what it is about, with a small sign */
@Composable
private fun Hero(ask: JoinAsk, k: Float = 1f) {
    val photo by produceState<String?>(null, ask.uid) { if (ask.uid.isNotBlank()) value = UserCache.get(ask.uid)?.photo?.takeIf { it.isNotBlank() } }
    val pop = remember(ask) { Animatable(.2f) }; LaunchedEffect(ask) { delay(180); pop.animateTo(1f, spring(dampingRatio = .42f, stiffness = Spring.StiffnessMediumLow)) }
    val (sign, colour) = when (ask.why) {
        JoinWhy.LIKE -> Icons.Filled.Favorite to Color(0xFFFF3B6B); JoinWhy.FOLLOW -> Icons.Filled.PersonAdd to CvColors.Pink; JoinWhy.COMMENT, JoinWhy.BOOK, JoinWhy.CHAT -> Icons.Filled.ChatBubble to CvColors.Purple
        JoinWhy.SAVE -> Icons.Filled.Bookmark to Color(0xFFE0A94A); JoinWhy.SOUND -> Icons.Filled.MusicNote to CvColors.Pink; JoinWhy.POST -> Icons.Filled.Public to CvColors.Pink
        JoinWhy.REPORT, JoinWhy.BLOCK -> Icons.Filled.Shield to CvColors.Purple; JoinWhy.AI -> Icons.Filled.AutoAwesome to CvColors.Purple; JoinWhy.SPACE, JoinWhy.BREAK -> Icons.Filled.Favorite to Color(0xFFFF3B6B)
    }
    Box(Modifier.size((if (ask.picture != null) 116.dp else 92.dp) * k), contentAlignment = Alignment.Center) {
        if (ask.picture != null) Image(ask.picture.asImageBitmap(), null, Modifier.height(112.dp * k).aspectRatio(.72f).clip(RoundedCornerShape(16.dp)).border(2.dp, Color.White, RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
        else if (photo != null) AsyncImage(photo, null, Modifier.size(82.dp * k).clip(CircleShape).border(3.dp, Color.White, CircleShape), contentScale = ContentScale.Crop)
        else Box(Modifier.size(80.dp * k).clip(RoundedCornerShape(24.dp)).background(CvColors.Gradient), contentAlignment = Alignment.Center) { Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(48.dp * k)) }
        Box(Modifier.align(Alignment.BottomEnd).scale(pop.value).size(if (k < 1f) 33.dp else 38.dp).clip(CircleShape).background(Night).padding(3.dp).clip(CircleShape).background(colour), contentAlignment = Alignment.Center) { Icon(sign, null, tint = Color.White, modifier = Modifier.size(19.dp)) }
    }
}

/** What new members get: the card with the own number. It is only promised while there are founding members to come. */
@Composable
internal fun GiftBox(modifier: Modifier = Modifier) {
    val card = rememberCard(null)
    val open by produceState(true) { value = try { (ServiceLocator.profiles.membersSoFar() ?: 0L) < Members.FIRST } catch (e: CancellationException) { throw e } catch (e: Exception) { true } }
    if (!open) return
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF22113F)).border(BorderStroke(1.5.dp, GoldBrush), RoundedCornerShape(20.dp)).padding(start = 16.dp, end = 12.dp, top = 13.dp, bottom = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("🎁 Your welcome gift", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            // short on purpose: on phones that are 360 dp wide every line more pushes "Not now" out of sight
            Text("Founding member card", color = Color.White, fontSize = if (LocalConfiguration.current.screenWidthDp >= 380) 16.sp else 14.5.sp, lineHeight = 20.sp, letterSpacing = 0.sp, fontWeight = FontWeight.ExtraBold)
            Text("Your own number. First 1,000 people only.", color = CvColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 16.sp)
        }
        if (card != null) { Spacer(Modifier.width(10.dp)); Image(card.asImageBitmap(), "Member card", Modifier.width(if (LocalConfiguration.current.screenWidthDp >= 380) 118.dp else 88.dp).aspectRatio(MemberCard.W / MemberCard.H.toFloat()).graphicsLayer { rotationZ = 5f; shadowElevation = 14f; shape = RoundedCornerShape(8.dp); clip = false }) }
    }
}

/** the card of [who] as a picture; null = the example for guests */
@Composable
internal fun rememberCard(who: CardOwner?): android.graphics.Bitmap? {
    val ctx = LocalContext.current.applicationContext
    val b by produceState<android.graphics.Bitmap?>(null, who?.name, who?.member?.number, who?.photo) {
        value = withContext(Dispatchers.Default) { runCatching { MemberCard.draw(ctx, who?.name ?: "Your name", who?.member, who?.photo) }.onFailure { android.util.Log.w("Join", "card", it) }.getOrNull() }
    }
    return b
}
internal class CardOwner(val name: String, val member: Member, val photo: android.graphics.Bitmap?)

/** Three true things, and a door to read them in plain words. */
@Composable
internal fun Trust(modifier: Modifier = Modifier) {
    var facts by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TrustSign(Icons.Filled.Lock, "Your e-mail\nstays private", Modifier.weight(1f)); TrustSign(Icons.Filled.CreditCardOff, "Free. No card,\nno phone number", Modifier.weight(1f)); TrustSign(Icons.Filled.DeleteOutline, "Leave any time,\ndata goes too", Modifier.weight(1f))
        }
        Text("Is it safe? Read it in plain words", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline, modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).clickable { facts = true }.padding(8.dp))
        Rules()
    }
    if (facts) Facts { facts = false }
}

@Composable
private fun TrustSign(i: ImageVector, t: String, m: Modifier) = Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(36.dp).clip(CircleShape).background(Color(0x338B3DF0)), contentAlignment = Alignment.Center) { Icon(i, null, tint = Color(0xFFCDB4FF), modifier = Modifier.size(19.dp)) }
    Text(t, color = CvColors.TextSecondary, fontSize = 11.5.sp, letterSpacing = 0.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 5.dp))
}

@Composable
private fun Rules() {
    val link = TextLinkStyles(SpanStyle(color = Color.White, textDecoration = TextDecoration.Underline))
    Text(buildAnnotatedString {
        append("For people from 13 years. By joining you accept the "); withLink(LinkAnnotation.Url(AppPrefs.TERMS_URL, link)) { append("Terms of Use") }; append(" and the "); withLink(LinkAnnotation.Url(AppPrefs.PRIVACY_URL, link)) { append("Privacy Policy") }; append(".")
    }, color = CvColors.TextSecondary, fontSize = 11.5.sp, lineHeight = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp))
}

/** What people ask themselves before they join. Only things that are true today: change them here when ClipVerse changes. */
internal val PLAIN_WORDS = listOf(
    "Who makes ClipVerse?" to "One independent developer, not a big company. ClipVerse is new and still small, so your ideas really change it. Questions? Write any time:",
    "Do I need an account?" to "No. You can watch, use the camera and make videos without one. You only need it to like, follow, comment and post.",
    "What does Google give you?" to "Your name, your e-mail address and your profile photo. Never your password, your contacts or your files.",
    "Who sees my e-mail?" to "Nobody but ClipVerse. It is not on your profile, we do not sell it and we send no newsletters.",
    "Who sees my videos?" to "You choose for every video: everyone, only your followers, or only you. You can also turn comments off and block people.",
    "What does it cost?" to "Joining is free. ClipVerse shows ads by Google; that pays for the servers.",
    "How do I leave?" to "Settings, then Delete account: one e-mail to us is enough. Your account, your videos and your data are deleted within 7 days."
)
internal const val CONTACT = "shehzadsumro11112@gmail.com"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Facts(onClose: () -> Unit) {
    val ctx = LocalContext.current
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Night, contentColor = Color.White, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        PlainWords(onWrite = { runCatching { ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$CONTACT?subject=" + Uri.encode("A question about ClipVerse")))) }.onFailure { Toast.makeText(ctx, CONTACT, Toast.LENGTH_LONG).show() } }, onClose = onClose)
    }
}

@Composable
internal fun PlainWords(onWrite: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("ClipVerse in plain words", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        PLAIN_WORDS.forEachIndexed { i, (q, a) ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF20123A)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(q, color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold); Text(a, color = Color(0xFFE6DDF5), fontSize = 14.sp, lineHeight = 19.sp)
                // the first card says who it is: the address stands right there, a tap opens the mail app
                if (i == 0) Row(Modifier.padding(top = 7.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x338B3DF0)).clickable(onClickLabel = "Write an e-mail", onClick = onWrite).padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Email, null, tint = Color(0xFFCDB4FF), modifier = Modifier.size(19.dp)); Spacer(Modifier.width(10.dp))
                    OneLine(CONTACT, Modifier.weight(1f))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onWrite) { Text("Ask us something", color = CvColors.Pink, fontWeight = FontWeight.SemiBold) }; TextButton(onClick = onClose) { Text("Close", color = Color.White) }
        }
        Spacer(Modifier.height(6.dp))
    }
}

/** a text that always stays on one line: where there is little room it is written smaller (an address must not be cut in two) */
@Composable
private fun OneLine(t: String, modifier: Modifier) = BoxWithConstraints(modifier) {
    val style = LocalTextStyle.current.merge(TextStyle(color = Color.White, fontSize = 14.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold)); val measure = rememberTextMeasurer(); val room = constraints.maxWidth
    val k = remember(t, room, style) { (room * .985f / measure.measure(t, style, softWrap = false, maxLines = 1).size.width.coerceAtLeast(1)).coerceAtMost(1f) }
    Text(t, style = style.copy(fontSize = 14.sp * k), maxLines = 1, softWrap = false)
}
