package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** Asks what the background should become, then the editor runs [BackgroundRemover] on the chosen clip. */
@Composable
fun BgRemoveDialog(onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Background Remove") },
        text = {
            Column {
                Text("Keeps the person and replaces the background. Works on clips up to ${BackgroundRemover.MAX_SEC} seconds and takes a little while. Green screen can be keyed out with Chroma on an Overlay.")
                BackgroundRemover.modeNames.forEachIndexed { i, name ->
                    TextButton(onClick = { onPick(i) }) { Text(name) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
