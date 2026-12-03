package com.clipverse.app.feature.pro

import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.pro.ProAccess
import com.clipverse.app.core.pro.rememberIsPro
import com.clipverse.app.core.theme.CvColors

private val FEATURES = listOf(
    "No Watermark",
    "4K Export",
    "Urdu Auto Captions",
    "Background Remove",
    "Trending Templates",
    "Auto Reframe",
    "Extract Audio",
    "Early Earning access (My World)"
)

/** Go Pro page: price, features, buttons. Payment is not connected yet, so "Go Pro" says so. */
@Composable
fun PaywallScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val pro = rememberIsPro()
    Column(Modifier.fillMaxSize().background(CvColors.Background).statusBarsPadding()) {
        // fixed top bar (always visible)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("\uD83D\uDC51 Go Pro", color = Color(0xFFFFC83D), fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(CvColors.SurfaceHigh).clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) { Text14("✕") }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 22.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("👑", fontSize = 64.sp)
            Spacer(Modifier.height(6.dp))
            androidx.compose.material3.Text("ClipVerse Go Pro", color = CvColors.TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            androidx.compose.material3.Text(
                ProAccess.PRICE_TEXT, color = Color(0xFFFFC83D), fontSize = 30.sp, fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.height(12.dp))
            androidx.compose.material3.Text(
                "One plan: Editor + Captions + Earning access. Everything in one place.",
                color = CvColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CvColors.Surface).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FEATURES.forEach { f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Text("✓", color = Color(0xFF5CFF8A), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Spacer(Modifier.size(10.dp))
                        androidx.compose.material3.Text(f, color = CvColors.TextPrimary, fontSize = 15.sp)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            if (ProAccess.FREE_TRIAL_FOR_ALL) {
                androidx.compose.material3.Text(
                    "🎁 Free trial is ON: all Pro features are unlocked for you right now.",
                    color = Color(0xFF5CFF8A), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(14.dp))
            }
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(CvColors.Gradient)
                    .clickable {
                        Toast.makeText(
                            ctx,
                            if (pro && !ProAccess.isPaidPro) "Payments are coming soon. Your free trial keeps everything unlocked."
                            else "Payments are coming soon.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) { androidx.compose.material3.Text("Go Pro – Rs 499", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(CvColors.SurfaceHigh)
                    .clickable {
                        Toast.makeText(
                            ctx,
                            if (ProAccess.FREE_TRIAL_FOR_ALL) "Your free trial is already active. Enjoy Pro!" else "The free trial will start soon.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) { androidx.compose.material3.Text("Try 7 Days Free", color = CvColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun Text14(t: String) = androidx.compose.material3.Text(t, color = CvColors.TextPrimary, fontSize = 14.sp)
