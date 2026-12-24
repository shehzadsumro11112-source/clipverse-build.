package com.desk.browser

import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Selection
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.CompletionInfo
import android.view.inputmethod.CorrectionInfo
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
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
 *  - the keyboard works on a text of its own ([mine]): its steps are in there at once, as in every other app,
 *  - the steps go to the page one after the other: a letter waits until the page has answered the one before it. On a
 *    phone the answer is mostly there long before the next letter,
 *  - when the page has changed the text itself, the keyboard is told, and only what is new of its word is written.
 * All waits are short and have an end: a page may really want the older text (only digits allowed, the field is full),
 * and some pages do not answer at all.
 *
 * Everything here runs on the one thread that the engine uses for the keyboard, except where it is said.
 */
class QuickTyping(private val ic: BaseInputConnection, view: View, private val tell: (Int, Int, Int) -> Unit) : InputConnectionWrapper(ic, false) {
    companion object {
        private const val STEP = 4L
        /** the longest wait for a missing letter; shorter every time that the older text was really the page's wish */
        private val LIMITS = longArrayOf(500L, 250L, 0L)
        /** the longest wait for Delete, Enter … */
        private const val KEY_WAIT = 700L
        /** the longest wait for the answer to a letter; after [SILENT] letters without an answer nothing waits for it */
        private const val ANSWER_WAIT = 600L
        private const val SILENT = 3
        /** but no letter comes later than this because of the answer: on a slow page several letters are on their way */
        private const val LAG = 250L
        /** so long after the last step the text is taken as it is */
        private const val FORGET = 3000L
        /** the states before the last [NEAR] steps can come back at any time, older ones only for [SHORTLY] */
        private const val NEAR = 3
        private const val SHORTLY = 600L
        /** so many letters before the cursor are compared */
        private const val LOOK = 24
        private const val KEEP = 16
        /** in a longer text the keyboard works on the engine's text itself */
        private const val LONG = 20000

        /** nothing changes (begin and end of a bundle) */
        private const val PLAIN = 0
        /** the text changes */
        private const val WRITES = 1
        /** a key: the page decides what it does */
        private const val KEY = 2
        /** only the cursor moves */
        private const val MOVES = 3

        /** only for tests: adb shell setprop log.tag.RayanTyping DEBUG */
        val LOG = Log.isLoggable("RayanTyping", Log.DEBUG)
        fun log(s: String) = Log.d("RayanTyping", s)
    }

    /** what stands in the field: the cursor, the length of the text, the letters before the cursor */
    private data class Place(val cursor: Int, val length: Int, val text: String)

    /** a place that a step has left */
    private class Left(val place: Place, val at: Long)

    /** one step of the keyboard; [kind] = what is known after it */
    private class Step(val kind: Int, val name: String, val run: () -> Unit) {
        val at = SystemClock.uptimeMillis()
    }

    /** what the keyboard expects after its last step (also read by the screen's thread); [busy] = steps are waiting */
    private class Expected(val cursor: Int, val from: Int, val to: Int, val older: IntArray, val at: Long, val busy: Boolean)

    /** a text (the engine's or the keyboard's own) and the underlined word in it */
    private class Editor(val ic: BaseInputConnection) {
        /** the word as the keyboard knows it, and how much of it the page has already made its own */
        private var word: String? = null
        private var taken = ""

        fun wordIs(w: CharSequence?) {
            word = w?.toString()
            if (w == null) taken = ""
        }

        /**
         * The keyboard writes the underlined word again with every letter ("hel", "hell"). When the page has changed the
         * text, the underline is gone and the word stands there already: then only what is new of the word is written.
         */
        private fun news(text: CharSequence?): CharSequence? {
            val w = word
            val e = ic.editable
            if (text == null || e == null || w.isNullOrEmpty()) return text
            if (BaseInputConnection.getComposingSpanStart(e) < 0) taken = w
            if (taken.isEmpty()) return text
            if (text.startsWith(taken)) return text.subSequence(taken.length, text.length)
            if (taken.startsWith(text)) {       // letters were deleted
                ic.setComposingText("", 1)
                ic.deleteSurroundingText(taken.length - text.length, 0)
                taken = text.toString()
                return ""
            }
            taken = ""
            return text
        }

        fun commit(text: CharSequence?, cursor: Int) {
            ic.commitText(news(text), cursor)
            wordIs(null)
        }

        fun compose(text: CharSequence?, cursor: Int) {
            ic.setComposingText(news(text), cursor)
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

    private val page = Editor(ic)
    private val mine = Editor(BaseInputConnection(view, true))
    /** [mine] can be used */
    private var follows = false

    private val waiting = ArrayDeque<Step>()
    @Volatile private var busy = false
    private var since = 0L
    @Volatile private var handler: Handler? = null
    private var refused = 0
    private var depth = 0

    /** where the last step left the text of the page (and the underlined word), and where it was before the last steps */
    private var last: Place? = null
    private var lastFrom = -1
    private var lastTo = -1
    private var lastAt = 0L
    private val past = ArrayDeque<Left>()
    /** when the text was changed last; 0 = the page has answered */
    @Volatile private var changedAt = 0L
    private var silent = 0
    /** since when the text is seen in an older state (0 = it is not) */
    private var oldSince = 0L
    @Volatile private var expected: Expected? = null

    /** a key was sent: the text before it and where the cursor should be after it (-1 = not known) */
    private var keyFrom: Place? = null
    private var keyTo = -1
    private var keyAt = 0L

    /** the last answer of the page */
    @Volatile private var heardAt = 0L
    @Volatile private var heardCursor = -1

    /** the person touched the page: the cursor may be anywhere now */
    @Volatile private var touched = false

    private fun forget() {
        last = null
        past.clear()
        keyFrom = null
        oldSince = 0L
        changedAt = 0L
    }

    private fun isOlder(p: Place, now: Long): Boolean {
        for (i in past.indices.reversed()) {
            if (past.size - i > NEAR && now - past[i].at > SHORTLY) return false
            if (past[i].place == p || past[i].place.cursor == p.cursor && past[i].place.text == p.text) return true
        }
        return false
    }

    private fun keyIsDone(from: Place, h: Place, now: Long) = now - keyAt >= KEY_WAIT || when {
        keyTo < 0 -> h != from
        keyTo <= from.cursor -> h.cursor <= keyTo
        else -> h.cursor >= keyTo || h.cursor < from.cursor
    }

    /** false = something that was typed is still on its way to the page and back */
    private fun settled(key: Boolean = false, came: Long = SystemClock.uptimeMillis()): Boolean {
        if (touched) {
            touched = false
            forget()
            page.wordIs(null)
        }
        if (depth > 0) return true      // (inside a bundle the engine takes in no answers)
        val now = SystemClock.uptimeMillis()
        val h = page.place() ?: return true
        val from = keyFrom
        if (from != null && !key) {
            if (!keyIsDone(from, h, now)) return false
            keyFrom = null
        }
        val since = oldSince
        oldSince = 0L
        val l = last ?: return true
        if (now - lastAt > FORGET) return true
        if (h == l) {
            if (refused > 0 && now - lastAt > 100L) refused--
            if (changedAt == 0L || key) return true
            if (heardAt >= changedAt && heardCursor == h.cursor) silent = 0
            else if (now - changedAt <= ANSWER_WAIT) return silent >= SILENT || now - came > LAG
            else if (silent < SILENT) silent++
            changedAt = 0L
            return true
        }
        if (!isOlder(h, now)) {
            changedAt = 0L
            return true
        }
        if (repair(l)) return true
        if (LIMITS[refused] == 0L || since != 0L && now - since >= LIMITS[refused]) {
            if (refused < LIMITS.lastIndex) refused++
            if (LOG) log("the page wants $h instead of $l")
            forget()
            if (waiting.isEmpty()) {        // (otherwise the keyboard is told when everything is done)
                expected = null
                tellNow()
            }
            return true
        }
        oldSince = if (since != 0L) since else now
        return false
    }

    /** the text is right, only the cursor (and the underlined word) was put back to an older place */
    private fun repair(l: Place): Boolean {
        val e = ic.editable ?: return true
        if (e.length != l.length || e.subSequence(l.cursor - l.text.length, l.cursor).toString().replace('\u00a0', ' ') != l.text) return false
        val from = BaseInputConnection.getComposingSpanStart(e)
        val to = BaseInputConnection.getComposingSpanEnd(e)
        if (LOG) log("repair ${page.place()} -> $l, word $from..$to -> $lastFrom..$lastTo")
        if (lastFrom >= 0 && lastTo in (lastFrom + 1)..e.length && (from != lastFrom || to != lastTo)) ic.setComposingRegion(lastFrom, lastTo)
        ic.setSelection(l.cursor, l.cursor)
        return true
    }

    /** the keyboard gets to know where the cursor really is */
    private fun tellNow() {
        val e = ic.editable ?: return
        val c = Selection.getSelectionEnd(e)
        if (LOG) log("tell $c")
        tell(c, BaseInputConnection.getComposingSpanStart(e), BaseInputConnection.getComposingSpanEnd(e))
    }

    /**
     * The engine wants to tell the keyboard that the cursor is at [cursor] (on the screen's thread).
     * null = that is right, otherwise what is told instead: the cursor and the underlined word
     */
    fun instead(start: Int, cursor: Int): IntArray? {
        heardCursor = cursor
        heardAt = SystemClock.uptimeMillis()
        val x = expected ?: return null
        if (start == cursor && cursor == x.cursor) return null
        if (!x.busy && (start != cursor || heardAt - x.at > 1000L || cursor !in x.older || refused >= LIMITS.lastIndex)) return null
        checkSoon(150L)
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
        if (waiting.isNotEmpty() || !settled(true)) checkSoon(50L)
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
        if (!follows || touched) return false
        if (waiting.isNotEmpty()) return true
        val h = page.place() ?: return false
        val now = SystemClock.uptimeMillis()
        val from = keyFrom
        if (from != null && !keyIsDone(from, h, now)) return true
        val l = last ?: return false
        return h != l && now - lastAt <= FORGET && LIMITS[refused] > 0L && isOlder(h, now)
    }

    /** the keyboard's own text begins with the text of the page */
    private fun copy(): Boolean {
        val e = ic.editable ?: return false
        val m = mine.ic.editable ?: return false
        val a = Selection.getSelectionStart(e)
        val b = Selection.getSelectionEnd(e)
        if (e.length > LONG || a !in 0..e.length || b !in 0..e.length) return false
        if (touched) mine.wordIs(null)
        BaseInputConnection.removeComposingSpans(m)
        m.replace(0, m.length, e.toString())
        Selection.setSelection(m, a, b)
        val from = BaseInputConnection.getComposingSpanStart(e)
        val to = BaseInputConnection.getComposingSpanEnd(e)
        if (from in 0 until to) mine.ic.setComposingRegion(from, to)
        return true
    }

    /** a step of the keyboard is in its own text at once */
    private fun follow(work: Editor.() -> Unit) {
        if (!behind()) follows = copy()
        if (follows) mine.work()
    }

    private fun publish() {
        val e = if (follows) mine.ic.editable else null
        val c = if (e == null) -1 else Selection.getSelectionEnd(e)
        if (e == null || c < 0 || Selection.getSelectionStart(e) != c) {
            expected = null
            return
        }
        val now = SystemClock.uptimeMillis()
        val older = past.filterIndexed { i, p -> past.size - i <= NEAR || now - p.at <= SHORTLY }.mapTo(ArrayList()) { it.place.cursor }
        keyFrom?.let { f ->
            if (keyTo < 0) older.add(f.cursor)
            else for (i in minOf(keyTo, f.cursor)..maxOf(keyTo, f.cursor)) older.add(i)
        }
        expected = Expected(c, BaseInputConnection.getComposingSpanStart(e), BaseInputConnection.getComposingSpanEnd(e), older.toIntArray(), now, waiting.isNotEmpty())
    }

    // ------------------------------------------------------------------ the steps on their way to the page

    private fun run(s: Step) {
        when (s.kind) {
            WRITES -> {
                // inside a bundle the engine takes in no answers: so the place after the step can be seen
                ic.beginBatchEdit()
                write(s)
                ic.endBatchEdit()
            }
            MOVES -> write(s)
            else -> {
                s.run()
                if (LOG) log("${s.name} ${page.place()}")
            }
        }
    }

    private fun write(s: Step) {
        val before = page.place()
        s.run()
        val e = ic.editable
        val l = page.place()
        val now = SystemClock.uptimeMillis()
        if (LOG) log("${s.name} $before -> $l word ${e?.let { BaseInputConnection.getComposingSpanStart(it) }}..${e?.let { BaseInputConnection.getComposingSpanEnd(it) }}")
        if (l == null || e == null) {
            forget()
            return
        }
        last = l
        lastAt = now
        lastFrom = BaseInputConnection.getComposingSpanStart(e)
        lastTo = BaseInputConnection.getComposingSpanEnd(e)
        if (before != null && before != l) {
            if (s.kind == WRITES) changedAt = now
            past.addLast(Left(before, now))
            if (past.size > KEEP) past.removeFirst()
        }
    }

    private fun step(kind: Int, name: String, waits: Boolean = true, work: () -> Unit): Boolean {
        val s = Step(kind, name, work)
        val h = handler ?: Handler(Looper.myLooper() ?: Looper.getMainLooper()).also { handler = it }
        if (waiting.isEmpty() && (!waits || settled(kind == KEY))) {
            run(s)
            if (kind != PLAIN) publish()
            return true
        }
        waiting.addLast(s)
        busy = true
        if (waiting.size == 1) {
            since = SystemClock.uptimeMillis()
            h.postDelayed(pump, STEP)
        }
        publish()
        return true
    }

    private val pump: Runnable = object : Runnable {
        override fun run() {
            while (waiting.isNotEmpty()) {
                val now = SystemClock.uptimeMillis()
                val next = waiting.first()
                if (!settled(next.kind == KEY, next.at)) {
                    handler?.postDelayed(this, STEP)
                    return
                }
                if (now - since > 0) Log.d("RayanBrowser", "typing: waited ${now - since} ms for the page")
                since = now
                run(waiting.removeFirst())
            }
            done()
        }
    }

    private fun done() {
        busy = false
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
        val c = changedAt
        if (c == 0L || SystemClock.uptimeMillis() - c > ANSWER_WAIT) return false
        val x = expected
        return heardAt < c || x != null && heardCursor != x.cursor && heardCursor in x.older
    }

    /** what still waits goes to the page now */
    fun hurry() {
        val h = handler ?: return
        if (h.looper.thread === Thread.currentThread()) flush() else h.postAtFrontOfQueue { flush() }
    }

    /** the page is touched */
    fun touch() {
        expected = null
        touched = true
    }

    // ------------------------------------------------------------------ what the keyboard does

    private fun edit(kind: Int, name: String, work: Editor.() -> Unit): Boolean {
        follow(work)
        return step(kind, name) { page.work() }
    }

    // a bundle of steps begins only when the last letter is there: inside a bundle the engine does not take in answers
    override fun beginBatchEdit(): Boolean = step(PLAIN, "begin") {
        ic.beginBatchEdit()
        depth++
    }

    override fun endBatchEdit(): Boolean = step(PLAIN, "end", waits = false) {
        if (depth > 0) depth--
        ic.endBatchEdit()
    }

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean =
        edit(WRITES, if (LOG) "commit '$text' $newCursorPosition" else "") { commit(text, newCursorPosition) }

    override fun commitText(text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?): Boolean = commitText(text, newCursorPosition)

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean =
        edit(WRITES, if (LOG) "compose '$text' $newCursorPosition" else "") { compose(text, newCursorPosition) }

    override fun setComposingText(text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?): Boolean = setComposingText(text, newCursorPosition)

    override fun setComposingRegion(start: Int, end: Int): Boolean = edit(WRITES, if (LOG) "region $start $end" else "") { region(start, end) }
    override fun setComposingRegion(start: Int, end: Int, textAttribute: TextAttribute?): Boolean = setComposingRegion(start, end)
    override fun finishComposingText(): Boolean = edit(WRITES, "finish") { finish() }
    override fun setSelection(start: Int, end: Int): Boolean = edit(MOVES, if (LOG) "select $start $end" else "") { ic.setSelection(start, end) }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean =
        edit(WRITES, if (LOG) "delete $beforeLength $afterLength" else "") { ic.deleteSurroundingText(beforeLength, afterLength) }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean =
        edit(WRITES, if (LOG) "deleteCP $beforeLength $afterLength" else "") { ic.deleteSurroundingTextInCodePoints(beforeLength, afterLength) }

    override fun replaceText(start: Int, end: Int, text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?): Boolean =
        edit(WRITES, if (LOG) "replace $start $end '$text'" else "") { replace(start, end, text, newCursorPosition) }

    override fun commitCompletion(text: CompletionInfo?): Boolean = step(PLAIN, "completion") { ic.commitCompletion(text) }
    override fun commitCorrection(correctionInfo: CorrectionInfo?): Boolean = step(PLAIN, "correction") { ic.commitCorrection(correctionInfo) }

    // Enter, Delete and "Send" come after the last letter too. The number keyboard sends its numbers as keys
    override fun sendKeyEvent(event: KeyEvent?): Boolean {
        val name = if (LOG) "key ${event?.keyCode} ${event?.action}" else ""
        if (event == null || event.action != KeyEvent.ACTION_DOWN) return step(KEY, name) { ic.sendKeyEvent(event) }
        val letter = runCatching { event.unicodeChar }.getOrDefault(0)
        if (letter >= 32) {
            follow {
                finish()
                ic.commitText(String(Character.toChars(letter)), 1)
            }
            return step(WRITES, name) { ic.sendKeyEvent(event) }
        }
        if (event.keyCode == KeyEvent.KEYCODE_DEL) follow {
            finish()
            val e = ic.editable
            if (e != null && Selection.getSelectionStart(e) != Selection.getSelectionEnd(e)) ic.commitText("", 1)
            else ic.deleteSurroundingTextInCodePoints(1, 0)
        } else follows = false
        return step(KEY, name) {
            keyDown(event.keyCode)
            ic.sendKeyEvent(event)
        }
    }

    private fun keyDown(code: Int) {
        val before = keyFrom
        val h = page.place()
        if (before != null && h != null && keyIsDone(before, h, SystemClock.uptimeMillis())) keyFrom = null
        val from = keyFrom ?: last?.takeIf { SystemClock.uptimeMillis() - lastAt < FORGET } ?: h
        val at = if (keyFrom != null) keyTo else from?.cursor ?: -1
        forget()
        page.wordIs(null)
        if (from == null) return
        keyTo = when {
            at < 0 -> -1
            code == KeyEvent.KEYCODE_DEL || code == KeyEvent.KEYCODE_DPAD_LEFT -> maxOf(0, at - 1)
            code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_DPAD_RIGHT -> at + 1
            else -> -1
        }
        keyFrom = from
        keyAt = SystemClock.uptimeMillis()
    }

    override fun performEditorAction(editorAction: Int): Boolean {
        follows = false
        return step(KEY, "action") {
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
    override fun restartInput(session: GeckoSession, reason: Int) {
        if (QuickTyping.LOG) QuickTyping.log("restart $reason")
        real.restartInput(session, reason)
    }

    override fun showSoftInput(session: GeckoSession) = real.showSoftInput(session)
    override fun hideSoftInput(session: GeckoSession) = real.hideSoftInput(session)

    override fun updateSelection(session: GeckoSession, selStart: Int, selEnd: Int, compositionStart: Int, compositionEnd: Int) {
        val x = (session.textInput.view as? PageView)?.typing?.instead(selStart, selEnd)
        if (QuickTyping.LOG) QuickTyping.log("told $selStart $selEnd word $compositionStart..$compositionEnd${if (x != null) " instead ${x.joinToString()}" else ""}")
        if (x == null) real.updateSelection(session, selStart, selEnd, compositionStart, compositionEnd)
        else real.updateSelection(session, x[0], x[0], x[1], x[2])
    }

    override fun updateExtractedText(session: GeckoSession, request: ExtractedTextRequest, text: ExtractedText) =
        real.updateExtractedText(session, request, text)

    override fun updateCursorAnchorInfo(session: GeckoSession, info: CursorAnchorInfo) = real.updateCursorAnchorInfo(session, info)
}
