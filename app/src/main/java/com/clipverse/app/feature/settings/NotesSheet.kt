package com.clipverse.app.feature.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.push.DailyNote
import com.clipverse.app.core.push.Note
import com.clipverse.app.core.push.Notes
import com.clipverse.app.core.push.PushChannel
import com.clipverse.app.core.push.PushRegistrar
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.feature.safe.Toggle
import kotlinx.coroutines.launch

/** What the line in Settings says. */
internal fun notesLine(c: Context, member: Boolean): String {
    if (!PushChannel.may(c)) return "Off on this phone. Tap to turn them on."
    val l = buildList { if (member && !Notes.shut(c, PushChannel.CHANNEL_ID)) add("Messages, likes, comments, followers"); if (member && Notes.on(c, Note.NEW)) add("new videos"); if (Notes.on(c, Note.PICKS)) add("videos for you") }
    return if (l.isEmpty()) "Everything is off" else l.joinToString(", ").replaceFirstChar { it.uppercase() }
}

/** The page of this app, or of one kind of notification, in the phone's settings. */
private fun phoneSettings(c: Context, channel: String? = null) {
    val i = when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", c.packageName, null))
        channel != null -> Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, channel)
        else -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
    }
    runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { Toast.makeText(c, "Open your phone's settings, then Apps, ClipVerse, Notifications.", Toast.LENGTH_LONG).show() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = CvColors.Surface, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        NotesChoices(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 24.dp))
    }
}

/** Settings > Notifications: every kind can be switched off alone. */
@Composable
internal fun NotesChoices(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val me by ServiceLocator.auth.user.collectAsState()
    var look by remember { mutableIntStateOf(0) }                                  // looked up again after a change and when the person comes back from the phone's settings
    val may = remember(look) { PushChannel.may(ctx) }
    var busy by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> look++; if (!ok) phoneSettings(ctx) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { look++ } }
    LaunchedEffect(me?.uid) { me?.uid?.let { u -> PushRegistrar.wantsNew(u)?.let { Notes.set(ctx, Note.NEW, it); look++ } } }

    fun change(n: Note, on: Boolean) {
        Notes.set(ctx, n, on); look++
        if (on && Notes.shut(ctx, n.channel)) phoneSettings(ctx, n.channel)          // the phone itself holds this kind back
        val uid = me?.uid
        if (n == Note.NEW && uid != null) scope.launch { if (!PushRegistrar.wantNew(uid, on)) { Notes.set(ctx, n, !on); look++; Toast.makeText(ctx, "No internet. Please try again.", Toast.LENGTH_SHORT).show() } }
        if (n != Note.NEW) scope.launch { runCatching { DailyNote.plan(ctx) } }
    }

    Column(modifier) {
        Text("Notifications", color = CvColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (!may) Row(
            Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(16.dp)).background(CvColors.SurfaceHigh).clickable {
                val asks = Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                if (asks) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else phoneSettings(ctx)
            }.padding(14.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.NotificationsOff, null, tint = CvColors.Pink, modifier = Modifier.size(26.dp)); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Notifications are off on this phone", color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("ClipVerse cannot tell you anything now.", color = CvColors.TextSecondary, fontSize = 12.sp)
            }
            Text("Turn on", color = CvColors.Pink, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp))
        }
        if (me != null) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(12.dp)).clickable { phoneSettings(ctx, PushChannel.CHANNEL_ID) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Messages, likes, comments and followers", color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (remember(look) { may && !Notes.shut(ctx, PushChannel.CHANNEL_ID) }) "On. Sound and more: in your phone's settings." else "Off. Tap to open your phone's settings.", color = CvColors.TextSecondary, fontSize = 12.sp)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = CvColors.TextSecondary, modifier = Modifier.size(24.dp))
            }
            listOf(Note.NEW, Note.MINE).forEach { n -> Toggle(n.title, n.about, remember(look) { Notes.on(ctx, n) }) { change(n, it) } }
        }
        Toggle(Note.PICKS.title, Note.PICKS.about, remember(look) { Notes.on(ctx, Note.PICKS) }) { change(Note.PICKS, it) }
        if (may && remember(look) { Notes.on(ctx, Note.PICKS) }) Row(
            Modifier.padding(top = 10.dp).clip(RoundedCornerShape(50)).background(CvColors.SurfaceHigh).clickable(enabled = !busy) {
                busy = true; scope.launch { val ok = DailyNote.example(ctx); busy = false; Toast.makeText(ctx, if (ok) "Look at your notifications" else "No video to show right now. Check your internet.", Toast.LENGTH_SHORT).show() }
            }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Notifications, null, tint = CvColors.Pink, modifier = Modifier.size(16.dp))
            Text(if (busy) "One moment…" else "See an example", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
        }
        Text(
            if (me == null) "Join ClipVerse to hear about messages, likes, comments, followers and new videos of people you follow." else "From 10 at night until 8 in the morning new videos come without a sound.",
            color = CvColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 16.dp)
        )
    }
}
