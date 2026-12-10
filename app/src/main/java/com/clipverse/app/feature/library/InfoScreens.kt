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
private fun InfoHeader(title: String, onBack: () -> Unit) {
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

/** Earnings page: Creator Earning Program (coming soon), eligibility, points. Same dark design as before. */
@Composable
fun EarningsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val me by com.clipverse.app.core.di.ServiceLocator.auth.user.collectAsState()
    val vm: com.clipverse.app.feature.profile.ProfileViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "earnings_stats")
    val myUid = me?.uid.orEmpty()
    LaunchedEffect(myUid) { if (myUid.isNotBlank()) vm.load(myUid) }
    val verscribers = if (myUid.isBlank()) 0L else vm.followers
    val views = if (myUid.isBlank()) 0L else vm.videos.sumOf { it.views }
    val points = views / 1000L * 100L
    val okSubs = verscribers >= 500L
    val okViews = views >= 5000L
    val canApply = myUid.isNotBlank() && okSubs && okViews

    Column(Modifier.fillMaxSize().background(CvColors.Background)) {
        InfoHeader("Earnings", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // 1. Green card
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF14432A))
                    .border(1.dp, Color(0xFF1F7A45), RoundedCornerShape(20.dp)).padding(vertical = 26.dp, horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("💰", fontSize = 48.sp)
                Spacer(Modifier.height(12.dp))
                Text("Creator Earning Program", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Text(
                    "Coming Soon", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFF22C55E)).padding(horizontal = 18.dp, vertical = 8.dp)
                )
                Spacer(Modifier.height(16.dp))
                Text("55% Creator ko, 45% ClipVerse ko", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(4.dp))
                Text("Jo Ad se aayega wohi bantega", color = Color(0xFFBFE8CF), fontSize = 14.sp, textAlign = TextAlign.Center)
            }

            // 2. Eligibility
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CvColors.Surface)
                    .border(1.dp, CvColors.Outline, RoundedCornerShape(16.dp)).padding(18.dp)
            ) {
                Text("Eligibility", color = CvColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(12.dp))
                EligRow(okSubs, "500 Verscribers", if (myUid.isBlank()) null else "$verscribers / 500")
                Spacer(Modifier.height(10.dp))
                EligRow(okViews, "5000 Views", if (myUid.isBlank()) null else "$views / 5000")
                Spacer(Modifier.height(10.dp))
                EligRow(null, "Original Content", "checked by ClipVerse")
                Spacer(Modifier.height(16.dp))
                Text(
                    "Apply",
                    color = if (canApply) Color.Black else CvColors.TextSecondary,
                    fontWeight = FontWeight.Bold, fontSize = 16.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(if (canApply) Color(0xFF22C55E) else CvColors.SurfaceHigh)
                        .then(if (canApply) Modifier.clickable {
                            android.widget.Toast.makeText(ctx, "Thank you! We will contact you when the program starts.", android.widget.Toast.LENGTH_LONG).show()
                        } else Modifier)
                        .padding(vertical = 12.dp)
                )
                if (!canApply) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (myUid.isBlank()) "Log in to see your progress." else "Apply turns ON when you reach 500 Verscribers and 5000 Views.",
                        color = CvColors.TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // 3. Points
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CvColors.Surface)
                    .border(1.dp, CvColors.Outline, RoundedCornerShape(16.dp)).padding(18.dp)
            ) {
                Text("⭐ Points", color = CvColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(10.dp))
                Text("Abhi paise nahi, Points milenge", color = CvColors.TextPrimary, fontSize = 15.sp)
                Spacer(Modifier.height(8.dp))
                Text("1000 Views = 100 Points", color = Color(0xFF22C55E), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("Points ko baad me paise me badalenge", color = CvColors.TextSecondary, fontSize = 15.sp)
                if (myUid.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text("Your points: $points", color = CvColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            }

            Text(
                "Earnings will start when ClipVerse launches ads. We will inform every creator when the program begins.",
                color = CvColors.TextPrimary, fontSize = 15.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CvColors.Surface).padding(18.dp)
            )
            // 4. What you can do now (unchanged)
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CvColors.Surface)
                    .border(1.dp, CvColors.Outline, RoundedCornerShape(16.dp)).padding(18.dp)
            ) {
                Text("What you can do now", color = CvColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                listOf(
                    "Upload your videos and Shorts regularly",
                    "Share your ClipVerse profile and grow your Verscribers",
                    "Keep your content original"
                ).forEach {
                    Spacer(Modifier.height(12.dp))
                    Text(it, color = CvColors.TextSecondary, fontSize = 15.sp)
                }
            }
        }
    }
}

/** One eligibility line: done = true / false, or null = checked later by ClipVerse. */
@Composable
private fun EligRow(done: Boolean?, label: String, progress: String?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(if (done == true) "✅" else if (done == false) "⬜" else "🔎", fontSize = 18.sp)
        Spacer(Modifier.width(10.dp))
        Text(label, color = CvColors.TextPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (progress != null) Text(progress, color = CvColors.TextSecondary, fontSize = 13.sp)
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
            rows = snap.documents.map {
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
