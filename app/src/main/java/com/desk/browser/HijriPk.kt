package com.desk.browser

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * Islamic (Hijri) date as kept in Pakistan, where each month starts when the Ruet-e-Hilal Committee
 * sees the new moon (the same dates the Meezan Bank calendar shows).
 *
 * 1. Months the committee has already announced are written in [announced].
 * 2. Later months are worked out from the moon: a month has 29 days if the new crescent can be seen
 *    with the eye anywhere in Pakistan on the evening of the 29th (Odeh's criterion, the one most
 *    moon-sighting bodies use), otherwise 30 days.
 * 3. If a month still turns out one day off, the user can move the date by a day (setting).
 */
object HijriPk {
    val months = listOf(
        "Muharram", "Safar", "Rabi ul Awwal", "Rabi us Sani", "Jumadi ul Awwal", "Jumadi us Sani",
        "Rajab", "Shaban", "Ramzan", "Shawwal", "Zil Qad", "Zil Hajj"
    )

    /** first day of months as announced in Pakistan: (hijri year, month 1-12) to (year, month, day) */
    private val announced: List<IntArray> = listOf(
        intArrayOf(1447, 7, 2025, 12, 22),
        intArrayOf(1447, 9, 2026, 2, 19),
        intArrayOf(1447, 10, 2026, 3, 21),
        intArrayOf(1447, 11, 2026, 4, 19),
        intArrayOf(1447, 12, 2026, 5, 18),
        intArrayOf(1448, 2, 2026, 7, 16),
        intArrayOf(1448, 5, 2026, 10, 13),
        intArrayOf(1448, 7, 2026, 12, 11)
    )

    /** places in Pakistan where the committee gets sightings (west and south see the moon best) */
    private val places = listOf(
        doubleArrayOf(25.07, 61.80),  // Jiwani
        doubleArrayOf(24.86, 67.01),  // Karachi
        doubleArrayOf(30.18, 66.98),  // Quetta
        doubleArrayOf(30.20, 71.47),  // Multan
        doubleArrayOf(34.01, 71.58),  // Peshawar
        doubleArrayOf(31.55, 74.34)   // Lahore
    )

    class Date(val year: Int, val month: Int, val day: Int) {
        val monthName: String get() = months[month - 1]
        override fun toString() = "$day $monthName $year"
    }

    /** Days since 1970-01-01 of a Gregorian date. */
    fun epochDay(y: Int, m: Int, d: Int): Long = java.time.LocalDate.of(y, m, d).toEpochDay()

    private val cache = HashMap<Int, Long>()  // hijri month index → first day (epoch day)

    private fun index(year: Int, month: Int) = year * 12 + (month - 1)

    /** first day of a Hijri month (epoch day), from the announced months and the moon */
    fun monthStart(year: Int, month: Int): Long {
        val idx = index(year, month)
        cache[idx]?.let { return it }
        val known = announced.firstOrNull { index(it[0], it[1]) == idx }
        val start = if (known != null) epochDay(known[2], known[3], known[4]) else {
            // go forward from the last announced month before it (or back from the first one after)
            val hasBefore = announced.any { index(it[0], it[1]) < idx }
            if (hasBefore) {
                val prevIdx = idx - 1
                val prevStart = monthStart(prevIdx / 12, prevIdx % 12 + 1)
                prevStart + monthLength(prevStart)
            } else {
                val nextIdx = idx + 1
                val nextStart = monthStart(nextIdx / 12, nextIdx % 12 + 1)
                // the month before a known start: 29 days if the moon was seen on its 29th evening
                if (crescentSeen(nextStart - 30 + 28)) nextStart - 29 else nextStart - 30
            }
        }
        cache[idx] = start
        return start
    }

    /** 29 or 30 days: is the new moon seen on the evening of the 29th day? */
    fun monthLength(start: Long): Int = if (crescentSeen(start + 28)) 29 else 30

    /**
     * Hijri date of a Gregorian day (the day as counted until Maghrib). [shift] moves it by whole days
     * (+1 = one day ahead), for a month the committee decided differently.
     */
    fun of(epochDay: Long, shift: Int = 0): Date {
        val day = epochDay + shift
        val first = announced.first()
        var idx = index(first[0], first[1])
        if (day < epochDay(first[2], first[3], first[4])) {
            while (monthStart(idx / 12, idx % 12 + 1) > day) idx--
        } else {
            while (monthStart((idx + 1) / 12, (idx + 1) % 12 + 1) <= day) idx++
        }
        val start = monthStart(idx / 12, idx % 12 + 1)
        return Date(idx / 12, idx % 12 + 1, (day - start + 1).toInt())
    }

    // ---------------------------------------------------------------- moon sighting

    /** Can the new crescent be seen with the eye anywhere in Pakistan on the evening of this day? */
    fun crescentSeen(epochDay: Long): Boolean = places.any { visibility(epochDay, it[0], it[1]) >= NAKED_EYE }

    /** Odeh's value: 5.65 and above = seen by eye; 2 … 5.65 = with a telescope (eye only in perfect sky). */
    const val NAKED_EYE = 5.65

    /**
     * Odeh's visibility value V for the evening of [epochDay] at a place (or -99 when the moon sets first
     * or is still before new moon). Worked out at the "best time": sunset + 4/9 of the time until moonset.
     */
    fun visibility(epochDay: Long, lat: Double, lon: Double): Double {
        val jd0 = 2440587.5 + epochDay  // 0h UT of that day
        val sunset = findSet(jd0 + 0.25, jd0 + 0.85, lat, lon, true) ?: return -99.0
        if (elongationEast(sunset) <= 0) return -99.0
        if (moonAltTopo(sunset, lat, lon) <= moonSetAltitude(sunset, lat, lon)) return -99.0
        val moonset = findSet(sunset, sunset + 0.3, lat, lon, false) ?: return -99.0
        val best = sunset + (moonset - sunset) * 4.0 / 9.0
        val s = sunEq(best)
        val m = moonTopo(best, lat, lon)
        val sunAlt = altitude(best, s[0], s[1], lat, lon)
        val arcv = m.alt - sunAlt
        // crescent width (arc minutes) from the angle between moon and sun as seen from the place
        val cosArcl = sin(rad(s[1])) * sin(rad(m.dec)) + cos(rad(s[1])) * cos(rad(m.dec)) * cos(rad(s[0] - m.ra))
        val w = m.sdArcmin * (1 - cosArcl)
        return arcv - (-0.1018 * w * w * w + 0.7319 * w * w - 6.3226 * w + 7.1651)
    }

    /** moon east of the sun (after new moon), degrees */
    private fun elongationEast(jd: Double): Double {
        val t = (jd + DT - 2451545.0) / 36525.0
        var d = moonEcl(t)[0] - sunEcl(t)[0]
        d = d - 360.0 * floor((d + 180.0) / 360.0)
        return d
    }

    /** sunset (sun = true) or moonset between two times, by stepping 5 minutes then halving */
    private fun findSet(from: Double, to: Double, lat: Double, lon: Double, sun: Boolean): Double? {
        fun above(jd: Double): Boolean = if (sun) {
            val s = sunEq(jd); altitude(jd, s[0], s[1], lat, lon) > -0.8333
        } else moonAltTopo(jd, lat, lon) > moonSetAltitude(jd, lat, lon)
        val step = 5.0 / 1440
        var a = from
        var wasAbove = above(a)
        while (a < to) {
            val b = a + step
            val nowAbove = above(b)
            if (wasAbove && !nowAbove) {
                var lo = a; var hi = b
                repeat(20) { val mid = (lo + hi) / 2; if (above(mid)) lo = mid else hi = mid }
                return (lo + hi) / 2
            }
            wasAbove = nowAbove
            a = b
        }
        return null
    }

    /** the moon's centre is this high when its top edge touches the horizon (with air bending the light) */
    private fun moonSetAltitude(jd: Double, lat: Double, lon: Double): Double =
        -0.5667 - moonTopo(jd, lat, lon).sdArcmin / 60.0

    private fun moonAltTopo(jd: Double, lat: Double, lon: Double): Double = moonTopo(jd, lat, lon).alt

    // ---------------------------------------------------------------- positions (Meeus)
    private const val DT = 69.0 / 86400.0  // TT − UT

    private class Topo(val ra: Double, val dec: Double, val alt: Double, val sdArcmin: Double)

    private fun obliquity(t: Double) = 23.439291 - 0.0130042 * t + 0.00256 * cos(rad(125.04 - 1934.136 * t))

    /** apparent ecliptic longitude of the sun (degrees) */
    private fun sunEcl(t: Double): DoubleArray {
        val l0 = 280.46646 + 36000.76983 * t + 0.0003032 * t * t
        val m = 357.52911 + 35999.05029 * t - 0.0001537 * t * t
        val c = (1.914602 - 0.004817 * t - 0.000014 * t * t) * sin(rad(m)) +
            (0.019993 - 0.000101 * t) * sin(rad(2 * m)) + 0.000289 * sin(rad(3 * m))
        val omega = 125.04 - 1934.136 * t
        return doubleArrayOf(l0 + c - 0.00569 - 0.00478 * sin(rad(omega)))
    }

    /** sun right ascension and declination (degrees) */
    private fun sunEq(jd: Double): DoubleArray {
        val t = (jd + DT - 2451545.0) / 36525.0
        val lam = sunEcl(t)[0]
        val e = obliquity(t)
        val ra = deg(atan2(cos(rad(e)) * sin(rad(lam)), cos(rad(lam))))
        val dec = deg(asin(sin(rad(e)) * sin(rad(lam))))
        return doubleArrayOf(ra, dec)
    }

    // main terms of Meeus table 47.A: D, M, M', F, longitude (1e-6°), distance (0.001 km)
    private val lr = arrayOf(
        intArrayOf(0, 0, 1, 0, 6288774, -20905355), intArrayOf(2, 0, -1, 0, 1274027, -3699111),
        intArrayOf(2, 0, 0, 0, 658314, -2955968), intArrayOf(0, 0, 2, 0, 213618, -569925),
        intArrayOf(0, 1, 0, 0, -185116, 48888), intArrayOf(0, 0, 0, 2, -114332, -3149),
        intArrayOf(2, 0, -2, 0, 58793, 246158), intArrayOf(2, -1, -1, 0, 57066, -152138),
        intArrayOf(2, 0, 1, 0, 53322, -170733), intArrayOf(2, -1, 0, 0, 45758, -204586),
        intArrayOf(0, 1, -1, 0, -40923, -129620), intArrayOf(1, 0, 0, 0, -34720, 108743),
        intArrayOf(0, 1, 1, 0, -30383, 104755), intArrayOf(2, 0, 0, -2, 15327, 10321),
        intArrayOf(0, 0, 1, 2, -12528, 0), intArrayOf(0, 0, 1, -2, 10980, 79661),
        intArrayOf(4, 0, -1, 0, 10675, -34782), intArrayOf(0, 0, 3, 0, 10034, -23210),
        intArrayOf(4, 0, -2, 0, 8548, -21636), intArrayOf(2, 1, -1, 0, -7888, 24208),
        intArrayOf(2, 1, 0, 0, -6766, 30824), intArrayOf(1, 0, -1, 0, -5163, -8379),
        intArrayOf(1, 1, 0, 0, 4987, -16675), intArrayOf(2, -1, 1, 0, 4036, -12831),
        intArrayOf(2, 0, 2, 0, 3994, -10445), intArrayOf(4, 0, 0, 0, 3861, -11650),
        intArrayOf(2, 0, -3, 0, 3665, 14403), intArrayOf(0, 1, -2, 0, -2689, -7003),
        intArrayOf(2, 0, -1, 2, -2602, 0), intArrayOf(2, -1, -2, 0, 2390, 10056),
        intArrayOf(1, 0, 1, 0, -2348, 6322), intArrayOf(2, -2, 0, 0, 2236, -9884),
        intArrayOf(0, 1, 2, 0, -2120, 5751), intArrayOf(0, 2, 0, 0, -2069, 0),
        intArrayOf(2, -2, -1, 0, 2048, -4950), intArrayOf(2, 0, 1, -2, -1773, 4130),
        intArrayOf(2, 0, 0, 2, -1595, 0), intArrayOf(4, -1, -1, 0, 1215, -3958),
        intArrayOf(0, 0, 2, 2, -1110, 0), intArrayOf(3, 0, -1, 0, -892, 3258),
        intArrayOf(2, 1, 1, 0, -810, 2616), intArrayOf(4, -1, -2, 0, 759, -1897),
        intArrayOf(0, 2, -1, 0, -713, -2117), intArrayOf(2, 2, -1, 0, -700, 2354),
        intArrayOf(2, 1, -2, 0, 691, 0), intArrayOf(2, -1, 0, -2, 596, 0),
        intArrayOf(4, 0, 1, 0, 549, -1423), intArrayOf(0, 0, 4, 0, 537, -1117),
        intArrayOf(4, -1, 0, 0, 520, -1571), intArrayOf(1, 0, -2, 0, -487, -1739)
    )

    // main terms of Meeus table 47.B: D, M, M', F, latitude (1e-6°)
    private val lb = arrayOf(
        intArrayOf(0, 0, 0, 1, 5128122), intArrayOf(0, 0, 1, 1, 280602), intArrayOf(0, 0, 1, -1, 277693),
        intArrayOf(2, 0, 0, -1, 173237), intArrayOf(2, 0, -1, 1, 55413), intArrayOf(2, 0, -1, -1, 46271),
        intArrayOf(2, 0, 0, 1, 32573), intArrayOf(0, 0, 2, 1, 17198), intArrayOf(2, 0, 1, -1, 9266),
        intArrayOf(0, 0, 2, -1, 8822), intArrayOf(2, -1, 0, -1, 8216), intArrayOf(2, 0, -2, -1, 4324),
        intArrayOf(2, 0, 1, 1, 4200), intArrayOf(2, 1, 0, -1, -3359), intArrayOf(2, -1, -1, 1, 2463),
        intArrayOf(2, -1, 0, 1, 2211), intArrayOf(2, -1, -1, -1, 2065), intArrayOf(0, 1, -1, -1, -1870),
        intArrayOf(4, 0, -1, -1, 1828), intArrayOf(0, 1, 0, 1, -1794), intArrayOf(0, 0, 0, 3, -1749),
        intArrayOf(0, 1, -1, 1, -1565), intArrayOf(1, 0, 0, 1, -1491), intArrayOf(0, 1, 1, 1, -1475),
        intArrayOf(0, 1, 1, -1, -1410), intArrayOf(0, 1, 0, -1, -1344), intArrayOf(1, 0, 0, -1, -1335),
        intArrayOf(0, 0, 3, 1, 1107), intArrayOf(4, 0, 0, -1, 1021), intArrayOf(4, 0, -1, 1, 833)
    )

    /** moon: [apparent ecliptic longitude °, latitude °, distance km] at time t (Julian centuries TT) */
    fun moonEcl(t: Double): DoubleArray {
        val lp = 218.3164477 + 481267.88123421 * t - 0.0015786 * t * t + t * t * t / 538841.0
        val d = 297.8501921 + 445267.1114034 * t - 0.0018819 * t * t + t * t * t / 545868.0
        val m = 357.5291092 + 35999.0502909 * t - 0.0001536 * t * t
        val mp = 134.9633964 + 477198.8675055 * t + 0.0087414 * t * t + t * t * t / 69699.0
        val f = 93.2720950 + 483202.0175233 * t - 0.0036539 * t * t
        val e = 1 - 0.002516 * t - 0.0000074 * t * t
        val a1 = 119.75 + 131.849 * t
        val a2 = 53.09 + 479264.290 * t
        val a3 = 313.45 + 481266.484 * t
        var sl = 0.0; var sr = 0.0; var sb = 0.0
        for (k in lr) {
            val arg = rad(k[0] * d + k[1] * m + k[2] * mp + k[3] * f)
            val ef = when (abs(k[1])) { 1 -> e; 2 -> e * e; else -> 1.0 }
            sl += k[4] * ef * sin(arg)
            sr += k[5] * ef * cos(arg)
        }
        for (k in lb) {
            val arg = rad(k[0] * d + k[1] * m + k[2] * mp + k[3] * f)
            val ef = when (abs(k[1])) { 1 -> e; 2 -> e * e; else -> 1.0 }
            sb += k[4] * ef * sin(arg)
        }
        sl += 3958 * sin(rad(a1)) + 1962 * sin(rad(lp - f)) + 318 * sin(rad(a2))
        sb += -2235 * sin(rad(lp)) + 382 * sin(rad(a3)) + 175 * sin(rad(a1 - f)) + 175 * sin(rad(a1 + f)) +
            127 * sin(rad(lp - mp)) - 115 * sin(rad(lp + mp))
        val omega = 125.04452 - 1934.136261 * t
        val nut = -0.00478 * sin(rad(omega))  // nutation in longitude
        return doubleArrayOf(lp + sl / 1e6 + nut, sb / 1e6, 385000.56 + sr / 1000.0)
    }

    /** the moon as seen from the place (not from the earth's centre): ra, dec, altitude, semi-diameter */
    private fun moonTopo(jd: Double, lat: Double, lon: Double): Topo {
        val t = (jd + DT - 2451545.0) / 36525.0
        val ecl = moonEcl(t)
        val eps = obliquity(t)
        val l = rad(ecl[0]); val b = rad(ecl[1])
        val ra = deg(atan2(sin(l) * cos(rad(eps)) - tan(b) * sin(rad(eps)), cos(l)))
        val dec = deg(asin(sin(b) * cos(rad(eps)) + cos(b) * sin(rad(eps)) * sin(l)))
        val dist = ecl[2]
        // parallax (Meeus chapter 40), place at sea level
        val u = atan(0.99664719 * tan(rad(lat)))
        val rs = 0.99664719 * sin(u)
        val rc = cos(u)
        val sinPi = 6378.14 / dist
        val h = rad(siderealDeg(jd) + lon - ra)
        val dra = atan2(-rc * sinPi * sin(h), cos(rad(dec)) - rc * sinPi * cos(h))
        val dec2 = atan2((sin(rad(dec)) - rs * sinPi) * cos(dra), cos(rad(dec)) - rc * sinPi * cos(h))
        val ra2 = ra + deg(dra)
        val alt = altitude(jd, ra2, deg(dec2), lat, lon)
        val sdGeo = deg(asin(0.272481 * sinPi)) * 60.0
        val sd = sdGeo * (1 + sin(rad(alt)) * sinPi)
        return Topo(ra2, deg(dec2), alt, sd)
    }

    private fun siderealDeg(jd: Double): Double {
        val t = (jd - 2451545.0) / 36525.0
        return 280.46061837 + 360.98564736629 * (jd - 2451545.0) + 0.000387933 * t * t - t * t * t / 38710000.0
    }

    /** altitude above the horizon (degrees, no air bending) */
    private fun altitude(jd: Double, ra: Double, dec: Double, lat: Double, lon: Double): Double {
        val h = rad(siderealDeg(jd) + lon - ra)
        return deg(asin(sin(rad(lat)) * sin(rad(dec)) + cos(rad(lat)) * cos(rad(dec)) * cos(h)))
    }

    private fun rad(d: Double) = d * Math.PI / 180.0
    private fun deg(r: Double) = r * 180.0 / Math.PI
}
