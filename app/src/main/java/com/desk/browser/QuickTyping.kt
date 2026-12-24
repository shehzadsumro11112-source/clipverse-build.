package com.desk.browser

import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.Selection
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.CompletionInfo
import android.view.inputmethod.CorrectionInfo
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.SurroundingText
import android.view.inputmethod.TextAttribute
import androidx.annotation.RequiresApi
import org.mozilla.geckoview.GeckoSession

/**
 * Quick typing in a page.
 *
 * The engine keeps its own copy of the text for the keyboard, and the page answers every letter some milliseconds
 * later. Until that answer is there, the copy can go back to an older state: the last letter is missing, or it is there
 * but the cursor stands before it. A quick next letter was then written in front of it ("hello wordl"), and the
 * keyboard was told that the cursor had moved. So here
 *  - the keyboard works on a text of its own ([mine]): its steps are in there at once and it is told so at once, as in
 *    every other app,
 *  - the steps go to the page one after the other: a letter waits until the page has answered the one before it. On a
 *    phone the answer is mostly there long before the next letter,
 *  - when the page has changed the text itself, the keyboard is told, and only what is new of its word is written.
 * All waits are short and have an end: a page may really want the older text (only digits allowed, the field is full),
 * and some pages do not answer at all.
 *
 * Everything here runs on the one thread that the engine uses for the keyboard, except where it is said.
 */
class QuickTyping(
    private val ic: BaseInputConnection, view: View, inputType: Int, earlier: QuickTyping?, private val tell: (Int, Int, Int) -> Unit
) : InputConnectionWrapper(ic, false) {
    private companion object {
        const val STEP = 4L
        /** how long pages need for an answer on this phone (it is learned while typing), and the shortest and longest of late */
        @Volatile var pace = 40L
        @Volatile var fast = 0f
        @Volatile var slow = 0f
        private var heard = 0

        fun learn(took: Long) {
            val ms = minOf(took, 1000L)
            pace = (3 * pace + ms) / 4
            val t = if (heard < 4) ms.toFloat() else minOf(ms.toFloat(), 2 * slow + 20f)
            if (heard == 0) {
                fast = t
                slow = t
            }
            fast = if (t < fast) t else fast + (t - fast) / 16
            slow = if (t > slow) t else slow - (slow - t) / 16
            if (heard < 4) heard++
        }

        /**
         * A page that was awake for so long has told everything. It tells its news with its next picture: this wait is what
         * makes the difference between a fast and a slow answer.
         */
        fun grace() = (if (heard < 4) 2 * pace else ((slow - fast) * 1.5f).toLong() + 2 * trip).coerceIn(20L, 300L)
        /** how long a question and its answer need when the page has nothing else to do (learned too) */
        @Volatile var trip = 20L
        fun quick(t: Long) = t <= 2 * trip + 10L
        fun tripped(t: Long) {
            trip = if (t < trip) maxOf(t, 2L) else trip + (minOf(t, 4 * trip) - trip + 15L) / 16
        }
        /** the engine has answered a question since the browser was started */
        @Volatile var works = false
        /** the longest wait for the answer to a question: the page is busy with something long */
        const val ASLEEP = 6000L
        /** without answers to questions: the wait for news of a step */
        fun news() = (5 * pace).coerceIn(80L, 500L)
        /**
         * no letter comes later than this because of the answer: on a slow page several letters are on their way.
         * (Not in a field where the page changes what is typed: there the order of the numbers is worth more.)
         */
        const val LAG = 400L
        /** so often the page took a letter away: the keyboard is told of it at once */
        const val PATIENT = 2
        /** so many letters before the cursor are compared */
        const val LOOK = 40
        const val KEEP = 16
        /** the places before the last steps can come back even after an answer */
        const val NEAR = 3
        /** in a longer text the keyboard works on the engine's text itself */
        const val LONG = 20000
        /** so long the keyboard needs at most until it knows what it was told */
        fun knows() = (3 * pace).coerceIn(60L, 250L)

        /** letters and numbers only: the page may have put something in between */
        fun bare(t: String) = t.filter { it.isLetterOrDigit() }.lowercase()

        /** nothing changes (begin and end of a bundle) */
        const val PLAIN = 0
        /** the text changes */
        const val WRITES = 1
        /** a key: the page decides what it does */
        const val KEY = 2
        /** only the cursor moves */
        const val MOVES = 3
    }

    /** what stands in the field: the cursor, the length of the text, the letters before the cursor */
    private data class Place(val cursor: Int, val length: Int, val text: String)

    /** one step of the keyboard; [kind] = what is known after it */
    private class Step(val kind: Int, val run: () -> Unit) {
        val at = SystemClock.uptimeMillis()
    }

    /** what the keyboard expects after its last step (also read by the screen's thread); [busy] = steps are waiting */
    private class Expected(val cursor: Int, val from: Int, val to: Int, val older: IntArray, val at: Long, val busy: Boolean)

    /** when the keyboard was told that no word is underlined any more (0 = there is one) */
    @Volatile private var goneAt = 0L

    /** a text (the engine's or the keyboard's own) and the underlined word in it */
    private inner class Editor(val ic: BaseInputConnection) {
        /** the word as the keyboard knows it, and how much of it the page has already made its own */
        private var word: String? = null
        private var wordAt = 0L
        private var taken = ""

        fun wordIs(w: CharSequence?) {
            word = w?.toString()
            wordAt = SystemClock.uptimeMillis()
            if (w == null) taken = ""
        }

        fun sameWord(o: Editor) {
            word = o.word
            wordAt = o.wordAt
            taken = o.taken
        }

        /**
         * The keyboard writes the underlined word again with every letter ("hel", "hell"). When the page has changed the
         * text, the underline is gone and the word stands there already: then only what is new of the word is written.
         * As soon as the keyboard knows of it, it begins a new word.
         */
        private fun news(text: CharSequence?, last: Boolean): CharSequence? {
            if (goneAt > wordAt && SystemClock.uptimeMillis() - goneAt > knows()) wordIs(null)
            val w = word
            val e = ic.editable
            if (text == null || e == null || w.isNullOrEmpty()) return text
            if (BaseInputConnection.getComposingSpanStart(e) < 0) taken = w
            if (taken.isEmpty()) return text
            // (one and the same letter again is a new word)
            if (text.startsWith(taken) && (text.length > 1 || last)) return text.subSequence(taken.length, text.length)
            if (taken.startsWith(text) && text.length == taken.length - 1) {
                val there = bare(place()?.text ?: "")
                val whole = there.endsWith(bare(taken))
                if (whole || there.endsWith(bare(text.toString()))) {
                    // its last letter was deleted (the page may have taken it away already)
                    ic.setComposingText("", 1)
                    if (whole) ic.deleteSurroundingText(1, 0)
                    taken = text.toString()
                    return ""
                }
            }
            taken = ""
            return text
        }

        fun commit(text: CharSequence?, cursor: Int) {
            ic.commitText(news(text, true), cursor)
            wordIs(null)
        }

        fun compose(text: CharSequence?, cursor: Int) {
            ic.setComposingText(news(text, false), cursor)
            wordIs(text)
        }

        fun region(start: Int, end: Int) {
            ic.setComposingRegion(start, end)
            wordIs(null)
            val e = ic.editable ?: return
            val from = minOf(start, end).coerceIn(0, e.length)
            val to = maxOf(start, end).coerceIn(0, e.length)
            if (from < to) wordIs(e.subSequence(from, to))
        }

        fun part(start: Int, end: Int): String {
            val e = ic.editable ?: return ""
            val from = minOf(start, end).coerceIn(0, e.length)
            return e.subSequence(from, maxOf(start, end).coerceIn(from, e.length)).toString()
        }

        /** The keyboard means the text [meant] in its own text; in the page it may stand [d] letters further, or be changed */
        fun regionOf(meant: String, start: Int, end: Int, d: Int) {
            when {
                d == 0 && part(start, end) == meant -> region(start, end)
                meant == word -> {}         // (its word as the page has changed it, see news)
                part(start + d, end + d) == meant -> region(start + d, end + d)
                part(start, end) == meant -> region(start, end)
                else -> {                   // (the page has changed this word: it is done, only new letters are written)
                    finish()
                    wordIs(meant)
                    taken = meant
                }
            }
        }

        fun finish() {
            ic.finishComposingText()
            wordIs(null)
        }

        fun replace(start: Int, end: Int, text: CharSequence, cursor: Int) {
            finish()
            ic.setSelection(start, end)
            ic.commitText(text, cursor)
        }

        fun place(): Place? {
            val e = ic.editable ?: return null
            val c = Selection.getSelectionEnd(e)
            if (c < 0 || c > e.length || Selection.getSelectionStart(e) != c) return null
            return Place(c, e.length, e.subSequence(maxOf(0, c - LOOK), c).toString().replace('\u00a0', ' '))
        }
    }

    private val typeName = Integer.toHexString(inputType)
    /** a field with more than one line */
    private val lines = inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0

    private val page = Editor(ic)
    private val mine = Editor(BaseInputConnection(view, true))
    /** [mine] can be used; it was changed and the keyboard was not told yet */
    private var follows = false
    private var fresh = false

    private val waiting = ArrayDeque<Step>()
    @Volatile private var busy = false
    @Volatile private var handler: Handler? = null
    private var refused = 0
    /** how many bundles of steps are open: for the page, and for the keyboard (that is ahead of the page) */
    private var depth = 0
    private var bundle = 0

    /** where the last step left the text of the page (and the underlined word) */
    private var last: Place? = null
    private var lastFrom = -1
    private var lastTo = -1
    @Volatile private var lastAt = 0L
    /** the places before the last steps and before all steps without an answer: only these can come back by themselves */
    private val past = ArrayDeque<Place>()
    /** when the text was changed last; 0 = the page has answered */
    @Volatile private var changedAt = 0L

    /** the steps that were sent to the page, and when the last one was sent */
    @Volatile private var sent = 0
    @Volatile private var sentAt = 0L
    /**
     * The question to the page (see [isFinal]): for how many steps it was, when it was sent, when the answer came
     * (0 = not yet), and if there are answers at all
     */
    @Volatile private var askedFor = -1
    @Volatile private var askedAt = 0L
    @Volatile private var answeredAt = 0L
    /** the questions that were sent and the answers that came, to know which question an answer is for */
    @Volatile private var asks = 0
    private var got = 0
    @Volatile private var answers = true
    /** the first question for these steps */
    private var askedFirst = 0L
    /** the last answer that was looked at, and how long the page was awake since it has all steps (-1 = not known if it has) */
    private var seenAt = 0L
    private var awake = -1L
    /** how often the page told something, and how often until it had all steps (-1 = not known) */
    @Volatile private var news = 0
    @Volatile private var newsThen = -1
    /** so many letters have no answer yet */
    private var flying = 0
    /** so many letters were answered as expected: the field is a normal one */
    private var normal = 0
    /** the page took a letter away here: it is asked after every letter */
    private var takes: Boolean = earlier != null && earlier.takes && SystemClock.uptimeMillis() - earlier.lastAt < 10000L
    /** what the keyboard itself wants to know about the cursor */
    @Volatile private var watching = 0
    /** something waits for the last letters (a touch) */
    private var rush = false
    /** the page changes what is typed here, a phone number for example (the keyboard is often started again after that) */
    @Volatile private var changes: Boolean = (inputType and InputType.TYPE_MASK_CLASS).let { it == InputType.TYPE_CLASS_PHONE || it == InputType.TYPE_CLASS_NUMBER } ||
        earlier != null && earlier.changes && SystemClock.uptimeMillis() - earlier.lastAt < 10000L
    @Volatile private var expected: Expected? = null

    /** a key was sent: the text before it, and where the cursor should be after it (-1 = not known) and what should stand there */
    private var keyFrom: Place? = null
    private var keyTo = -1
    private var keyText = ""

    /** the last answer of the page */
    @Volatile private var heardAt = 0L
    @Volatile private var heardCursor = -1

    /** when the page has answered the last step */
    @Volatile private var confirmedAt = 0L

    /** the person touched the page: the cursor may be anywhere now */
    @Volatile private var touched = false
    /** the page has changed the text itself, some time after the last step */
    @Volatile private var moved = false

    private fun forget(all: Boolean = true) {
        last = null
        if (all) past.clear()
        keyFrom = null
        changedAt = 0L
        flying = 0
    }

    private fun isOlder(p: Place) = past.any { it.cursor == p.cursor && it.text == p.text }

    /** the page has done the keys: the text is as expected */
    private fun keyIsDone(h: Place) = h.cursor == keyTo && h.text.endsWith(keyText)

    /** false = something that was typed is still on its way to the page and back */
    private fun settled(key: Boolean = false, came: Long = SystemClock.uptimeMillis()): Boolean {
        if (touched) {
            touched = false
            forget()
            page.wordIs(null)
        }
        if (moved) {
            moved = false
            forget()
        }
        if (depth > 0) return true      // (inside a bundle the engine takes in no answers)
        val now = SystemClock.uptimeMillis()
        val h = page.place() ?: return true
        if (keyFrom != null && !key) {
            if (!keyIsDone(h) && !isFinal(now)) return false
            keyFrom = null
        }
        val l = last ?: return true
        if (h == l) {
            if (refused > 0 && now - lastAt > 100L) refused--
            if (changedAt == 0L || key) return true
            if (heardAt >= changedAt && heardCursor == h.cursor) {
                learn(heardAt - changedAt)
                if (normal < 3) normal++
            } else if (!changes && (rush || now - came > LAG)) return true
            else if (!isFinal(now)) return false
            while (past.size > NEAR) past.removeFirst()
            changedAt = 0L
            flying = 0
            return true
        }
        val older = isOlder(h)
        if (older && repair(l)) return true
        if ((older || changedAt != 0L && !hasAll(h, l)) && !isFinal(now)) return false
        if (!older) {
            changes = true
            past.clear()
            changedAt = 0L
            flying = 0
            return true
        }
        // the page has taken the letter away
        takes = true
        if (refused < PATIENT) refused++
        forget()
        if (waiting.isEmpty()) {        // (otherwise the keyboard is told when everything is done)
            expected = null
            tellNow()
        }
        return true
    }

    /** the page has put something in between or made the letters big, but all that was typed is there */
    private fun hasAll(h: Place, l: Place) = h.cursor <= LOOK && l.cursor <= LOOK && l.text.isNotEmpty() && l.text.last().isLetterOrDigit() && bare(h.text) == bare(l.text)

    /**
     * Has the page done all steps, and told what came of them? The text can still be an older one, or without the last
     * letter. So the page is asked: the engine answers after everything that was sent before the question. Its news come
     * with its next picture. If there are none although it was awake for so long, the text is as the page wants it.
     */
    private fun isFinal(now: Long): Boolean {
        if (!answers) return now - sentAt >= news()
        if (askedFor != sent) {
            ask(now)
            return false
        }
        val said = answeredAt
        if (said == 0L) {
            // (there is news of the page but no answer, or there never was one)
            if (heardAt - askedAt > 1000L || !works && now - askedFirst > 1000L) {
                answers = false
                android.util.Log.d("RayanTyping", "NO ANSWERS heard ${heardAt - askedAt}")
            }
            return now - askedFirst >= ASLEEP
        }
        if (said != seenAt) {
            // (the time with a late answer does not count: the page was busy and could not tell anything)
            if (awake < 0L) awake = 0L else if (quick(said - askedAt)) awake += said - seenAt
            tripped(said - askedAt)
            seenAt = said
        }
        if (awake >= grace() || now - askedFirst >= ASLEEP) {
            android.util.Log.d("RayanTyping", "FINAL after ${now - askedFirst} awake=$awake grace=${grace()} fast=$fast slow=$slow trip=$trip last='${last?.text}' is='${page.place()?.text}'")
            return true
        }
        // (in a field that takes letters away, or that never kept one: the first news after the answer are about this letter)
        if ((takes || normal == 0) && flying == 1 && watching == 0 && news > newsThen) {
            android.util.Log.d("RayanTyping", "QUICK after ${now - askedFirst} last='${last?.text}' is='${page.place()?.text}'")
            return true
        }
        ask(now)
        return false
    }

    private fun ask(now: Long) {
        if (askedFor != sent) {
            askedFirst = now
            awake = -1L
            newsThen = -1
        }
        answeredAt = 0L
        askedFor = sent
        askedAt = now
        asks++
        android.util.Log.d("RayanTyping", "ASK $asks for $sent type=${typeName}")
        if (!ic.requestCursorUpdates(InputConnection.CURSOR_UPDATE_IMMEDIATE or watching)) answers = false
    }

    /** the engine tells where the cursor is (on the screen's thread); true = that was only the answer to the question here */
    fun answered(): Boolean {
        if (got >= asks) return false
        works = true
        android.util.Log.d("RayanTyping", "ANSWER ${got + 1}/$asks after ${SystemClock.uptimeMillis() - askedAt}")
        if (++got == asks) {
            if (newsThen < 0) newsThen = news
            answeredAt = SystemClock.uptimeMillis()
        }
        return watching == 0
    }

    override fun requestCursorUpdates(cursorUpdateMode: Int): Boolean {
        watching = cursorUpdateMode and InputConnection.CURSOR_UPDATE_MONITOR
        android.util.Log.d("RayanTyping", "KEYBOARD ASKS mode=$cursorUpdateMode")
        return ic.requestCursorUpdates(cursorUpdateMode)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun requestCursorUpdates(cursorUpdateMode: Int, cursorUpdateFilter: Int): Boolean =
        if (cursorUpdateFilter == 0) requestCursorUpdates(cursorUpdateMode) else ic.requestCursorUpdates(cursorUpdateMode, cursorUpdateFilter)

    /** the text is right, only the cursor (and the underlined word) was put back to an older place */
    private fun repair(l: Place): Boolean {
        val e = ic.editable ?: return true
        if (e.length != l.length || e.subSequence(l.cursor - l.text.length, l.cursor).toString().replace('\u00a0', ' ') != l.text) return false
        val from = BaseInputConnection.getComposingSpanStart(e)
        val to = BaseInputConnection.getComposingSpanEnd(e)
        if (lastFrom >= 0 && lastTo in (lastFrom + 1)..e.length && (from != lastFrom || to != lastTo)) ic.setComposingRegion(lastFrom, lastTo)
        ic.setSelection(l.cursor, l.cursor)
        return true
    }

    /** the keyboard gets to know where the cursor really is */
    private fun tellNow() {
        val e = ic.editable ?: return
        val from = BaseInputConnection.getComposingSpanStart(e)
        val to = BaseInputConnection.getComposingSpanEnd(e)
        goneAt = if (from in 0 until to) 0L else SystemClock.uptimeMillis()
        tell(Selection.getSelectionEnd(e), from, to)
    }

    /**
     * The engine wants to tell the keyboard that the cursor is at [cursor] (on the screen's thread).
     * null = that is right, otherwise what is told instead: the cursor and the underlined word
     */
    fun instead(start: Int, cursor: Int, word: Boolean): IntArray? {
        heardCursor = cursor
        heardAt = SystemClock.uptimeMillis()
        news++
        val x = expected
        android.util.Log.d("RayanTyping", "HEARD $cursor word=$word expected=${x?.cursor} after last step ${heardAt - sentAt}")
        if (x != null && start == cursor && cursor == x.cursor) {
            if (word) goneAt = 0L       // (without a word: the cursor is where the keyboard expects it, so it goes on with its word)
            confirmedAt = heardAt
            return null
        }
        // (an older state comes back at once or not at all)
        val later = x != null && !x.busy && confirmedAt >= x.at && heardAt - confirmedAt > grace()
        if (x == null || later || !x.busy && (start != cursor || cursor !in x.older || refused >= PATIENT)) {
            goneAt = if (word) 0L else heardAt
            if (later) {
                expected = null
                moved = true
            }
            return null
        }
        checkSoon(2 * STEP)
        return intArrayOf(x.cursor, x.from, x.to)
    }

    private fun checkSoon(ms: Long) {
        handler?.let {
            it.removeCallbacks(check)
            it.postDelayed(check, ms)
        }
    }

    /** the keyboard was not told what the engine said: if it is still so when everything is done, it is the truth */
    private val check: Runnable = Runnable {
        if (waiting.isNotEmpty() || !settled()) checkSoon(2 * STEP)
        else expected?.let { x ->
            val h = page.place()
            if (h == null || h.cursor != x.cursor) {
                expected = null
                tellNow()
            }
        }
    }

    // ------------------------------------------------------------------ the keyboard's own text

    /** the engine's text does not have all steps of the keyboard yet: the keyboard sees its own text */
    private fun behind(): Boolean {
        if (!follows || touched || moved) return false
        if (waiting.isNotEmpty()) return true
        val h = page.place() ?: return false
        if (keyFrom != null && !keyIsDone(h)) return true
        val l = last ?: return false
        return h != l && isOlder(h)
    }

    /** the keyboard's own text begins with the text of the page */
    private fun copy(): Boolean {
        val e = ic.editable ?: return false
        val m = mine.ic.editable ?: return false
        val a = Selection.getSelectionStart(e)
        val b = Selection.getSelectionEnd(e)
        if (e.length > LONG || a !in 0..e.length || b !in 0..e.length) return false
        if (touched) mine.wordIs(null) else mine.sameWord(page)
        BaseInputConnection.removeComposingSpans(m)
        m.replace(0, m.length, e.toString())
        Selection.setSelection(m, a, b)
        val from = BaseInputConnection.getComposingSpanStart(e)
        val to = BaseInputConnection.getComposingSpanEnd(e)
        if (from in 0 until to) mine.ic.setComposingRegion(from, to)
        return true
    }

    /** a step of the keyboard is in its own text at once; the result is where the cursor stood there before (-1 = not known) */
    private fun follow(work: Editor.() -> Unit): Int {
        if (!behind()) follows = copy()
        if (!follows) return -1
        val c = Selection.getSelectionEnd(mine.ic.editable ?: return -1)
        mine.work()
        fresh = true
        return c
    }

    /** a place is meant as the keyboard sees the text: so far from the cursor it is also meant in the page */
    private fun shift(cursor: Int): Int {
        val e = ic.editable
        val c = if (e == null) -1 else Selection.getSelectionEnd(e)
        return if (cursor < 0 || c < 0) 0 else c - cursor
    }

    private fun publish() {
        val e = if (follows) mine.ic.editable else null
        val c = if (e == null) -1 else Selection.getSelectionEnd(e)
        if (e == null || c < 0 || Selection.getSelectionStart(e) != c) {
            expected = null
            return
        }
        val older = past.mapTo(ArrayList()) { it.cursor }
        keyFrom?.let { f ->
            if (keyTo < 0) older.add(f.cursor)
            else for (i in minOf(keyTo, f.cursor)..maxOf(keyTo, f.cursor)) older.add(i)
        }
        expected = Expected(c, BaseInputConnection.getComposingSpanStart(e), BaseInputConnection.getComposingSpanEnd(e), older.toIntArray(), SystemClock.uptimeMillis(), waiting.isNotEmpty())
    }

    // ------------------------------------------------------------------ the steps on their way to the page

    private fun run(s: Step) {
        if (s.kind != PLAIN) {
            android.util.Log.d("RayanTyping", "STEP ${sent + 1} kind=${s.kind} waited=${SystemClock.uptimeMillis() - s.at}")
            sent++
            sentAt = SystemClock.uptimeMillis()
        }
        when (s.kind) {
            WRITES -> {
                // inside a bundle the engine takes in no answers: so the place after the step can be seen
                ic.beginBatchEdit()
                write(s)
                ic.endBatchEdit()
            }
            MOVES -> write(s)
            else -> s.run()
        }
        if ((s.kind == WRITES || s.kind == PLAIN) && (changes || takes || normal < 3) && answers && depth == 0 && changedAt != 0L && askedFor != sent) ask(SystemClock.uptimeMillis())
    }

    private fun write(s: Step) {
        val before = page.place()
        s.run()
        val e = ic.editable
        val l = page.place()
        val now = SystemClock.uptimeMillis()
        if (l == null || e == null) {
            forget()
            return
        }
        last = l
        lastAt = now
        lastFrom = BaseInputConnection.getComposingSpanStart(e)
        lastTo = BaseInputConnection.getComposingSpanEnd(e)
        if (before != null && before != l) {
            if (s.kind == WRITES) {
                changedAt = now
                flying++
            }
            leave(before)
        }
    }

    private fun step(kind: Int, waits: Boolean = true, work: () -> Unit): Boolean {
        val s = Step(kind, work)
        val h = handler ?: Handler(Looper.myLooper() ?: Looper.getMainLooper()).also { handler = it }
        if (waiting.isEmpty() && (!waits || settled(kind == KEY))) {
            run(s)
            if (kind != PLAIN) publish()
            return true
        }
        waiting.addLast(s)
        busy = true
        if (waiting.size == 1) h.postDelayed(pump, STEP)
        publish()
        return true
    }

    private val pump: Runnable = object : Runnable {
        override fun run() {
            while (waiting.isNotEmpty()) {
                val next = waiting.first()
                if (!settled(next.kind == KEY, next.at)) {
                    handler?.postDelayed(this, STEP)
                    return
                }
                run(waiting.removeFirst())
            }
            done()
        }
    }

    private fun done() {
        busy = false
        if (rush && answers && askedFor != sent) ask(SystemClock.uptimeMillis())
        rush = false
        publish()
        checkSoon(150L)
    }

    /** what still waits is written now */
    private fun flush() {
        val h = handler ?: return
        if (h.looper.thread !== Thread.currentThread()) return      // (then the waiting steps are written on their own thread)
        h.removeCallbacks(pump)
        if (waiting.isEmpty()) return
        while (waiting.isNotEmpty()) run(waiting.removeFirst())
        done()
    }

    // the next three are called on the screen's thread, see PageView

    /** something that was typed has not reached the page yet */
    fun open(): Boolean {
        if (busy) return true
        val t = sentAt
        val ago = SystemClock.uptimeMillis() - t
        if (t == 0L || ago > ASLEEP) return false
        val x = expected
        if (heardAt >= t && (x == null || heardCursor == x.cursor)) return false
        return if (answers) askedFor != sent || answeredAt == 0L else ago <= news()
    }

    /** what still waits goes to the page as soon as possible */
    fun hurry() {
        val h = handler ?: return
        h.postAtFrontOfQueue {
            rush = true
            if (waiting.isEmpty()) done() else {
                h.removeCallbacks(pump)
                pump.run()
            }
        }
    }

    /** the page is touched */
    fun touch() {
        expected = null
        touched = true
    }

    // ------------------------------------------------------------------ what the keyboard does

    private fun edit(kind: Int = WRITES, work: Editor.() -> Unit): Boolean {
        follow(work)
        step(kind) { page.work() }
        return say()
    }

    /** the keyboard is told at once what its step has done, or its bundle of steps */
    private fun say(): Boolean {
        if (bundle > 0 || !fresh) return true
        fresh = false
        expected?.let { tell(it.cursor, it.from, it.to) }
        return true
    }

    // a bundle of steps begins only when the last letter is there: inside a bundle the engine does not take in answers
    override fun beginBatchEdit(): Boolean {
        bundle++
        return step(PLAIN) {
            ic.beginBatchEdit()
            depth++
        }
    }

    override fun endBatchEdit(): Boolean {
        step(PLAIN, waits = false) {
            if (depth > 0) depth--
            ic.endBatchEdit()
        }
        if (bundle > 0) bundle--
        return say()
    }

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean =
        edit { commit(text, newCursorPosition) }

    override fun commitText(text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?): Boolean = commitText(text, newCursorPosition)

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean =
        edit { compose(text, newCursorPosition) }

    override fun setComposingText(text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?): Boolean = setComposingText(text, newCursorPosition)

    override fun setComposingRegion(start: Int, end: Int): Boolean {
        var meant = ""
        val c = follow {
            meant = part(start, end)
            region(start, end)
        }
        step(WRITES) { if (c < 0) page.region(start, end) else page.regionOf(meant, start, end, shift(c)) }
        return say()
    }

    override fun setComposingRegion(start: Int, end: Int, textAttribute: TextAttribute?): Boolean = setComposingRegion(start, end)
    override fun finishComposingText(): Boolean = edit { finish() }
    override fun setSelection(start: Int, end: Int): Boolean {
        val c = follow { ic.setSelection(start, end) }
        step(MOVES) {
            val d = shift(c)
            val n = ic.editable?.length ?: 0
            if (d == 0) ic.setSelection(start, end) else ic.setSelection((start + d).coerceIn(0, n), (end + d).coerceIn(0, n))
        }
        return say()
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean =
        edit { ic.deleteSurroundingText(beforeLength, afterLength) }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean =
        edit { ic.deleteSurroundingTextInCodePoints(beforeLength, afterLength) }

    override fun replaceText(start: Int, end: Int, text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?): Boolean =
        edit { replace(start, end, text, newCursorPosition) }

    override fun commitCompletion(text: CompletionInfo?): Boolean = step(PLAIN) { ic.commitCompletion(text) }
    override fun commitCorrection(correctionInfo: CorrectionInfo?): Boolean = step(PLAIN) { ic.commitCorrection(correctionInfo) }

    // Enter, Delete and "Send" come after the last letter too. The number keyboard sends its numbers as keys
    override fun sendKeyEvent(event: KeyEvent?): Boolean {
        if (event == null || event.action != KeyEvent.ACTION_DOWN) return step(KEY) { ic.sendKeyEvent(event) }
        val letter = runCatching { event.unicodeChar }.getOrDefault(0)
        if (letter >= 32) {
            follow {
                finish()
                ic.commitText(String(Character.toChars(letter)), 1)
            }
            step(WRITES) { ic.sendKeyEvent(event) }
            return say()
        }
        if (event.keyCode == KeyEvent.KEYCODE_DEL) follow {
            finish()
            val e = ic.editable
            if (e != null && Selection.getSelectionStart(e) != Selection.getSelectionEnd(e)) ic.commitText("", 1)
            else ic.deleteSurroundingTextInCodePoints(1, 0)
        } else follows = false
        step(KEY) {
            keyDown(event.keyCode)
            ic.sendKeyEvent(event)
        }
        return say()
    }

    private fun keyDown(code: Int) {
        val h = page.place()
        if (h != null && keyFrom != null && keyIsDone(h)) keyFrom = null
        val more = keyFrom != null      // (the keys before are still on their way)
        val from = keyFrom ?: last ?: h
        forget(all = false)
        page.wordIs(null)
        if (from == null) return
        if (!more) {
            keyTo = from.cursor
            keyText = from.text
            leave(from)
        }
        when {
            keyTo < 0 -> {}
            code == KeyEvent.KEYCODE_DEL -> {
                // (a smiley is two letters)
                val n = if (keyText.length > 1 && Character.isSurrogatePair(keyText[keyText.length - 2], keyText.last())) 2 else 1
                keyTo = maxOf(0, keyTo - n)
                keyText = keyText.dropLast(n)
            }
            code == KeyEvent.KEYCODE_ENTER && lines -> {
                keyTo++
                keyText = (keyText + "\n").takeLast(LOOK)
            }
            else -> keyTo = -1
        }
        keyFrom = from
    }

    private fun leave(p: Place) {
        past.addLast(p)
        if (past.size > KEEP) past.removeFirst()
    }

    override fun performEditorAction(editorAction: Int): Boolean {
        follows = false
        return step(KEY) {
            forget()
            page.wordIs(null)
            ic.performEditorAction(editorAction)
        }
    }

    override fun performContextMenuAction(id: Int): Boolean {
        flush()
        forget()
        follows = false
        expected = null
        page.wordIs(null)
        return ic.performContextMenuAction(id)
    }

    override fun performPrivateCommand(action: String?, data: Bundle?): Boolean {
        flush()
        return ic.performPrivateCommand(action, data)
    }

    override fun closeConnection() {
        flush()
        handler?.removeCallbacks(check)
        ic.closeConnection()
    }

    // ------------------------------------------------------------------ what the keyboard reads

    private fun reads(): BaseInputConnection = if (behind()) mine.ic else ic

    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = reads().getTextBeforeCursor(n, flags)
    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? = reads().getTextAfterCursor(n, flags)
    override fun getSelectedText(flags: Int): CharSequence? = reads().getSelectedText(flags)
    override fun getCursorCapsMode(reqModes: Int): Int = reads().getCursorCapsMode(reqModes)

    @RequiresApi(Build.VERSION_CODES.S)
    override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? =
        reads().getSurroundingText(beforeLength, afterLength, flags)

    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
        val t = ic.getExtractedText(request, flags) ?: return null
        val e = if (behind()) mine.ic.editable else null
        if (e != null) {
            t.text = e.toString()
            t.selectionStart = Selection.getSelectionStart(e)
            t.selectionEnd = Selection.getSelectionEnd(e)
        }
        return t
    }
}

/** What the engine tells the keyboard. Only one thing is changed: older states of the text are not told ([QuickTyping]). */
class KeyboardLink(private val real: GeckoSession.TextInputDelegate) : GeckoSession.TextInputDelegate {
    override fun restartInput(session: GeckoSession, reason: Int) = real.restartInput(session, reason)
    override fun showSoftInput(session: GeckoSession) = real.showSoftInput(session)
    override fun hideSoftInput(session: GeckoSession) = real.hideSoftInput(session)

    override fun updateSelection(session: GeckoSession, selStart: Int, selEnd: Int, compositionStart: Int, compositionEnd: Int) {
        val x = (session.textInput.view as? PageView)?.typing?.instead(selStart, selEnd, compositionStart in 0 until compositionEnd)
        if (x == null) real.updateSelection(session, selStart, selEnd, compositionStart, compositionEnd)
        else real.updateSelection(session, x[0], x[0], x[1], x[2])
    }

    fun tell(session: GeckoSession, cursor: Int, from: Int, to: Int) = real.updateSelection(session, cursor, cursor, from, to)

    override fun updateExtractedText(session: GeckoSession, request: ExtractedTextRequest, text: ExtractedText) =
        real.updateExtractedText(session, request, text)

    override fun updateCursorAnchorInfo(session: GeckoSession, info: CursorAnchorInfo) {
        if ((session.textInput.view as? PageView)?.typing?.answered() != true) real.updateCursorAnchorInfo(session, info)
    }
}
