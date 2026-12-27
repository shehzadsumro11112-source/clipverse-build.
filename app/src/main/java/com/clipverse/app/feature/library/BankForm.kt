package com.clipverse.app.feature.library

import android.content.Context
import android.telephony.TelephonyManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import com.clipverse.app.core.pay.BankDetails
import com.clipverse.app.core.pay.Banks
import com.clipverse.app.core.theme.CvColors
import kotlinx.coroutines.launch
import java.util.Locale

/** the country of the SIM card, else of the phone's language */
private fun here(c: Context): String {
    val t = c.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    return listOf(runCatching { t?.simCountryIso }.getOrNull(), runCatching { t?.networkCountryIso }.getOrNull(), Locale.getDefault().country).firstOrNull { !it.isNullOrBlank() && it.uppercase(Locale.US) in Banks.countries }?.uppercase(Locale.US) ?: "PK"
}

/** Where the money goes: country, name, bank and the numbers that this country uses. Nothing here can take money out of an account. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BankForm(now: BankDetails?, onBack: () -> Unit, onSaved: (BankDetails) -> Unit, save: suspend (BankDetails) -> Result<Unit>) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var country by remember { mutableStateOf(now?.country ?: here(ctx)) }; var name by remember { mutableStateOf(now?.name.orEmpty()) }; var bank by remember { mutableStateOf(now?.bank.orEmpty()) }
    val typed = remember { mutableStateMapOf("account" to now?.account.orEmpty(), "code" to now?.code.orEmpty(), "swift" to now?.swift.orEmpty()) }
    var choose by remember { mutableStateOf(false) }; var tried by remember { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }; var failed by remember { mutableStateOf(false) }
    val fields = remember(country, bank) { Banks.fields(country, bank) }
    fun value(k: String) = if (fields.any { it.key == k }) Banks.clean(typed[k].orEmpty()) else ""
    val details = BankDetails(country, name.trim().replace(Regex("\\s+"), " "), bank.trim().replace(Regex("\\s+"), " "), value("account"), value("code"), value("swift")); val wrong = if (tried) Banks.problems(details) else emptyMap()

    if (choose) { CountryList(country, onBack = { choose = false }) { c -> if (c != country) { country = c; bank = ""; typed["account"] = ""; typed["code"] = ""; typed["swift"] = ""; tried = false }; choose = false }; return }
    BackHandler { if (!busy) onBack() }
    Column(Modifier.fillMaxSize().background(CvColors.Background).imePadding()) {
        InfoHeader("Bank details") { if (!busy) onBack() }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("ClipVerse sends your money to this account. You can choose any country; if we cannot send money there, we will write to you.", color = CvColors.TextSecondary, fontSize = 14.sp)
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(12.dp)).background(CvColors.Surface).border(1.dp, CvColors.Outline, RoundedCornerShape(12.dp)).clickable { choose = true }.padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(Banks.flag(country), fontSize = 24.sp); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { Text("Country of the bank", color = CvColors.TextSecondary, fontSize = 12.sp); Text(Banks.name(country), color = CvColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                Text("Change", color = EarnGreen, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            EarnField("Name on the account", name, { name = it.take(70) }, KeyboardType.Text, "Exactly as your bank writes it", wrong["name"])
            EarnField("Bank", bank, { bank = it.take(60) }, KeyboardType.Text, if (Banks.banks(country).isEmpty()) "The name of your bank" else "Tap your bank or write its name", wrong["bank"])
            val known = Banks.banks(country)
            if (known.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                known.forEach { b -> val on = b == bank; Text(b, color = if (on) Color.Black else CvColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) EarnGreen else CvColors.SurfaceHigh).clickable { bank = b }.padding(horizontal = 14.dp, vertical = 8.dp)) }
            }
            fields.forEach { f ->
                EarnField(f.label, typed[f.key].orEmpty(), { typed[f.key] = it.take(f.max + 12) }, if (f.digits) KeyboardType.Number else KeyboardType.Ascii, f.hint, wrong[f.key], caps = !f.digits)
            }
            Text("🔒 Only you and the ClipVerse team can see this. ClipVerse never asks for a card number, a PIN, a password or a code from your bank.", color = CvColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CvColors.Surface).padding(14.dp))
            if (failed) Text("Could not save. Check your internet and try again.", color = Color(0xFFFF6B6B), fontSize = 14.sp)
            if (tried && wrong.isNotEmpty()) Text("Please look at the red lines.", color = Color(0xFFFF6B6B), fontSize = 14.sp)
            EarnButton(if (busy) "Saving..." else "Save", !busy) {
                tried = true; failed = false
                if (Banks.problems(details).isEmpty()) { busy = true; scope.launch { val ok = save(details).isSuccess; busy = false; if (ok) onSaved(details) else failed = true } }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun CountryList(now: String, onBack: () -> Unit, onPick: (String) -> Unit) {
    var words by remember { mutableStateOf("") }; val list = remember(words) { Banks.find(words) }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(CvColors.Background).imePadding()) {
        InfoHeader("Country of the bank", onBack)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { EarnField("Search", words, { words = it.take(40) }, KeyboardType.Text) }
        LazyColumn(Modifier.weight(1f)) {
            items(list, key = { it }) { c ->
                Row(Modifier.fillMaxWidth().clickable { onPick(c) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(Banks.flag(c), fontSize = 22.sp); Spacer(Modifier.width(14.dp)); Text(Banks.name(c), color = if (c == now) EarnGreen else CvColors.TextPrimary, fontSize = 16.sp, fontWeight = if (c == now) FontWeight.Bold else FontWeight.Normal)
                }
            }
            if (list.isEmpty()) item { Text("No country with this name", color = CvColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(20.dp)) }
        }
    }
}
