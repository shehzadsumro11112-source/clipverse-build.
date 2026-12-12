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
import com.clipverse.app.core.util.ElevenLabsKey
import com.clipverse.app.core.util.WebLauncher
import kotlinx.coroutines.launch
import java.io.File

/**
 * Settings: the box for the user's own ElevenLabs API key + a "Test Voice" button.
 * The key is kept on this phone only (see [ElevenLabsKey]); it is not part of the code.
 */
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(ElevenLabsKey.get(ctx)) }
    var field by remember { mutableStateOf(saved.orEmpty()) }
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusBad by remember { mutableStateOf(false) }
    val player = remember { ClipPlayer() }
    DisposableEffect(Unit) { onDispose { player.stop() } }

    fun say(text: String?, bad: Boolean = false) { status = text; statusBad = bad }

    fun save() {
        val k = field.trim()
        if (ElevenLabsKey.set(ctx, k)) {
            saved = k.ifEmpty { null }
            say(if (k.isEmpty()) "No key saved." else "Key saved on this phone.")
        } else say("The key could not be saved.", true)
    }

    fun clearKey() {
        ElevenLabsKey.clear(ctx)
        saved = null; field = ""
        say("Key removed from this phone.")
    }

    fun testVoice() {
        val key = field.trim().ifEmpty { saved.orEmpty() }
        if (key.isEmpty()) { say("Type your ElevenLabs key first.", true); return }
        if (busy) return
        busy = true
        say("Asking ElevenLabs...")
        scope.launch {
            val out = File(ctx.cacheDir, "el_test.mp3")
            val err = ElevenLabsApi.speak(key, ElevenLabsApi.VOICE_RACHEL, ElevenLabsApi.TEST_TEXT, "en-US", out)
            busy = false
            if (err != null) { say(err, true); return@launch }
            say(if (key == saved) "Playing the voice..." else "It works. Tap Save to keep this key.")
            player.play(out, onError = { say("The sound could not be played.", true) })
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
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CvColors.Surface)
                    .border(1.dp, CvColors.Outline, RoundedCornerShape(18.dp)).padding(16.dp)
            ) {
                Text("ElevenLabs API Key", color = CvColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Used for the Dream, Adam and Liam voices in Text to Speech. The key stays on this phone only.",
                    color = CvColors.TextSecondary, fontSize = 13.sp
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = field,
                    onValueChange = { field = it.replace(" ", "").replace("\n", "") },
                    label = { Text("ElevenLabs API Key") },
                    singleLine = true,
                    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = CvColors.TextPrimary, unfocusedTextColor = CvColors.TextPrimary,
                        focusedBorderColor = CvColors.Purple, unfocusedBorderColor = CvColors.Outline,
                        focusedLabelColor = CvColors.Purple, unfocusedLabelColor = CvColors.TextSecondary,
                        cursorColor = CvColors.Purple
                    )
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallPill(if (show) "Hide" else "Show") { show = !show }
                    SmallPill("Save", primary = true) { save() }
                    SmallPill("Clear") { clearKey() }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (saved != null) "A key is saved on this phone." else "No key saved yet.",
                    color = CvColors.TextSecondary, fontSize = 12.sp
                )

                Spacer(Modifier.height(18.dp))
                GradientButton(
                    text = if (busy) "Please wait..." else "Test Voice",
                    onClick = { testVoice() },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text("Says: \"Hi, Hello, Welcome to ClipVerse\" (voice: Rachel)", color = CvColors.TextSecondary, fontSize = 12.sp)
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
