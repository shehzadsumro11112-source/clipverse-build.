package com.clipverse.app.core.push

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.clipverse.app.MainActivity
import com.clipverse.app.R

/** The notification channels of the app, and helpers that show a notification. */
object PushChannel {
    /** messages, likes, comments, followers, friends */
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
        Note.entries.forEach { n ->
            if (nm.getNotificationChannel(n.channel) == null) nm.createNotificationChannel(NotificationChannel(n.channel, n.title, NotificationManager.IMPORTANCE_DEFAULT).apply { description = n.about })
        }
    }

    /** the phone lets ClipVerse show notifications */
    fun may(ctx: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    /** the server uses the same tag */
    private fun chatTag(uid: String) = "chat_$uid"
    /** the chat with this person is open: its notification goes away */
    fun clearChat(ctx: Context, uid: String) { runCatching { NotificationManagerCompat.from(ctx).cancel(chatTag(uid), 0) } }
    fun clear(ctx: Context, vararg n: Note) { runCatching { n.forEach { NotificationManagerCompat.from(ctx).cancel(it.key, 0) } } }

    private fun open(ctx: Context, videoId: String, more: Map<String, String>): PendingIntent {
        val open = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(PendingOpen.EXTRA_VID, videoId)
            more.forEach { (k, v) -> putExtra(k, v) }
        }
        return PendingIntent.getActivity(ctx, (videoId + more).hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun post(ctx: Context, tag: String?, n: Notification) {
        try {
            if (tag != null) NotificationManagerCompat.from(ctx).notify(tag, 0, n) else NotificationManagerCompat.from(ctx).notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), n)
        } catch (e: SecurityException) {
            // permission was removed in the meantime: nothing to show
        }
    }

    fun show(ctx: Context, title: String, body: String, videoId: String, more: Map<String, String> = emptyMap()) {
        if (!may(ctx)) return
        ensure(ctx)
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_clipverse)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(open(ctx, videoId, more))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        // the messages of one person: the newest takes the place of the last one
        post(ctx, more["chat"]?.let { chatTag(it) }, n)
    }

    /** News about a video, with its picture. The newest one with the same [tag] takes the place of the last one. */
    fun note(ctx: Context, kind: Note, title: String, body: String, videoId: String, picture: Bitmap?, silent: Boolean = false, tag: String = kind.key): Boolean {
        if (!may(ctx) || !Notes.on(ctx, kind)) return false
        ensure(ctx)
        val b = NotificationCompat.Builder(ctx, kind.channel)
            .setSmallIcon(R.drawable.ic_stat_clipverse).setColor(ContextCompat.getColor(ctx, R.color.cv_pink))
            .setContentTitle(title).setContentText(body)
            .setAutoCancel(true).setOnlyAlertOnce(true).setSilent(silent)
            .setContentIntent(open(ctx, videoId, mapOf("note" to kind.key)))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT).setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
        if (picture != null) b.setLargeIcon(square(picture)).setStyle(NotificationCompat.BigPictureStyle().bigPicture(picture).bigLargeIcon(null as Bitmap?).setSummaryText(body))
        else b.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        // whoever does not like these can stop them right here
        if (kind == Note.PICKS) b.addAction(0, "Turn these off", PendingIntent.getBroadcast(ctx, 7, Intent(ctx, NoteOff::class.java).putExtra("note", kind.key), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        post(ctx, tag, b.build()); return true
    }

    private fun square(b: Bitmap): Bitmap { val s = minOf(b.width, b.height); val c = Bitmap.createBitmap(b, (b.width - s) / 2, (b.height - s) / 2, s, s); return if (s > 256) Bitmap.createScaledBitmap(c, 256, 256, true) else c }
}
