package com.clipverse.app.core.util

import com.google.firebase.firestore.DocumentSnapshot

/**
 * Is a `lives` document really live now? The website sets live=true; if a phone closes without ending the live,
 * the flag can stay true for ever. A live counts only if its newest time (any of the fields below) is recent.
 * A document with no time at all is still counted (nothing better to go by).
 */
object LiveFresh {
    private val TIME_FIELDS = listOf("updatedAt", "lastSeen", "heartbeat", "ping", "beat", "startedAt", "started", "createdAt", "at", "time")
    const val MAX_AGE_MS = 3 * 60 * 60 * 1000L // 3 hours

    fun newest(d: DocumentSnapshot): Long? {
        var best: Long? = null
        for (f in TIME_FIELDS) {
            val v = d.get(f) ?: continue
            val ms = when (v) {
                is com.google.firebase.Timestamp -> v.toDate().time
                is java.util.Date -> v.time
                is Number -> v.toLong().let { if (it < 100_000_000_000L) it * 1000 else it } // seconds or ms
                else -> null
            } ?: continue
            if (best == null || ms > best) best = ms
        }
        return best
    }

    fun isFresh(d: DocumentSnapshot, now: Long): Boolean {
        val t = newest(d) ?: return true
        return now - t <= MAX_AGE_MS
    }
}
