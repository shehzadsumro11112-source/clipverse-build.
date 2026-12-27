package com.clipverse.app.core.push

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import com.clipverse.app.core.taste.TasteStore
import com.clipverse.app.core.theme.CvColors

/**
 * Android 13+ asks the person once whether the app may show notifications.
 * Shown only after login (when there is something to be notified about), and only once.
 */
@Composable
fun AskNotificationPermission(loggedIn: Boolean) {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(loggedIn) {
        if (!loggedIn || Build.VERSION.SDK_INT < 33) return@LaunchedEffect
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return@LaunchedEffect
        val prefs = ctx.getSharedPreferences("cv_push", Context.MODE_PRIVATE)
        if (prefs.getBoolean("asked", false)) return@LaunchedEffect
        kotlinx.coroutines.delay(1500)                 // a new member is welcomed first: then this is stopped here and asked afterwards
        prefs.edit().putBoolean("asked", true).apply()
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/**
 * People without an account, Android 13+: asked in the app's own words first, and only when they came back after watching a few videos.
 * "Not now" is respected for a week, and after three times nobody asks again. [free] = no other question is on the screen.
 */
@Composable
fun AskGuest(guest: Boolean, free: Boolean) {
    val ctx = LocalContext.current
    var ask by remember { mutableStateOf(false) }; val calm by rememberUpdatedState(guest && free)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) runCatching { DailyNote.plan(ctx) } }
    LaunchedEffect(guest) {
        if (!guest || Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return@LaunchedEffect
        val p = ctx.getSharedPreferences("cv_push", Context.MODE_PRIVATE); val n = p.getInt("guest_asked", 0); val now = System.currentTimeMillis()
        if (n >= 3 || now - p.getLong("guest_last", 0L) < 7 * 86_400_000L || !Notes.on(ctx, Note.PICKS) || TasteStore.of(ctx, null).seen.size < 10) return@LaunchedEffect
        kotlinx.coroutines.delay(3000); if (!calm) return@LaunchedEffect
        p.edit().putInt("guest_asked", n + 1).putLong("guest_last", now).apply(); ask = true
    }
    if (ask && guest) AlertDialog(
        onDismissRequest = { ask = false },
        containerColor = CvColors.Surface,
        title = { Text("Want to know when there is something new? 🔔", color = CvColors.TextPrimary, fontWeight = FontWeight.Bold) },
        text = { Text("ClipVerse can show you a video you may like. At most one note a day, never at night. You can turn it off any time.", color = CvColors.TextSecondary) },
        confirmButton = { TextButton(onClick = { ask = false; launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Yes, tell me", color = CvColors.Pink, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("Not now", color = CvColors.TextSecondary) } }
    )
}
