package com.clipverse.app.core.util

import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.data.model.ProfileUser
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Videos already counted as "viewed" in this app session (the website counts once per session too). */
object ViewTracker {
    val seen = HashSet<String>()
}

/** Small in-memory cache of channel profiles (name, photo) so lists do not read the same user again and again. */
object UserCache {
    private val map = ConcurrentHashMap<String, ProfileUser>()

    suspend fun get(uid: String): ProfileUser? {
        if (uid.isBlank()) return null
        map[uid]?.let { return it }
        return try {
            val u = ServiceLocator.profiles.loadUser(uid)
            if (u != null) map[uid] = u
            u
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    fun put(u: ProfileUser) {
        map[u.uid] = u
    }

    fun forget(uid: String) { map.remove(uid) }
}

object Fmt {
    fun count(n: Long): String = when {
        n >= 1_000_000 -> String.format(Locale.US, "%.1fM", n / 1_000_000f)
        n >= 1_000 -> String.format(Locale.US, "%.1fK", n / 1_000f)
        else -> n.toString()
    }

    fun duration(sec: Int): String {
        val s = sec.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val r = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, r) else String.format(Locale.US, "%d:%02d", m, r)
    }

    fun clock(ms: Long): String = duration((ms / 1000).toInt())

    fun ago(createdAt: Long): String {
        if (createdAt <= 0) return ""
        val s = (System.currentTimeMillis() - createdAt) / 1000
        return when {
            s < 60 -> "just now"
            s < 3600 -> "${s / 60} min ago"
            s < 86400 -> "${s / 3600} hours ago"
            s < 86400 * 30 -> "${s / 86400} days ago"
            s < 86400 * 365 -> "${s / (86400 * 30)} months ago"
            else -> "${s / (86400 * 365)} years ago"
        }
    }
}

/** The Activity behind a Compose/View context (null if there is none). */
fun findActivity(context: android.content.Context): android.app.Activity? {
    var c: android.content.Context? = context
    while (c is android.content.ContextWrapper) {
        if (c is android.app.Activity) return c
        c = c.baseContext
    }
    return null
}
