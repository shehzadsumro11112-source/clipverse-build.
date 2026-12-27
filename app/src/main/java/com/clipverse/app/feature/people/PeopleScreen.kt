package com.clipverse.app.feature.people

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.find.Find
import com.clipverse.app.core.find.Person
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.UserCache
import com.clipverse.app.feature.search.SearchField
import kotlinx.coroutines.CancellationException

/** Who follows somebody, and whom this person follows. The numbers on a profile open it. */
@Composable
fun PeopleScreen(uid: String, start: String, onBack: () -> Unit, onOpenUser: (String) -> Unit) {
    val me by ServiceLocator.auth.user.collectAsState(); val mine = uid == me?.uid
    val who by produceState<com.clipverse.app.data.model.ProfileUser?>(null, uid) { value = UserCache.get(uid) }
    var tab by rememberSaveable { mutableStateOf(if (start == "following") "following" else "followers") }; var word by rememberSaveable { mutableStateOf("") }; var round by remember { mutableStateOf(0) }
    val lists = remember { mutableStateMapOf<String, List<Person>>() }; var failed by remember { mutableStateOf(false) }; val myFollowers = remember { mutableStateOf<Set<String>>(emptySet()) }
    val shut = who?.isPrivate == true && !mine
    LaunchedEffect(uid, tab, round, shut) {
        if (shut || lists[tab] != null) return@LaunchedEffect; failed = false
        try { lists[tab] = if (tab == "followers") ServiceLocator.profiles.followersOf(uid) else ServiceLocator.profiles.followedBy(uid) } catch (e: CancellationException) { throw e } catch (e: Exception) { failed = true }
        if (mine && tab == "followers") myFollowers.value = lists[tab].orEmpty().mapTo(HashSet()) { it.uid }
    }
    Column(Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
            Text(who?.name.orEmpty().ifBlank { "People" }, color = CvColors.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, end = 12.dp))
        }
        Row(Modifier.fillMaxWidth()) { Tab("Followers", tab == "followers", Modifier.weight(1f)) { tab = "followers" }; Tab("Following", tab == "following", Modifier.weight(1f)) { tab = "following" } }
        val list = lists[tab]
        when {
            shut -> Note("This profile is private.")
            failed && list == null -> Note("Could not load. Check your internet and try again.") { round++ }
            list == null -> Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CvColors.Pink) }
            list.isEmpty() -> Note(if (tab == "followers") (if (mine) "Nobody follows you yet. Post videos and share your profile." else "Nobody follows this person yet.") else if (mine) "You follow nobody yet. Tap + on a video to follow its maker." else "This person follows nobody yet.")
            else -> {
                if (list.size > 8) SearchField(word, { word = it }, "Search in this list", Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                val shown = remember(list, word) { if (word.isBlank()) list else Find.people(word, list, max = 300) }
                if (shown.isEmpty()) Note("Nobody with this name here.")
                LazyColumn(Modifier.fillMaxSize()) {
                    items(shown, key = { it.uid }) { p -> PersonRow(p, { onOpenUser(p.uid) }, back = mine && p.uid in myFollowers.value) }
                    item { Box(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
internal fun Tab(text: String, on: Boolean, modifier: Modifier = Modifier, news: Int = 0, onClick: () -> Unit) = Column(modifier.clickable(onClick = onClick).semantics { selected = on }, horizontalAlignment = Alignment.CenterHorizontally) {
    Row(Modifier.padding(top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = if (on) CvColors.TextPrimary else CvColors.TextSecondary, fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        if (news > 0) Text(if (news > 99) "99+" else news.toString(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp).clip(CircleShape).background(CvColors.Pink).padding(horizontal = 6.dp, vertical = 1.dp))
    }
    Box(Modifier.fillMaxWidth().height(2.5.dp).background(if (on) CvColors.Pink else CvColors.Outline.copy(alpha = .12f)))
}

@Composable
internal fun Note(text: String, retry: (() -> Unit)? = null) = Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(text, color = CvColors.TextSecondary, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
    if (retry != null) TextButton(onClick = retry) { Text("Try again", color = CvColors.Pink, fontWeight = FontWeight.Bold) }
}
