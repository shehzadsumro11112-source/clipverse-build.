package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Version 18: CapCut-style timeline buttons, kept in one small file.
 *  - AddClipPlusButton : white square "+" at the END of the MAIN video row (inside the timeline). It adds more MAIN clips.
 *  - AddOverlayBar     : separate "Add overlay" button under the timeline. It adds something ON TOP of the main video.
 *  - OverlayPickerSheet: Video / Photo / Sticker / Text.
 * The two buttons do different things and are never mixed.
 */

/** Space the timeline keeps free after the last clip for the [AddClipPlusButton]. */
val AddClipSlot = 72.dp

/** White rounded square with a dark "+" (main layer: appends clips after the last one). */
@Composable
fun AddClipPlusButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Box(
        modifier
            .padding(start = 10.dp)
            .size(width = 48.dp, height = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Filled.Add, "Add clip", tint = Color(0xFF111111), modifier = Modifier.size(28.dp))
    }
}

/** "Add overlay": icon with the label under it, in its own row below the timeline. */
@Composable
fun AddOverlayBar(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 28.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Filled.AddBox, "Add overlay", tint = Color.White, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(2.dp))
            Text("Add overlay", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/** What to put on top of the main video. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverlayPickerSheet(
    onVideo: () -> Unit,
    onPhoto: () -> Unit,
    onSticker: () -> Unit,
    onText: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color(0xFF1B1B26), contentColor = Color.White) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Add overlay", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PickerTile("Video", Icons.Filled.VideoLibrary, onVideo, Modifier.weight(1f))
                PickerTile("Photo", Icons.Filled.Image, onPhoto, Modifier.weight(1f))
                PickerTile("Sticker", Icons.Filled.EmojiEmotions, onSticker, Modifier.weight(1f))
                PickerTile("Text", Icons.Filled.TextFields, onText, Modifier.weight(1f))
            }
            Text(
                "It is placed on top of the main video. Drag it in the preview to move it, pinch or use the corner handle to resize.",
                color = Color(0xFF9A9AAE), fontSize = 12.sp, textAlign = TextAlign.Start
            )
        }
    }
}

@Composable
private fun PickerTile(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xFF26263A)).clickable(onClick = onClick).padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, tint = Color(0xFF7C3AED), modifier = Modifier.size(30.dp))
        Spacer(Modifier.width(1.dp).height(6.dp))
        Text(label, fontSize = 13.sp, maxLines = 1)
    }
}
