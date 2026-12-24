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
 * later. Until that answer is there, the engine's copy can go back to the text without the last letter - a quick next
 * letter was then written in front of it ("hello wordl"). So when the last letter is missing, the next step of the
 * keyboard waits for it: mostly some thousandths of a second, never longer than [MAX_WAIT]. When the page itself has
 * changed the text (a phone number that is put into shape, a chat box that is emptied) nothing waits.
 *
 * Everything here runs on the one thread that the engine uses for the keyboard.
 */
class QuickTyping(private val ic: BaseInputConnection) : InputConnectionWrapper(ic, false) {
    private companion object {
        const val MAX_WAIT = 250L
        const val STEP = 4L
        /** after this time without typing the text is taken as it is */
        const val FORGET = 600L
        /** so many letters before the cursor are compared */
        const val LOOK = 24
        const val KEEP = 16
    }

    /** the cursor and what stands before it */
    private data class Place(val cursor: Int, val text: String)

    /** one step of the keyboard; [writes] = it changes the text or the cursor */
    private class Step(val writes: Boolean, val run: () -> Unit)

    private val waiting = ArrayDeque<Step>()
    private var since = 0L
    private var handler: Handler? = null
    /** where the last step left the text, and where it was before the last steps */
    private var last: Place? = null
    private var lastAt = 0L
    private val past = ArrayDeque<Place>()

    private fun here(): Place? {
        val e = ic.editable ?: return null
        val c = Selection.getSelectionEnd(e)
        if (c < 0 || c > e.length) return null
        return Place(c, e.subSequence(maxOf(0, c - LOOK), c).toString())
    }

    /** false = the text went back to an older state: the last letter is still on its way */
    private fun settled(): Boolean {
        val l = last ?: return true
        if (SystemClock.uptimeMillis() - lastAt > FORGET) return true
        val h = here() ?: return true
        return h == l || h !in past
    }

    private fun run(s: Step) {
        if (!s.writes) {
            s.run()
            return
        }
        here()?.let {
            if (past.lastOrNull() != it) past.addLast(it)
            if (past.size > KEEP) past.removeFirst()
        }
        s.run()
        last = here()
        lastAt = SystemClock.uptimeMillis()
    }

    private fun step(writes: Boolean, waits: Boolean = writes, work: () -> Unit): Boolean {
        val s = Step(writes, work)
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
                if (!settled() && now - since < MAX_WAIT) {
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
    override fun beginBatchEdit() = step(writes = false, waits = true) { super.beginBatchEdit() }
    override fun endBatchEdit() = step(writes = false) { super.endBatchEdit() }

    override fun commitText(text: CharSequence?, newCursorPosition: Int) = step(true) { super.commitText(text, newCursorPosition) }
    override fun commitText(text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?) =
        step(true) { super.commitText(text, newCursorPosition, textAttribute) }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int) = step(true) { super.setComposingText(text, newCursorPosition) }
    override fun setComposingText(text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?) =
        step(true) { super.setComposingText(text, newCursorPosition, textAttribute) }

    override fun setComposingRegion(start: Int, end: Int) = step(true) { super.setComposingRegion(start, end) }
    override fun setComposingRegion(start: Int, end: Int, textAttribute: TextAttribute?) =
        step(true) { super.setComposingRegion(start, end, textAttribute) }

    override fun finishComposingText() = step(true) { super.finishComposingText() }
    override fun setSelection(start: Int, end: Int) = step(true) { super.setSelection(start, end) }
    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) =
        step(true) { super.deleteSurroundingText(beforeLength, afterLength) }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int) =
        step(true) { super.deleteSurroundingTextInCodePoints(beforeLength, afterLength) }

    override fun replaceText(start: Int, end: Int, text: CharSequence, newCursorPosition: Int, textAttribute: TextAttribute?) =
        step(true) { super.replaceText(start, end, text, newCursorPosition, textAttribute) }

    override fun commitCompletion(text: CompletionInfo?) = step(true) { super.commitCompletion(text) }
    override fun commitCorrection(correctionInfo: CorrectionInfo?) = step(true) { super.commitCorrection(correctionInfo) }

    // Enter, Delete and "Send" come after the last letter too
    override fun sendKeyEvent(event: KeyEvent?) = step(true) { super.sendKeyEvent(event) }
    override fun performEditorAction(editorAction: Int) = step(true) { super.performEditorAction(editorAction) }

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
