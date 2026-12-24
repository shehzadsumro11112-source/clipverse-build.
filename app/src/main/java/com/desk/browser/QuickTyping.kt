package com.desk.browser

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Selection
import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.CompletionInfo
import android.view.inputmethod.CorrectionInfo
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.TextAttribute

/**
 * Quick typing keeps the order of the letters.
 *
 * The keyboard writes into the engine's own copy of the text; the page lives in another process and answers a moment
 * later. Until that answer is there, the engine's copy can go back to the text without the last letter, or the letter
 * is there but the cursor stands before it - a quick next letter was then written in front of it ("hello wordl"). So
 * the cursor is put back behind the last letter, and when the letter itself is missing, the next step of the keyboard
 * waits for it: mostly some thousandths of a second. When the page itself has changed the text (a phone number that is
 * put into shape) nothing waits. And when a page takes letters away again (only digits allowed, the field is full), the
 * wait ends after a moment and is shorter from then on.
 *
 * Everything here runs on the one thread that the engine uses for the keyboard.
 */
class QuickTyping(private val ic: BaseInputConnection) : InputConnectionWrapper(ic, false) {
    private companion object {
        const val STEP = 4L
        /** so long after the last step the text is taken as it is; shorter every time that it was really the page's wish */
        val LIMITS = longArrayOf(1500L, 600L, 250L)
        /** so many letters before the cursor are compared */
        const val LOOK = 24
        const val KEEP = 16

        /** nothing changes (begin and end of a bundle) */
        const val PLAIN = 0
        /** the text or the cursor changes, and the new place is known at once */
        const val WRITES = 1
        /** a key: the page decides what it does (Delete, arrows, Enter) */
        const val KEY = 2
    }

    /** the cursor and what stands before it */
    private data class Place(val cursor: Int, val text: String)

    /** one step of the keyboard; [kind] = what is known after it */
    private class Step(val kind: Int, val run: () -> Unit)

    private val waiting = ArrayDeque<Step>()
    private var since = 0L
    private var handler: Handler? = null
    private var refused = 0
    /** where the last step left the text, and where it was before the last steps */
    private var last: Place? = null
    private var lastLength = 0
    private var lastAt = 0L
    private val past = ArrayDeque<Place>()

    /** the person touched the page: the cursor may be anywhere now (set by the screen's thread) */
    @Volatile var touched = false

    private fun forget() {
        last = null
        past.clear()
    }

    private fun here(): Place? {
        val e = ic.editable ?: return null
        val c = Selection.getSelectionEnd(e)
        if (c < 0 || c > e.length) return null
        return Place(c, e.subSequence(maxOf(0, c - LOOK), c).toString())
    }

    /** false = the text went back to an older state: the last letter is still on its way */
    private fun settled(): Boolean {
        if (touched) {
            touched = false
            forget()
        }
        val l = last ?: return true
        val h = here() ?: return true
        if (h == l || h !in past) return true
        if (SystemClock.uptimeMillis() - lastAt > LIMITS[refused]) {
            if (waiting.isNotEmpty() && refused < LIMITS.lastIndex) refused++
            return true
        }
        // the text is right, only the cursor was put back to an older place
        val e = ic.editable ?: return true
        if (e.length != lastLength || e.subSequence(l.cursor - l.text.length, l.cursor).toString() != l.text) return false
        super.setSelection(l.cursor, l.cursor)
        return true
    }

    private fun run(s: Step) {
        if (s.kind != WRITES) {
            s.run()
            if (s.kind == KEY) forget()
            return
        }
        here()?.let {
            if (past.lastOrNull() != it) past.addLast(it)
            if (past.size > KEEP) past.removeFirst()
        }
        s.run()
        last = here()
        lastLength = ic.editable?.length ?: 0
        lastAt = SystemClock.uptimeMillis()
    }

    private fun step(kind: Int = WRITES, waits: Boolean = true, work: () -> Unit): Boolean {
        val s = Step(kind, work)
        if (waiting.isEmpty() && (!waits || settled())) {
            run(s)
            return true
        }
        waiting.addLast(s)
        if (waiting.size == 1) {
            since = SystemClock.uptimeMillis()
            val h = handler ?: Handler(Looper.myLooper() ?: Looper.getMainLooper()).also { handler = it }
            h.postDelayed(pump, STEP)
        }
        return true
    }

    private val pump = object : Runnable {
        override fun run() {
            while (waiting.isNotEmpty()) {
                val now = SystemClock.uptimeMillis()
                if (!settled()) {
                    handler?.postDelayed(this, STEP)
                    return
                }
                if (now - since > 0) android.util.Log.d("RayanBrowser", "typing: waited ${now - since} ms for the page")
                since = now
                run(waiting.removeFirst())
            }
        }
    }

    /** the field is left: what still waits is written now */
    private fun flush() {
        handler?.removeCallbacks(pump)
        while (waiting.isNotEmpty()) run(waiting.removeFirst())
    }

    // a bundle of steps begins only when the last letter is there: inside a bundle the engine does not take in answers
    override fun beginBatchEdit() = step(PLAIN) { super.beginBatchEdit() }
    override fun endBatchEdit() = step(PLAIN, waits = false) { super.endBatchEdit() }

    override fun commitText(text: CharSequence?, newCursorPosition: Int) = step { super.commitText(text, newCursorPosition) }
    override fun commitText(text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?) =
        step { super.commitText(text, newCursorPosition, textAttribute) }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int) = step { super.setComposingText(text, newCursorPosition) }
    override fun setComposingText(text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?) =
        step { super.setComposingText(text, newCursorPosition, textAttribute) }

    override fun setComposingRegion(start: Int, end: Int) = step { super.setComposingRegion(start, end) }
    override fun setComposingRegion(start: Int, end: Int, textAttribute: TextAttribute?) =
        step { super.setComposingRegion(start, end, textAttribute) }

    override fun finishComposingText() = step { super.finishComposingText() }
    override fun setSelection(start: Int, end: Int) = step { super.setSelection(start, end) }
    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) =
        step { super.deleteSurroundingText(beforeLength, afterLength) }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int) =
        step { super.deleteSurroundingTextInCodePoints(beforeLength, afterLength) }

    override fun replaceText(start: Int, end: Int, text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?) =
        step { super.replaceText(start, end, text, newCursorPosition, textAttribute) }

    override fun commitCompletion(text: CompletionInfo?) = step { super.commitCompletion(text) }
    override fun commitCorrection(correctionInfo: CorrectionInfo?) = step { super.commitCorrection(correctionInfo) }

    // Enter, Delete and "Send" come after the last letter too
    override fun sendKeyEvent(event: KeyEvent?) = step(KEY) { super.sendKeyEvent(event) }
    override fun performEditorAction(editorAction: Int) = step(KEY) { super.performEditorAction(editorAction) }

    override fun performContextMenuAction(id: Int): Boolean {
        flush()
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
