package com.clipverse.app.feature.chat

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.find.Find
import com.clipverse.app.core.find.PeoplePool
import com.clipverse.app.core.find.Person
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.ui.StayOnTop
import com.clipverse.app.core.util.UserCache
import com.clipverse.app.data.model.Chat
import com.clipverse.app.feature.home.ChannelAvatar
import com.clipverse.app.feature.join.JoinDoor
import com.clipverse.app.feature.join.JoinWhy
import com.clipverse.app.feature.people.Note
import com.clipverse.app.feature.people.PersonRow
import com.clipverse.app.feature.people.Tab
import com.clipverse.app.feature.search.SearchField
import com.clipverse.app.feature.shorts.Reasons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** All chats; messages of strangers wait under "Requests". */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InboxScreen(onBack: () -> Unit, onOpenChat: (String) -> Unit) {
    val me by ServiceLocator.auth.user.collectAsState(); val box by ChatHub.box.collectAsState(); var asked by rememberSaveable { mutableStateOf(false) }; var new by rememberSaveable { mutableStateOf(false) }; var menu by remember { mutableStateOf<Chat?>(null) }
    if (new && me != null) return NewChat({ new = false }) { new = false; onOpenChat(it) }
    Column(Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
            Text("Messages", color = CvColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 4.dp))
            if (me != null) Box(Modifier.size(46.dp).clip(CircleShape).clickable { new = true }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.EditNote, "New message", tint = Color.White, modifier = Modifier.size(30.dp)) }
        }
        if (me == null) { Note("Write to your friends and send them videos.\nIt needs an account, so they know who you are."); Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TextButton(onClick = { JoinDoor.open(JoinWhy.CHAT) }) { Text("Join or log in", color = CvColors.Pink, fontSize = 16.sp, fontWeight = FontWeight.Bold) } }; return@Column }
        Row(Modifier.fillMaxWidth()) { Tab("Chats", !asked, Modifier.weight(1f), box.unread) { asked = false }; Tab("Requests", asked, Modifier.weight(1f), box.requests.count { it.unread > 0 }) { asked = true } }
        val list = if (asked) box.requests else box.chats
        when {
            box.problem != null && list.isEmpty() -> Note(box.problem.orEmpty())
            box.loading -> Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CvColors.Pink) }
            list.isEmpty() && asked -> Note("Nobody is waiting here.\nWhen somebody you do not follow writes to you, you decide here first.")
            list.isEmpty() -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Note("No messages yet.\nOpen a video, tap Share and send it to a friend, or write to somebody.")
                Text("New message", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(50)).background(CvColors.Gradient).clickable { new = true }.padding(horizontal = 26.dp, vertical = 12.dp))
            }
            else -> LazyColumn(Modifier.fillMaxSize(), rememberLazyListState().also { StayOnTop(it, list, asked) }) {
                if (asked) item(key = "why") { Text("You do not follow these people. They do not see that you read their message until you say yes.", color = CvColors.TextSecondary, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) }
                items(list, key = { it.id }) { c -> ChatRow(c, me?.uid.orEmpty(), Modifier.combinedClickable(onLongClick = { menu = c }) { onOpenChat(c.other) }, asked) }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
    menu?.let { c -> ChatMenu(c.other, c.id, { menu = null }, onGone = {}) }
}

@Composable
private fun ChatRow(c: Chat, me: String, modifier: Modifier, asked: Boolean) = Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    val name by produceState("", c.other) { value = ChatHub.name(c.other) }; val new = c.unread > 0
    ChannelAvatar(c.other, name, 56); Spacer(Modifier.width(13.dp))
    Column(Modifier.weight(1f)) {
        Text(name, color = CvColors.TextPrimary, fontSize = 16.sp, fontWeight = if (new) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // the words of a stranger are read only after opening the request
        Text(if (asked) "Wants to send you a message" else lastWords(c, me), color = if (new) CvColors.TextPrimary else CvColors.TextSecondary, fontSize = 14.sp, fontWeight = if (new) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
    Column(Modifier.padding(start = 10.dp), horizontalAlignment = Alignment.End) {
        Text(ChatTime.short(c.lastAt), color = if (new) CvColors.Pink else CvColors.TextSecondary, fontSize = 12.sp)
        if (new) Text(if (c.unread > 99) "99+" else c.unread.toString(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 5.dp).clip(CircleShape).background(CvColors.Pink).padding(horizontal = 7.dp, vertical = 2.dp))
    }
}

/** choose somebody to write to: the ones I follow first, then everybody whose name fits */
@Composable
private fun NewChat(onBack: () -> Unit, onPick: (String) -> Unit) {
    val me by ServiceLocator.auth.user.collectAsState(); val following by ChatHub.following.collectAsState(); val pool by PeoplePool.people.collectAsState(); val blocked by ChatHub.blocked.collectAsState(); var word by rememberSaveable { mutableStateOf("") }
    val mine by produceState<List<Person>?>(null, following) { value = coroutinePeople(following.toList()) }
    androidx.activity.compose.BackHandler(onBack = onBack)
    LaunchedEffect(Unit) { try { PeoplePool.start() } catch (e: CancellationException) { throw e } catch (e: Exception) { } }
    LaunchedEffect(word) { if (word.trim().length >= 2) { delay(350); PeoplePool.put(ServiceLocator.profiles.peopleNamed(word.trim())) } }
    val shown = remember(word, mine, pool, blocked) { val f = mine.orEmpty(); (if (word.isBlank()) f else (Find.people(word, f) + Find.people(word, pool)).distinctBy { it.uid }).filter { it.uid != me?.uid && it.uid !in blocked } }
    Column(Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
            SearchField(word, { word = it.take(40) }, "Who do you want to write to?", Modifier.weight(1f))
        }
        if (word.isBlank() && shown.isNotEmpty()) Text("People you follow", color = CvColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp))
        if (mine == null && word.isBlank()) Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CvColors.Pink) }
        else if (shown.isEmpty()) Note(if (word.isBlank()) "Type a name to find somebody." else "Nobody with this name was found.")
        LazyColumn(Modifier.fillMaxSize()) { items(shown, key = { it.uid }) { p -> PersonRow(p, { onPick(p.uid) }, end = {}) } }
    }
}

private suspend fun coroutinePeople(ids: List<String>): List<Person> = ids.takeLast(120).asReversed().mapNotNull { id -> UserCache.get(id)?.takeIf { it.name.isNotBlank() }?.let { Person(it.uid, it.name, it.photo, it.verified, it.bio) } }

val CHAT_REASONS = listOf("Spam or scam", "Wants money, codes or my number", "Sexual messages", "Threats or insults", "Pretends to be somebody else", "Other")

/** Delete, block or report a chat. [words] = the last messages of the other person: they go along with a report. */
@Composable
internal fun ChatMenu(other: String, id: String, onDismiss: () -> Unit, words: String = "", onGone: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val name by produceState("", other) { value = ChatHub.name(other) }; var step by remember { mutableStateOf("") }; val me = ServiceLocator.auth.user.value?.uid ?: return
    fun say(t: String) = Toast.makeText(ctx, t, Toast.LENGTH_LONG).show()
    fun block() { ChatHub.blocked(other); scope.launch { ServiceLocator.videos.setBlocked(me, other, true).onSuccess { say("$name is blocked and cannot write to you any more."); onDismiss(); onGone() }.onFailure { ChatHub.blocked(other, false); say("Could not block. Check your internet and try again."); onDismiss() } } }
    fun delete() { scope.launch { ServiceLocator.chats.clear(me, id).onSuccess { onDismiss(); onGone() }.onFailure { say(it.message ?: "Could not delete it."); onDismiss() } } }
    when (step) {
        "report" -> Reasons({ r -> step = "sent"; scope.launch { ServiceLocator.chats.report(me, other, id, r, words).onFailure { say("Could not send the report. Try again."); onDismiss() } } }, onDismiss, "Report $name", CHAT_REASONS)
        "sent" -> Ask("Thank you", "We will look at it" + (if (words.isNotBlank()) ", together with the last messages of $name" else "") + ". Do you also want to block $name?", "Block", { block() }, onDismiss, "Not now")
        "block" -> Ask("Block $name?", "$name cannot write to you, comment on your videos or watch the ones for your followers.", "Block", { block() }, onDismiss)
        "delete" -> Ask("Delete this chat?", "It disappears for you. $name still has it.", "Delete", { delete() }, onDismiss)
        else -> AlertDialog(onDismiss, containerColor = CvColors.Surface, confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = CvColors.TextSecondary) } }, text = {
            Column { listOf("Delete chat" to "delete", "Block $name" to "block", "Report $name" to "report").forEach { (t, s) -> Text(t, color = if (s == "delete") CvColors.TextPrimary else CvColors.Error, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().clickable { step = s }.padding(vertical = 13.dp)) } }
        })
    }
}

@Composable
internal fun Ask(title: String, text: String, yes: String, onYes: () -> Unit, onNo: () -> Unit, no: String = "Cancel") = AlertDialog(
    onDismissRequest = onNo, containerColor = CvColors.Surface, title = { Text(title, color = CvColors.TextPrimary) }, text = { Text(text, color = CvColors.TextSecondary) },
    confirmButton = { TextButton(onClick = onYes) { Text(yes, color = CvColors.Error, fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClick = onNo) { Text(no, color = CvColors.TextSecondary) } }
)
