package com.clipverse.app.feature.library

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.WebLauncher
import com.clipverse.app.feature.home.ChannelAvatar
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

@Composable
internal fun InfoHeader(title: String, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(CvColors.SurfaceHigh).clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) { Text("←", color = CvColors.TextPrimary, fontSize = 18.sp) }
            Spacer(Modifier.width(14.dp))
            Text(title, color = CvColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(CvColors.Outline))
    }
}

/** Go Pro page (the website also shows "coming soon"). */
@Composable
fun ProScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(CvColors.Background)) {
        InfoHeader("Go Pro", onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("👑", fontSize = 72.sp)
            Spacer(Modifier.height(14.dp))
            Text("ClipVerse Pro", color = CvColors.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Unlock more features!", color = CvColors.TextSecondary, fontSize = 15.sp)
            Spacer(Modifier.height(18.dp))
            Text(
                "Coming soon ✨", color = Color.White, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(24.dp)).background(CvColors.Gradient).padding(horizontal = 22.dp, vertical = 10.dp)
            )
        }
    }
}

private data class LiveRow(val uid: String, val name: String, val title: String, val mode: String)

/** Who is LIVE now (the website's `lives` collection). Joining / starting a live still happens on the website. */
@Composable
fun LiveScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var rows by remember { mutableStateOf<List<LiveRow>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            val snap = FirebaseFirestore.getInstance().collection("lives").whereEqualTo("live", true).get().await()
            val now = System.currentTimeMillis()
            rows = snap.documents.filter { com.clipverse.app.core.util.LiveFresh.isFresh(it, now) }.map {
                LiveRow(
                    uid = it.getString("uid") ?: it.id,
                    name = it.getString("name").orEmpty().ifBlank { "User" },
                    title = it.getString("title").orEmpty(),
                    mode = it.getString("mode").orEmpty()
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
            rows = emptyList()
        }
    }
    Column(Modifier.fillMaxSize().background(CvColors.Background)) {
        InfoHeader("LIVE", onBack)
        val list = rows
        when {
            list == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = CvColors.Pink)
            }
            list.isEmpty() -> Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("🔴", fontSize = 44.sp)
                Spacer(Modifier.height(10.dp))
                Text(
                    if (failed) "Could not load LIVE. Check your internet and try again." else "No one is live right now.",
                    color = CvColors.TextSecondary, textAlign = TextAlign.Center
                )
            }
            else -> LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                items(list, key = { it.uid }) { r ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(14.dp)).background(CvColors.Surface)
                            .clickable { WebLauncher.openWebApp(ctx) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ChannelAvatar(uid = r.uid, name = r.name, size = 46)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("@" + r.name, color = CvColors.TextPrimary, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (r.title.isNotBlank()) r.title else if (r.mode == "camera") "Camera Live" else "Video Live",
                                color = CvColors.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            "🔴 LIVE", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFFE11D48)).padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                item {
                    Text(
                        "Tap a live to watch it on the ClipVerse website.",
                        color = CvColors.TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(16.dp)
                    )
                }
            }
        }
    }
}
