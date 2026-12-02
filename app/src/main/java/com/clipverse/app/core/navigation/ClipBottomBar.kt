package com.clipverse.app.core.navigation

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Search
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

private data class BarItem(val route: String, val label: String, val icon: ImageVector)

private val barItems = listOf(
    BarItem(Routes.HOME, "Home", Icons.Filled.Home),
    BarItem(Routes.SHORTS, "Shorts", Icons.Filled.PlayArrow),
    BarItem(Routes.UPLOAD, "", Icons.Filled.Add), // centre "+" button
    BarItem(Routes.SEARCH, "Search", Icons.Filled.Search),
    BarItem(Routes.PROFILE, "Profile", Icons.Filled.Person)
)

/**
 * Bottom bar: Home, Shorts, (+ Upload), Search, Profile.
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
                    Icon(item.icon, contentDescription = "Upload", tint = Color.White, modifier = Modifier.size(26.dp))
                }
            } else {
                Column(
                    modifier = Modifier
                        .width(64.dp)
                        .clickable { onNavigate(item.route) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val tint = if (selected) CvColors.Pink else CvColors.TextSecondary
                    Icon(item.icon, contentDescription = item.label, tint = tint, modifier = Modifier.size(26.dp))
                    Text(text = item.label, color = tint, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
