package com.clipverse.app.vexora

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.R
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.pro.ProAccess
import com.clipverse.app.core.theme.ClipVerseTheme
import com.clipverse.app.studio.StudioActivity

private val VBg = Color(0xFF0C0420)
private val VCard = Color(0xFF1A0E35)
private val VLine = Color(0xFF3A2470)
private val VViolet = Color(0xFF9B4DFF)
private val VPink = Color(0xFFE04BFF)
private val VText = Color(0xFFF2EEFF)
private val VSub = Color(0xFFB7A8DA)

/** VEXORA Creative Studio home: the logo, Start editing (the editor), and the ClipVerse account. */
class VexoraHomeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ClipVerseTheme { VexoraHome() } }
        com.clipverse.app.core.util.CrashReport.showIfAny(this)
        com.clipverse.app.core.ads.AdConsent.start(this)
    }
}

@Composable
fun VexoraHome() {
    val context = LocalContext.current
    val me by ServiceLocator.auth.user.collectAsState()
    // Pro features follow the ClipVerse account, as in the ClipVerse app
    LaunchedEffect(me?.uid) { ProAccess.watch(me?.uid) }

    Box(Modifier.fillMaxSize().background(VBg).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painterResource(R.drawable.vexora_logo), "VEXORA Creative Studio",
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(220.dp).clip(RoundedCornerShape(36.dp))
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Pro video editing on your phone: tracks, effects, colour, titles and export.",
                color = VSub, fontSize = 14.sp, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(22.dp))

            // the main button: the editor
            Box(
                Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(18.dp))
                    .background(Brush.horizontalGradient(listOf(VViolet, VPink)))
                    .clickable { context.startActivity(Intent(context, StudioActivity::class.java)) },
                contentAlignment = Alignment.Center
            ) {
                Text("🎬  Start editing", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            Text("Saved projects: in the editor, File › Open Project.", color = VSub, fontSize = 12.sp, textAlign = TextAlign.Center)

            Spacer(Modifier.height(22.dp))
            // account
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(VCard)
                    .border(1.dp, VLine, RoundedCornerShape(18.dp)).padding(16.dp)
            ) {
                Text("Account", color = VText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                val u = me
                if (u == null) {
                    Text(
                        "Log in with your ClipVerse account to use AI voices, auto captions and other AI tools. Editing and export work without logging in.",
                        color = VSub, fontSize = 13.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    SmallButton("Log in") { context.startActivity(Intent(context, VexoraAuthActivity::class.java)) }
                } else {
                    Text(u.name.ifBlank { u.email }, color = VText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    if (u.email.isNotBlank()) Text(u.email, color = VSub, fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    SmallButton("Log out") { ServiceLocator.auth.signOut() }
                }
            }

            Spacer(Modifier.height(14.dp))
            // ClipVerse
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(VCard)
                    .border(1.dp, VLine, RoundedCornerShape(18.dp))
                    .clickable { VexoraLink.openStore(context, VexoraLink.CLIPVERSE_PACKAGE) }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(painterResource(R.drawable.cv_logo), "ClipVerse", modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)))
                Column(Modifier.weight(1f)) {
                    Text("Post to ClipVerse", color = VText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("Export in the editor and choose \"Post to ClipVerse\". Get the ClipVerse app here.", color = VSub, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun SmallButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, VViolet, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 9.dp)
    ) { Text(text, color = VText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
}
