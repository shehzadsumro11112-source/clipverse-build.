package sim

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputFilter
import android.text.Selection
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import kotlin.random.Random

/** what a phone and a page are like */
class World(
    val rnd: Random, val transport: IntRange, val frame: Int, val busy: Int, val stallAt: Int = -1, val stall: Int = 0,
    val tasks: IntRange = 0..0, val every: IntRange = 0..0, val clears: Int = 0, val eats: Boolean = false, val chips: Boolean = false, val change: ((String) -> String)? = null, val maxLength: Int = Int.MAX_VALUE, val initial: String = "", val cursor: Int = 0
)

/** the page's process: GeckoEditableSupport + IMEContentObserver + a text field */
class Page(private val w: World, private val java: Java) {
    private val h = Handler(Looper.getMainLooper())
    val text = StringBuilder()
    var selS = 0
    var selE = 0
    /** when the text was changed last */
    var changedAt = 0L
    /** a click runs before the letters that wait (it is more important to the page's process) */
    fun tap(at: () -> Int) = click { if (composing) commit(null); val p = at(); select(p, p) }
    fun click(work: () -> Unit) { h.postAtTime({ queue.addFirst(work); pump() }, SystemClock.uptimeMillis() + w.transport.random(w.rnd)) }
    init { text.append(w.initial); selS = w.cursor; selE = w.cursor }
    private var compStart = -1
    private var comp = ""
    private var composing = false
    private var inputs = 0

    // its one thread
    private var arrived = 0L
    private var freeAt = 0L
    private val queue = ArrayDeque<() -> Unit>()
    /** how many steps of the keyboard stand in the queue */
    private val steps = HashSet<() -> Unit>()
    fun send(work: () -> Unit) {
        val t = maxOf(arrived, SystemClock.uptimeMillis() + w.transport.random(w.rnd))
        arrived = t
        h.postAtTime({ val x = { work() }; steps.add(x); queue.addLast(x); pump() }, t)
    }
    /**
     * a question: it goes another way than the steps (a longer one), and so does its answer. "first" = the page answers
     * before everything else that waits, "early" = even before the steps of the keyboard, otherwise it comes in turn
     */
    fun question(how: String, answer: () -> Unit) {
        fun way() = w.transport.random(w.rnd) + w.transport.random(w.rnd)
        h.postAtTime({
            val x = { h.postDelayed({ answer() }, way().toLong()); Unit }
            when (how) {
                "first" -> queue.add(queue.indexOfLast { it in steps } + 1, x)
                "early" -> queue.addFirst(x)
                else -> queue.addLast(x)
            }
            pump()
        }, maxOf(if (how == "early") 0L else arrived, SystemClock.uptimeMillis() + way()))
    }
    /** long work of the page at any time: advertisements, lists, pictures */
    private fun work() {
        if (w.tasks.last == 0) return
        h.postDelayed({ post { cost(w.tasks.random(w.rnd)) }; work() }, w.every.random(w.rnd).toLong())
    }
    init { work() }
    private var over = false
    fun close() { over = true; h.removeCallbacksAndMessages(null) }
    private fun post(work: () -> Unit) { queue.addLast(work); pump() }
    private var pumping = false
    private fun pump() {
        if (pumping) return
        pumping = true
        h.postAtTime({
            pumping = false
            if (queue.isNotEmpty()) { val x = queue.removeFirst(); steps.remove(x); x(); if (queue.isNotEmpty()) pump() }
        }, maxOf(SystemClock.uptimeMillis(), freeAt))
    }
    private fun cost(ms: Int) { freeAt = maxOf(freeAt, SystemClock.uptimeMillis()) + ms }

    // --- IMEContentObserver: changes are told at the next frame
    private var tStart = -1; private var tRemoved = 0; private var tAdded = 0; private var tOnlyComp = true
    private var selChanged = false; private var handled = false; private var ticking = false
    private fun tick() {
        if (ticking) return
        ticking = true
        val now = maxOf(SystemClock.uptimeMillis(), freeAt)
        h.postAtTime({ queue.addLast { ticking = false; notifyAll2() }; pump() }, (now / w.frame + 1) * w.frame)
    }
    private fun changed(start: Int, removedEnd: Int, addedEnd: Int, byComp: Boolean) {
        if (tStart < 0) { tStart = start; tRemoved = removedEnd; tAdded = addedEnd; tOnlyComp = byComp }
        else {
            // IMENotification::TextChangeDataBase::MergeWith
            val s = minOf(tStart, start)
            val r = if (start >= tAdded) { tRemoved + (removedEnd - tAdded) } else if (removedEnd <= tAdded) tRemoved else tRemoved + (removedEnd - tAdded)
            val a = if (start >= tAdded) addedEnd else if (removedEnd <= tAdded) tAdded + (addedEnd - removedEnd) else addedEnd
            tStart = s; tRemoved = maxOf(r, s); tAdded = maxOf(a, s); tOnlyComp = tOnlyComp && byComp
        }
        selChanged = true
        changedAt = SystemClock.uptimeMillis()
        tick()
    }
    private fun select(a: Int, b: Int) {
        val x = a.coerceIn(0, text.length); val y = b.coerceIn(0, text.length)
        if (x == selS && y == selE) return
        selS = x; selE = y; selChanged = true; tick()
    }
    private fun notifyAll2() {
        if (tStart >= 0) { val a = tStart; val b = tRemoved; val c = tAdded; val o = tOnlyComp; tStart = -1; onText(a, b, c, o) }
        if (selChanged) { selChanged = false; onSel() }
        if (handled) { handled = false; onHandled() }
    }

    // --- GeckoEditableSupport
    private var pStart = -1; private var pRemoved = 0; private var pAdded = 0; private var pOnly = true
    private var imeSelChanged = false
    private var cachedS = -1; private var cachedE = -1
    private var delayReply = false; private var activeSync = 0; private var activeComp = 0
    private val keyEvents = ArrayList<Pair<Int, Int>>()     // action, char
    private var ranges = false; private var rangeCaret = -1

    private fun postFlush() { if (pStart >= 0 || imeSelChanged) return; post { flush() } }
    private fun onText(a: Int, b: Int, c: Int, o: Boolean) {
        postFlush(); imeSelChanged = true
        if (pStart < 0) { pStart = a; pRemoved = b; pAdded = c; pOnly = o }
        else {
            val s = minOf(pStart, a)
            val r = if (b <= pAdded) pRemoved else pRemoved + (b - pAdded)
            val d = if (b <= pAdded) pAdded + (c - b) else c
            pStart = s; pRemoved = maxOf(r, s); pAdded = maxOf(d, s); pOnly = pOnly && o
        }
    }
    private fun onSel() { cachedS = selS; cachedE = selE; postFlush(); imeSelChanged = true }
    private fun onHandled() { activeComp = 0; if (delayReply) flush() }
    private fun flush() {
        if (delayReply && activeComp > 0) return
        var only = pStart >= 0 && pOnly
        if (pStart >= 0 && (pStart != pRemoved || pStart != pAdded)) {
            val s = pStart.coerceAtMost(text.length); val e = pAdded.coerceIn(s, text.length)
            val t = text.substring(s, e); val r = pRemoved; val o = only
            java.fromPage(w) { java.onTextChange(t, s, r, o) }
        }
        pStart = -1
        while (delayReply && activeSync > 0) { activeSync--; java.fromPage(w) { java.reply() } }
        delayReply = false; activeSync = 0; activeComp = 0
        if (imeSelChanged) {
            imeSelChanged = false
            only = only && composing
            val a = if (cachedS >= 0) cachedS else selS; val b = if (cachedS >= 0) cachedE else selE; val o = only
            java.fromPage(w) { java.onSelectionChange(a, b, o) }
        }
    }
    fun synchronize() = send { doSync() }
    private fun doSync() { if (delayReply) { activeSync++; return }; flush(); java.fromPage(w) { java.reply() } }
    fun replaceText(a: Int, b: Int, t: String) = send { if (doReplace(a, b, t)) delayReply = true; doSync() }
    fun addRanges(caret: Int) = send { ranges = true; if (caret >= 0) rangeCaret = caret }
    fun updateComposition(a: Int, b: Int, keep: Boolean) = send { if (doUpdate(a, b, keep)) delayReply = true }
    fun requestCommit() = send {
        if (composing) { val a = selS; val b = selE; commit(null); select(a, b) }
    }
    fun imeKey(action: Int, c: Int) = send { keyEvents.add(action to c) }
    fun key(action: Int, code: Int) = send {
        if (action == KeyEvent.ACTION_DOWN) when (code) {
            KeyEvent.KEYCODE_DEL -> if (selS != selE) edit(minOf(selS, selE), maxOf(selS, selE), "") else if (selS > 0) edit(selS - (if (selS > 1 && text[selS - 1].isLowSurrogate()) 2 else 1), selS, "")
            KeyEvent.KEYCODE_ENTER -> edit(minOf(selS, selE), maxOf(selS, selE), "\n")
        }
    }

    private fun doReplace(a: Int, b: Int, t: String): Boolean {
        val comp1 = ranges
        var changed1 = comp1
        var start = false; var delete = false
        if (keyEvents.isNotEmpty() || !composing || a != compStart || b != compStart + comp.length) {
            if (composing) { commit(null); changed1 = true }
            if (a >= 0 && b >= 0) select(a, b)
            if (keyEvents.isNotEmpty()) {
                for ((act, c) in keyEvents) if (act == KeyEvent.ACTION_DOWN && c > 0) { edit(minOf(selS, selE), maxOf(selS, selE), String(Character.toChars(c))); changed1 = true }
                keyEvents.clear(); ranges = false; rangeCaret = -1
                return changed1
            }
            if (a != b) { if (comp1) start = true else delete = true }
        } else if (comp == t) {
            postFlush(); imeSelChanged = true; onText(a, b, b, true); changed1 = true
        }
        if (!comp1 && !composing && a == b && t.isNotEmpty()) { edit(minOf(selS, selE), maxOf(selS, selE), t); return true }
        if (start) begin(true) else if (delete) { edit(minOf(selS, selE), maxOf(selS, selE), ""); changed1 = true }
        if (comp1) { compose(t, rangeCaret); activeComp++; ranges = false; rangeCaret = -1 }
        else if (t.isNotEmpty() || composing) { if (composing) commit(t) else { edit(minOf(selS, selE), maxOf(selS, selE), t); handled = true; tick() }; activeComp++; changed1 = true }
        return changed1
    }
    private fun doUpdate(a: Int, b: Int, keep: Boolean): Boolean {
        if (!ranges) {
            if (keep && composing) return false
            val c = composing
            if (composing) commit(null)
            select(minOf(a, b), maxOf(a, b))
            return c
        }
        val s: String
        if (!composing || a != compStart || b != compStart + comp.length) {
            if (keep) { ranges = false; rangeCaret = -1; return false }
            if (composing) commit(null)
            select(a, b)
            s = text.substring(selS.coerceAtMost(text.length), selE.coerceAtMost(text.length))
        } else s = comp
        compose(s, rangeCaret); activeComp++; ranges = false; rangeCaret = -1
        return true
    }
    private fun begin(fromSelection: Boolean) {
        val a = minOf(selS, selE); val b = maxOf(selS, selE)
        composing = true; compStart = a; comp = text.substring(a, b)
    }
    private fun compose(t: String, caret: Int) {
        if (!composing) begin(true)
        val old = comp
        if (old != t) {
            text.replace(compStart, compStart + old.length, t); comp = t
            changed(compStart, compStart + old.length, compStart + t.length, true)
        }
        val c = compStart + (if (caret < 0) t.length else caret)
        if (selS != c || selE != c) { selS = c; selE = c; selChanged = true; tick() }
        handled = true; tick()
        if (old != t) input()
    }
    private fun commit(t: String?) {
        val old = comp; val s = compStart
        composing = false; comp = ""; compStart = -1
        var c = false
        if (t != null && t != old) { text.replace(s, s + old.length, t); changed(s, s + old.length, s + t.length, true); selS = s + t.length; selE = selS; c = true }
        else if (selS != s + old.length && t != null) { selS = s + old.length; selE = selS; selChanged = true }
        handled = true; tick()
        if (text.length > w.maxLength) set(text.substring(0, w.maxLength))
        if (c) input()
    }
    private fun edit(a: Int, b: Int, t: String) {
        var ins = t
        if (text.length - (b - a) + t.length > w.maxLength) ins = t.take((w.maxLength - text.length + (b - a)).coerceAtLeast(0))
        if (a == b && ins.isEmpty()) return
        if (composing) commit(null)
        text.replace(a, b, ins); selS = a + ins.length; selE = selS
        changed(a, b, a + ins.length, false)
        input()
    }
    private fun set(v: String) {
        if (v == text.toString()) return
        val was = composing
        if (composing) { composing = false; comp = ""; compStart = -1; handled = true }
        val n = text.length
        text.setLength(0); text.append(v); selS = v.length; selE = selS
        changed(0, n, v.length, false)
        if (was) java.fromPage(w) { java.restart() }
    }
    private fun input() {
        cost(if (inputs++ == w.stallAt) w.stall else w.busy)
        w.change?.let { set(it(text.toString())) }
        // an editor that takes every letter out of its hidden field at once
        if (w.eats && text.isNotEmpty()) { took.add(text.toString()); set("") }
        // a field for tags or addresses: a space makes a tag of the word
        if (w.chips && text.endsWith(" ")) { took.add(text.toString().trim()); set("") }
        // a page that takes the text after a pause (a code that is complete, a chat)
        if (w.clears > 0) {
            val my = inputs
            h.postDelayed({ post { if (my == inputs && text.isNotEmpty()) { took.add(text.toString()); set("") } } }, w.clears.toLong())
        }
    }
    val took = ArrayList<String>()
}

/** GeckoEditable + GeckoInputConnection */
class Java(private val view: View) {
    private val h = Handler(Looper.getMainLooper())
    lateinit var page: Page
    /** what the keyboard is told */
    var told: (Int, Int, Int, Int) -> Unit = { _, _, _, _ -> }
    var onRestart: () -> Unit = {}

    private var toJava = 0L
    fun fromPage(w: World, work: () -> Unit) {
        val t = maxOf(toJava, SystemClock.uptimeMillis() + w.transport.random(w.rnd)); toJava = t
        h.postAtTime({ work() }, t)
    }

    private sealed class Action {
        class Text(val start: Int, val end: Int, val seq: CharSequence) : Action()
        class Set(val span: Any, val start: Int, val end: Int, val flags: Int, var seq: String = "") : Action()
        class Remove(val span: Any?, var flags: Int = 0) : Action()
        object Event : Action()
    }

    private val cur = SpannableStringBuilder(); private val sh = SpannableStringBuilder()
    private var cs = Int.MAX_VALUE; private var co = 0; private var cn = 0; private var cSel = false
    private var ss = Int.MAX_VALUE; private var so = 0; private var sn = 0
    private fun addC(s: Int, o: Int, n: Int) { cs = minOf(cs, s); co += maxOf(0, o - cn); cn = n + maxOf(0, cn - o) }
    private fun addS(s: Int, o: Int, n: Int) { ss = minOf(ss, s); so += maxOf(0, o - sn); sn = n + maxOf(0, sn - o) }
    private fun cReplace(s: Int, e: Int, t: CharSequence) { cur.replace(s, e, t); addC(s, e, s + t.length) }
    private fun cSelect(a: Int, b: Int) { Selection.setSelection(cur, a.coerceIn(0, cur.length), b.coerceIn(0, cur.length)); cSel = true }

    private val actions = ArrayDeque<Action>()
    /** the steps without a reply */
    val undone: Collection<*> get() = actions
    private var batch = false; private var needSync = false; private var needUpdate = false; private var hadComp = false
    private var lStart = Int.MAX_VALUE; private var lOld = -1; private var lNew = -1; private var lReplaced = false
    private var ignoreSel = false

    init { Selection.setSelection(cur, 0); Selection.setSelection(sh, 0) }
    fun begin(t: String, c: Int) { for (x in listOf(cur, sh)) { x.replace(0, x.length, t); Selection.setSelection(x, c) } }
    fun shadow() = sh.toString() + "|" + Selection.getSelectionEnd(sh)
    var log: ((String) -> Unit)? = null
    private fun spans() = "cur='$cur'|${Selection.getSelectionEnd(cur)} [${BaseInputConnection.getComposingSpanStart(cur)}..${BaseInputConnection.getComposingSpanEnd(cur)}] sh='$sh'|${Selection.getSelectionEnd(sh)} [${BaseInputConnection.getComposingSpanStart(sh)}..${BaseInputConnection.getComposingSpanEnd(sh)}] actions=${actions.size}"

    private fun isComposing(t: Spanned) = t.getSpans(0, t.length, Any::class.java).any { t.getSpanFlags(it) and Spanned.SPAN_COMPOSING != 0 }

    private fun offer(a: Action) {
        when (a) {
            is Action.Set -> { sh.setSpan(a.span, a.start, a.end, a.flags); addS(a.start, a.end, a.end) }
            is Action.Remove -> {
                if (a.span == null) { sh.clearSpans(); addS(0, sh.length, sh.length) }
                else {
                    a.flags = sh.getSpanFlags(a.span)
                    val s = sh.getSpanStart(a.span); val e = sh.getSpanEnd(a.span)
                    if (s >= 0 && e >= 0) { sh.removeSpan(a.span); addS(s, e, e) }
                }
            }
            is Action.Text -> { sh.replace(a.start, a.end, a.seq); addS(a.start, a.end, a.start + a.seq.length) }
            is Action.Event -> {}
        }
        actions.addLast(a)
        log?.invoke("   offer ${when (a) { is Action.Set -> "set ${a.span.javaClass.simpleName} ${a.start}..${a.end}"; is Action.Remove -> "remove ${a.span?.javaClass?.simpleName}"; is Action.Text -> "text ${a.start}..${a.end} '${a.seq}'"; else -> "event" }} ${spans()}")
        perform(a)
    }

    private fun perform(a: Action) {
        when (a) {
            is Action.Event -> page.synchronize()
            is Action.Set -> {
                val adding = a.flags and Spanned.SPAN_COMPOSING != 0
                val need = a.flags and Spanned.SPAN_INTERMEDIATE == 0 && (adding || a.span === Selection.SELECTION_START || a.span === Selection.SELECTION_END)
                a.seq = TextUtils.substring(sh, a.start, a.end)
                needUpdate = needUpdate || need
                if (need && !(batch && adding)) maybeSend(sh, entire = false, notify = true, keep = true)
                page.synchronize()
            }
            is Action.Remove -> {
                val removing = a.flags and Spanned.SPAN_COMPOSING != 0
                val need = a.flags and Spanned.SPAN_INTERMEDIATE == 0 && removing
                needUpdate = needUpdate || need
                if (need && !(batch && removing)) maybeSend(sh, entire = false, notify = true, keep = true)
                page.synchronize()
            }
            is Action.Text -> {
                needSync = true
                if (maybeSend(a.seq, entire = true, notify = false, keep = false)) { page.replaceText(a.start, a.end, a.seq.toString()); return }
                val plain = a.seq !is Spanned || a.seq.nextSpanTransition(-1, Int.MAX_VALUE, null) >= Int.MAX_VALUE
                if (a.seq.length == 1 && plain) { page.imeKey(KeyEvent.ACTION_DOWN, a.seq[0].code); page.imeKey(KeyEvent.ACTION_UP, a.seq[0].code) }
                val x = Selection.getSelectionStart(sh); val y = Selection.getSelectionEnd(sh)
                var s = a.start; var e = a.end
                if (a.start == a.end && x == y && a.start == x + a.seq.length) { s = -1; e = -1 }
                page.replaceText(s, e, a.seq.toString())
            }
        }
    }

    private fun maybeSend(t: CharSequence, entire: Boolean, notify: Boolean, keep: Boolean): Boolean {
        if (!keep) needUpdate = false
        var a = Selection.getSelectionStart(t); var b = Selection.getSelectionEnd(t)
        if (t is Spanned) {
            var found = false
            var s = if (entire) 0 else Int.MAX_VALUE; var e = if (entire) t.length else 0
            for (span in t.getSpans(0, t.length, Any::class.java)) {
                if (t.getSpanFlags(span) and Spanned.SPAN_COMPOSING == 0) continue
                found = true
                if (entire) break
                s = minOf(s, t.getSpanStart(span)); e = maxOf(e, t.getSpanEnd(span))
            }
            if (entire && (a < 0 || b < 0)) { a = e; b = e }
            if (found && !(a < s || b > e)) {
                page.addRanges(if (b in s..e) b - s else -1)
                if (notify) page.updateComposition(s, e, keep)
                return true
            }
        }
        if (notify) page.updateComposition(a, b, keep)
        return false
    }

    fun setBatch(b: Boolean) {
        var sync = !b && needSync
        if (batch != b) {
            batch = b
            val has = isComposing(sh)
            if (b) hadComp = has
            else if (needUpdate) {
                if (hadComp || has) maybeSend(sh, entire = false, notify = true, keep = true)
                sync = false
            }
        }
        if (!b && !isComposing(sh)) page.requestCommit()
        if (sync) sync()
    }

    private fun sync() {
        if (batch || actions.isNotEmpty()) { needSync = true; return }
        needSync = false
        // AsyncText.syncShadowText
        if (cs > co && ss > so) {
            if (!cSel) return
            Selection.setSelection(sh, Selection.getSelectionStart(cur), Selection.getSelectionEnd(cur)); cSel = false
            tellSel(); return
        }
        val start = minOf(ss, cs); val shEnd = sn + maxOf(0, co - so); val curEnd = cn + maxOf(0, so - co)
        for (x in sh.getSpans(start, shEnd, Any::class.java)) sh.removeSpan(x)
        sh.replace(start, shEnd, cur, start, curEnd)
        for (x in cur.getSpans(maxOf(start - 1, 0), minOf(curEnd + 1, cur.length), Any::class.java)) {
            if (x === Selection.SELECTION_START || x === Selection.SELECTION_END) continue
            sh.setSpan(x, cur.getSpanStart(x), cur.getSpanEnd(x), cur.getSpanFlags(x))
        }
        val a = Selection.getSelectionStart(cur); val b = Selection.getSelectionEnd(cur)
        Selection.setSelection(sh, a, b)
        check(sh.toString() == cur.toString()) { "failed to sync: '$sh' '$cur'" }
        if (cSel || co != cn && (a >= cs || b >= cs)) tellSel()
        cs = Int.MAX_VALUE; ss = Int.MAX_VALUE; co = 0; so = 0; cn = 0; sn = 0; cSel = false
    }
    private fun tellSel() {
        val a = Selection.getSelectionStart(sh); val b = Selection.getSelectionEnd(sh)
        val f = BaseInputConnection.getComposingSpanStart(sh); val t = BaseInputConnection.getComposingSpanEnd(sh)
        h.post { told(a, b, f, t) }
    }

    // --- answers of the page
    fun restart() { h.post { if (!isComposing(sh)) onRestart() } }
    fun reply() {
        val a = actions.removeFirstOrNull()
        when (a) {
            is Action.Text -> run {
                val end = a.start + a.seq.length
                if (lStart > lNew || lNew > cur.length || a.start < lStart || end > lNew) return@run
                var i = TextUtils.indexOf(cur, a.seq, a.start, lNew)
                if (i < 0 && a.start != lStart) {
                    i = TextUtils.substring(cur, lStart, end).lastIndexOf(a.seq.toString()); if (i >= 0) i += lStart
                }
                if (i < 0) return@run
                val x = Selection.getSelectionStart(cur); val y = Selection.getSelectionEnd(cur)
                cReplace(i, i + a.seq.length, a.seq)
                cSelect(x, y)
                ignoreSel = !lReplaced
            }
            is Action.Set -> run {
                val n = cur.length
                if (a.start > n || a.end > n || TextUtils.substring(cur, a.start, a.end) != a.seq) return@run
                if ((a.span === Selection.SELECTION_START || a.span === Selection.SELECTION_END) &&
                    (a.start < lStart && a.end < lStart || a.start > lOld && a.end > lOld)) lReplaced = false
                cur.setSpan(a.span, a.start, a.end, a.flags); addC(a.start, a.end, a.end)
            }
            is Action.Remove -> if (a.span != null) {
                val s = cur.getSpanStart(a.span); val e = cur.getSpanEnd(a.span)
                if (s >= 0 && e >= 0) { cur.removeSpan(a.span); addC(s, e, e) }
            }
            else -> {}
        }
        log?.invoke("   reply ${a?.javaClass?.simpleName} ${spans()}")
        if (actions.isEmpty()) h.post { if (needSync) sync() }
    }
    fun onTextChange(t: String, start: Int, unboundedOldEnd: Int, onlyComp: Boolean) {
        log?.invoke("   page says text '$t' $start..$unboundedOldEnd only=$onlyComp ${spans()}")
        val n = cur.length
        val oldEnd = minOf(unboundedOldEnd, n); val newEnd = start + t.length
        if (start > n) return
        if (!(oldEnd - start == t.length && TextUtils.regionMatches(cur, start, t, 0, oldEnd - start))) {
            val a = Selection.getSelectionStart(cur); val b = Selection.getSelectionEnd(cur)
            lReplaced = lReplaced || a in start..oldEnd || b in start..oldEnd
            cReplace(start, maxOf(start, oldEnd), ""); cReplace(start, start, t)
            lStart = minOf(start, lStart); lOld = maxOf(oldEnd, lOld); lNew = maxOf(newEnd, lNew)
        } else {
            val a = actions.firstOrNull()
            ignoreSel = ignoreSel || a is Action.Text || a is Action.Set || a is Action.Remove
            lStart = minOf(start, lStart); lOld = maxOf(oldEnd, lOld); lNew = maxOf(newEnd, lNew)
        }
    }
    fun onSelectionChange(a: Int, b: Int, onlyComp: Boolean) {
        log?.invoke("   page says cursor $a $b only=$onlyComp ignore=$ignoreSel ${spans()}")
        if (a != b && !onlyComp) ignoreSel = false
        if (ignoreSel) ignoreSel = false else cSelect(a, b)
        lStart = Int.MAX_VALUE; lOld = -1; lNew = -1; lReplaced = false
        if (onlyComp) return
        h.post { sync() }
    }

    fun sendKey(e: KeyEvent) {
        val c = e.unicodeChar
        if (c >= 32) {
            if (e.action == KeyEvent.ACTION_DOWN) { val a = Selection.getSelectionStart(sh); val b = Selection.getSelectionEnd(sh); editable.replace(minOf(a, b), maxOf(a, b), String(Character.toChars(c))) }
            return
        }
        if (needUpdate) maybeSend(sh, entire = false, notify = true, keep = false)
        if (e.action == KeyEvent.ACTION_DOWN) page.requestCommit()
        page.key(e.action, e.keyCode)
        offer(Action.Event)
    }

    /** the text as the InputConnection sees it: reads from the shadow, every change is an action */
    val editable: Editable = object : Editable {
        override val length get() = sh.length
        override fun get(index: Int) = sh[index]
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = sh.subSequence(startIndex, endIndex)
        override fun toString() = sh.toString()
        override fun <T : Any?> getSpans(a: Int, b: Int, t: Class<T>?): Array<T> = sh.getSpans(a, b, t)
        override fun getSpanStart(o: Any?) = sh.getSpanStart(o)
        override fun getSpanEnd(o: Any?) = sh.getSpanEnd(o)
        override fun getSpanFlags(o: Any?) = sh.getSpanFlags(o)
        override fun nextSpanTransition(a: Int, b: Int, t: Class<*>?) = sh.nextSpanTransition(a, b, t)
        override fun setSpan(o: Any, a: Int, b: Int, f: Int) = offer(Action.Set(o, a, b, f))
        override fun removeSpan(o: Any) { if (o === Selection.SELECTION_START || o === Selection.SELECTION_END) return; offer(Action.Remove(o)) }
        override fun getChars(a: Int, b: Int, d: CharArray?, o: Int) = sh.getChars(a, b, d, o)
        override fun replace(st: Int, en: Int, source: CharSequence, start: Int, end: Int): Editable {
            val t = if (start != 0 || end != source.length) source.subSequence(start, end) else SpannableString(source)
            offer(Action.Text(minOf(st, en), maxOf(st, en), t)); return this
        }
        override fun replace(st: Int, en: Int, text: CharSequence): Editable = replace(st, en, text, 0, text.length)
        override fun insert(w: Int, t: CharSequence, a: Int, b: Int): Editable = replace(w, w, t, a, b)
        override fun insert(w: Int, t: CharSequence): Editable = replace(w, w, t, 0, t.length)
        override fun delete(a: Int, b: Int): Editable = replace(a, b, "", 0, 0)
        override fun append(t: CharSequence?): Editable = replace(sh.length, sh.length, t ?: "", 0, t?.length ?: 0)
        override fun append(t: CharSequence?, a: Int, b: Int): Editable = replace(sh.length, sh.length, t ?: "", a, b)
        override fun append(c: Char): Editable = replace(sh.length, sh.length, c.toString(), 0, 1)
        override fun clear() { replace(0, sh.length, "", 0, 0) }
        override fun clearSpans() = offer(Action.Remove(null))
        override fun setFilters(f: Array<InputFilter>?) {}
        override fun getFilters(): Array<InputFilter> = arrayOf()
    }

    val ic = object : BaseInputConnection(view, true) {
        private var count = 0
        override fun getEditable(): Editable = this@Java.editable
        override fun beginBatchEdit(): Boolean { if (++count == 1) setBatch(true); return true }
        override fun endBatchEdit(): Boolean { if (count <= 0) return true; if (--count != 0) return true; setBatch(false); return true }
        override fun sendKeyEvent(event: KeyEvent): Boolean { sendKey(event); return true }
    }
}
