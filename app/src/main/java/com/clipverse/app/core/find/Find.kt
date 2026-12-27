package com.clipverse.app.core.find

import com.clipverse.app.data.model.ShortVideo
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/** Somebody who can be found (also a creator who has no profile page yet). */
data class Person(val uid: String, val name: String, val photo: String = "", val verified: Boolean = false, val bio: String = "")

/** Finds videos, people and hashtags in lists that are already on the phone. Small spelling mistakes are fine. */
object Find {
    /** small letters, no accents; the Urdu letters that look alike are one letter */
    fun plain(s: String): String {
        val b = StringBuilder(s.length)
        for (ch in Normalizer.normalize(s.lowercase(), Normalizer.Form.NFKD)) when (ch) {
            in '\u0300'..'\u036F', in '\u064B'..'\u065F', '\u0640', '\u0670', in '\u200B'..'\u200F', '\uFEFF' -> Unit
            '\u064A', '\u0649', '\u06D2' -> b.append('\u06CC'); '\u0643' -> b.append('\u06A9'); '\u0647', '\u06D5', '\u06BE' -> b.append('\u06C1')
            else -> b.append(ch)
        }
        return b.toString()
    }

    fun words(s: String): List<String> {
        val out = ArrayList<String>(); val b = StringBuilder()
        for (c in plain(s)) if (c.isLetterOrDigit() || c == '_' || Character.getType(c) == Character.COMBINING_SPACING_MARK.toInt()) b.append(c) else if (b.isNotEmpty()) { out += b.toString(); b.clear() }
        if (b.isNotEmpty()) out += b.toString(); return out
    }

    /** How well a typed word fits: 1 = the same word, .8 = its beginning, .55 = somewhere inside, .35 = one letter is wrong, .3 = it sounds alike. */
    internal fun fits(typed: String, word: String): Double = when {
        word == typed -> 1.0
        word.startsWith(typed) -> .8
        typed.length >= 3 && typed in word -> .55
        typed.length >= 5 && (nearly(typed, word) || word.length > typed.length && nearly(typed, word.take(typed.length))) -> .35
        typed.length >= 5 && word.length >= 5 && abs(typed.length - word.length) <= 2 && sound(typed).let { it.length >= 3 && it == sound(word) } -> .3
        else -> 0.0
    }

    /** Roman Urdu is written in many ways: "biryani", "biriyani" and "briyani" are the same word. What stays: the consonants, and whether it ends with a vowel. */
    internal fun sound(w: String): String {
        val b = StringBuilder(); var before = ' '
        for ((i, c) in w.withIndex()) {
            val k = when (c) { 'q', 'c' -> 'k'; 'w' -> 'v'; else -> c }
            if (k in "aeiouy") { if (i == 0) b.append('a') } else if (k == 'h' && i > 0 && before != 's' && w[i - 1] != 'c') { if (before == 'p') b.setCharAt(b.length - 1, 'f') } else if (b.isEmpty() || b.last() != k) b.append(k)
            before = if (k in "aeiouy") ' ' else k
        }
        if (w.lastOrNull()?.let { it in "aeiouy" } == true) b.append('~'); return b.toString()
    }

    /** at most one letter is wrong, missing, too much, or two are swapped */
    internal fun nearly(a: String, b: String): Boolean {
        if (abs(a.length - b.length) > 1) return false
        var i = 0; while (i < a.length && i < b.length && a[i] == b[i]) i++
        val ra = a.substring(i); val rb = b.substring(i)
        if (ra.isEmpty() || rb.isEmpty()) return ra.length + rb.length <= 1
        return ra.drop(1) == rb.drop(1) || ra.drop(1) == rb || ra == rb.drop(1) || (ra.length >= 2 && rb.length >= 2 && ra[0] == rb[1] && ra[1] == rb[0] && ra.drop(2) == rb.drop(2))
    }

    private fun best(typed: String, words: List<String>): Double = words.maxOfOrNull { fits(typed, it) } ?: 0.0

    fun videos(query: String, all: Collection<ShortVideo>, now: Long, max: Int = 200): List<ShortVideo> {
        val typed = words(query).distinct().take(6); if (typed.isEmpty()) return emptyList()
        val whole = plain(query).filter { it.isLetterOrDigit() || it == '_' }                       // "eid mubarak" also finds #eidmubarak
        class Hit(val v: ShortVideo, val each: DoubleArray, val more: Double) { val sum = each.sum() + more; val full = each.all { it > 0 } }
        val hits = all.map { v ->
            val tags = Tags.of(v).map { plain(it) }; val title = words(v.title); val text = words(v.caption); val name = words(v.user); val sound = words(v.soundBy)
            val each = DoubleArray(typed.size) { i -> val t = typed[i]; max(max(6 * best(t, tags), 5 * best(t, title)), max(max(4 * best(t, text), 3 * best(t, name)), 1.5 * best(t, sound))) }
            val oneTag = if (typed.size > 1 && tags.any { it == whole }) { for (i in each.indices) each[i] = max(each[i], 5.0); 4.0 } else 0.0
            Hit(v, each, oneTag)
        }.filter { it.sum > 0 }
        // first only the videos with every word; when there are none, the ones with at least half of them
        val good = hits.filter { it.full }.ifEmpty { hits.filter { h -> h.each.count { it > 0 } * 2 >= typed.size } }
        return good.sortedByDescending { it.sum * 2 + liked(it.v) + exp(-(now - it.v.createdAt) / 86_400_000.0 / 20) }.map { it.v }.distinctBy { it.id }.take(max)
    }
    private fun liked(v: ShortVideo) = ln(1.0 + v.views + v.likedBy.size * 5.0 + v.comments.size * 8.0) * .45

    fun people(query: String, all: Collection<Person>, videos: Map<String, Int> = emptyMap(), max: Int = 60): List<Person> {
        val typed = words(query.trim().removePrefix("@")).take(4); if (typed.isEmpty()) return emptyList(); val whole = plain(query.trim().removePrefix("@"))
        return all.mapNotNull { p ->
            val n = words(p.name); val each = typed.map { best(it, n) }; if (each.any { it == 0.0 }) return@mapNotNull null
            var s = each.sum() / typed.size * 10; val name = plain(p.name); if (name == whole) s += 8 else if (name.startsWith(whole)) s += 4
            if (p.verified) s += 1.5; if (p.photo.isNotBlank()) s += .6; s += ln(1.0 + (videos[p.uid] ?: 0)); p to s
        }.sortedByDescending { it.second }.map { it.first }.distinctBy { it.uid }.take(max)
    }

    fun tags(query: String, all: Collection<ShortVideo>, max: Int = 40): List<Tags.Count> {
        val q = plain(query).filter { it.isLetterOrDigit() || it == '_' }; if (q.isEmpty()) return emptyList()
        return Tags.count(all).mapNotNull { c -> val t = plain(c.tag); val f = fits(q, t); if (f == 0.0) null else c to f * 4 + ln(1.0 + c.videos) + ln(1.0 + c.views) * .15 }.sortedByDescending { it.second }.map { it.first }.take(max)
    }
}
