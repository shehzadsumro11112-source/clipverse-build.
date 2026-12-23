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

/** Settings: the app settings cards (profile, log out, cache, video quality, about, privacy). */
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenProfile: () -> Unit = {}, onLogin: () -> Unit = {}) {
    val ctx = LocalContext.current

    Column(Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = CvColors.TextPrimary)
            }
            Text("Settings", color = CvColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            AppSettingsCards(onOpenProfile = onOpenProfile, onLogin = onLogin, onBack = onBack)
            Spacer(Modifier.height(20.dp))
            Text(
                "Other settings are on the ClipVerse website.",
                color = CvColors.TextSecondary, fontSize = 13.sp
            )
            Spacer(Modifier.height(8.dp))
            SmallPill("Open ClipVerse web") { WebLauncher.openWebApp(ctx) }
            Spacer(Modifier.height(22.dp))
            // the licence of the instrument sounds asks for this line
            Text(
                "Wish video music: instrument sounds from FluidR3 GM by Frank Wen (Creative Commons Attribution 3.0). Fonts: Great Vibes, Pacifico, Cinzel, Lilita One, Tilt Neon, Caveat, Poppins, Noto Nastaliq Urdu (SIL Open Font License).",
                color = CvColors.TextSecondary.copy(alpha = 0.7f), fontSize = 11.sp, lineHeight = 15.sp
            )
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
