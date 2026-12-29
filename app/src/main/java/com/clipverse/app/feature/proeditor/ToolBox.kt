package com.clipverse.app.feature.proeditor

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The page of one tool (speed, volume, fade ...). Upright it is a panel at the bottom, so the video stays in sight while something is changed; in landscape,
 * where a panel would cover everything, it is a box in the middle. It takes the same parts as Material's AlertDialog.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolBox(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    containerColor: Color = Color(0xFF1B1B27),
    titleContentColor: Color = Color.White,
    textContentColor: Color = Color.White,
    scrolls: Boolean = false          // true: the page has its own up / down scroll
) = MaterialTheme(MaterialTheme.colorScheme.copy(primary = Color(0xFF9378FF))) {          // the buttons and sliders of all tools have the editor's own violet
    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        AlertDialog(
            onDismissRequest = onDismissRequest, confirmButton = confirmButton, dismissButton = dismissButton, title = title, text = text,
            containerColor = containerColor, titleContentColor = titleContentColor, textContentColor = textContentColor
        )
    } else ModalBottomSheet(
        onDismissRequest = onDismissRequest, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = containerColor, contentColor = textContentColor, scrimColor = Color.Transparent, dragHandle = null
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { dismissButton?.invoke() }
            CompositionLocalProvider(LocalContentColor provides titleContentColor, LocalTextStyle provides LocalTextStyle.current.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold)) { title() }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { confirmButton() }
        }
        Column(
            Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.5f).dp).then(if (scrolls) Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(horizontal = 18.dp).navigationBarsPadding().padding(top = 4.dp, bottom = 22.dp)
        ) { text() }
    }
}
