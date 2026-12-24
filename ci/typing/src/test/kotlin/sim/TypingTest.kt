package sim

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputConnection
import com.desk.browser.QuickTyping
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import kotlin.random.Random

abstract class Ime {
    var ic: InputConnection? = null
    val log = ArrayList<String>()
    abstract fun key(c: Char)
    abstract fun told(oldS: Int, a: Int, b: Int, f: Int, t: Int)
    abstract fun start(cursor: Int)
    protected fun hard(code: Int) {
        val now = SystemClock.uptimeMillis()
        ic?.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        ic?.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }
}

/** every letter on its own (Gboard in fields without suggestions, number keyboards) */
class CommitIme(private val numbersAsKeys: Boolean) : Ime() {
    override fun key(c: Char) {
        when {
            c == '<' -> hard(KeyEvent.KEYCODE_DEL)
            c == '^' -> ic?.commitText("\uD83D\uDE00", 1)
            c == '/' -> hard(KeyEvent.KEYCODE_ENTER)
            numbersAsKeys && c.isDigit() -> hard(KeyEvent.KEYCODE_0 + (c - '0'))
            else -> ic?.commitText(c.toString(), 1)
        }
    }
    override fun told(oldS: Int, a: Int, b: Int, f: Int, t: Int) {}
    override fun start(cursor: Int) {}
}

/** words with an underline, like the keyboard of AOSP */
class ComposeIme : Ime() {
    private var word = ""
    private var expected = 0
    override fun key(c: Char) {
        val k = ic ?: return
        when {
            c == '<' -> when {
                word.length > 1 -> { word = word.dropLast(1); k.setComposingText(word, 1); expected-- }
                word.length == 1 -> { word = ""; k.commitText("", 1); expected-- }
                else -> { val two = (k.getTextBeforeCursor(1, 0) ?: "").endsWith("\uDE00"); hard(KeyEvent.KEYCODE_DEL); expected = maxOf(0, expected - (if (two) 2 else 1)) }
            }
            c.isLetter() -> { word += c; k.setComposingText(word, 1); expected++ }
            c == '^' -> { k.finishComposingText(); word = ""; k.commitText("\uD83D\uDE00", 1); expected += 2 }
            else -> { k.commitText(word + (if (c == '/') '\n' else c), 1); word = ""; expected++ }
        }
    }
    override fun told(oldS: Int, a: Int, b: Int, f: Int, t: Int) {
        val belated = expected == a && expected == b ||
            !(expected == oldS && oldS != a) && a == b && (a - oldS) * (expected - a) >= 0
        if (belated) return
        ic?.finishComposingText()
        word = ""
        start(a)
    }
    override fun start(cursor: Int) {
        val k = ic ?: return
        word = ""; expected = cursor
        val w = (k.getTextBeforeCursor(40, 0) ?: "").takeLastWhile { it.isLetter() }.toString()
        val after = k.getTextAfterCursor(2, 0) ?: ""
        if (w.isNotEmpty() && (after.isEmpty() || !after[0].isLetter())) { k.setComposingRegion(cursor - w.length, cursor); word = w }
    }
}

/** as the one above, but every step in a bundle, with its region set again and the text read before and after (other keyboards) */
class BundleIme : Ime() {
    private var word = ""
    private var before = ""         // what it believes to stand before the cursor
    var surprises = 0
    private fun look() {
        val t = (ic?.getTextBeforeCursor(1000, 0) ?: "").toString().replace('\u00a0', ' ')
        if (t != before) { surprises++; before = t; if (word.isNotEmpty()) ic?.finishComposingText(); word = "" }
    }
    override fun key(c: Char) {
        val k = ic ?: return
        look()
        k.beginBatchEdit()
        when {
            c == '<' -> if (before.isNotEmpty()) {
                if (word.isNotEmpty()) { word = word.dropLast(1); if (word.isEmpty()) k.commitText("", 1) else k.setComposingText(word, 1); before = before.dropLast(1) }
                else { val n = if (before.endsWith("\uDE00")) 2 else 1; k.deleteSurroundingText(n, 0); before = before.dropLast(n) }
            }
            c == '^' -> { k.finishComposingText(); word = ""; k.commitText("\uD83D\uDE00", 1); before += "\uD83D\uDE00" }
            c.isLetter() -> {
                if (word.isNotEmpty()) k.setComposingRegion(before.length - word.length, before.length)
                word += c; k.setComposingText(word, 1); before += c
            }
            else -> { k.finishComposingText(); word = ""; val x = if (c == '/') "\n" else c.toString(); k.commitText(x, 1); before += x }
        }
        k.endBatchEdit()
        look()
    }
    override fun told(oldS: Int, a: Int, b: Int, f: Int, t: Int) { if (a == b && a != before.length) { ic?.finishComposingText(); word = ""; look() } }
    override fun start(cursor: Int) { word = ""; before = (ic?.getTextBeforeCursor(1000, 0) ?: "").toString() }
}

class Params(
    val name: String, val transport: IntRange, val frame: Int, val busy: IntRange, val gap: IntRange, val ime: IntRange,
    val stall: IntRange = 0..0, val change: ((String) -> String)? = null, val max: Int = Int.MAX_VALUE, val numbers: Boolean = false,
    val text: ((Random) -> Pair<String, String>)? = null, val lines: Boolean = false, val initial: (Random) -> Pair<String, Int> = { "" to 0 }, val send: Boolean = false,
    val tasks: IntRange = 0..0, val every: IntRange = 0..0, val clears: Int = 0, val pause: IntRange = 1600..1600, val eats: Boolean = false, val chips: Boolean = false, val human: Boolean = false
)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class TypingTest {
    private val h = Handler(Looper.getMainLooper())
    private val words = "hello world again there you come home now ok thanks it is a test of all the words that we know see me at ten".split(" ")

    private fun sentence(r: Random): Pair<String, String> {
        val keys = StringBuilder(); val want = StringBuilder()
        repeat(r.nextInt(2, 6)) { i ->
            if (i > 0) { keys.append(' '); want.append(' ') }
            for (c in words.random(r)) {
                if (r.nextInt(12) == 0) { val n = r.nextInt(1, 3); repeat(n) { keys.append("xqj".random(r)) }; repeat(n) { keys.append('<') } }
                keys.append(c); want.append(c)
            }
        }
        return keys.toString() to want.toString()
    }

    var trace = false
    /** how questions are answered: "first" = before everything else but the letters, "early" = before the letters too, "turn", "no", "never" */
    private val ask = System.getProperty("sim.ask") ?: "first"
    var late = 0L
    var surprises = 0
    fun one(seed: Int, p: Params, compose: Int, quick: Boolean): Triple<String, String, String> {
        shadowOf(Looper.getMainLooper()).idleFor(12000 - SystemClock.uptimeMillis() % 12000, TimeUnit.MILLISECONDS)
        val r = Random(seed)
        val (keys, want) = p.text?.invoke(r) ?: sentence(r)
        val busy = p.busy.random(r)
        val stall = p.stall.random(r)
        QuickTyping.pace = (p.frame / 2 + busy + 2 * p.transport.last).toLong()
        val (first, cur0) = p.initial(r)
        val w = World(r, p.transport, p.frame, busy, if (stall > 0) r.nextInt(0, 4) else -1, stall, p.tasks, p.every, p.clears, p.eats, p.chips, p.change, p.max, first, cur0)
        val view = View(RuntimeEnvironment.getApplication())
        val java = Java(view)
        val page = Page(w, java)
        java.page = page
        java.begin(first, cur0)
        val ime: Ime = when (compose) { 0 -> CommitIme(p.numbers); 1 -> ComposeIme(); else -> BundleIme() }
        var typing: QuickTyping? = null
        var toldS = cur0
        val t0 = SystemClock.uptimeMillis()
        fun say(s: String) { if (trace) println("%5d %s".format(SystemClock.uptimeMillis() - t0, s)) }
        var imeAt = 0L
        fun atIme(work: () -> Unit) { val t = maxOf(imeAt, SystemClock.uptimeMillis() + p.ime.random(r)); imeAt = t; h.postAtTime({ work() }, t) }
        var last = intArrayOf(cur0, cur0, -1, -1)
        // InputMethodManager.updateSelection: only news go to the keyboard
        fun imm(n: IntArray) {
            if (n.contentEquals(last)) return
            last = n
            atIme { val o = toldS; toldS = n[0]; ime.told(o, n[0], n[1], n[2], n[3]) }
        }
        fun pipe(a: Int, b: Int, f: Int, t: Int) {
            val x = typing?.instead(a, b, f in 0 until t)
            val n = if (x == null) intArrayOf(a, b, f, t) else intArrayOf(x[0], x[0], x[1], x[2])
            say("told $a $f..$t ${if (x != null) "instead ${x.joinToString()}" else ""}   page='${page.text}' shadow=${java.shadow()}")
            imm(n)
        }
        fun connect() {
            if (quick) {
                typing?.closeConnection()
                typing = QuickTyping(java.ic, view, if (p.numbers) InputType.TYPE_CLASS_PHONE else InputType.TYPE_CLASS_TEXT or (if (p.lines) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0), typing, { if (System.getProperty("sim.blind") != null) null else java.undone }, { answer ->
                    if (ask == "never") {} else if (ask == "no") h.post { answer(false) }
                    else page.question(ask) { answer(true); say("answer  fast ${QuickTyping.fast} slow ${QuickTyping.slow} pace ${QuickTyping.pace} trip ${QuickTyping.trip} grace ${QuickTyping.grace()}") }
                }) { c, f, t -> h.post { say("say $c $f..$t"); imm(intArrayOf(c, c, f, t)) } }
                ime.ic = typing
            } else ime.ic = java.ic
        }
        java.told = { a, b, f, t -> pipe(a, b, f, t) }
        if (trace && System.getProperty("sim.more") != null) java.log = { say(it) }
        java.onRestart = { say("restart"); connect(); atIme { val c = android.text.Selection.getSelectionEnd(java.editable); toldS = c; ime.start(c) } }
        connect()
        ime.start(cur0)
        // the page tells where the cursor is when the field gets the focus: some time around the first letter
        h.postDelayed({ if (page.text.length == first.length) java.told(cur0, cur0, -1, -1) }, 40L + r.nextInt(60))
        var t = SystemClock.uptimeMillis() + 50
        var sent: String? = null
        // PageView.onTouchEvent
        fun touchPage(work: () -> Unit) {
            val since = SystemClock.uptimeMillis()
            val q = typing
            fun go() { if (q?.open() == true && SystemClock.uptimeMillis() - since < 1500) h.postDelayed({ go() }, 8) else { q?.touch(); say("tap"); work() } }
            if (q?.open() == true) { q.hurry(); h.postDelayed({ go() }, 8) } else { q?.touch(); say("tap"); work() }
        }
        for (c in keys) {
            if (c == '~') { t += p.pause.random(r); continue }
            if (p.human && r.nextInt(5) == 0) t += r.nextInt(100, 2500)
            // a tap into the page: "@" and the new place of the cursor
            if (c >= '\uE000' && c <= '\uE0FF') { val to = c - '\uE000'; h.postAtTime({ touchPage { page.tap { to } } }, t); t += 450; continue }
            h.postAtTime({ atIme { say("key '$c'   page='${page.text}' shadow=${java.shadow()}"); ime.key(c) } }, t)
            t += p.gap.random(r)
        }
        val end = t
        if (p.send) h.postAtTime({ touchPage { page.click { sent = page.text.toString() } } }, t)
        shadowOf(Looper.getMainLooper()).idleFor(t - SystemClock.uptimeMillis() + 9000 + stall, TimeUnit.MILLISECONDS)
        late = maxOf(0L, page.changedAt - end)
        surprises += (ime as? BundleIme)?.surprises ?: 0
        if (quick) typing?.closeConnection()
        shadowOf(Looper.getMainLooper()).idleFor(3000, TimeUnit.MILLISECONDS)
        page.close()
        val w0 = if (first.isEmpty()) want else first.substring(0, cur0) + want + first.substring(cur0)
        return Triple(keys, w0, if (p.send) sent ?: "nothing" else if (p.eats) page.took.joinToString("") else if (p.clears > 0 || p.chips) page.took.joinToString("|") else page.text.toString())
    }

    @Test fun typing() {
        val n = (System.getProperty("sim.n") ?: "400").toInt()
        val only = (System.getProperty("sim.only") ?: "").replace("_", " ")
        val seed = System.getProperty("sim.seed")
        val digits = { r: Random -> val s = (1..12).map { r.nextInt(10) }.joinToString(""); s to s.chunked(4).joinToString(" ") }
        val group = { s: String -> s.replace(" ", "").chunked(4).joinToString(" ") }
        val all = listOf(
            Params("phone", 1..3, 16, 0..8, 90..200, 1..6),
            Params("phone, slow page", 1..5, 16, 20..120, 90..220, 1..8),
            Params("weak phone", 2..15, 33, 0..60, 100..220, 3..20),
            Params("emulator", 2..20, 100, 0..90, 95..160, 5..40),
            Params("bad emulator", 5..60, 200, 0..90, 95..200, 10..80),
            Params("stuck page", 1..5, 16, 0..20, 110..250, 1..8, stall = 800..3000),
            Params("numbers in groups, phone", 1..3, 16, 0..20, 100..220, 1..6, change = group, numbers = true, text = digits),
            Params("numbers in groups, weak phone", 2..15, 33, 0..80, 100..220, 3..20, change = group, numbers = true, text = digits),
            Params("numbers in groups, emulator", 2..20, 100, 0..90, 95..160, 5..40, change = group, numbers = true, text = digits),
            Params("small letters become big", 1..3, 16, 0..20, 120..250, 1..6, change = { it.uppercase() }, text = { r -> val s = sentence(r); s.first to s.second.uppercase() }),
            Params("no z", 1..3, 16, 0..20, 120..250, 1..6, change = { it.replace("z", "") }, text = { r -> val s = sentence(r).second; val k = StringBuilder(); for (c in s) { if (r.nextInt(6) == 0) k.append('z'); k.append(c) }; k.toString() to s }),
            Params("no z, slow page", 1..5, 16, 20..120, 120..250, 1..8, change = { it.replace("z", "") }, text = { r -> val s = sentence(r).second; val k = StringBuilder(); for (c in s) { if (r.nextInt(6) == 0) k.append('z'); k.append(c) }; k.toString() to s }),
            Params("big letters, slow page", 1..5, 16, 20..120, 120..250, 1..8, change = { it.uppercase() }, text = { r -> val s = sentence(r); s.first to s.second.uppercase() }),
        )
        val lineText = { r: Random -> val s = sentence(r); s.first.replace(' ', '/') to s.second.replace(' ', '\n') }
        val middle = { r: Random -> "abc def ghi" to r.nextInt(0, 12) }
        // typing, then a tap to another place, typing there
        val tapped = { r: Random ->
            val a = sentence(r); val keys = StringBuilder(a.first); val want = StringBuilder(a.second)
            repeat(r.nextInt(1, 4)) {
                val at = r.nextInt(0, want.length + 1); val b = sentence(r)
                keys.append('\uE000' + at).append(b.first); want.insert(at, b.second)
            }
            keys.toString() to want.toString()
        }
        val faces = { r: Random ->
            val keys = StringBuilder(); val want = StringBuilder()
            repeat(r.nextInt(3, 7)) { val s = words.random(r); keys.append(s); want.append(s); repeat(r.nextInt(1, 3)) { keys.append('^'); want.append("\uD83D\uDE00") }
                if (r.nextInt(2) == 0) { keys.append("^<") } }
            keys.toString() to want.toString()
        }
        val more = listOf(
            Params("Enter, phone", 1..3, 16, 0..20, 90..200, 1..6, text = lineText, lines = true),
            Params("Enter, emulator", 2..20, 100, 0..90, 95..160, 5..40, text = lineText, lines = true),
            Params("in the middle, phone", 1..3, 16, 0..20, 90..200, 1..6, initial = middle, text = { r -> val s = sentence(r); " " + s.first + " " to " " + s.second + " " }),
            Params("in the middle, emulator", 2..20, 100, 0..90, 95..160, 5..40, initial = middle, text = { r -> val s = sentence(r); " " + s.first + " " to " " + s.second + " " }),
            Params("full field", 1..3, 16, 0..20, 120..250, 1..6, max = 6, text = { r -> val s = sentence(r).second; s to s.take(6) }),
            Params("page empties the field, phone", 1..3, 16, 0..20, 90..200, 1..6, clears = 700, text = { r -> val a = List(3) { words.random(r) }; a.joinToString("~") to a.joinToString("|") }),
            Params("same word again, phone", 1..3, 16, 0..20, 90..200, 1..6, clears = 700, text = { r -> val a = words.random(r); "$a~$a~$a" to "$a|$a|$a" }),
            Params("same word again, emulator", 2..20, 100, 0..90, 95..160, 5..40, clears = 700, text = { r -> val a = words.random(r); "$a~$a~$a" to "$a|$a|$a" }),
            Params("same word soon, phone", 1..3, 16, 0..20, 90..200, 1..6, clears = 700, pause = 700..1300, text = { r -> val a = words.random(r); "$a~$a~$a" to "$a|$a|$a" }),
            Params("same word soon, weak phone", 2..15, 33, 0..60, 100..220, 3..20, clears = 700, pause = 760..1400, text = { r -> val a = words.random(r); "$a~$a~$a" to "$a|$a|$a" }),
            Params("same word soon, emulator", 2..20, 100, 0..90, 95..160, 5..40, clears = 700, pause = 1000..1600, text = { r -> val a = words.random(r); "$a~$a~$a" to "$a|$a|$a" }),
            Params("human, phone", 1..3, 16, 0..20, 80..260, 1..6, human = true),
            Params("human, slow page", 1..5, 16, 20..160, 80..260, 1..8, human = true),
            Params("human, stuck page", 1..5, 16, 0..40, 80..260, 1..8, human = true, stall = 500..2500),
            Params("taps, phone", 1..3, 16, 0..20, 90..200, 1..6, text = tapped),
            Params("taps, slow page", 1..5, 16, 20..120, 90..200, 1..8, text = tapped),
            Params("faces, phone", 1..3, 16, 0..20, 90..200, 1..6, text = faces),
            Params("faces, emulator", 2..20, 100, 0..90, 95..160, 5..40, text = faces),
            Params("editor that eats, phone", 1..3, 16, 0..10, 90..200, 1..6, eats = true, text = { r -> val s = sentence(r).second; s to s }),
            Params("editor that eats, slow", 1..5, 16, 20..80, 90..200, 1..8, eats = true, text = { r -> val s = sentence(r).second; s to s }),
            Params("tags, phone", 1..3, 16, 0..20, 90..200, 1..6, chips = true, text = { r -> val a = List(4) { words.random(r) }; a.joinToString("") { "$it " } to a.joinToString("|") }),
            Params("tags, slow page", 1..5, 16, 20..120, 90..200, 1..8, chips = true, text = { r -> val a = List(4) { words.random(r) }; a.joinToString("") { "$it " } to a.joinToString("|") }),
            Params("tags, emulator", 2..20, 100, 0..90, 95..160, 5..40, chips = true, text = { r -> val a = List(4) { words.random(r) }; a.joinToString("") { "$it " } to a.joinToString("|") }),
            Params("tags, heavy page", 1..3, 16, 0..20, 90..200, 1..6, tasks = 30..400, every = 50..900, chips = true, text = { r -> val a = List(4) { words.random(r) }; a.joinToString("") { "$it " } to a.joinToString("|") }),
            Params("heavy page, phone", 1..3, 16, 0..20, 90..200, 1..6, tasks = 30..400, every = 50..900),
            Params("heavy page, weak phone", 2..15, 33, 0..60, 100..220, 3..20, tasks = 50..900, every = 100..1500),
            Params("heavy page, emulator", 2..20, 100, 0..90, 95..160, 5..40, tasks = 50..700, every = 100..1500),
            Params("heavy page, no z", 1..3, 16, 0..20, 120..250, 1..6, tasks = 30..400, every = 50..900, change = { it.replace("z", "") }, text = { r -> val s = sentence(r).second; val k = StringBuilder(); for (c in s) { if (r.nextInt(6) == 0) k.append('z'); k.append(c) }; k.toString() to s }),
            Params("heavy page, numbers in groups", 1..3, 16, 0..20, 100..220, 1..6, tasks = 30..400, every = 50..900, change = group, numbers = true, text = digits),
            Params("heavy page, Enter", 1..3, 16, 0..20, 90..200, 1..6, tasks = 30..400, every = 50..900, text = lineText, lines = true),
            Params("heavy page, send", 1..3, 16, 0..20, 90..200, 1..6, tasks = 30..400, every = 50..900, send = true),
            Params("send, phone", 1..3, 16, 0..20, 90..200, 1..6, send = true),
            Params("send, slow page", 1..5, 16, 20..120, 90..220, 1..8, send = true),
            Params("send, emulator", 2..20, 100, 0..90, 95..160, 5..40, send = true),
        )
        for (p in all + more) {
            if (only.isNotEmpty() && !p.name.contains(only)) continue
            for (compose in 0..2) {
                if (p.numbers && compose > 0) continue
                val res = ArrayList<String>()
                for (quick in listOf(false, true)) {
                    var bad = 0; val ex = ArrayList<String>(); val lates = ArrayList<Long>(); surprises = 0
                    for (s in 1..n) {
                        val (k, want, got) = try { one(s, p, compose, quick) } catch (e: Throwable) { Triple("", "", "CRASH $e ${e.stackTrace.take(4)}") }
                        lates.add(late)
                        if (want != got) { bad++; if (ex.size < 4) ex.add("#$s '$k' -> '$got'") }
                    }
                    lates.sort()
                    if (n > 0) res.add("${if (quick) "NEW" else "old"}: wrong %.1f%% (%d), late %d/%d ms%s".format(100.0 * bad / n, bad, lates[n / 2], lates[n * 95 / 100], if (compose == 2) ", surprises $surprises" else "") + if (quick) ex.joinToString("") { "\n        $it" } else "")
                }
                println("${p.name} / ${listOf("letters", "words", "bundles")[compose]}: " + res.joinToString("  "))
            }
        }
        if (seed != null) {
            val (s, name, kind) = seed.replace("_", " ").split(";")
            trace = true
            println(one(s.toInt(), (all + more).first { it.name == name }, listOf("letters", "words", "bundles").indexOf(kind), System.getProperty("sim.old") == null))
        }
    }
}
