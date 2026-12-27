package com.clipverse.app.core.push

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import java.util.Calendar
import java.util.TimeZone

/** The news that can be switched off one by one (Settings > Notifications). Messages, likes, comments and followers have [PushChannel.CHANNEL_ID]. */
enum class Note(val key: String, val channel: String, val title: String, val about: String) {
    /** sent by ClipVerse's server */
    NEW("new", "clipverse_new", "New videos from people you follow", "When somebody you follow posts a video."),
    /** made on the phone itself, see [DailyNote] */
    PICKS("picks", "clipverse_picks", "Videos for you", "At most one a day, never at night, and only when you have not opened ClipVerse that day."),
    MINE("mine", "clipverse_mine", "Views of my videos", "When a video of yours reaches 100, 1,000 or more views.")
}

object Notes {
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("cv_notes", Context.MODE_PRIVATE)

    /** wanted in the app, and not switched off in the phone's own settings */
    fun on(c: Context, n: Note): Boolean = p(c).getBoolean("on_${n.key}", true) && !shut(c, n.channel)
    fun set(c: Context, n: Note, on: Boolean) { p(c).edit().putBoolean("on_${n.key}", on).apply() }

    /** this kind is switched off in the phone's settings */
    fun shut(c: Context, channel: String): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE
}

/** When a note may come. Only numbers, so it can be checked without a phone. */
object NotePlan {
    private const val HOUR = 3_600_000L; private const val DAY = 24 * HOUR
    /** who was in the app less than this ago hears nothing */
    const val REST = 20 * HOUR
    /** the first and the last hour of the day in which a note may come */
    const val FIRST = 10; const val LAST = 20

    fun quiet(hour: Int) = hour >= 22 || hour < 8

    /** days until the next note after [n] notes that did not bring the person back; null = enough, silence until the app is opened */
    fun gap(n: Int): Int? = when { n <= 2 -> 1; n <= 4 -> 3; n <= 7 -> 7; else -> null }

    /** the hour at which this person usually opens the app ([opens] = how often in each hour), else half past seven in the evening */
    fun hour(opens: IntArray): Int {
        if (opens.sum() < 3) return 19
        return (FIRST..LAST).maxByOrNull { 3 * opens[it] + opens[(it + 23) % 24] + opens[(it + 1) % 24] } ?: 19
    }

    /** the first moment at or after [from] with this time of day */
    fun at(from: Long, hour: Int, minute: Int, zone: TimeZone): Long {
        val c = Calendar.getInstance(zone).apply { timeInMillis = from; set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        if (c.timeInMillis < from) c.add(Calendar.DAY_OF_MONTH, 1); return c.timeInMillis
    }

    /** [lastNote] = 0: no note since the app was open. The next time to look, or null. */
    fun next(now: Long, lastOpen: Long, lastNote: Long, ignored: Int, opens: IntArray, minute: Int, zone: TimeZone): Long? {
        val wait = if (lastNote > lastOpen) lastNote + (gap(ignored) ?: return null) * DAY - 2 * HOUR else lastOpen + REST
        return at(maxOf(now, wait), hour(opens), minute.coerceIn(0, 59), zone)
    }

    /** a job can come late (the phone was asleep): is this still a good moment? */
    fun now(now: Long, lastOpen: Long, lastNote: Long, zone: TimeZone): Boolean {
        val h = Calendar.getInstance(zone).apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
        return h in FIRST..LAST && now - lastOpen >= REST && now - lastNote >= REST
    }

    private val STEPS = longArrayOf(100, 500, 1_000, 5_000, 10_000, 50_000, 100_000, 500_000, 1_000_000, 5_000_000, 10_000_000)
    /** the last round number that was reached, 0 = none */
    fun mark(views: Long): Long = STEPS.lastOrNull { it <= views } ?: 0L
}
