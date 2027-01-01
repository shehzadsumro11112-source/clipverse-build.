package com.clipverse.app.feature.admin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.pay.BankDetails
import com.clipverse.app.core.pay.Banks
import com.clipverse.app.core.theme.CvColors
import com.clipverse.app.core.util.ViewApi
import com.clipverse.app.data.repository.CreatorApplication
import com.clipverse.app.feature.library.EarnGreen
import com.clipverse.app.feature.library.dollars
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Admin > Creator earnings: who applied, who is in, how much they get, and the switch that opens the withdrawals. While it is off, no creator
 * sees anything about bank details (and the database takes none).
 */
@Composable
internal fun CreatorEarnings() {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val repo = ServiceLocator.earnings
    var list by remember { mutableStateOf<List<CreatorApplication>?>(null) }; var open by remember { mutableStateOf(false) }; var bad by remember { mutableStateOf(false) }; var look by remember { mutableStateOf(0) }
    var askOpen by remember { mutableStateOf(false) }; var money by remember { mutableStateOf<CreatorApplication?>(null) }; var bankOf by remember { mutableStateOf<CreatorApplication?>(null) }
    var ready by remember { mutableStateOf(true) }
    var real by remember { mutableStateOf<Map<String, ViewApi.Creator>?>(null) }
    LaunchedEffect(Unit) { real = ViewApi.creators() }
    fun checked(uid: String): String { val c = (real ?: return "")[uid] ?: return "\nReal views: 0"; return "\nReal views: ${c.real}, for money: ${c.earn} (${c.earn / 1000L * 100L} points)" + if (c.odd > 0) "\nLook before you pay: ${c.odd} tries that look like cheating" else "" }
    LaunchedEffect(look) {
        try { list = repo.applications(); bad = false } catch (e: CancellationException) { throw e } catch (e: Exception) { bad = true }
        // refused = the database does not have the rules of version 5.8.0 yet
        ready = try { open = repo.open(); true } catch (e: CancellationException) { throw e } catch (e: Exception) { false }
    }
    fun act(f: suspend () -> Result<Unit>) { scope.launch { f().onSuccess { look++ }.onFailure { Toast.makeText(ctx, "Could not save. Check your internet and try again.", Toast.LENGTH_LONG).show() } } }

    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(14.dp)).background(CvColors.Surface).padding(14.dp)) {
        Text("Creator earnings", color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = ready) { if (open) act { repo.setOpen(false) } else askOpen = true }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Withdrawals", color = CvColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(if (!ready) "Not ready yet: first update the ClipVerse server, then open this page again" else if (open) "Open: approved creators can add their bank details" else "Closed: nobody sees anything about bank details", color = CvColors.TextSecondary, fontSize = 12.sp)
            }
            Switch(open, { if (it) askOpen = true else act { repo.setOpen(false) } }, enabled = ready, colors = SwitchDefaults.colors(checkedTrackColor = EarnGreen, checkedThumbColor = Color.White, uncheckedTrackColor = CvColors.SurfaceHigh, uncheckedThumbColor = CvColors.TextSecondary))
        }
        val l = list
        if (bad) Text("Could not load the creators.", color = Color(0xFFFFB74D), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        else if (l == null) Text("Loading...", color = CvColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        else {
            val wait = l.filter { it.status == "pending" }; val inside = l.filter { it.approved }
            Head("Waiting for you", wait.size); if (wait.isEmpty()) Small("Nobody is waiting.")
            wait.forEach { a ->
                Person(a, "${a.followers} followers, ${a.views} views" + checked(a.uid))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Approve", true) { act { repo.setStatus(a.uid, "approved") } }; Pill("Decline") { act { repo.setStatus(a.uid, "declined") } }
                    if (a.whatsapp.isNotBlank()) Pill("WhatsApp") { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${a.whatsapp.filter(Char::isDigit)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                }
            }
            Head("Approved creators", inside.size); if (inside.isEmpty()) Small("Nobody yet.")
            inside.forEach { a -> Person(a, "Gets ${dollars(a.money)}" + checked(a.uid)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill("Set money") { money = a }; Pill("Bank details") { bankOf = a } } }
        }
    }

    if (askOpen) AlertDialog(
        onDismissRequest = { askOpen = false }, containerColor = CvColors.Surface, title = { Text("Open withdrawals?", color = CvColors.TextPrimary) },
        text = { Text("Every approved creator then sees \"Withdraw\" in Earnings and can add bank details. Set their money first. You can close it again.", color = CvColors.TextSecondary) },
        confirmButton = { TextButton(onClick = { askOpen = false; act { repo.setOpen(true) } }) { Text("Open", color = EarnGreen, fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClick = { askOpen = false }) { Text("Cancel", color = CvColors.TextSecondary) } }
    )
    money?.let { a ->
        var t by remember(a) { mutableStateOf(if (a.money > 0) a.money.toString().removeSuffix(".0") else "") }; val n = if (t.isBlank()) 0.0 else t.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..1_000_000.0 }
        AlertDialog(
            onDismissRequest = { money = null }, containerColor = CvColors.Surface, title = { Text("Money for ${a.name.ifBlank { "this creator" }}", color = CvColors.TextPrimary) },
            text = {
                Column {
                    Text("In dollars. The creator sees it as \"Total money\". After you paid, write 0.", color = CvColors.TextSecondary, fontSize = 14.sp); Spacer(Modifier.height(10.dp))
                    OutlinedTextField(t, { t = it.take(10) }, singleLine = true, prefix = { Text("$ ", color = CvColors.TextSecondary) }, isError = n == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = CvColors.TextPrimary, unfocusedTextColor = CvColors.TextPrimary, errorTextColor = CvColors.TextPrimary, focusedBorderColor = EarnGreen, unfocusedBorderColor = CvColors.Outline, cursorColor = EarnGreen))
                }
            },
            confirmButton = { TextButton(onClick = { money = null; act { repo.setMoney(a.uid, n ?: 0.0) } }, enabled = n != null) { Text("Save", color = EarnGreen, fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClick = { money = null }) { Text("Cancel", color = CvColors.TextSecondary) } }
        )
    }
    bankOf?.let { a ->
        var b by remember(a) { mutableStateOf<BankDetails?>(null) }; var state by remember(a) { mutableStateOf("Loading...") }
        LaunchedEffect(a) { state = try { b = repo.bank(a.uid); if (b == null) "No bank details yet." else "" } catch (e: CancellationException) { throw e } catch (e: Exception) { "Could not load them." } }
        AlertDialog(
            onDismissRequest = { bankOf = null }, containerColor = CvColors.Surface, title = { Text(a.name.ifBlank { "Bank details" }, color = CvColors.TextPrimary) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (state.isNotEmpty()) Text(state, color = CvColors.TextSecondary, fontSize = 14.sp)
                    b?.let { d ->
                        Text("Gets ${dollars(a.money)}", color = EarnGreen, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        listOf("Country" to Banks.name(d.country), "Name" to d.name, "Bank" to d.bank, (Banks.fields(d.country, d.bank).firstOrNull { it.key == "code" }?.label ?: "Code") to d.code, (Banks.fields(d.country, d.bank).firstOrNull { it.key == "account" }?.label ?: "Account") to d.account, "SWIFT" to d.swift)
                            .filter { it.second.isNotBlank() }.forEach { (k, v) ->
                                Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(10.dp)).clickable { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(k, v)); Toast.makeText(ctx, "$k copied", Toast.LENGTH_SHORT).show() }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) { Text(k, color = CvColors.TextSecondary, fontSize = 12.sp); Text(v, color = CvColors.TextPrimary, fontSize = 15.sp) }; Text("Copy", color = EarnGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
                                }
                            }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { bankOf = null }) { Text("Close", color = CvColors.TextSecondary) } }
        )
    }
}

@Composable private fun Head(t: String, n: Int) = Text("$t ($n)", color = CvColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
@Composable private fun Small(t: String) = Text(t, color = CvColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(vertical = 4.dp))
@Composable private fun Person(a: CreatorApplication, sub: String) = Column(Modifier.padding(top = 10.dp, bottom = 6.dp)) { Text(a.name.ifBlank { "No name" }, color = CvColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold); Text(sub, color = CvColors.TextSecondary, fontSize = 12.sp) }
@Composable private fun Pill(t: String, main: Boolean = false, onClick: () -> Unit) = Text(t, color = if (main) Color.Black else CvColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(50)).background(if (main) EarnGreen else CvColors.SurfaceHigh).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp))
