package com.clipverse.app.core.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.clipverse.app.MainActivity
import com.clipverse.app.R

/** The one notification channel of the app, and a helper that shows a notification while the app is open. */
object PushChannel {
    const val CHANNEL_ID = "clipverse_general"

    fun ensure(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Messages, likes, comments, followers and friends", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Tells you when someone writes to you, likes, comments or follows you, or catches what you threw."
                }
            )
        }
    }

    /** the server uses the same tag */
    private fun chatTag(uid: String) = "chat_$uid"
    /** the chat with this person is open: its notification goes away */
    fun clearChat(ctx: Context, uid: String) { runCatching { NotificationManagerCompat.from(ctx).cancel(chatTag(uid), 0) } }

    fun show(ctx: Context, title: String, body: String, videoId: String, more: Map<String, String> = emptyMap()) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensure(ctx)
        val open = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(PendingOpen.EXTRA_VID, videoId)
            more.forEach { (k, v) -> putExtra(k, v) }
        }
        val pi = PendingIntent.getActivity(
            ctx, (videoId + more).hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_clipverse)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            val from = more["chat"]
            // the messages of one person: the newest takes the place of the last one
            if (from != null) NotificationManagerCompat.from(ctx).notify(chatTag(from), 0, n)
            else NotificationManagerCompat.from(ctx).notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), n)
        } catch (e: SecurityException) {
            // permission was removed in the meantime: nothing to show
        }
    }
}
