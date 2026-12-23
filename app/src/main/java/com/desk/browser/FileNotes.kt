package com.desk.browser

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Chrome-style download notification for ordinary files: progress while it downloads,
 * then "Download complete" (tap opens the file). Nothing is shown over the page for long.
 */
object FileNotes {
    private const val CHANNEL = "file_downloads"

    private fun allowed(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun channel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
            }
        }
    }

    private fun downloadsScreen(ctx: Context): PendingIntent {
        val i = Intent(ctx, LibraryActivity::class.java)
            .putExtra(LibraryActivity.EXTRA_MODE, LibraryActivity.MODE_DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(ctx, 7, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** pct < 0: size unknown (moving bar) */
    @Suppress("MissingPermission")
    fun progress(ctx: Context, id: Int, name: String, pct: Int) {
        if (!allowed(ctx)) return
        channel(ctx)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(name)
            .setContentText(if (pct >= 0) "$pct%" else "Downloading…")
            .setProgress(100, pct.coerceAtLeast(0), pct < 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(downloadsScreen(ctx))
            .build()
        try { NotificationManagerCompat.from(ctx).notify(id, n) } catch (_: Exception) { }
    }

    @Suppress("MissingPermission")
    fun done(ctx: Context, id: Int, name: String, open: Intent?) {
        if (!allowed(ctx)) return
        channel(ctx)
        val tap = if (open != null) PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        else downloadsScreen(ctx)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(name)
            .setContentText("Download complete")
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(id, n) } catch (_: Exception) { }
    }

    fun cancel(ctx: Context, id: Int) {
        try { NotificationManagerCompat.from(ctx).cancel(id) } catch (_: Exception) { }
    }

    /** opens a saved file with the phone's app for it (content:// from Downloads) */
    fun openIntent(saved: String, mime: String): Intent? {
        if (!saved.startsWith("content://")) return null
        return Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(saved), mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
