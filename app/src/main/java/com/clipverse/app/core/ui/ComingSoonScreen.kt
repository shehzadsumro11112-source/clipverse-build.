package com.clipverse.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.WebLauncher

/**
 * Placeholder for a page that is not native yet.
 * It offers the web version (hybrid) so the user is never stuck.
 * When a phase builds the real screen, only the route in AppNavigation.kt is changed.
 */
@Composable
fun ComingSoonScreen(title: String, subtitle: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CvColors.Background)
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = title, style = MaterialTheme.typography.headlineMedium, color = CvColors.TextPrimary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(text = subtitle, style = MaterialTheme.typography.bodyLarge, color = CvColors.TextSecondary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        GradientButton(text = "Open ClipVerse web", onClick = { WebLauncher.openWebApp(context) })
    }
}
