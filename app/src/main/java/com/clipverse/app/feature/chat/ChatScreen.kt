package com.clipverse.app.feature.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.find.VideoPool
import com.clipverse.app.core.push.PushChannel
import com.clipverse.app.core.safe.SafeText
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.UserCache
import com.clipverse.app.data.model.Chat
import com.clipverse.app.data.model.Chats
import com.clipverse.app.data.model.Msg
import com.clipverse.app.data.model.ProfileUser
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.data.repository.ChatProblem
import com.clipverse.app.feature.home.ChannelAvatar
import com.clipverse.app.feature.home.VideoThumb
import com.clipverse.app.feature.people.Note
import com.clipverse.app.feature.profile.VideoViewerDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One conversation. */
class ChatViewModel : ViewModel() {
    private val repo = ServiceLocator.chats; private var other = ""; private val me: String get() = ServiceLocator.auth.user.value?.uid.orEmpty()
    var who by mutableStateOf<ProfileUser?>(null); private set
    var chat by mutableStateOf<Chat?>(null); private set
    /** null = not known yet */
    var messages by mutableStateOf<List<Msg>?>(null); private set
    var problem by mutableStateOf<String?>(null); private set
    var note by mutableStateOf<String?>(null)
    private var count = 60; private var live: Job? = null; private var words: Job? = null
    var older by mutableStateOf(false); private set

    fun open(uid: String) {
        if (uid == other) return; other = uid
        viewModelScope.launch { who = UserCache.get(uid) }
        live = viewModelScope.launch {
            var bad = 0
            while (true) {
                try {
                    repo.chat(me, uid).collect { c -> val first = chat == null; chat = c; problem = null; bad = 0; if (c == null) messages = emptyList() else if (first || words?.isActive != true) listen(c.id) }
                } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = if ((e as? ChatProblem)?.closed == true) ChatHub.CLOSED else e.message; if (messages == null) messages = emptyList() }
                bad++; delay(4000L * bad.coerceAtMost(15))
            }
        }
    }
    private fun listen(id: String) {
        words?.cancel()
        words = viewModelScope.launch {
            try { repo.messages(id, count).collect { l -> older = l.size >= count; messages = l } } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.message; if (messages == null) messages = emptyList() }
        }
    }
    fun more() { val c = chat ?: return; if (!older) return; older = false; count += 60; listen(c.id) }

    fun send(text: String, video: String = ""): Boolean {
        val t = text.trim(); if (t.isEmpty() && video.isEmpty()) return false; val link = if (video.isEmpty()) videoLink(t) else null
        viewModelScope.launch { ChatHub.send(other, if (link != null) "" else t, link ?: video, chat).onFailure { note = it.message } }; return true
    }
    fun accept() { val c = chat ?: return; viewModelScope.launch { repo.accept(me, c.id).onFailure { note = it.message } } }
    fun read() { val c = chat ?: return; if (c.unread > 0 && me in c.ok) viewModelScope.launch { repo.read(me, c.id) } }
    fun heart(m: Msg) { val c = chat ?: return; viewModelScope.launch { repo.heart(me, c.id, m.id, me !in m.hearts).onFailure { note = it.message } } }
    fun takeBack(m: Msg) { val c = chat ?: return; viewModelScope.launch { repo.takeBack(me, c, m).onFailure { note = it.message } } }
}

private val QUICK = listOf("❤️", "😂", "😍", "👏", "🔥", "😮", "😢", "🙏")

@Composable
fun ChatScreen(uid: String, onBack: () -> Unit, onOpenUser: (String) -> Unit, onOpenWatch: (String) -> Unit, vm: ChatViewModel = viewModel()) {
    val ctx = LocalContext.current; val me by ServiceLocator.auth.user.collectAsState(); val my = me?.uid.orEmpty(); val following by ChatHub.following.collectAsState()
    LaunchedEffect(uid, my) { if (my.isNotEmpty()) vm.open(uid) else onBack() }
    LaunchedEffect(vm.note) { vm.note?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show(); vm.note = null } }
    val chat = vm.chat; val name = vm.who?.name.orEmpty().ifBlank { "ClipVerse user" }; var text by rememberSaveable { mutableStateOf("") }; var menu by remember { mutableStateOf(false) }; var touched by remember { mutableStateOf<Msg?>(null) }; var viewing by remember { mutableStateOf<ShortVideo?>(null) }
    // while this page is in front no notification comes for it, and what arrives is read
    val owner = LocalLifecycleOwner.current; var front by remember { mutableStateOf(true) }
    DisposableEffect(owner, uid) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) { front = true; ChatHub.openWith = uid } else if (e == Lifecycle.Event.ON_PAUSE) { front = false; ChatHub.openWith = null } }
        owner.lifecycle.addObserver(o); ChatHub.openWith = uid; onDispose { owner.lifecycle.removeObserver(o); ChatHub.openWith = null }
    }
    LaunchedEffect(chat?.unread, chat?.ok, front) { if (front && chat != null) { vm.read(); PushChannel.clearChat(ctx, uid) } }
    val asked = chat != null && my !in chat.ok && uid !in following                                            // a stranger wrote to me and I did not say yes yet
    val full = chat != null && my in chat.ok && uid !in chat.ok && chat.wait >= Chats.FIRST && my !in vm.who?.following.orEmpty()       // I wrote three times and got no answer
    val list = remember(vm.messages, chat?.goneAt) { vm.messages?.filter { it.at > (chat?.goneAt ?: 0L) } }
    Column(Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().background(CvColors.Surface).padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
            Row(Modifier.weight(1f).clip(RoundedCornerShape(50)).clickable(onClickLabel = "Open the profile") { onOpenUser(uid) }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                ChannelAvatar(uid, name, 40); Text(name, color = CvColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 11.dp))
            }
            if (chat != null) Box(Modifier.size(46.dp).clip(CircleShape).clickable { menu = true }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.MoreVert, "More", tint = Color.White) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                vm.problem != null && list.isNullOrEmpty() -> Note(vm.problem.orEmpty())
                list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = CvColors.Pink)
                list.isEmpty() -> Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    ChannelAvatar(uid, name, 92); Text(name, color = CvColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
                    Text(if (my in vm.who?.following.orEmpty() || chat != null) "Say hello, or send a video with the Share button." else "$name does not follow you. You can write up to ${Chats.FIRST} messages, then $name decides.", color = CvColors.TextSecondary, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                }
                else -> Messages(list, my, chat, asked, vm.older, { vm.more() }, { touched = it }, { vm.heart(it) }) { v -> if (v.type == "long") onOpenWatch(v.id) else viewing = v }
            }
        }
        if (vm.problem == ChatHub.CLOSED) return@Column
        if (asked) Request(name, { vm.accept() }, { menu = true }) else if (full) Text("You can write again when $name answers.", color = CvColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().background(CvColors.Surface).padding(18.dp))
        else if (list != null) Write(text, { text = it.take(Chats.LONGEST) }) { t -> if (vm.send(t) && t == text) text = "" }
    }
    if (menu && chat != null) ChatMenu(uid, chat.id, { menu = false }, words = list.orEmpty().filter { it.from == uid }.takeLast(5).joinToString(" | ") { it.text.ifBlank { "video " + it.video } }, onGone = onBack)
    touched?.let { m ->
        AlertDialog({ touched = null }, containerColor = CvColors.Surface, confirmButton = { TextButton(onClick = { touched = null }) { Text("Close", color = CvColors.TextSecondary) } }, text = {
            Column {
                @Composable fun line(t: String, danger: Boolean = false, go: () -> Unit) = Text(t, color = if (danger) CvColors.Error else CvColors.TextPrimary, fontSize = 16.sp, modifier = Modifier.fillMaxWidth().clickable { touched = null; go() }.padding(vertical = 13.dp))
                line(if (my in m.hearts) "Remove ❤️" else "❤️  Like") { vm.heart(m) }
                if (m.text.isNotBlank()) line("Copy") { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText("Message", m.text)); Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show() }
                if (m.from == my) line("Delete for both", true) { vm.takeBack(m) } else line("Report", true) { menu = true }
            }
        })
    }
    viewing?.let { v -> VideoViewerDialog(v, { viewing = null }, onOpenUser = onOpenUser) }
}

@Composable
private fun Messages(list: List<Msg>, my: String, chat: Chat?, asked: Boolean, older: Boolean, onOlder: () -> Unit, onTouch: (Msg) -> Unit, onHeart: (Msg) -> Unit, onVideo: (ShortVideo) -> Unit) {
    val state = rememberLazyListState(); val back = remember(list) { list.asReversed() }; val newest = back.firstOrNull()
    // a new message: down to it, when it is mine or when the person was already there
    LaunchedEffect(newest?.id) { if (newest != null && (newest.from == my || state.firstVisibleItemIndex <= 2)) state.animateScrollToItem(0) }
    LaunchedEffect(state.firstVisibleItemIndex, older) { if (older && state.firstVisibleItemIndex + 24 >= back.size) onOlder() }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp), reverseLayout = true) {
        itemsIndexed(back, key = { _, m -> m.id }) { i, m ->
            val before = back.getOrNull(i + 1); val after = back.getOrNull(i - 1); val mine = m.from == my
            Column(Modifier.fillMaxWidth()) {
                if (before == null || !ChatTime.sameDay(before.at, m.at)) Text(ChatTime.dayName(m.at), color = CvColors.TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp))
                if (asked && before == null) Careful()
                Bubble(m, mine, asked, first = before?.from != m.from, onTouch, onHeart, onVideo)
                // the time stands under the last one of a few messages in a row
                val end = after == null || after.from != m.from || after.at - m.at > 10 * 60_000L
                if (end) Text(
                    ChatTime.clock(m.at) + when { !mine || after != null -> ""; m.sending -> " · Sending"; chat != null && chat.notSeen == 0 && chat.other in chat.ok -> " · Seen"; else -> " · Sent" },
                    color = CvColors.TextSecondary, fontSize = 11.sp, textAlign = if (mine) TextAlign.End else TextAlign.Start, modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 3.dp, bottom = 8.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(m: Msg, mine: Boolean, asked: Boolean, first: Boolean, onTouch: (Msg) -> Unit, onHeart: (Msg) -> Unit, onVideo: (ShortVideo) -> Unit) = Box(Modifier.fillMaxWidth().padding(top = if (first) 6.dp else 2.dp), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
    var show by rememberSaveable(m.id) { mutableStateOf(false) }; val r = 19.dp; val shape = RoundedCornerShape(r, r, if (mine) 5.dp else r, if (mine) r else 5.dp)
    Box(Modifier.padding(bottom = if (m.hearts.isNotEmpty()) 11.dp else 0.dp)) {
        when {
            m.video.isNotBlank() -> VideoCard(m, onTouch, onHeart, onVideo)
            onlyEmoji(m.text) -> Text(m.text, fontSize = 40.sp, lineHeight = 48.sp, modifier = Modifier.combinedClickable(null, null, onLongClick = { onTouch(m) }, onDoubleClick = { onHeart(m) }) {}.padding(4.dp))
            else -> {
                val hide = asked && !show && SafeText.rude(m.text)
                Text(if (hide) "This message may be rude. Tap to read it." else m.text, color = if (hide) CvColors.TextSecondary else Color.White, fontSize = 16.sp, lineHeight = 21.sp,
                    modifier = Modifier.widthIn(max = 290.dp).clip(shape).background(if (mine) Brush.linearGradient(listOf(Color(0xFFB935C4), Color(0xFF7B36DC))) else SolidColor(CvColors.SurfaceHigh))
                        .combinedClickable(onLongClick = { onTouch(m) }, onDoubleClick = { onHeart(m) }) { if (hide) show = true }.padding(horizontal = 14.dp, vertical = 9.dp))
            }
        }
        if (m.hearts.isNotEmpty()) Text(if (m.hearts.size > 1) "❤️ 2" else "❤️", color = Color.White, fontSize = 12.sp, modifier = Modifier.align(if (mine) Alignment.BottomStart else Alignment.BottomEnd).offset(if (mine) 6.dp else (-6).dp, 11.dp).clip(RoundedCornerShape(50)).background(CvColors.Surface).padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoCard(m: Msg, onTouch: (Msg) -> Unit, onHeart: (Msg) -> Unit, onVideo: (ShortVideo) -> Unit) {
    val state by produceState<Pair<Boolean, ShortVideo?>>(false to VideoPool.get(m.video), m.video) { value = true to VideoPool.find(m.video) }; val v = state.second
    Box(Modifier.size(172.dp, 238.dp).clip(RoundedCornerShape(18.dp)).background(CvColors.SurfaceHigh).combinedClickable(onLongClick = { onTouch(m) }, onDoubleClick = { onHeart(m) }) { v?.let(onVideo) }, contentAlignment = Alignment.Center) {
        if (v != null) {
            VideoThumb(v, Modifier.fillMaxSize(), showDuration = false)
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(90.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))))
            Box(Modifier.size(50.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) { Icon(Icons.Filled.PlayArrow, "Play", tint = Color.White, modifier = Modifier.size(34.dp)) }
            Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                if (v.headline.isNotBlank()) Text(v.headline.replace('\n', ' '), color = Color.White, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("@" + v.user, color = Color(0xD9FFFFFF), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else if (state.first) Text("This video is not there any more.", color = CvColors.TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp)) else CircularProgressIndicator(Modifier.size(26.dp), color = CvColors.Pink, strokeWidth = 2.5.dp)
    }
}

@Composable
private fun Careful() = Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(14.dp)).background(CvColors.Surface).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Filled.Shield, null, tint = CvColors.Pink, modifier = Modifier.size(24.dp))
    Text("You do not follow this person. Never send money, codes or your phone number to people you do not know.", color = CvColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 11.dp))
}

@Composable
private fun Request(name: String, onYes: () -> Unit, onNo: () -> Unit) = Column(Modifier.fillMaxWidth().background(CvColors.Surface).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Text("$name wants to write to you", color = CvColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    Text("Say yes to answer. $name does not see that you have read this.", color = CvColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Delete, block, report", color = CvColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.weight(1.1f).clip(RoundedCornerShape(50)).background(CvColors.SurfaceHigh).clickable(onClick = onNo).padding(vertical = 13.dp))
        Text("Yes", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(CvColors.Gradient).clickable(onClick = onYes).padding(vertical = 13.dp))
    }
}

@Composable
private fun Write(text: String, onText: (String) -> Unit, onSend: (String) -> Unit) = Column(Modifier.fillMaxWidth().background(CvColors.Surface).padding(bottom = 6.dp)) {
    if (text.isEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, top = 4.dp)) { QUICK.forEach { e -> Text(e, fontSize = 24.sp, modifier = Modifier.clip(CircleShape).clickable(onClickLabel = "Send $e") { onSend(e) }.padding(horizontal = 9.dp, vertical = 5.dp)) } }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.Bottom) {
        BasicTextField(text, onText, Modifier.weight(1f), maxLines = 5, textStyle = TextStyle(color = Color.White, fontSize = 16.sp, lineHeight = 21.sp), cursorBrush = SolidColor(CvColors.Pink), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            decorationBox = { inner -> Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(23.dp)).background(CvColors.SurfaceHigh).padding(horizontal = 16.dp, vertical = 11.dp), contentAlignment = Alignment.CenterStart) { if (text.isEmpty()) Text("Write a message", color = CvColors.TextSecondary, fontSize = 16.sp); inner() } })
        Spacer(Modifier.width(8.dp)); val on = text.isNotBlank()
        Box(Modifier.size(44.dp).clip(CircleShape).background(if (on) CvColors.Gradient else SolidColor(CvColors.SurfaceHigh)).clickable(enabled = on) { onSend(text) }, contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = if (on) Color.White else CvColors.TextSecondary, modifier = Modifier.size(21.dp)) }
    }
}
