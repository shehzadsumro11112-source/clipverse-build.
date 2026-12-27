package com.clipverse.app.core.taste

import com.clipverse.app.core.find.Tags
import com.clipverse.app.data.model.ShortVideo
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow

/**
 * What one person likes, learned only on this phone from what is watched, liked, shared and skipped. It is never sent anywhere.
 * [line] puts the videos of "For You" in order with it: the taste, the people who are followed, what others like, what is new,
 * and in every fifth place a new video that hardly anybody has seen yet, so that new creators get their chance.
 */
class Taste {
    val people = HashMap<String, Float>(); val tags = HashMap<String, Float>(); val sounds = HashMap<String, Float>()
    /** video -> when it was seen last (the oldest first) */
    val seen = LinkedHashMap<String, Long>()
    /** "Not interested": never again */
    val never = LinkedHashSet<String>()
    /** the day when the numbers faded last */
    var day = 0L

    val empty: Boolean get() = people.isEmpty() && tags.isEmpty() && seen.isEmpty() && never.isEmpty()

    /** for thinking beside the screen while this one goes on learning */
    fun copy(): Taste = Taste().also { c -> c.people.putAll(people); c.tags.putAll(tags); c.sounds.putAll(sounds); c.seen.putAll(seen); c.never.addAll(never); c.day = day }

    private fun HashMap<String, Float>.add(k: String, by: Float) { if (k.isNotBlank()) this[k] = ((this[k] ?: 0f) + by).coerceIn(-6f, 9f) }
    private fun soundOf(v: ShortVideo) = v.soundId.ifBlank { v.soundUrl }

    fun learn(v: ShortVideo, by: Float, creator: Float = by) {
        people.add(v.uid, creator); val t = Tags.of(v).take(8); val each = by * if (t.size <= 3) .8f else 2.4f / t.size
        t.forEach { tags.add(it, each) }; sounds.add(soundOf(v), by * .5f)
    }

    /** [ms] = how long it was really playing; the answer is what was learned from it */
    fun watched(v: ShortVideo, ms: Long, length: Long, now: Long): Float {
        if (ms < 700) return 0f
        seen.remove(v.id); seen[v.id] = now; while (seen.size > 1500) seen.remove(seen.keys.first())
        val share = if (length > 0) ms.toFloat() / length else 0f
        val by = when {
            share >= 1.8f -> 1.6f                                   // watched again
            share >= .9f || ms >= 45_000 -> 1f
            share >= .5f || ms >= 15_000 -> .35f
            ms < 2500 && share < .25f -> -.6f                       // on to the next one at once
            else -> 0f
        }
        if (by != 0f) learn(v, by); return by
    }

    fun notInterested(v: ShortVideo) { never += v.id; while (never.size > 600) never.remove(never.first()); learn(v, -3f, creator = -2.5f) }

    /** old interests get weaker: half of it is left after about 45 days */
    fun fade(today: Long) {
        if (day == 0L || today <= day) { if (day == 0L) day = today; return }
        val f = .985.pow((today - day).toDouble()).toFloat(); day = today
        for (m in listOf(people, tags, sounds)) { m.entries.forEach { it.setValue(it.value * f) }; m.entries.removeAll { abs(it.value) < .08f }; if (m.size > 400) m.entries.sortedBy { abs(it.value) }.take(m.size - 400).map { it.key }.forEach { m.remove(it) } }
    }

    private fun soft(x: Float?): Double = if (x == null) 0.0 else x / (1.5 + abs(x))      // -1 .. 1

    fun score(v: ShortVideo, following: Set<String>, now: Long, salt: Int): Double {
        var s = 3.0 * soft(people[v.uid])
        if (tags.isNotEmpty()) { val t = Tags.of(v).map { soft(tags[it]) }.sortedByDescending { abs(it) }.take(3); if (t.isNotEmpty()) s += 2.4 * t.average() }
        s += .8 * soft(sounds[soundOf(v)])
        if (v.uid in following) s += 1.1
        s += 1.5 * exp(-((now - v.createdAt) / 3_600_000.0).coerceAtLeast(0.0) / 96)          // new: strong for about four days
        val hits = v.likedBy.size + 2.0 * v.comments.size + v.savedBy.size
        s += 1.3 * min(1.0, 4 * (hits + 1) / (v.views + 12.0)) + .4 * log10(1.0 + v.views + 4 * hits)
        seen[v.id]?.let { s -= .8 + 7 * exp(-((now - it) / 86_400_000.0).coerceAtLeast(0.0) / 6) }
        // a little chance: not the same order at every start
        return s + ((v.id.hashCode() * 31 + salt) * -1640531527 ushr 16 and 1023) / 1023.0 * .6
    }

    private fun young(v: ShortVideo, now: Long) = v.views < 80 && now - v.createdAt < 10 * 86_400_000L && v.id !in seen

    /** [rest] in the order in which it is shown after [last] */
    fun line(rest: Collection<ShortVideo>, following: Set<String>, now: Long, last: List<ShortVideo>, salt: Int): List<ShortVideo> {
        class One(val v: ShortVideo, val s: Double)
        val left = rest.filter { it.id !in never }.map { One(it, score(it, following, now, salt)) }.sortedByDescending { it.s }.toMutableList()
        val out = ArrayList<ShortVideo>(left.size); val near = ArrayDeque(last.takeLast(4)); var place = last.size
        while (left.isNotEmpty()) {
            var pick = if (place++ % 5 == 3) left.indexOfFirst { o -> young(o.v, now) && soft(people[o.v.uid]) > -.4 && near.none { it.uid == o.v.uid } } else -1
            if (pick < 0) {
                var top = Double.NEGATIVE_INFINITY
                // the best one, but not the same person or the same song again and again
                for (i in 0 until min(left.size, 40)) {
                    val o = left[i]; var s = o.s; if (s <= top) break
                    near.forEachIndexed { k, n -> val close = k + 1.0 + (4 - near.size); if (n.uid == o.v.uid) s -= .7 * close; if (soundOf(n).isNotBlank() && soundOf(n) == soundOf(o.v)) s -= .2 * close }
                    if (s > top) { top = s; pick = i }
                }
            }
            val v = left.removeAt(pick).v; out += v; near += v; if (near.size > 4) near.removeFirst()
        }
        return out
    }

    // ---------------------------------------------------------------- one line per thing, easy to read and to write

    fun write(): String = buildString {
        append("day\t").append(day).append('\n')
        for ((k, m) in listOf("p" to people, "t" to tags, "s" to sounds)) for ((x, n) in m) append(k).append('\t').append(x.replace('\t', ' ').replace('\n', ' ')).append('\t').append(n).append('\n')
        for ((x, n) in seen) append("v\t").append(x).append('\t').append(n).append('\n')
        for (x in never) append("n\t").append(x).append('\n')
    }

    companion object {
        fun read(text: String): Taste = Taste().apply {
            for (l in text.lineSequence()) {
                val c = l.split('\t'); val x = c.getOrNull(1).orEmpty(); if (x.isEmpty()) continue; val n = c.getOrNull(2)
                when (c[0]) {
                    "day" -> day = x.toLongOrNull() ?: 0L
                    "p" -> n?.toFloatOrNull()?.let { people[x] = it }; "t" -> n?.toFloatOrNull()?.let { tags[x] = it }; "s" -> n?.toFloatOrNull()?.let { sounds[x] = it }
                    "v" -> n?.toLongOrNull()?.let { seen[x] = it }; "n" -> never += x
                }
            }
        }
    }
}
