package com.clipverse.app.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.BuildConfig
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.VideoCache
import com.clipverse.app.core.util.VideoUrls
import java.io.File

/** Small app settings kept on the phone. */
object AppPrefs {
    /** ClipVerse privacy policy page (Settings > Privacy Policy). */
    const val PRIVACY_URL = "https://policy.clipverse.click/privacy-policy"
    const val TERMS_URL = "https://policy.clipverse.click/terms"
    const val DELETE_ACCOUNT_URL = "https://policy.clipverse.click/delete-account"

    private fun p(c: Context) = c.getSharedPreferences("cv_settings", Context.MODE_PRIVATE)
    fun quality(c: Context): String = p(c).getString("video_quality", "auto") ?: "auto"
    fun setQuality(c: Context, q: String) {
        p(c).edit().putString("video_quality", q).apply()
        VideoUrls.quality = q
    }

    /** Everything in the app's cache: videos kept on the phone and temporary files. */
    fun cacheBytes(c: Context): Long {
        fun size(f: File): Long = if (f.isDirectory) (f.listFiles() ?: emptyArray()).sumOf { size(it) } else f.length()
        return size(c.cacheDir)
    }

    fun clearCache(c: Context) {
        VideoCache.clear(c)
        // other temporary files (the video cache folder itself is managed by VideoCache)
        c.cacheDir.listFiles()?.forEach { if (it.name != "video_cache") it.deleteRecursively() }
    }
}

private fun mb(bytes: Long): String = if (bytes < 1024 * 1024) "${bytes / 1024} KB" else String.format("%.1f MB", bytes / 1048576.0)

/** Profile, Log out, Clear cache, Video quality, About, Privacy Policy. */
@Composable
fun AppSettingsCards(onOpenProfile: () -> Unit, onLogin: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val me by ServiceLocator.auth.user.collectAsState()
    var quality by remember { mutableStateOf(AppPrefs.quality(ctx)) }
    var cache by remember { mutableStateOf(AppPrefs.cacheBytes(ctx)) }
    var askLogout by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    var fresh by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CvColors.Surface)
            .border(1.dp, CvColors.Outline, RoundedCornerShape(18.dp)).padding(vertical = 6.dp)
    ) {
        Line("👤", "Profile", if (me != null) (me?.name?.ifBlank { null } ?: "My profile") else "Join or log in") {
            onOpenProfile()
        }
        if (me != null) Line("🚪", "Log out", me?.email.orEmpty()) { askLogout = true }
        else Line("🔑", "Join or log in", "With Google or with your e-mail") { onLogin() }
        Line("🔔", "Notifications", remember(notes, me) { notesLine(ctx, me != null) }) { notes = true }
        Line("🧹", "Clear cache", "Videos and files kept on the phone: " + mb(cache)) {
            AppPrefs.clearCache(ctx)
            cache = AppPrefs.cacheBytes(ctx)
            Toast.makeText(ctx, "Cache cleared", Toast.LENGTH_SHORT).show()
        }
        // video quality
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text("🎞️  Video quality", color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("Auto starts fastest on slow internet. Some videos have only one size.", color = CvColors.TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Row {
                listOf("auto" to "Auto", "720" to "720p", "480" to "480p").forEach { (key, label) ->
                    val on = quality == key
                    Text(
                        label,
                        color = if (on) Color.White else CvColors.TextSecondary,
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(16.dp))
                            .background(if (on) CvColors.Pink else Color(0xFF262626))
                            .clickable { quality = key; AppPrefs.setQuality(ctx, key) }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                }
            }
        }
        Line("✨", "Start \"For You\" again", "My World learns what you like, only on this phone. Forget it and begin fresh.") { fresh = true }
        Line("ℹ️", "About", "ClipVerse " + BuildConfig.VERSION_NAME) { about = true }
        Line("🔒", "Privacy Policy", "How ClipVerse uses your data") {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppPrefs.PRIVACY_URL))) }
        }
        // only for people who were asked about ads (Europe): the answer can be changed any time
        if (com.clipverse.app.core.ads.AdConsent.canChange) Line("🛡️", "Ad privacy choices", "Change what you allowed for ads") {
            com.clipverse.app.core.util.findActivity(ctx)?.let { com.clipverse.app.core.ads.AdConsent.change(it) }
        }
        Line("📄", "Terms of Use", "The rules of ClipVerse") {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppPrefs.TERMS_URL))) }
        }
        Line("🗑️", "Delete account", "Delete your account and data") {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppPrefs.DELETE_ACCOUNT_URL))) }
        }
    }

    if (notes) NotesSheet { notes = false }
    if (fresh) AlertDialog(
        onDismissRequest = { fresh = false },
        containerColor = CvColors.Surface,
        title = { Text("Start \"For You\" again?", color = CvColors.TextPrimary) },
        text = { Text("ClipVerse forgets which videos you watched and what you liked to see. Your likes, saved videos and the people you follow stay.", color = CvColors.TextSecondary) },
        confirmButton = { TextButton(onClick = { fresh = false; com.clipverse.app.core.taste.TasteStore.forget(ctx); com.clipverse.app.feature.upload.UploadManager.bump(); Toast.makeText(ctx, "Done. My World begins fresh.", Toast.LENGTH_SHORT).show() }) { Text("Start again", color = CvColors.Pink) } },
        dismissButton = { TextButton(onClick = { fresh = false }) { Text("Cancel", color = CvColors.TextSecondary) } }
    )

    if (askLogout) AlertDialog(
        onDismissRequest = { askLogout = false },
        containerColor = CvColors.Surface,
        title = { Text("Log out?", color = CvColors.TextPrimary) },
        confirmButton = { TextButton(onClick = { askLogout = false; ServiceLocator.auth.signOut(); onBack() }) { Text("Log out", color = CvColors.Pink) } },
        dismissButton = { TextButton(onClick = { askLogout = false }) { Text("Cancel", color = CvColors.TextSecondary) } }
    )
    if (about) AlertDialog(
        onDismissRequest = { about = false },
        containerColor = CvColors.Surface,
        title = { Text("ClipVerse", color = CvColors.TextPrimary) },
        text = { Text("Version " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")\nShort videos: watch, create and share.", color = CvColors.TextSecondary) },
        confirmButton = { TextButton(onClick = { about = false }) { Text("OK", color = CvColors.Pink) } }
    )
}

@Composable
private fun Line(icon: String, title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(icon, fontSize = 18.sp)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (sub.isNotBlank()) Text(sub, color = CvColors.TextSecondary, fontSize = 12.sp)
        }
    }
}
