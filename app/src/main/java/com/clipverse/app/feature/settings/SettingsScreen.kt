package com.clipverse.app.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.ui.GradientButton
import com.clipverse.app.core.util.ClipPlayer
import com.clipverse.app.core.util.ElevenLabsApi
import com.clipverse.app.core.util.WebLauncher
import kotlinx.coroutines.launch
import java.io.File

/**
 * Settings. AI voices (Dream / Adam / Liam) come from the ClipVerse server; the ElevenLabs key is only on the server
 * (Vercel env), never in the app. Shows how many characters are left today and a "Test Voice" button (server sample).
 */
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenProfile: () -> Unit = {}, onLogin: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var left by remember { mutableStateOf<Int?>(null) }
    var checked by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusBad by remember { mutableStateOf(false) }
    val player = remember { ClipPlayer() }
    DisposableEffect(Unit) { onDispose { player.stop() } }
    LaunchedEffect(Unit) { left = ElevenLabsApi.remaining(); checked = true }

    fun say(text: String?, bad: Boolean = false) { status = text; statusBad = bad }

    fun testVoice() {
        if (busy) return
        busy = true
        say("Asking the voice server...")
        scope.launch {
            val out = File(ctx.cacheDir, "el_test_server.mp3")
            val r = ElevenLabsApi.sample(ElevenLabsApi.VOICE_RACHEL, "en-US", out)
            busy = false
            when (r) {
                is ElevenLabsApi.Result.Ok -> { say("Playing the Dream voice..."); player.play(out, onError = { say("The sound could not be played.", true) }) }
                ElevenLabsApi.Result.NoLogin -> say("Log in first to use AI voices.", true)
                ElevenLabsApi.Result.Limit -> say("Daily limit reached.", true)
                is ElevenLabsApi.Result.Fail -> say(r.message, true)
            }
        }
    }

    Column(Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = CvColors.TextPrimary)
            }
            Text("Settings", color = CvColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            AppSettingsCards(onOpenProfile = onOpenProfile, onLogin = onLogin, onBack = onBack)
            Spacer(Modifier.height(14.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CvColors.Surface)
                    .border(1.dp, CvColors.Outline, RoundedCornerShape(18.dp)).padding(16.dp)
            ) {
                Text("AI voices (Text to Speech)", color = CvColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Dream, Adam and Liam are AI voices from ClipVerse. You need to be logged in. Every user gets 500 characters a day; after that the phone voice is used.",
                    color = CvColors.TextSecondary, fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    when {
                        !checked -> "Checking today's characters..."
                        left == null -> "Log in (and connect to the internet) to see today's characters."
                        else -> "Characters left today: $left / 500"
                    },
                    color = CvColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(16.dp))
                GradientButton(
                    text = if (busy) "Please wait..." else "Test Voice",
                    onClick = { testVoice() },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text("Says: \"Hi, Hello, Welcome to ClipVerse\" (voice: Dream). Not counted in your 500.", color = CvColors.TextSecondary, fontSize = 12.sp)
                status?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = if (statusBad) CvColors.Error else CvColors.TextPrimary, fontSize = 13.sp)
                }
            }

            Spacer(Modifier.height(20.dp))
            Text(
                "Other settings are on the ClipVerse website.",
                color = CvColors.TextSecondary, fontSize = 13.sp
            )
            Spacer(Modifier.height(8.dp))
            SmallPill("Open ClipVerse web") { WebLauncher.openWebApp(ctx) }
        }
    }
}

@Composable
private fun SmallPill(label: String, primary: Boolean = false, onClick: () -> Unit) {
    Text(
        label, color = CvColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (primary) CvColors.Purple else CvColors.SurfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}
