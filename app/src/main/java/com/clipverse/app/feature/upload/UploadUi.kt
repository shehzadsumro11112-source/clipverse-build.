package com.clipverse.app.feature.upload

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.R
import com.clipverse.app.core.theme.CvColors

/* Premium look of the Upload ("+") and Editor start screens: the ClipVerse logo on top, big gradient cards. */

private val GlowPink = Color(0xFFD13FC8)
private val GlowPurple = Color(0xFF8B3DF0)
private val GlowBlue = Color(0xFF3D7BF0)

/** The ClipVerse logo in a rounded badge with a soft glow. */
@Composable
fun CvLogo(size: Dp, modifier: Modifier = Modifier) {
    Image(
        painterResource(R.drawable.cv_logo), "ClipVerse",
        modifier = modifier.size(size).shadow(18.dp, RoundedCornerShape(size * 0.26f), ambientColor = GlowPink, spotColor = GlowPurple)
            .clip(RoundedCornerShape(size * 0.26f))
    )
}

/** Logo + title + one line under it. */
@Composable
fun CvLogoHeader(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        CvLogo(84.dp)
        Spacer(Modifier.height(16.dp))
        Text(title, color = CvColors.TextPrimary, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, color = CvColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

/** Big card: gradient icon on the left, title + text, arrow. [accent] = which gradient. */
@Composable
fun PremiumChoice(icon: ImageVector, title: String, sub: String, accent: Int = 0, onClick: () -> Unit) {
    val brush = when (accent) {
        1 -> Brush.linearGradient(listOf(GlowPurple, GlowBlue))
        2 -> Brush.linearGradient(listOf(Color(0xFF2A2140), Color(0xFF2A2140)))
        else -> Brush.linearGradient(listOf(GlowPink, GlowPurple))
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF1E1730), Color(0xFF171126))))
            .border(1.dp, Brush.linearGradient(listOf(GlowPink.copy(alpha = 0.55f), GlowPurple.copy(alpha = 0.25f))), RoundedCornerShape(22.dp))
            .clickable(onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(brush), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = CvColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(3.dp))
            Text(sub, color = CvColors.TextSecondary, fontSize = 13.sp)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = CvColors.TextSecondary, modifier = Modifier.size(24.dp))
    }
}

/** Small pill button (for "Edit" on the post screen). */
@Composable
fun PillButton(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(CvColors.Gradient).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
        Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}
