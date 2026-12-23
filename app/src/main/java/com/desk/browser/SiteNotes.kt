package com.desk.browser

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate
import org.mozilla.geckoview.WebRequest

/**
 * Notifications of websites that were allowed to send them (a chat page, mail …), while the browser is running.
 * A tap opens the site's tab.
 */
class SiteNotes(private val c: Context) : WebNotificationDelegate {
    companion object {
        const val CHANNEL = "websites"
        const val EXTRA = "site_note"
        private const val ID = 31
    }

    private val ui = Handler(Looper.getMainLooper())

    override fun onShowNotification(n: WebNotification) {
        if (!Notes.allowed(c)) {
            n.dismiss()
            return
        }
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = c.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Websites", NotificationManager.IMPORTANCE_DEFAULT))
            }
        }
        post(n, null)
        val picture = n.imageUrl?.takeIf { it.startsWith("http") } ?: return
        Thread {
            val bmp: Bitmap? = try {
                val flags = if (n.privateBrowsing) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else GeckoWebExecutor.FETCH_FLAGS_NONE
                GeckoWebExecutor(Engine.get(c)).fetch(WebRequest.Builder(picture).build(), flags).poll(10_000)
                    ?.body?.use { BitmapFactory.decodeStream(it) }
            } catch (e: Throwable) {
                null
            }
            if (bmp != null) ui.post { post(n, bmp) }
        }.start()
    }

    private fun post(n: WebNotification, picture: Bitmap?) {
        val open = Intent(c, MainActivity::class.java).putExtra(EXTRA, n)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val tap = PendingIntent.getActivity(c, n.tag.hashCode(), open, flags)
        val site = Uri.parse(n.source ?: "").host ?: n.origin ?: ""
        val b = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_public)
            .setContentTitle(n.title ?: site)
            .setContentText(n.text ?: "")
            .setSubText(site)
            .setStyle(NotificationCompat.BigTextStyle().bigText(n.text ?: ""))
            .setOnlyAlertOnce(picture != null)
            .setSilent(n.silent)
            .setAutoCancel(true)
            .setContentIntent(tap)
        if (picture != null) b.setLargeIcon(picture)
        try {
            NotificationManagerCompat.from(c).notify(n.tag, ID, b.build())
            if (picture == null) n.show()
        } catch (_: SecurityException) {
        }
    }

    override fun onCloseNotification(n: WebNotification) {
        NotificationManagerCompat.from(c).cancel(n.tag, ID)
    }
}
