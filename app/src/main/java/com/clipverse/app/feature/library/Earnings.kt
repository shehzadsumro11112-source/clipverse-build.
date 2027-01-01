package com.clipverse.app.feature.library

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.pay.BankDetails
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.ViewApi
import com.clipverse.app.data.repository.CreatorApplication
import com.clipverse.app.feature.profile.ProfileViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val EarnGreen = Color(0xFF22C55E)
internal fun dollars(n: Double): String = if (n == Math.floor(n)) "$" + String.format(Locale.US, "%,.0f", n) else "$" + String.format(Locale.US, "%,.2f", n)

/**
 * Earnings page: Creator Earning Program, eligibility, points. The bank details are not to be seen before an admin opens the withdrawals
 * (Admin > Creator earnings); then every approved creator finds "Withdraw" here.
 */
@Composable
fun EarningsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val me by ServiceLocator.auth.user.collectAsState()
    val vm: ProfileViewModel = viewModel(key = "earnings_stats")
    val myUid = me?.uid.orEmpty()
    LaunchedEffect(myUid) { if (myUid.isNotBlank()) vm.load(myUid) }
    val verscribers = if (myUid.isBlank()) 0L else vm.followers
    val views = if (myUid.isBlank()) 0L else vm.videos.sumOf { it.views }                       // all videos (for eligibility)

    // the application, whether withdrawals are open, and the own bank details
    var mine by remember(myUid) { mutableStateOf<CreatorApplication?>(null) }; var open by remember(myUid) { mutableStateOf(false) }; var bank by remember(myUid) { mutableStateOf<BankDetails?>(null) }
    var showForm by remember { mutableStateOf(false) }; var showBank by remember { mutableStateOf(false) }; var askRemove by remember { mutableStateOf(false) }
    LaunchedEffect(myUid) {
        if (myUid.isBlank()) return@LaunchedEffect
        try { mine = ServiceLocator.earnings.mine(myUid); if (mine?.approved == true && ServiceLocator.earnings.open()) { bank = ServiceLocator.earnings.bank(myUid); open = true } }
        catch (e: CancellationException) { throw e } catch (e: Exception) { /* no internet: the page shows what it knows */ }
    }
    // the real views come from the server: nobody can make them himself
    var checked by remember(myUid) { mutableStateOf<ViewApi.Mine?>(null) }
    LaunchedEffect(myUid) { if (myUid.isNotBlank()) checked = ViewApi.mine() }
    val approved = mine?.approved == true; val applied = mine != null
    val earnViews = if (!approved) 0L else checked?.earn ?: 0L   // real views while approved, on videos with Monetization ON
    val points = earnViews / 1000L * 100L
    val okSubs = verscribers >= 500L; val okViews = views >= 5000L
    val canApply = myUid.isNotBlank() && okSubs && okViews && !applied

    val todayViews = checked?.today ?: 0L

    if (showBank) { BankForm(bank, onBack = { showBank = false }, onSaved = { bank = it; showBank = false }, save = { ServiceLocator.earnings.saveBank(myUid, it) }); return }
    if (showForm) ApplyFormDialog(onClose = { showForm = false }) { name, whatsapp ->
        val a = CreatorApplication(myUid, name, whatsapp, "pending", verscribers, views)
        ServiceLocator.earnings.apply(a).onSuccess { mine = a; showForm = false; Toast.makeText(ctx, "Application sent. We will contact you on WhatsApp.", Toast.LENGTH_LONG).show() }.isSuccess
    }
    if (askRemove) AlertDialog(
        onDismissRequest = { askRemove = false }, containerColor = CvColors.Surface,
        title = { Text("Remove your bank details?", color = CvColors.TextPrimary) }, text = { Text("Without them we cannot send you money. You can add them again.", color = CvColors.TextSecondary) },
        confirmButton = { TextButton(onClick = { askRemove = false; scope.launch { ServiceLocator.earnings.removeBank(myUid).onSuccess { bank = null }.onFailure { Toast.makeText(ctx, "Could not remove them. Check your internet and try again.", Toast.LENGTH_LONG).show() } } }) { Text("Remove", color = CvColors.Pink) } },
        dismissButton = { TextButton(onClick = { askRemove = false }) { Text("Cancel", color = CvColors.TextSecondary) } }
    )

    Column(Modifier.fillMaxSize().background(CvColors.Background)) {
        InfoHeader("Earnings", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // 1. Green card
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF14432A)).border(1.dp, Color(0xFF1F7A45), RoundedCornerShape(20.dp)).padding(vertical = 26.dp, horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("💰", fontSize = 48.sp); Spacer(Modifier.height(12.dp))
                Text("Creator Earning Program", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center); Spacer(Modifier.height(12.dp))
                Text(if (open) "Withdrawals are open" else "Coming Soon", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(EarnGreen).padding(horizontal = 18.dp, vertical = 8.dp))
                Spacer(Modifier.height(16.dp))
                Text("55% to the creator, 45% to ClipVerse", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center); Spacer(Modifier.height(4.dp))
                Text("Only the money that ads bring in is shared", color = Color(0xFFBFE8CF), fontSize = 14.sp, textAlign = TextAlign.Center)
            }

            // 2. numbers: today's views, points, money
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                EarnStat("Real views today", todayViews.toString(), Modifier.weight(1f)); EarnStat("Total Points", points.toString(), Modifier.weight(1f)); EarnStat("Total money", dollars(mine?.money ?: 0.0), Modifier.weight(1f))
            }
            if (!open) Text(
                if (approved) "The earning program has not started yet. Points come only from real views on videos with Monetization ON."
                else "Monetization is locked. Points start when you reach 500 Verscribers and 5000 Views, apply, and ClipVerse approves you. The earning program has not started yet.",
                color = CvColors.TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )

            // 3. only while withdrawals are open, only for approved creators: where the money goes
            if (open) EarnCard("💳 Withdraw") {
                val b = bank
                if (b == null) {
                    Text("Add your bank details, and ClipVerse sends your money there. You can choose any country.", color = CvColors.TextSecondary, fontSize = 14.sp); Spacer(Modifier.height(14.dp))
                    EarnButton("Add bank details") { showBank = true }
                } else {
                    Text("Your money goes to", color = CvColors.TextSecondary, fontSize = 13.sp); Text(b.short, color = CvColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text(b.name, color = CvColors.TextSecondary, fontSize = 14.sp); Spacer(Modifier.height(14.dp))
                    EarnButton("Change bank details") { showBank = true }
                    Text("Remove them", color = CvColors.TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(24.dp)).clickable { askRemove = true }.padding(vertical = 10.dp))
                }
            }

            // 4. Eligibility
            if (!approved) EarnCard("Eligibility") {
                EligRow(okSubs, "500 Verscribers", if (myUid.isBlank()) null else "$verscribers / 500"); Spacer(Modifier.height(10.dp))
                EligRow(okViews, "5000 Views", if (myUid.isBlank()) null else "$views / 5000"); Spacer(Modifier.height(10.dp))
                EligRow(null, "Original Content", "checked by ClipVerse"); Spacer(Modifier.height(16.dp))
                EarnButton(if (mine?.status == "declined") "Not accepted this time" else if (applied) "Applied ✅ (waiting for approval)" else "Apply", canApply) { showForm = true }
                if (!canApply && !applied) Text(
                    if (myUid.isBlank()) "Log in to see your progress." else "Apply turns ON when you reach 500 Verscribers and 5000 Views.",
                    color = CvColors.TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
            } else EarnCard("Approved ✅") { Text("You are part of the Creator Earning Program.", color = CvColors.TextSecondary, fontSize = 15.sp) }

            // 5. Points
            EarnCard("⭐ Points") {
                if (!open) { Text("No money yet: you get Points", color = CvColors.TextPrimary, fontSize = 15.sp); Spacer(Modifier.height(8.dp)) }
                Text("1000 Real Views = 100 Points", color = EarnGreen, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                checked?.let { Spacer(Modifier.height(8.dp)); Text("Your real views: ${it.real}", color = CvColors.TextPrimary, fontSize = 15.sp) }
                Spacer(Modifier.height(8.dp)); Text("A real view: somebody with a Google login watches for 3 seconds or more. Each person counts once for each video. Your own views do not count.", color = CvColors.TextSecondary, fontSize = 14.sp)
                if (!open) { Spacer(Modifier.height(8.dp)); Text("Points will be changed into money later", color = CvColors.TextSecondary, fontSize = 15.sp) }
            }
            if (!open) Text(
                "We will tell every creator when the earning program begins.", color = CvColors.TextPrimary, fontSize = 15.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CvColors.Surface).padding(18.dp)
            )
            // 6. What you can do now
            EarnCard("What you can do now") {
                listOf("Upload your videos and Shorts regularly", "Share your ClipVerse profile and grow your Verscribers", "Keep your content original").forEachIndexed { i, t -> if (i > 0) Spacer(Modifier.height(12.dp)); Text(t, color = CvColors.TextSecondary, fontSize = 15.sp) }
            }
        }
    }
}

@Composable
private fun EarnCard(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CvColors.Surface).border(1.dp, CvColors.Outline, RoundedCornerShape(16.dp)).padding(18.dp)) {
        Text(title, color = CvColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp); Spacer(Modifier.height(12.dp)); content()
    }
}

@Composable
internal fun EarnButton(text: String, on: Boolean = true, onClick: () -> Unit) = Text(
    text, color = if (on) Color.Black else CvColors.TextSecondary, fontWeight = FontWeight.Bold, fontSize = 16.sp, textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(if (on) EarnGreen else CvColors.SurfaceHigh).then(if (on) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 12.dp)
)

@Composable
private fun EarnStat(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(CvColors.Surface).border(1.dp, CvColors.Outline, RoundedCornerShape(14.dp)).padding(vertical = 14.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = EarnGreen, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1); Spacer(Modifier.height(4.dp)); Text(label, color = CvColors.TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

/** One eligibility line: done = true / false, or null = checked later by ClipVerse. */
@Composable
private fun EligRow(done: Boolean?, label: String, progress: String?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(if (done == true) "✅" else if (done == false) "⬜" else "🔎", fontSize = 18.sp); Spacer(Modifier.width(10.dp))
        Text(label, color = CvColors.TextPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f)); if (progress != null) Text(progress, color = CvColors.TextSecondary, fontSize = 13.sp)
    }
}

/** the numbers of a WhatsApp number with its country code, or null when it cannot be one */
internal fun whatsappNumber(t: String): String? = t.filter { it.isDigit() }.removePrefix("00").takeIf { it.length in 8..15 }

/** Apply: only a name, a WhatsApp number and "my videos are my own". Bank details are asked for when money can be withdrawn, not before. */
@Composable
internal fun ApplyFormDialog(onClose: () -> Unit, send: suspend (name: String, whatsapp: String) -> Boolean) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }; var whatsapp by remember { mutableStateOf("") }; var own by remember { mutableStateOf(false) }; var sending by remember { mutableStateOf(false) }; var bad by remember { mutableStateOf(false) }
    val valid = name.trim().length >= 3 && whatsappNumber(whatsapp) != null && own
    AlertDialog(
        onDismissRequest = { if (!sending) onClose() }, containerColor = CvColors.Surface,
        title = { Text("Creator Program - Apply", color = CvColors.TextPrimary) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EarnField("Name", name, { name = it.take(40) }, KeyboardType.Text); EarnField("WhatsApp number", whatsapp, { whatsapp = it.take(20) }, KeyboardType.Phone, note = "With your country code, like +92 or +44")
                Row(Modifier.fillMaxWidth().clickable { own = !own }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = own, onCheckedChange = { own = it }); Text("My videos are my own", color = CvColors.TextPrimary, fontSize = 15.sp) }
                Text("We ask for your bank details later, when you can withdraw money.", color = CvColors.TextSecondary, fontSize = 12.sp)
                if (bad) Text("Could not send. Check your internet and try again.", color = Color(0xFFFF6B6B), fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton(onClick = { sending = true; bad = false; scope.launch { bad = !send(name.trim(), whatsappNumber(whatsapp).orEmpty()); sending = false } }, enabled = valid && !sending) { Text(if (sending) "Sending..." else "Apply", color = if (valid && !sending) EarnGreen else CvColors.TextSecondary, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onClose, enabled = !sending) { Text("Cancel", color = CvColors.TextSecondary) } }
    )
}

@Composable
internal fun EarnField(label: String, value: String, onChange: (String) -> Unit, type: KeyboardType, note: String? = null, bad: String? = null, caps: Boolean = false) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, label = { Text(label) }, isError = bad != null,
        supportingText = (bad ?: note)?.let { t -> { Text(t, fontSize = 12.sp, color = if (bad != null) Color(0xFFFF6B6B) else CvColors.TextSecondary) } },
        keyboardOptions = KeyboardOptions(keyboardType = type, capitalization = if (caps) androidx.compose.ui.text.input.KeyboardCapitalization.Characters else androidx.compose.ui.text.input.KeyboardCapitalization.None, autoCorrectEnabled = false),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = CvColors.TextPrimary, unfocusedTextColor = CvColors.TextPrimary, errorTextColor = CvColors.TextPrimary, focusedBorderColor = EarnGreen, unfocusedBorderColor = CvColors.Outline, errorBorderColor = Color(0xFFFF6B6B),
            focusedLabelColor = EarnGreen, unfocusedLabelColor = CvColors.TextSecondary, errorLabelColor = Color(0xFFFF6B6B), cursorColor = EarnGreen
        ),
        modifier = Modifier.fillMaxWidth()
    )
}
