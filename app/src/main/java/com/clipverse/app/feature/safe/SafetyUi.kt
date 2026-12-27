package com.clipverse.app.feature.safe

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.safe.SafeMode
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.data.model.Audience
import com.clipverse.app.data.model.ChatRule
import com.clipverse.app.data.model.CommentRule
import com.clipverse.app.data.model.SafePrefs
import com.clipverse.app.data.model.ShortVideo
import kotlinx.coroutines.launch

internal fun Audience.icon(): ImageVector = when (this) { Audience.EVERYONE -> Icons.Filled.Public; Audience.FOLLOWERS -> Icons.Filled.Group; Audience.ONLY_ME -> Icons.Filled.Lock }

/** "Followers" or "Only me" on a video or a picture of it. */
@Composable
fun AudienceBadge(a: Audience, small: Boolean = false) {
    Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0xB3000000)).padding(horizontal = if (small) 6.dp else 9.dp, vertical = if (small) 3.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(a.icon(), a.label, tint = Color.White, modifier = Modifier.size(if (small) 12.dp else 14.dp))
        if (!small) Text(a.label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 5.dp))
    }
}

/** The privacy of a new post: one line that opens. */
@Composable
fun PostPrivacy(watch: Audience, onWatch: (Audience) -> Unit, comments: CommentRule, onComments: (CommentRule) -> Unit, duet: Boolean, onDuet: (Boolean) -> Unit, save: Boolean, onSave: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CvColors.Surface).border(1.dp, CvColors.Outline, RoundedCornerShape(16.dp))) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(watch.icon(), null, tint = CvColors.Pink, modifier = Modifier.size(24.dp)); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Privacy", color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    when (watch) {
                        Audience.ONLY_ME -> "Only you can watch"
                        Audience.FOLLOWERS -> "Followers can watch" + if (comments == CommentRule.OFF) ", comments are off" else ""
                        Audience.EVERYONE -> "Everyone can watch" + when (comments) { CommentRule.OFF -> ", comments are off"; CommentRule.FOLLOWERS -> ", followers can comment"; else -> "" }
                    }, color = CvColors.TextSecondary, fontSize = 12.sp
                )
            }
            Text(if (open) "Done" else "Change", color = CvColors.Pink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        if (open) SafetyChooser(watch, onWatch, comments, onComments, duet, onDuet, save, onSave, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp))
    }
}

/** The questions of Safe Mode: who can watch, who can comment, may others make a Duet or save it. Used for a new post, a posted video and the page. */
@Composable
fun SafetyChooser(
    watch: Audience, onWatch: (Audience) -> Unit, comments: CommentRule, onComments: (CommentRule) -> Unit, duet: Boolean, onDuet: (Boolean) -> Unit,
    save: Boolean, onSave: (Boolean) -> Unit, modifier: Modifier = Modifier
) {
    Column(modifier) {
        Title("Who can watch")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Audience.entries.forEach { a ->
                val on = a == watch
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (on) CvColors.Gradient else SolidColor(CvColors.SurfaceHigh)).clickable { onWatch(a) }.semantics { selected = on }.padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) { Icon(a.icon(), null, tint = Color.White, modifier = Modifier.size(22.dp)); Text(a.label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = 5.dp)) }
            }
        }
        Text(watch.hint, color = CvColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        if (watch != Audience.ONLY_ME) {
            Title("Who can comment")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // a video for followers has only followers under it
                (if (watch == Audience.FOLLOWERS) listOf(CommentRule.FOLLOWERS, CommentRule.OFF) else CommentRule.entries).forEach { c ->
                    val on = c == comments || (watch == Audience.FOLLOWERS && c == CommentRule.FOLLOWERS && comments == CommentRule.EVERYONE)
                    Text(c.label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1,
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) CvColors.Gradient else SolidColor(CvColors.SurfaceHigh)).clickable { onComments(c) }.semantics { selected = on }.padding(vertical = 10.dp))
                }
            }
        }
        if (watch == Audience.EVERYONE) {
            Toggle("Allow Duet", "Others can put their video next to yours or use its sound", duet, onDuet)
            Toggle("Allow saving", "Others can save it to their phone. It carries your name and the ClipVerse logo.", save, onSave)
        }
    }
}

@Composable
private fun Title(t: String) = Text(t, color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))

@Composable
internal fun Toggle(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(12.dp)).clickable { onChange(!on) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold); Text(sub, color = CvColors.TextSecondary, fontSize = 12.sp) }
        Spacer(Modifier.width(12.dp))
        Switch(on, onChange, colors = SwitchDefaults.colors(checkedTrackColor = CvColors.Pink, checkedThumbColor = Color.White, uncheckedTrackColor = CvColors.SurfaceHigh, uncheckedThumbColor = CvColors.TextSecondary, uncheckedBorderColor = CvColors.Outline))
    }
}

/** "Privacy" of a video that is already posted. [onChanged] gets the video as it is now (its id changes when it moves). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoPrivacySheet(video: ShortVideo, onChanged: (ShortVideo) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var watch by remember { mutableStateOf(video.audience) }; var cm by remember { mutableStateOf(video.commentRule) }; var duet by remember { mutableStateOf(!video.noDuet) }; var save by remember { mutableStateOf(!video.noSave) }; var busy by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = { if (!busy) onDismiss() }, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = CvColors.Surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 18.dp)) {
            Text("Privacy", color = CvColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            SafetyChooser(watch, { watch = it }, cm, { cm = it }, duet, { duet = it }, save, { save = it })
            val note = when {
                watch == video.audience -> null
                watch == Audience.EVERYONE -> "It will be posted as a new video: likes, comments and views start at 0."
                video.isPublic -> "It disappears from the feed and the website. Links that you already shared will not work any more."
                else -> null
            }
            note?.let { Text(it, color = CvColors.TextPrimary, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CvColors.SurfaceHigh).padding(12.dp)) }
            Spacer(Modifier.height(18.dp))
            BigButton(if (busy) "Saving..." else "Save", !busy) {
                busy = true
                scope.launch {
                    ServiceLocator.videos.setSafety(video, watch, cm, !duet, !save)
                        .onSuccess { id -> Toast.makeText(ctx, "Saved", Toast.LENGTH_SHORT).show(); onChanged(video.copy(id = id, commentRule = cm, noDuet = !duet, noSave = !save, likedBy = if (id != video.id && watch == Audience.EVERYONE) emptyList() else video.likedBy, comments = if (id != video.id && watch == Audience.EVERYONE) emptyList() else video.comments, views = if (id != video.id && watch == Audience.EVERYONE) 0 else video.views)) }
                        .onFailure { busy = false; Toast.makeText(ctx, "Could not save. Check your internet and try again.", Toast.LENGTH_LONG).show() }
                }
            }
        }
    }
}

@Composable
internal fun BigButton(text: String, enabled: Boolean = true, onClick: () -> Unit) = Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(if (enabled) CvColors.Gradient else SolidColor(CvColors.SurfaceHigh)).clickable(enabled = enabled, onClick = onClick).padding(vertical = 14.dp))

/** The Safe Mode page: one switch for everything, and every point on its own. Choices are saved at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SafeModeScreen(uid: String, profilePrivate: Boolean?, onTogglePrivate: () -> Unit, onBlocked: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val p by SafeMode.prefs.collectAsState()
    fun save(n: SafePrefs) { scope.launch { SafeMode.save(uid, n).onFailure { Toast.makeText(ctx, "Could not save. Check your internet and try again.", Toast.LENGTH_LONG).show() } } }
    Column(Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
            Text("Safe Mode", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            // the one big switch
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (p.on) CvColors.Gradient else SolidColor(CvColors.SurfaceHigh)).clickable { save(flipped(p)) }.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Shield, null, tint = Color.White, modifier = Modifier.size(38.dp)); Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (p.on) "Safe Mode is on" else "Turn on Safe Mode", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(if (p.on) "New videos are only for your followers." else "One tap: only followers watch and comment, no Duets, no saving, no messages from strangers, phone numbers hidden.", color = Color(0xE6FFFFFF), fontSize = 13.sp, lineHeight = 17.sp)
                }
                Switch(p.on, { save(flipped(p)) }, colors = SwitchDefaults.colors(checkedTrackColor = Color(0x66000000), checkedThumbColor = Color.White, uncheckedTrackColor = CvColors.Surface, uncheckedThumbColor = CvColors.TextSecondary, uncheckedBorderColor = CvColors.Outline))
            }
            Box2 {
                Text("My new videos", color = CvColors.Pink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                SafetyChooser(p.watch, { save(p.copy(watch = it)) }, p.comments, { save(p.copy(comments = it)) }, p.duet, { save(p.copy(duet = it)) }, p.save, { save(p.copy(save = it)) })
                Text("You can change this for every video, before and after you post it.", color = CvColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
            }
            Box2 {
                Text("Comments under my videos", color = CvColors.Pink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("Rude and dirty words are always hidden.", color = CvColors.TextPrimary, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                Toggle("Hide phone numbers", "Also comments that ask for your number", p.hideContact) { save(p.copy(hideContact = it)) }
                Title("My hidden words")
                Text("A comment with one of these words is hidden for everyone.", color = CvColors.TextSecondary, fontSize = 12.sp)
                var word by remember { mutableStateOf("") }
                fun add() { val w = word.trim().take(24); if (w.any { it.isLetterOrDigit() } && p.words.none { it.equals(w, true) } && p.words.size < 60) save(p.copy(words = p.words + w)); word = "" }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(word, { word = it.take(24) }, singleLine = true, placeholder = { Text("Add a word", color = CvColors.TextSecondary) }, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = CvColors.Pink, unfocusedBorderColor = CvColors.Outline, cursorColor = CvColors.Pink))
                    Spacer(Modifier.width(10.dp))
                    Text("Add", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(50)).background(CvColors.Gradient).clickable { add() }.padding(horizontal = 20.dp, vertical = 14.dp))
                }
                if (p.words.isNotEmpty()) FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    p.words.forEach { w ->
                        Row(Modifier.clip(RoundedCornerShape(50)).background(CvColors.SurfaceHigh).clickable { save(p.copy(words = p.words - w)) }.padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(w, color = Color.White, fontSize = 14.sp); Icon(Icons.Filled.Close, "Remove $w", tint = CvColors.TextSecondary, modifier = Modifier.padding(start = 4.dp).size(18.dp))
                        }
                    }
                }
            }
            Box2 {
                Text("Messages", color = CvColors.Pink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Title("Who can start to write to you")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChatRule.entries.forEach { r ->
                        val on = r == p.chat
                        Text(r.label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1,
                            modifier = Modifier.weight(if (r == ChatRule.FOLLOWED) 1.45f else 1f).clip(RoundedCornerShape(50)).background(if (on) CvColors.Gradient else SolidColor(CvColors.SurfaceHigh)).clickable { save(p.copy(chat = r)) }.semantics { selected = on }.padding(vertical = 10.dp))
                    }
                }
                Text(
                    when (p.chat) { ChatRule.EVERYONE -> "Messages from people you do not follow wait under \"Requests\" until you say yes."; ChatRule.FOLLOWED -> "Others cannot start to write to you."; ChatRule.OFF -> "Nobody new can write to you. Chats that you already have stay open." },
                    color = CvColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 8.dp)
                )
            }
            Box2 {
                Text("People", color = CvColors.Pink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                if (profilePrivate != null) Toggle("Private profile", "Others do not see the videos on your profile page", profilePrivate) { onTogglePrivate() }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onBlocked).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("Blocked users", color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold); Text("They cannot watch your follower videos, comment or write to you", color = CvColors.TextSecondary, fontSize = 12.sp) }
                    Text("›", color = CvColors.TextSecondary, fontSize = 22.sp)
                }
            }
            Text("Screenshots and screen recording are blocked in ClipVerse for videos that are not public. Somebody could still film the screen with a second phone.", color = CvColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 16.dp, bottom = 28.dp))
        }
    }
}

/** the big switch: everything to the safe side, or back to open; my own words stay */
internal fun flipped(p: SafePrefs): SafePrefs = if (p.on) SafePrefs(words = p.words)
    else SafePrefs(on = true, watch = Audience.FOLLOWERS, comments = CommentRule.FOLLOWERS, duet = false, save = false, chat = ChatRule.FOLLOWED, hideContact = true, words = p.words)

@Composable
private fun Box2(content: @Composable () -> Unit) = Column(Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(20.dp)).background(CvColors.Surface).border(1.dp, CvColors.Outline, RoundedCornerShape(20.dp)).padding(16.dp)) { content() }
