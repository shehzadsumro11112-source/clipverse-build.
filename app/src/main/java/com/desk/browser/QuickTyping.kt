package com.desk.browser

import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Selection
import android.util.Log
import android.view.KeyEvent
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
 *  - a letter waits until the page has answered the one before it (or Delete, or Enter). On a phone that is mostly the
 *    case long before the next letter comes,
 *  - the cursor is put back behind the last letter,
 *  - the keyboard is not told of older states (see [KeyboardLink]),
 *  - when the page has changed the word that is being typed, only the new letters are written, not the whole word again.
 * All waits are short and have an end: a page may really want the older text (only digits allowed, the field is full),
 * and some pages do not answer at all.
 *
 * Everything here runs on the one thread that the engine uses for the keyboard, except where it is said.
 */
class QuickTyping(private val ic: BaseInputConnection, private val tell: (Int, Int, Int) -> Unit) : InputConnectionWrapper(ic, false) {
    companion object {
        private const val STEP = 4L
        /** the longest wait for a missing letter; shorter every time that the older text was really the page's wish */
        private val LIMITS = longArrayOf(500L, 250L, 0L)
        /** the longest wait for Delete, Enter … */
        private const val KEY_WAIT = 700L
        /** the longest wait for the answer to a letter; after [SILENT] letters without an answer nothing waits for it */
        private const val ANSWER_WAIT = 600L
        private const val SILENT = 3
        /** so long after the last step the text is taken as it is */
        private const val FORGET = 3000L
        /** the states before the last [NEAR] steps can come back at any time, older ones only for [SHORTLY] */
        private const val NEAR = 3
        private const val SHORTLY = 600L
        /** so many letters before the cursor are compared */
        private const val LOOK = 24
        private const val KEEP = 16

        /** nothing changes (begin and end of a bundle) */
        private const val PLAIN = 0
        /** the text or the cursor changes, and the new place is known at once */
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
    private class Step(val kind: Int, val name: String, val run: () -> Unit)

    /** what the keyboard expects after its last step (also read by the screen's thread) */
    private class Expected(val cursor: Int, val from: Int, val to: Int, val older: IntArray, val at: Long)

    private val waiting = ArrayDeque<Step>()
    private var since = 0L
    @Volatile private var handler: Handler? = null
    private var refused = 0
    private var depth = 0

    /** where the last step left the text, and where it was before the last steps */
    private var last: Place? = null
    private var lastAt = 0L
    /** when the text was changed last; 0 = the page has answered */
    private var changedAt = 0L
    private var silent = 0
    private val past = ArrayDeque<Left>()
    /** since when the text is seen in an older state (0 = it is not) */
    private var oldSince = 0L
    @Volatile private var expected: Expected? = null

    /** the underlined word as the keyboard knows it, and how much of it the page has already made its own */
    private var word: String? = null
    private var taken = ""

    /** a key was sent: the text before it and where the cursor should be after it (-1 = not known) */
    private var keyFrom: Place? = null
    private var keyTo = -1
    private var keyAt = 0L

    /** the last answer of the page */
    @Volatile private var heardAt = 0L
    @Volatile private var heardCursor = -1

    /** the person touched the page: the cursor may be anywhere now (set by the screen's thread) */
    @Volatile var touched = false
        set(v) {
            field = v
            if (v) expected = null
        }

    private fun forget() {
        last = null
        past.clear()
        expected = null
        keyFrom = null
        oldSince = 0L
        changedAt = 0L
    }

    private fun here(): Place? {
        val e = ic.editable ?: return null
        val c = Selection.getSelectionEnd(e)
        if (c < 0 || c > e.length || Selection.getSelectionStart(e) != c) return null
        return Place(c, e.length, e.subSequence(maxOf(0, c - LOOK), c).toString().replace('\u00a0', ' '))
    }

    private fun isOlder(p: Place, now: Long): Boolean {
        for (i in past.indices.reversed()) {
            if (past.size - i > NEAR && now - past[i].at > SHORTLY) return false
            if (past[i].place == p || past[i].place.cursor == p.cursor && past[i].place.text == p.text) return true
        }
        return false
    }

    /** false = something that was typed is still on its way to the page and back */
    private fun settled(key: Boolean = false): Boolean {
        if (touched) {
            touched = false
            forget()
            word = null
            taken = ""
        }
        if (depth > 0) return true      // (inside a bundle the engine takes in no answers)
        val now = SystemClock.uptimeMillis()
        val h = here() ?: return true
        val from = keyFrom
        if (from != null && !key) {
            val done = when {
                keyTo < 0 -> h != from
                keyTo <= from.cursor -> h.cursor <= keyTo
                else -> h.cursor >= keyTo || h.cursor < from.cursor
            }
            if (!done && now - keyAt < KEY_WAIT) return false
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
            else if (now - changedAt <= ANSWER_WAIT) return silent >= SILENT
            else if (silent < SILENT) silent++
            changedAt = 0L
            return true
        }
        if (!isOlder(h, now)) {
            changedAt = 0L
            return true
        }
        if (repair(l)) return true
        if (since != 0L && now - since >= LIMITS[refused]) {
            if (refused < LIMITS.lastIndex) refused++
            if (LOG) log("the page wants $h instead of $l")
            forget()
            tellNow()
            return true
        }
        oldSince = if (since != 0L) since else now
        return LIMITS[refused] == 0L
    }

    /** the text is right, only the cursor (and the underlined word) was put back to an older place */
    private fun repair(l: Place): Boolean {
        val e = ic.editable ?: return true
        if (e.length != l.length || e.subSequence(l.cursor - l.text.length, l.cursor).toString().replace('\u00a0', ' ') != l.text) return false
        val x = expected
        if (LOG) log("repair ${here()} -> $l, word ${BaseInputConnection.getComposingSpanStart(e)}..${BaseInputConnection.getComposingSpanEnd(e)} -> ${x?.from}..${x?.to}")
        if (x != null && x.from >= 0 && x.to in (x.from + 1)..e.length &&
            (BaseInputConnection.getComposingSpanStart(e) != x.from || BaseInputConnection.getComposingSpanEnd(e) != x.to))
            super.setComposingRegion(x.from, x.to)
        super.setSelection(l.cursor, l.cursor)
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
        if (start != cursor || cursor == x.cursor || heardAt - x.at > 1000L || cursor !in x.older || refused >= LIMITS.lastIndex) return null
        handler?.let {
            it.removeCallbacks(check)
            it.postDelayed(check, 150L)
        }
        return intArrayOf(x.cursor, x.from, x.to)
    }

    /** the keyboard was not told of an older state: if that state stays, it is the truth */
    private val check: Runnable = object : Runnable {
        override fun run() {
            if (waiting.isNotEmpty()) return
            if (!settled(true)) {
                handler?.postDelayed(this, 40L)
                return
            }
            val x = expected ?: return
            val h = here()
            if (h == null || h.cursor != x.cursor) tellNow()
        }
    }

    private fun run(s: Step) {
        when (s.kind) {
            WRITES -> {
                // inside a bundle the engine takes in no answers: so the place after the step can be seen
                super.beginBatchEdit()
                write(s)
                super.endBatchEdit()
            }
            MOVES -> write(s)
            else -> {
                s.run()
                if (LOG) log("${s.name} ${here()}")
            }
        }
    }

    private fun write(s: Step) {
        val before = here()
        s.run()
        val e = ic.editable
        val now = SystemClock.uptimeMillis()
        last = here()
        lastAt = now
        if (LOG) log("${s.name} $before -> $last word ${e?.let { BaseInputConnection.getComposingSpanStart(it) }}..${e?.let { BaseInputConnection.getComposingSpanEnd(it) }}")
        val l = last
        if (l == null || e == null) {
            forget()
            return
        }
        if (before != null && before != l) {
            if (s.kind == WRITES) changedAt = now
            past.addLast(Left(before, now))
            if (past.size > KEEP) past.removeFirst()
        }
        val older = past.filterIndexed { i, p -> past.size - i <= NEAR || now - p.at <= SHORTLY }.map { it.place.cursor }
        expected = Expected(l.cursor, BaseInputConnection.getComposingSpanStart(e), BaseInputConnection.getComposingSpanEnd(e), older.toIntArray(), now)
    }

    private fun step(kind: Int, name: String, waits: Boolean = true, work: () -> Unit): Boolean {
        val s = Step(kind, name, work)
        val h = handler ?: Handler(Looper.myLooper() ?: Looper.getMainLooper()).also { handler = it }
        if (waiting.isEmpty() && (!waits || settled(kind == KEY))) {
            run(s)
            return true
        }
        waiting.addLast(s)
        if (waiting.size == 1) {
            since = SystemClock.uptimeMillis()
            h.postDelayed(pump, STEP)
        }
        return true
    }

    private val pump: Runnable = object : Runnable {
        override fun run() {
            while (waiting.isNotEmpty()) {
                val now = SystemClock.uptimeMillis()
                if (!settled(waiting.first().kind == KEY)) {
                    handler?.postDelayed(this, STEP)
                    return
                }
                if (now - since > 0) Log.d("RayanBrowser", "typing: waited ${now - since} ms for the page")
                since = now
                run(waiting.removeFirst())
            }
        }
    }

    /** the field is left: what still waits is written now */
    private fun flush() {
        val h = handler ?: return
        if (h.looper.thread !== Thread.currentThread()) return      // (then the waiting steps are written on their own thread)
        h.removeCallbacks(pump)
        h.removeCallbacks(check)
        while (waiting.isNotEmpty()) run(waiting.removeFirst())
    }

    /** before the keyboard reads the text */
    private fun look() {
        if (waiting.isEmpty()) settled(true)
    }

    /**
     * The keyboard writes the underlined word again with every letter ("hel", "hell"). When the page has changed the text,
     * the underline is gone and the word stands there already: then only what is new of the word is written.
     */
    private fun news(text: CharSequence?): CharSequence? {
        val w = word
        val e = ic.editable
        if (text == null || e == null || w.isNullOrEmpty()) return text
        if (BaseInputConnection.getComposingSpanStart(e) < 0) taken = w
        if (taken.isEmpty()) return text
        if (text.startsWith(taken)) return text.subSequence(taken.length, text.length)
        if (taken.startsWith(text)) {       // letters were deleted
            super.setComposingText("", 1)
            super.deleteSurroundingText(taken.length - text.length, 0)
            taken = text.toString()
            return ""
        }
        taken = ""
        return text
    }

    private fun wordIs(w: CharSequence?) {
        word = w?.toString()
        if (w == null) taken = ""
    }

    // a bundle of steps begins only when the last letter is there: inside a bundle the engine does not take in answers
    override fun beginBatchEdit() = step(PLAIN, "begin") {
        super.beginBatchEdit()
        depth++
    }

    override fun endBatchEdit() = step(PLAIN, "end", waits = false) {
        if (depth > 0) depth--
        super.endBatchEdit()
    }

    override fun commitText(text: CharSequence?, newCursorPosition: Int) =
        step(WRITES, if (LOG) "commit '$text' $newCursorPosition" else "") { super.commitText(news(text), newCursorPosition); wordIs(null) }

    override fun commitText(text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?) =
        step(WRITES, if (LOG) "commit3 '$text' $newCursorPosition" else "") { super.commitText(news(text) ?: "", newCursorPosition, textAttribute); wordIs(null) }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int) =
        step(WRITES, if (LOG) "compose '$text' $newCursorPosition" else "") { super.setComposingText(news(text), newCursorPosition); wordIs(text) }

    override fun setComposingText(text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?) =
        step(WRITES, if (LOG) "compose3 '$text' $newCursorPosition" else "") { super.setComposingText(news(text) ?: "", newCursorPosition, textAttribute); wordIs(text) }

    override fun setComposingRegion(start: Int, end: Int) =
        step(WRITES, if (LOG) "region $start $end" else "") { super.setComposingRegion(start, end); region(start, end) }
    override fun setComposingRegion(start: Int, end: Int, textAttribute: TextAttribute?) =
        step(WRITES, if (LOG) "region3 $start $end" else "") { super.setComposingRegion(start, end, textAttribute); region(start, end) }

    private fun region(start: Int, end: Int) {
        val e = ic.editable
        val from = minOf(start, end).coerceIn(0, e?.length ?: 0)
        val to = maxOf(start, end).coerceIn(0, e?.length ?: 0)
        wordIs(null)
        if (e != null && from < to) wordIs(e.subSequence(from, to))
    }

    override fun finishComposingText() = step(WRITES, "finish") { super.finishComposingText(); wordIs(null) }
    override fun setSelection(start: Int, end: Int) = step(MOVES, if (LOG) "select $start $end" else "") { super.setSelection(start, end) }
    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) =
        step(WRITES, if (LOG) "delete $beforeLength $afterLength" else "") { super.deleteSurroundingText(beforeLength, afterLength) }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int) =
        step(WRITES, if (LOG) "deleteCP $beforeLength $afterLength" else "") { super.deleteSurroundingTextInCodePoints(beforeLength, afterLength) }

    override fun replaceText(start: Int, end: Int, text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?) =
        step(WRITES, if (LOG) "replace $start $end '$text'" else "") { super.replaceText(start, end, text, newCursorPosition, textAttribute) }

    override fun commitCompletion(text: CompletionInfo?) = step(WRITES, "completion") { super.commitCompletion(text) }
    override fun commitCorrection(correctionInfo: CorrectionInfo?) = step(WRITES, "correction") { super.commitCorrection(correctionInfo) }

    // Enter, Delete and "Send" come after the last letter too. The number keyboard sends its numbers as keys
    override fun sendKeyEvent(event: KeyEvent?): Boolean {
        val down = event != null && event.action == KeyEvent.ACTION_DOWN
        val letter = down && runCatching { event?.unicodeChar ?: 0 }.getOrDefault(0) >= 32
        return step(if (letter) WRITES else KEY, if (LOG) "key ${event?.keyCode} ${event?.action}" else "") {
            if (down && !letter) keyDown(event?.keyCode ?: 0)
            super.sendKeyEvent(event)
        }
    }

    private fun keyDown(code: Int) {
        val from = keyFrom ?: last?.takeIf { SystemClock.uptimeMillis() - lastAt < FORGET } ?: here()
        val at = if (keyFrom != null) keyTo else from?.cursor ?: -1
        forget()
        wordIs(null)
        if (from == null) return
        keyTo = when {
            at < 0 -> -1
            code == KeyEvent.KEYCODE_DEL || code == KeyEvent.KEYCODE_DPAD_LEFT -> maxOf(0, at - 1)
            code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_SPACE || code == KeyEvent.KEYCODE_DPAD_RIGHT ||
                code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 || code in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> at + 1
            else -> -1
        }
        keyFrom = from
        keyAt = SystemClock.uptimeMillis()
    }

    override fun performEditorAction(editorAction: Int) = step(KEY, "action") {
        forget()
        super.performEditorAction(editorAction)
    }

    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? {
        look()
        return super.getTextBeforeCursor(n, flags)
    }

    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? {
        look()
        return super.getTextAfterCursor(n, flags)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? {
        look()
        return super.getSurroundingText(beforeLength, afterLength, flags)
    }

    override fun getCursorCapsMode(reqModes: Int): Int {
        look()
        return super.getCursorCapsMode(reqModes)
    }

    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
        look()
        return super.getExtractedText(request, flags)
    }

    override fun performContextMenuAction(id: Int): Boolean {
        flush()
        forget()
        return super.performContextMenuAction(id)
    }

    override fun performPrivateCommand(action: String?, data: Bundle?): Boolean {
        flush()
        return super.performPrivateCommand(action, data)
    }

    override fun closeConnection() {
        flush()
        super.closeConnection()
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
