package com.desk.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.view.MenuItem
import android.view.MotionEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import org.mozilla.geckoview.BasicSelectionActionDelegate
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.PanZoomController

/**
 * The view that shows the page. Every touch goes to the engine exactly as in the plain GeckoView; for the first
 * touch the engine is also asked if a pull down may refresh the page (the page is at its top and does not use the
 * touch itself: maps, games and boxes that scroll inside a page say no).
 */
@SuppressLint("ViewConstructor")
class PageView(c: Context) : GeckoView(c) {
    private companion object {
        /** the longest time that a touch waits for the last letter */
        const val HOLD = 1500L
    }

    var canPull = false
        private set
    private var touch = 0

    /** the keyboard's way into the page, with quick typing in the right order */
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val ic = super.onCreateInputConnection(outAttrs) ?: return null
        if (ic !is BaseInputConnection) return ic
        return QuickTyping(ic, this, outAttrs.inputType, typing, { steps(ic) }, ::askPage) { cursor, from, to ->
            post { session?.let { (it.textInput.delegate as? KeyboardLink)?.tell(it, cursor, from, to) } }
        }.also { typing = it }
    }

    /**
     * The engine's own list of the keyboard's steps that the page has not done yet (the engine shows its text only on the
     * thread that it uses for the keyboard). null = a newer engine has it somewhere else
     */
    private fun steps(ic: BaseInputConnection): Collection<*>? = try {
        val g = java.lang.reflect.Proxy.getInvocationHandler(ic.editable!!)
        g.javaClass.getDeclaredField("mActions").apply { isAccessible = true }.get(g) as? Collection<*>
    } catch (e: Exception) {
        android.util.Log.w("RayanBrowser", "typing: the engine's list of steps is not known: $e")
        null
    }

    /** the only question that the engine answers for every page; what it says does not matter, only that the page had time to say it */
    private fun askPage(answer: (Boolean) -> Unit) {
        post {
            val s = session
            if (s == null || !s.isOpen) answer(false) else s.containsFormData().accept({ answer(true) }, { answer(false) })
        }
    }

    @Volatile var typing: QuickTyping? = null
        private set

    override fun setSession(session: GeckoSession) {
        super.setSession(session)
        val told = session.textInput.delegate
        if (told !is KeyboardLink) session.textInput.setDelegate(KeyboardLink(told))
    }

    /** touches that wait for the last letter, so that a "Send" button sends all that was typed (some thousandths of a second) */
    private val held = ArrayList<MotionEvent>()
    private var heldSince = 0L
    private val release: Runnable = object : Runnable {
        override fun run() {
            if (typing?.open() == true && SystemClock.uptimeMillis() - heldSince < HOLD) {
                postDelayed(this, 8L)
                return
            }
            val all = ArrayList(held)
            held.clear()
            for (e in all) {
                touchPage(e)
                e.recycle()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (held.isNotEmpty() && SystemClock.uptimeMillis() - heldSince > 2 * HOLD) held.clear()     // (the view was away meanwhile)
        if (held.isEmpty()) {
            val t = typing
            if (ev.actionMasked != MotionEvent.ACTION_DOWN || t == null || !t.open()) return touchPage(ev)
            t.hurry()
            heldSince = SystemClock.uptimeMillis()
            postDelayed(release, 8L)
        }
        held.add(MotionEvent.obtain(ev))
        return true
    }

    private fun touchPage(ev: MotionEvent): Boolean {
        if (ev.actionMasked != MotionEvent.ACTION_DOWN) return super.onTouchEvent(ev)
        typing?.touch()
        if (session == null) return super.onTouchEvent(ev)
        canPull = false
        val my = ++touch
        onTouchEventForDetailResult(ev).accept({ d ->
            if (d != null && my == touch) {
                val r = d.handledResult()
                canPull = (r == PanZoomController.INPUT_RESULT_HANDLED || r == PanZoomController.INPUT_RESULT_UNHANDLED) &&
                    d.scrollableDirections() and PanZoomController.SCROLLABLE_FLAG_TOP == 0 &&
                    d.overscrollDirections() and PanZoomController.OVERSCROLL_FLAG_VERTICAL != 0
            }
        }, { })
        return true
    }
}

/** The bar over selected text: Copy, Paste, Select all … and also Share and Web search, like Chrome. */
class PageSelection(
    a: Activity, private val search: (String) -> Unit, private val share: (String) -> Unit
) : BasicSelectionActionDelegate(a) {
    private companion object {
        const val SHARE = "com.desk.browser.SHARE"
        const val SEARCH = "com.desk.browser.SEARCH"
    }

    override fun getAllActions(): Array<String> = super.getAllActions() + arrayOf(SHARE, SEARCH)

    override fun isActionAvailable(id: String): Boolean {
        if (id != SHARE && id != SEARCH) return super.isActionAvailable(id)
        val s = mSelection ?: return false
        return s.text.isNotBlank() && s.flags and org.mozilla.geckoview.GeckoSession.SelectionActionDelegate.FLAG_IS_PASSWORD == 0
    }

    override fun prepareAction(id: String, item: MenuItem) {
        when (id) {
            SHARE -> item.title = "Share"
            SEARCH -> item.title = "Web search"
            else -> super.prepareAction(id, item)
        }
    }

    override fun performAction(id: String, item: MenuItem): Boolean {
        val text = mSelection?.text?.trim() ?: ""
        when (id) {
            SHARE -> share(text)
            SEARCH -> search(text.take(500))
            else -> return super.performAction(id, item)
        }
        clearSelection()
        return true
    }
}
