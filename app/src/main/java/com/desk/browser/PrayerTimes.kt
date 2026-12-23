package com.desk.browser

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * Prayer times worked out on the phone from the sun's position (no internet needed).
 * The same method as praytimes.org: Fajr and Isha by the sun's angle below the horizon, Asr by the
 * length of a shadow (Hanafi: twice the object, others: once).
 */
object PrayerTimes {
    class Method(val name: String, val fajr: Double, val isha: Double, val ishaMinutes: Int = 0)

    val methods = listOf(
        Method("Karachi (University of Islamic Sciences)", 18.0, 18.0),
        Method("Muslim World League", 18.0, 17.0),
        Method("Umm al-Qura, Makkah", 18.5, 0.0, ishaMinutes = 90),
        Method("Egyptian General Authority", 19.5, 17.5),
        Method("ISNA (North America)", 15.0, 15.0)
    )

    val names = listOf("Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha")

    /**
     * Times of the day in hours after local midnight (e.g. 13.25 = 1:15 PM), in the order of [names].
     * [tz] is the offset from UTC in hours on that date.
     */
    fun compute(
        year: Int, month: Int, day: Int, lat: Double, lng: Double, tz: Double,
        method: Method = methods[0], hanafi: Boolean = true
    ): DoubleArray {
        val jDate = julian(year, month, day) - lng / (15.0 * 24.0)
        fun sun(t: Double): DoubleArray = sunPosition(jDate + t)
        fun midDay(t: Double): Double = fixHour(12.0 - sun(t)[1])
        fun angleTime(angle: Double, t: Double, before: Boolean): Double {
            val decl = sun(t)[0]
            val noon = midDay(t)
            val x = (-dsin(angle) - dsin(decl) * dsin(lat)) / (dcos(decl) * dcos(lat))
            val h = darccos(x) / 15.0
            return noon + if (before) -h else h
        }
        fun asrTime(factor: Double, t: Double): Double {
            val decl = sun(t)[0]
            val angle = -darccot(factor + dtan(abs(lat - decl)))
            return angleTime(angle, t, false)
        }

        // first guesses, then one more pass with the sun's position at those times
        var fajr = 5.0 / 24; var rise = 6.0 / 24; var dhuhr = 12.0 / 24; var asr = 13.0 / 24
        var set = 18.0 / 24; var isha = 18.0 / 24
        val riseAngle = 0.833
        repeat(2) {
            val f = angleTime(method.fajr, fajr, true)
            val r = angleTime(riseAngle, rise, true)
            val d = midDay(dhuhr)
            val a = asrTime(if (hanafi) 2.0 else 1.0, asr)
            val s = angleTime(riseAngle, set, false)
            val i = if (method.ishaMinutes > 0) Double.NaN else angleTime(method.isha, isha, false)
            fajr = f / 24; rise = r / 24; dhuhr = d / 24; asr = a / 24; set = s / 24; isha = i / 24
        }
        val shift = tz - lng / 15.0
        val out = doubleArrayOf(fajr * 24, rise * 24, dhuhr * 24, asr * 24, set * 24, isha * 24)
        for (k in out.indices) out[k] += shift
        if (method.ishaMinutes > 0) out[5] = out[4] + method.ishaMinutes / 60.0

        // far north or south the sun may never go deep enough: use a part of the night (angle based)
        val night = fixHour(out[1] - out[4])
        if (out[0].isNaN() || fixHour(out[1] - out[0]) > method.fajr / 60.0 * night) {
            out[0] = out[1] - method.fajr / 60.0 * night
        }
        if (method.ishaMinutes == 0 && (out[5].isNaN() || fixHour(out[5] - out[4]) > method.isha / 60.0 * night)) {
            out[5] = out[4] + method.isha / 60.0 * night
        }
        for (k in out.indices) out[k] = fixHour(out[k])
        return out
    }

    /** "5:42 AM" or "17:42" */
    fun format(hours: Double, h24: Boolean): String {
        if (hours.isNaN()) return "--:--"
        val m = floor(fixHour(hours + 0.5 / 60.0) * 60.0).toInt() % 1440
        val h = m / 60
        val mm = m % 60
        return if (h24) String.format(java.util.Locale.US, "%02d:%02d", h, mm)
        else String.format(java.util.Locale.US, "%d:%02d %s", if (h % 12 == 0) 12 else h % 12, mm, if (h < 12) "AM" else "PM")
    }

    // ---------- astronomy ----------
    private fun julian(year: Int, month: Int, day: Int): Double {
        var y = year
        var m = month
        if (m <= 2) { y -= 1; m += 12 }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + day + b - 1524.5
    }

    /** [declination, equation of time] */
    private fun sunPosition(jd: Double): DoubleArray {
        val d = jd - 2451545.0
        val g = fixAngle(357.529 + 0.98560028 * d)
        val q = fixAngle(280.459 + 0.98564736 * d)
        val l = fixAngle(q + 1.915 * dsin(g) + 0.020 * dsin(2 * g))
        val e = 23.439 - 0.00000036 * d
        val ra = fixHour(darctan2(dcos(e) * dsin(l), dcos(l)) / 15.0)
        val eqt = q / 15.0 - ra
        val decl = darcsin(dsin(e) * dsin(l))
        return doubleArrayOf(decl, eqt)
    }

    private fun rad(d: Double) = d * Math.PI / 180.0
    private fun deg(r: Double) = r * 180.0 / Math.PI
    private fun dsin(d: Double) = sin(rad(d))
    private fun dcos(d: Double) = cos(rad(d))
    private fun dtan(d: Double) = tan(rad(d))
    private fun darcsin(x: Double) = deg(asin(x))
    private fun darccos(x: Double) = deg(acos(x))
    private fun darctan2(y: Double, x: Double) = deg(atan2(y, x))
    private fun darccot(x: Double) = deg(atan(1.0 / x))
    private fun fixAngle(a: Double) = a - 360.0 * floor(a / 360.0)
    fun fixHour(a: Double) = if (a.isNaN()) a else a - 24.0 * floor(a / 24.0)
}
