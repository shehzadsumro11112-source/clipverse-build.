package com.clipverse.app.core.find

import com.clipverse.app.core.taste.Taste
import com.clipverse.app.data.model.CvComment
import com.clipverse.app.data.model.ShortVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Search, hashtags and the order of "For You": only thinking, no phone needed. */
class FindTest {
    private val now = 1_798_350_000_000L; private val day = 86_400_000L
    private fun v(id: String, title: String = "", caption: String = "", user: String = "Hina", uid: String = user.lowercase(), views: Long = 0, likes: Int = 0, days: Double = 1.0, sound: String = "") =
        ShortVideo(id, "https://x/$id.mp4", caption, title, user, uid, views, List(likes) { "l$it" }, emptyList<CvComment>(), "", now - (days * day).toLong(), soundId = sound)

    @Test fun hashtags() {
        assertEquals(listOf("eid", "mehndi_design", "کراچی", "2027"), Tags.of("Look! #Eid #mehndi_design\n#کراچی #2027 a#no #x"))
        assertEquals(listOf("हिंदी"), Tags.of("#हिंदी"))
        val t = "New #Eid look #eid2027!"; assertEquals(listOf("#Eid" to "eid", "#eid2027" to "eid2027"), Tags.places(t).map { (r, s) -> t.substring(r) to s })
        assertEquals("eidmubarak", Tags.clean(" #Eid Mubarak ")); assertTrue(Tags.of("no tags here").isEmpty())
        val all = listOf(v("1", caption = "#eid", user = "A", days = 2.0), v("2", caption = "#eid", user = "B", days = 3.0), v("3", caption = "#old", days = 200.0, views = 90), v("4", caption = "#mine #mine", user = "C", days = 1.0), v("5", caption = "#mine", user = "C", days = 1.0))
        val tr = Tags.trending(all, now, 9); assertEquals("eid", tr[0].tag); assertEquals("old", tr.last().tag); assertEquals(2, tr.first { it.tag == "mine" }.videos)
    }

    @Test fun words() {
        assertEquals(listOf("cafe", "au", "lait"), Find.words("Café au-lait!")); assertEquals(Find.plain("کراچي"), Find.plain("کراچی"))
        assertTrue(Find.nearly("mehndi", "mehdi")); assertTrue(Find.nearly("mehndi", "mehnid")); assertTrue(Find.nearly("biryani", "biriani")); assertFalse(Find.nearly("biryani", "burger")); assertTrue(Find.nearly("a", "a")); assertFalse(Find.nearly("abc", "abcde"))
        for ((a, b) in listOf("biryani" to "biriany", "biryani" to "briyani", "khoobsurat" to "khubsurat", "mehndi" to "mehandi", "shayari" to "shairi", "photos" to "fotos")) assertEquals("$a $b", Find.sound(a), Find.sound(b))
        for ((a, b) in listOf("brain" to "biryani", "shadi" to "sadi", "dance" to "dense")) assertFalse("$a $b", Find.sound(a) == Find.sound(b))
        assertEquals(1.0, Find.fits("eid", "eid"), 0.0); assertEquals(.8, Find.fits("eid", "eidi"), 0.0); assertEquals(.55, Find.fits("mak", "homemaking"), 0.0); assertEquals(0.0, Find.fits("ab", "crab"), 0.0)
    }

    @Test fun videos() {
        val all = listOf(v("a", "Chicken biryani", "easy recipe"), v("b", "Mehndi night", "#mehndi #eidmubarak"), v("c", "My cat", "biryani for the cat", views = 900), v("d", "Eid look", "party", "Sara Khan"), v("e", "Old song", "", "Bilal"))
        fun f(q: String) = Find.videos(q, all, now).map { it.id }
        assertEquals(listOf("a"), f("chicken biryani")); assertEquals("a and c have the word", setOf("a", "c"), f("biryani").toSet()); assertEquals(setOf("a", "c"), f("biriany").toSet())
        assertEquals("b", f("mehndi")[0]); assertEquals("b", f("#Mehndi")[0]); assertEquals("b", f("eid mubarak")[0]); assertEquals(listOf("d"), f("sara")); assertEquals(emptyList<String>(), f("football")); assertEquals(emptyList<String>(), f("  "))
        assertEquals("one of two words is enough when nothing has both", listOf("e"), f("song football"))
        assertEquals(listOf("mehndi"), Find.tags("mehn", all).map { it.tag }); assertEquals(listOf("eidmubarak"), Find.tags("eid", all).map { it.tag })
    }

    @Test fun people() {
        val p = listOf(Person("1", "Sara Khan"), Person("2", "Sara"), Person("3", "Khansa"), Person("4", "Bilal Ahmed", verified = true), Person("5", "Bilal"))
        assertEquals(listOf("2", "1"), Find.people("sara", p).map { it.uid }); assertEquals(listOf("1"), Find.people("khan sara", p).map { it.uid }); assertEquals(setOf("1", "3"), Find.people("khan", p).map { it.uid }.toSet())
        assertEquals("5", Find.people("@bilal", p)[0].uid); assertEquals("4", Find.people("bilal ah", p)[0].uid); assertTrue(Find.people("zz", p).isEmpty())
    }

    // ---------------------------------------------------------------- For You

    private val all = (1..60).map { i -> v("v$i", caption = when (i % 4) { 0 -> "#cooking"; 1 -> "#cricket"; 2 -> "#mehndi"; else -> "" }, user = "User${i % 12}", views = (i * 37L) % 400, likes = i % 9, days = i / 3.0) }

    @Test fun learnsWhatIsLiked() {
        val t = Taste(); fun first(n: Int) = t.line(all, emptySet(), now, emptyList(), 7).take(n)
        val before = first(12).count { "#cricket" in it.caption }
        val c = all.filter { "#cricket" in it.caption }; for (x in c.take(5)) t.watched(x, 14_000, 13_000, now); t.learn(c[1], 2f); for (x in all.filter { "#cooking" in it.caption }.take(5)) t.watched(x, 1200, 13_000, now)
        val after = first(12); println("cricket before $before after ${after.count { "#cricket" in it.caption }}, cooking after ${after.count { "#cooking" in it.caption }}")
        assertTrue(after.count { "#cricket" in it.caption } > before); assertTrue(after.count { "#cooking" in it.caption } <= 2)
        assertTrue("not again what was just seen", after.none { it.id in t.seen }); assertEquals("everything stays in the list, the seen ones at the end", 60, t.line(all, emptySet(), now, emptyList(), 7).size)
        assertTrue(t.line(all, emptySet(), now, emptyList(), 7).takeLast(6).all { it.id in t.seen })
        t.notInterested(after[0]); val l = t.line(all, emptySet(), now, emptyList(), 7); assertEquals(59, l.size); assertTrue(l.none { it.id == after[0].id })
    }

    @Test fun mixed() {
        val t = Taste(); repeat(6) { t.learn(all[0], 2f) }                          // one creator is loved
        val l = t.line(all, setOf("user5"), now, emptyList(), 3); for (i in 0 until 30) assertFalse("not twice the same person in a row at $i", l[i].uid == l[i + 1].uid)
        assertTrue("the loved one comes soon", l.take(3).any { it.uid == all[0].uid }); assertTrue("the followed one too", l.take(8).any { it.uid == "user5" })
        assertEquals("the same start gives the same order", l.map { it.id }, t.line(all, setOf("user5"), now, emptyList(), 3).map { it.id }); assertFalse(l.map { it.id } == t.line(all, setOf("user5"), now, emptyList(), 4).map { it.id })
        // a new video that nobody has seen gets a place early although a hundred others are popular
        val crowd = (1..100).map { v("p$it", user = "Pop$it", views = 5000, likes = 900, days = 1.0) }; val new = v("new", user = "Newcomer", days = .1)
        for (salt in 1..9) assertTrue("salt $salt", Taste().line(crowd + new, emptySet(), now, emptyList(), salt).take(5).any { it.id == "new" })
        // after what was already shown the counting goes on
        assertEquals("new", Taste().line(crowd.drop(3) + new, emptySet(), now, crowd.take(3), 1)[0].id)
    }

    @Test fun quick() {
        val many = (1..700).map { i -> v("q$i", caption = "Something nice about number $i #tag${i % 40} #more${i % 9}", user = "U${i % 90}", views = i * 3L, days = i / 9.0) }; val t = Taste(); many.take(200).forEach { t.watched(it, 9000, 9000, now); }
        repeat(20) { t.line(many, emptySet(), now, many.take(5), it) }; val at = System.nanoTime(); repeat(10) { t.copy().line(many, emptySet(), now, many.take(5), it) }; val ms = (System.nanoTime() - at) / 10_000_000.0; println("700 videos in order: %.1f ms".format(ms)); assertTrue(ms < 200)
        val before = System.nanoTime(); repeat(10) { Find.videos("nice number 55", many, now) }; println("search in 700 videos: %.1f ms".format((System.nanoTime() - before) / 10_000_000.0))
    }

    @Test fun keptAndFaded() {
        val t = Taste(); t.fade(100); t.learn(all[0], 2f); t.watched(all[1], 9000, 9000, now); t.notInterested(all[2]); val r = Taste.read(t.write())
        assertEquals(t.people, r.people); assertEquals(t.tags, r.tags); assertEquals(t.seen, r.seen); assertEquals(t.never, r.never); assertEquals(100L, r.day)
        val x = r.people["user1"]!!; r.fade(146); assertEquals(x / 2, r.people["user1"]!!, .02f); r.fade(146); assertEquals(x / 2, r.people["user1"]!!, .02f); r.fade(900); assertTrue(r.people.isEmpty() && r.tags.isEmpty()); assertEquals(1, r.seen.size)
        assertTrue(Taste.read("").empty); assertTrue(Taste.read("rubbish\n\t\n p").empty); assertEquals(0f, Taste().watched(all[0], 300, 9000, now), 0f)
    }
}
