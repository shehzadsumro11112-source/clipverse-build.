package com.clipverse.app.core.find

import com.clipverse.app.data.model.ShortVideo
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** Hashtags in titles and captions, read the way the website does it: "#" at the start or after a space, then 2 to 30 letters, digits or "_". */
object Tags {
    private val ONE = Regex("(?:^|\\s)#([\\p{L}\\p{M}\\p{N}_]{2,30})")

    fun of(text: String): List<String> = if ('#' !in text) emptyList() else ONE.findAll(text).map { it.groupValues[1].lowercase() }.distinct().toList()
    fun of(v: ShortVideo): List<String> = of(v.title + " " + v.caption)

    /** where the hashtags stand in a text (with the "#"), so they can be tapped */
    fun places(text: String): List<Pair<IntRange, String>> = if ('#' !in text) emptyList() else ONE.findAll(text).map { m ->
        val g = m.groups[1]!!; (g.range.first - 1..g.range.last) to g.value.lowercase()
    }.toList()

    /** what somebody typed as a hashtag: without "#" and spaces */
    fun clean(typed: String): String = typed.trim().removePrefix("#").lowercase().filter { it.isLetterOrDigit() || it == '_' || Character.getType(it).let { t -> t == Character.NON_SPACING_MARK.toInt() || t == Character.COMBINING_SPACING_MARK.toInt() } }.take(30)

    data class Count(val tag: String, val videos: Int, val views: Long)

    fun count(all: Collection<ShortVideo>): List<Count> {
        val n = HashMap<String, Int>(); val views = HashMap<String, Long>()
        for (v in all) for (t in of(v)) { n[t] = (n[t] ?: 0) + 1; views[t] = (views[t] ?: 0L) + v.views }
        return n.map { (t, c) -> Count(t, c, views[t] ?: 0L) }
    }

    /** The hashtags people use now. New videos count more, and it counts more when several people use the same one. */
    fun trending(all: Collection<ShortVideo>, now: Long, max: Int): List<Count> {
        val heat = HashMap<String, Double>(); val people = HashMap<String, HashSet<String>>()
        for (v in all) {
            val days = ((now - v.createdAt) / 86_400_000.0).coerceAtLeast(0.0); val h = exp(-days / 14) * (1 + ln(1.0 + v.views) / 4 + v.likedBy.size * .1) + .02
            for (t in of(v)) { heat[t] = (heat[t] ?: 0.0) + h; people.getOrPut(t) { HashSet() } += v.uid }
        }
        return count(all).sortedByDescending { (heat[it.tag] ?: 0.0) * sqrt(people[it.tag]?.size?.toDouble() ?: 1.0) }.take(max)
    }
}
