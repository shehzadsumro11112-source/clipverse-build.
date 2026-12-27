package com.clipverse.app.core.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** At most one note a day, never at night, less and less for who does not come back. */
class NotePlanTest {
    private val pk = TimeZone.getTimeZone("Asia/Karachi"); private val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = pk }
    private fun t(s: String) = f.parse(s)!!.time
    private fun s(t: Long?) = t?.let { f.format(it) }
    private val none = IntArray(24)

    @Test fun afterTheAppWasOpen() {
        assertEquals("the evening of the next day", "2026-12-28 19:20", s(NotePlan.next(t("2026-12-27 15:00"), t("2026-12-27 15:00"), 0, 0, none, 20, pk)))
        assertEquals("open late in the evening: not after only a few hours", "2026-12-28 19:20", s(NotePlan.next(t("2026-12-27 23:10"), t("2026-12-27 23:10"), 0, 0, none, 20, pk)))
        val night = IntArray(24).also { it[23] = 30; it[1] = 20; it[12] = 2 }; val at = NotePlan.next(t("2026-12-27 23:50"), t("2026-12-27 23:50"), 0, 0, night, 5, pk)!!
        assertEquals("somebody who comes at night gets no note at night", "2026-12-29 12:05", s(at))
        val noon = IntArray(24).also { it[13] = 9; it[21] = 4 }; assertEquals(13, NotePlan.hour(noon)); assertEquals("2026-12-28 13:00", s(NotePlan.next(t("2026-12-27 13:30"), t("2026-12-27 13:30"), 0, 0, noon, 0, pk)))
    }

    @Test fun whoDoesNotComeBackHearsLess() {
        var now = t("2026-12-01 19:20"); val open = now; var last = 0L; val days = ArrayList<Int>()
        for (n in 0..20) { now = NotePlan.next(now, open, last, n, none, 20, pk) ?: break; assertTrue("a good moment: ${s(now)}", NotePlan.now(now, open, last, pk)); days += ((now - open) / 86_400_000L).toInt(); last = now; now += 5000 }
        assertEquals("eight notes in a month, then silence", listOf(1, 2, 3, 6, 9, 16, 23, 30), days)
    }

    @Test fun aLateJobSaysNothingAtNight() {
        val open = t("2026-12-27 12:00")
        assertTrue(NotePlan.now(t("2026-12-28 10:00"), open, 0, pk)); assertTrue(NotePlan.now(t("2026-12-28 20:59"), open, 0, pk))
        assertFalse("21:00", NotePlan.now(t("2026-12-28 21:00"), open, 0, pk)); assertFalse("3 in the night", NotePlan.now(t("2026-12-29 03:00"), open, 0, pk)); assertFalse("8 in the morning", NotePlan.now(t("2026-12-29 08:00"), open, 0, pk))
        assertFalse("was in the app this morning", NotePlan.now(t("2026-12-28 19:00"), t("2026-12-28 08:00"), 0, pk)); assertFalse("already one today", NotePlan.now(t("2026-12-28 20:00"), open, t("2026-12-28 11:00"), pk))
        for (h in 0..23) assertEquals("$h", h < 8 || h >= 22, NotePlan.quiet(h))
    }

    @Test fun roundNumbers() {
        assertEquals(listOf(0L, 0L, 100L, 100L, 500L, 1_000L, 1_000L, 5_000L, 1_000_000L), listOf(0L, 99L, 100L, 499L, 500L, 1_000L, 4_999L, 5_001L, 2_000_000L).map(NotePlan::mark))
        assertNull(NotePlan.gap(8)); assertEquals(1, NotePlan.gap(1))
    }
}
