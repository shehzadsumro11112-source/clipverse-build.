package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Stock photos / videos (Pixabay): search, tap one and it is added to the end of the main timeline. */
@Composable
fun StockDialog(onPick: (StockItem, Boolean) -> Unit, onDismiss: () -> Unit) {
    var video by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<StockItem>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun run() {
        busy = true; error = null
        scope.launch {
            try { found = StockApi.search(video, query) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Search failed" }
            busy = false
        }
    }
    LaunchedEffect(video) { run() }                                   // popular items first, again when Photos / Videos changes
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Stock photos & videos") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Photos" to false, "Videos" to true).forEach { (label, isVideo) ->
                        Text(
                            label, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            color = if (video == isVideo) Color.White else Color(0xFF9A98B5),
                            modifier = Modifier.clip(RoundedCornerShape(16.dp))
                                .background(if (video == isVideo) Color(0xFF8B3DF0) else Color(0xFF26263A))
                                .clickable { video = isVideo }.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
                androidx.compose.material3.OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("nature, city, ocean...") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { run() })
                )
                if (busy) Text("Searching...", fontSize = 13.sp, color = Color(0xFF9A98B5))
                error?.let { Text(it, fontSize = 13.sp, color = Color(0xFFFF6B6B)) }
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
                    modifier = Modifier.fillMaxWidth().height(320.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(found.size) { i ->
                        val g = found[i]
                        Box(Modifier.height(96.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF26263A)).clickable { onPick(g, video) }) {
                            coil.compose.AsyncImage(
                                model = g.thumb, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(96.dp)
                            )
                            if (video && g.sec > 0) Text(
                                "${g.sec}s", fontSize = 11.sp, color = Color.White,
                                modifier = Modifier.align(Alignment.BottomEnd).background(Color(0x99000000)).padding(horizontal = 4.dp)
                            )
                        }
                    }
                }
                Text("Free photos and videos (Pixabay, Openverse)", fontSize = 11.sp, color = Color(0xFF9A98B5))
            }
        }
    )
}
