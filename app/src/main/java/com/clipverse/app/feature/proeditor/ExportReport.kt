package com.clipverse.app.feature.proeditor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One try of the export ladder (so nothing is hidden: every failed try is listed with its reason). */
data class ExportAttempt(val label: String, val ok: Boolean, val detail: String)

/**
 * Version 22.1: what really happened in the last export. It is shown in the app after EVERY export,
 * so a layer can never be dropped without the person knowing (and without needing a laptop / logcat).
 * mode: FULL | FALLBACK | PARTIAL | NO_OVERLAY | MAIN_ONLY | FAILED
 */
data class ExportReport(
    val mode: String,
    val ok: Boolean,
    val headline: String,
    val expected: Int,
    val kept: Int,
    val attempts: List<ExportAttempt>,
    val probe: List<String>
) {
    fun asText(): String = buildString {
        append("ClipVerse build ${com.clipverse.app.BuildConfig.VERSION_NAME} (${com.clipverse.app.BuildConfig.VERSION_CODE})\n")
        append("Export mode: ").append(mode).append('\n')
        append(headline).append('\n')
        append("Overlay layers in the file: ").append(kept).append(" of ").append(expected).append('\n')
        attempts.forEachIndexed { i, a ->
            append(i + 1).append(". ").append(a.label).append(if (a.ok) " - OK" else " - FAILED").append(": ").append(a.detail).append('\n')
        }
        probe.forEach { append(it).append('\n') }
    }
}

/** Counters filled while exporting and read afterwards: they prove which parts of the pipeline really ran. */
object ExportProbe {
    val fxFrames = java.util.concurrent.atomic.AtomicInteger(0)
    fun reset() { fxFrames.set(0) }
}

/** Shown after every export. Red when something is missing; has Copy and a "Re-export (software)" button. */
@Composable
fun ExportReportDialog(report: ExportReport, onRetrySoftware: () -> Unit, onContinue: () -> Unit) {
    val ctx = LocalContext.current
    val head = if (report.ok) Color(0xFF3DDC84) else Color(0xFFFF4D4F)
    AlertDialog(
        onDismissRequest = onContinue,
        confirmButton = { TextButton(onClick = onContinue) { Text("OK") } },
        title = { Text("Export mode: ${report.mode}", color = head, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    Text(report.headline, fontSize = 14.sp, color = head)
                    Text(
                        "Layers in the file: ${report.kept} of ${report.expected}\n" +
                            report.attempts.mapIndexed { i, a -> "${i + 1}. ${a.label} - ${if (a.ok) "OK" else "FAILED"}: ${a.detail}" }.joinToString("\n") +
                            (if (report.probe.isEmpty()) "" else "\n" + report.probe.joinToString("\n")),
                        fontSize = 11.sp, fontFamily = FontFamily.Monospace
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("ClipVerse export report", report.asText()))
                        android.widget.Toast.makeText(ctx, "Report copied", android.widget.Toast.LENGTH_SHORT).show()
                    }) { Text("Copy report") }
                    if (report.expected > 0) TextButton(onClick = onRetrySoftware) { Text("Re-export (software)") }
                }
            }
        }
    )
}
