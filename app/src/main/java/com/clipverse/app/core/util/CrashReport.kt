package com.clipverse.app.core.util

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import java.io.File

/**
 * Diagnostic only: if the app crashes, the error text is saved and shown the next time the app opens,
 * with a Copy button, so it can be sent to the developer. Does nothing when there is no crash.
 */
object CrashReport {
    private const val FILE = "last_crash.txt"

    fun install(ctx: Context) {
        val file = File(ctx.applicationContext.filesDir, FILE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                file.writeText("Thread: ${t.name}\n" + android.util.Log.getStackTraceString(e).take(6000))
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(t, e)
        }
    }

    fun showIfAny(activity: Activity) {
        try {
            val file = File(activity.filesDir, FILE)
            if (!file.exists()) return
            val text = file.readText()
            file.delete()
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
                    Toast.makeText(activity, "Copied", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Close", null)
                .show()
        } catch (_: Throwable) {
        }
    }
}
