package com.clipverse.app.core.util

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Diagnostic only. When the app closed by itself last time, the next start shows a report with a Copy button:
 *  - a Java crash (stack trace, written by our own handler),
 *  - what ANDROID says about why the app ended (Android 11+): native crash (in the video decoder / GPU), ANR, out of memory ...,
 *    with the readable parts of the native crash record (library + function names) when Android gives it,
 *  - the last editor steps (breadcrumbs: player made, effects set, player errors, memory) written just before,
 *  - the end of the app's own system log.
 * Nothing is sent anywhere; the user copies it and sends it to the developer.
 */
object CrashReport {
    private const val FILE = "last_crash.txt"
    private const val CRUMBS = "breadcrumbs.txt"
    private const val CRUMBS_OLD = "breadcrumbs_prev.txt"
    private const val PREFS = "crash_report"
    @Volatile private var appCtx: Context? = null
    private val lock = Any()
    private var crumbCount = 0

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        appCtx = app
        // the breadcrumbs of the LAST run are kept aside for the report, a fresh file starts now
        runCatching {
            val cur = File(app.filesDir, CRUMBS)
            if (cur.exists()) cur.renameTo(File(app.filesDir, CRUMBS_OLD).also { it.delete() })
        }
        crumb("app start: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) ${Build.MANUFACTURER} ${Build.MODEL}")
        val file = File(app.filesDir, FILE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            if (onlyLate(t.name, e)) { crumb("late clean-up: ${e.message?.take(120)}"); return@setDefaultUncaughtExceptionHandler }
            try {
                file.writeText("Thread: ${t.name}\n" + android.util.Log.getStackTraceString(e).take(8000))
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(t, e)
        }
    }

    /**
     * Android's own clean-up waited more than 10 seconds for a busy part of the phone (nearly always its media service: a weak phone that decodes several
     * videos). Nothing in the app is broken, only Android's watchdog would close it now. The app goes on instead.
     */
    internal fun onlyLate(thread: String, e: Throwable) = thread == "FinalizerWatchdogDaemon" && e is java.util.concurrent.TimeoutException

    /** One short line about what the editor just did. Written to the file at once (a native crash leaves no time later). */
    fun crumb(msg: String) {
        val ctx = appCtx ?: return
        try {
            synchronized(lock) {
                val f = File(ctx.filesDir, CRUMBS)
                val rt = Runtime.getRuntime()
                val javaMb = (rt.totalMemory() - rt.freeMemory()) / 1_048_576
                val nativeMb = android.os.Debug.getNativeHeapAllocatedSize() / 1_048_576
                val line = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date()) + " [java ${javaMb}MB native ${nativeMb}MB] " + msg.take(300) + "\n"
                f.appendText(line)
                // keep the file small: when it grows past ~400 lines keep the last 250
                if (++crumbCount % 100 == 0) {
                    val lines = f.readLines()
                    if (lines.size > 400) f.writeText(lines.takeLast(250).joinToString("\n", postfix = "\n"))
                }
            }
        } catch (_: Throwable) {
        }
    }

    /** The last [n] editor steps of this run (for the "Play report" on a long press of Play). */
    fun recentCrumbs(n: Int): String {
        val ctx = appCtx ?: return ""
        return runCatching { synchronized(lock) { File(ctx.filesDir, CRUMBS).readLines().takeLast(n).joinToString("\n") } }.getOrDefault("")
    }

    private fun reasonName(r: Int): String = when (r) {
        ApplicationExitInfo.REASON_CRASH -> "CRASH (Java)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE (decoder / GPU / native code)"
        ApplicationExitInfo.REASON_ANR -> "ANR (app froze)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY (phone ran out of memory)"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED (killed by a signal)"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        else -> "reason $r"
    }

    /** Readable text runs out of a binary native crash record (tombstone): library names, function names, the signal ... */
    private fun readableParts(bytes: ByteArray, max: Int): String {
        val out = StringBuilder()
        val cur = StringBuilder()
        val seen = HashSet<String>()
        fun flush() {
            val s = cur.toString().trim()
            if (s.length >= 5 && seen.add(s)) out.append(s).append('\n')
            cur.setLength(0)
        }
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 32..126) cur.append(c.toChar()) else flush()
            if (out.length > max) break
        }
        flush()
        return out.toString().take(max)
    }

    /** What Android says about why the app process ended, since the last report (Android 11+). */
    private fun exitInfoText(activity: Activity): Pair<String, Boolean> {
        if (Build.VERSION.SDK_INT < 30) return "" to false
        return try {
            val am = activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val lastSeen = prefs.getLong("last_exit_ts", 0L)
            val list = am.getHistoricalProcessExitReasons(activity.packageName, 0, 5).filter { it.timestamp > lastSeen }
            if (list.isNotEmpty()) prefs.edit().putLong("last_exit_ts", list.maxOf { it.timestamp }).apply()
            val bad = setOf(
                ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR,
                ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
                ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE
            )
            var crashed = false
            val sb = StringBuilder()
            for (e in list) {
                if (e.reason !in bad) continue
                crashed = true
                sb.append("== ").append(reasonName(e.reason))
                    .append(" at ").append(SimpleDateFormat("dd MMM HH:mm:ss", Locale.US).format(Date(e.timestamp))).append('\n')
                sb.append("status/signal=").append(e.status).append("  importance=").append(e.importance)
                    .append("  memory pss=").append(e.pss / 1024).append("MB rss=").append(e.rss / 1024).append("MB\n")
                e.description?.let { sb.append("description: ").append(it).append('\n') }
                val trace = runCatching { e.traceInputStream?.use { it.readBytes() } }.getOrNull()
                if (trace != null && trace.isNotEmpty()) {
                    if (e.reason == ApplicationExitInfo.REASON_ANR) sb.append("ANR trace:\n").append(String(trace).take(5000)).append('\n')
                    else sb.append("native crash record (readable parts):\n").append(readableParts(trace, 6000)).append('\n')
                }
            }
            sb.toString() to crashed
        } catch (t: Throwable) {
            "exit info not available: ${t.message}" to false
        }
    }

    private fun ownLogTail(): String = try {
        val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "300", "-v", "time"))
        val txt = p.inputStream.bufferedReader().use { it.readText() }
        txt.lines().filter { l ->
            l.contains(" E ") || l.contains(" F ") || l.contains("E/") || l.contains("F/") || l.contains("W/MediaCodec") ||
                l.contains("ExoPlayer", true) || l.contains("crash", true) || l.contains("signal", true)
        }.takeLast(80).joinToString("\n")
    } catch (_: Throwable) { "" }

    fun showIfAny(activity: Activity) {
        try {
            val javaFile = File(activity.filesDir, FILE)
            val javaText = if (javaFile.exists()) javaFile.readText().also { javaFile.delete() } else ""
            val (exitText, nativeCrash) = exitInfoText(activity)
            if (javaText.isEmpty() && !nativeCrash) return
            val crumbs = runCatching { File(activity.filesDir, CRUMBS_OLD).readLines().takeLast(60).joinToString("\n") }.getOrDefault("")
            val text = buildString {
                append("ClipVerse ").append(runCatching { activity.packageManager.getPackageInfo(activity.packageName, 0).versionName }.getOrNull() ?: "").append('\n')
                append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(", Android ").append(Build.VERSION.RELEASE).append("\n\n")
                if (exitText.isNotBlank()) append("WHY THE APP ENDED (Android):\n").append(exitText).append('\n')
                if (javaText.isNotBlank()) append("JAVA CRASH:\n").append(javaText).append("\n\n")
                if (crumbs.isNotBlank()) append("LAST EDITOR STEPS:\n").append(crumbs).append("\n\n")
                val log = ownLogTail()
                if (log.isNotBlank()) append("APP LOG (errors):\n").append(log)
            }.take(20000)
            val box = android.widget.TextView(activity).apply {
                this.text = text
                textSize = 10f
                setTextIsSelectable(true)
                setPadding(32, 16, 32, 16)
            }
            val scroll = android.widget.ScrollView(activity).apply { addView(box) }
            AlertDialog.Builder(activity)
                .setTitle("ClipVerse crashed last time")
                .setView(scroll)
                .setPositiveButton("Copy") { _, _ ->
                    val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("crash", text))
                    Toast.makeText(activity, "Copied - paste it in the chat", Toast.LENGTH_LONG).show()
                }
                .setNegativeButton("Close", null)
                .show()
        } catch (_: Throwable) {
        }
    }
}
