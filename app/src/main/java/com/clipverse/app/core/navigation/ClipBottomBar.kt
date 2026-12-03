package com.clipverse.app.core.navigation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.clipverse.app.core.theme.CvColors

private data class BarItem(val route: String, val label: String, val icon: ImageVector?)

private val barItems = listOf(
    BarItem(Routes.HOME, "Home", Icons.Filled.Home),
    BarItem(Routes.SHORTS, "My World", Icons.Filled.PlayArrow),
    BarItem(Routes.UPLOAD, "", Icons.Filled.Add), // centre "+" button
    BarItem(Routes.COMMUNITY, "Verse Book", null), // two-people icon drawn below
    BarItem(Routes.PROFILE, "My Verse", Icons.Filled.Person)
)

/**
 * Bottom bar (same names as the website): Home, My World (Shorts), (+ Upload), Verse Book, My Verse.
 * [overVideo] = true on the Shorts screen: the bar is see-through black so the video stays full screen.
 */
@Composable
fun ClipBottomBar(currentRoute: String?, onNavigate: (String) -> Unit, overVideo: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (overVideo) Color(0xCC000000) else CvColors.Surface)
            .navigationBarsPadding()
            .height(60.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        barItems.forEach { item ->
            val selected = currentRoute == item.route
            if (item.route == Routes.UPLOAD) {
                Box(
                    modifier = Modifier
                        .width(54.dp)
                        .height(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CvColors.Gradient)
                        .clickable { onNavigate(item.route) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(item.icon!!, contentDescription = "Upload", tint = Color.White, modifier = Modifier.size(26.dp))
                }
            } else {
                Column(
                    modifier = Modifier
                        .width(72.dp)
                        .clickable { onNavigate(item.route) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val tint = if (selected) CvColors.Pink else CvColors.TextSecondary
                    if (item.icon != null) Icon(item.icon, contentDescription = item.label, tint = tint, modifier = Modifier.size(26.dp))
                    else PeopleIcon(tint)
                    Text(
                        text = item.label,
                        color = tint,
                        maxLines = 1,
                        softWrap = false,
                        style = androidx.compose.material3.MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

/** Two people (Verse Book icon, the small built-in icon set has none). */
@Composable
private fun PeopleIcon(tint: Color) {
    Canvas(Modifier.size(26.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.09f)
        // big person
        drawCircle(tint, radius = w * 0.17f, center = Offset(w * 0.38f, h * 0.30f), style = stroke)
        drawArc(tint, 180f, 180f, false, Offset(w * 0.08f, h * 0.55f), Size(w * 0.60f, h * 0.60f), style = stroke)
        // small person
        drawCircle(tint, radius = w * 0.12f, center = Offset(w * 0.73f, h * 0.36f), style = stroke)
        drawArc(tint, 200f, 140f, false, Offset(w * 0.55f, h * 0.58f), Size(w * 0.42f, h * 0.45f), style = stroke)
    }
}
