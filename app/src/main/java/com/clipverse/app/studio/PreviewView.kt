package com.clipverse.app.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.HandlerThread
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/** 16:9 screen. Pictures are prepared on a background thread. */
class PreviewView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    /** Set on the Recorder so titles can be dragged and colours picked: (x, y, action) as frame fractions. */
    var onTouchFrame: ((Float, Float, Int) -> Unit)? = null

    var safeArea = false
    var showTimecode = true

    /** A clip's place on this screen, in frame fractions. */
    class LayerBox(val id: Int, val box: RectF)

    /** Lets pictures and titles be picked, moved, sized and turned with the fingers. */
    interface Editor {
        /** Track indexes of the clips that may be touched, top layer first. */
        fun touchable(scene: Scene, time: Float): List<Clip>
        fun selected(): Int
        fun select(clipId: Int)
        /** A gesture starts on the clip whose middle is at ([cx], [cy]) in a [w] x [h] frame. */
        fun begin(clipId: Int, cx: Float, cy: Float, w: Float, h: Float): Boolean
        /** Movement since [begin], in the same pixels. */
        fun change(dx: Float, dy: Float, factor: Float, turn: Float)
        fun end()
    }

    /** Set on the Recorder. */
    var editor: Editor? = null

    /** True while a colour or an object is being picked: touches then go to [onTouchFrame]. */
    var picking: () -> Boolean = { false }

    var boxes: List<LayerBox> = emptyList()
        private set

    private val main = Handler(android.os.Looper.getMainLooper())
    private var held: RectF? = null      // box of the clip under the fingers
    private var live: RectF? = null      // and where it has got to
    private var active = false
    private var moved = false
    private var corner = false
    private var downX = 0f
    private var downY = 0f
    private var baseDx = 0f
    private var baseDy = 0f
    private var baseFactor = 1f
    private var baseTurn = 0f
    private var dx = 0f
    private var dy = 0f
    private var factor = 1f
    private var turn = 0f
    private var spread = 0f
    private var angle = 0f

    var time = 0f
        private set
    private var scene: Scene? = null

    private val thread = HandlerThread("preview")
    private val worker: Handler
    private val renderer = Renderer(context.applicationContext, 640)
    private val lock = Object()
    private val buffers = arrayOfNulls<Bitmap>(3)
    private var front = -1
    private var next = 0

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val frame = RectF()
    private var aspect = 16f / 9f

    init {
        thread.start()
        worker = Handler(thread.looper)
    }

    private val job = Runnable { renderNow() }

    fun show(newScene: Scene?, newTime: Float) {
        if (newScene != null && newScene.aspect != aspect) {
            aspect = newScene.aspect
            layoutFrame(width, height)
        }
        synchronized(lock) {
            scene = newScene
            time = newTime
        }
        worker.removeCallbacks(job)
        worker.post(job)
        invalidate()
    }

    private fun renderNow() {
        var current: Scene? = null
        var at = 0f
        synchronized(lock) {
            current = scene
            at = time
        }
        val s = current ?: return
        if (width == 0) return
        val w = Math.min(640, frame.width().toInt())
        if (w < 16) return
        val h = Math.max(2, (w / s.aspect).toInt())
        var target = buffers[next]
        if (target == null || target.width != w || target.height != h) {
            target = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            buffers[next] = target
        }
        try {
            renderer.render(Canvas(target), RectF(0f, 0f, w.toFloat(), h.toFloat()), s, at)
        } catch (e: Exception) {
            android.util.Log.e("ClipVerse", "preview failed", e)
            return
        } catch (e: OutOfMemoryError) {
            renderer.release()
            return
        }
        synchronized(lock) {
            front = next
            next = (next + 1) % buffers.size
        }
        postInvalidate()
        findBoxes(s, at, w, h)
    }

    /** Where each picture and title is, for touching them. */
    private fun findBoxes(s: Scene, at: Float, w: Int, h: Int) {
        val e = editor ?: return
        if (active) return
        val found = ArrayList<LayerBox>()
        try {
            for (clip in e.touchable(s, at)) {
                renderer.boundsOf(s, clip, at, Math.max(2, w / 2), Math.max(2, h / 2))?.let { found.add(LayerBox(clip.id, it)) }
            }
        } catch (e: Exception) {
            android.util.Log.e("ClipVerse", "boxes failed", e)
        } catch (e: OutOfMemoryError) {
            renderer.release()
        }
        main.post {
            if (!active) {
                boxes = found
                invalidate()
            }
        }
    }

    /**
     * Renders [scene] off screen and gives the picture back on the UI thread
     * (used for colour picking, scopes and snapshots). [side] is the longer edge.
     */
    fun grab(scene: Scene, at: Float, side: Int, done: (Bitmap?) -> Unit) {
        val w = if (scene.aspect >= 1f) side else Math.round(side * scene.aspect)
        val h = if (scene.aspect >= 1f) Math.round(side / scene.aspect) else side
        worker.post(Runnable {
            var result: Bitmap? = null
            val own = Renderer(context.applicationContext, side)
            try {
                val picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                own.render(Canvas(picture), RectF(0f, 0f, w.toFloat(), h.toFloat()), scene, at)
                result = picture
            } catch (e: Exception) {
                android.util.Log.e("ClipVerse", "grab failed", e)
            } catch (e: OutOfMemoryError) {
                result = null
            } finally {
                own.release()
            }
            main.post { done(result) }
        })
    }

    /** Frees the video decoders (they are reopened when needed). */
    fun releaseDecoders() {
        worker.removeCallbacks(job)
        worker.post(Runnable { renderer.release() })
    }

    fun shutdown() {
        releaseDecoders()
        thread.quitSafely()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        layoutFrame(w, h)
        worker.post(job)
    }

    private fun layoutFrame(w: Int, h: Int) {
        var fw = w.toFloat()
        var fh = fw / aspect
        if (fh > h) {
            fh = h.toFloat()
            fw = fh * aspect
        }
        frame.set((w - fw) / 2, (h - fh) / 2, (w + fw) / 2, (h + fh) / 2)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xFF121214.toInt())
        paint.style = Paint.Style.FILL
        paint.color = 0xFF000000.toInt()
        canvas.drawRect(frame, paint)
        var picture: Bitmap? = null
        synchronized(lock) { if (front >= 0) picture = buffers[front] }
        val p = picture
        if (p != null) canvas.drawBitmap(p, null as Rect?, frame, paint)

        val d = resources.displayMetrics.density
        if (safeArea) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = d
            paint.color = 0x99FFFFFF.toInt()
            for (inset in floatArrayOf(0.05f, 0.1f)) {
                canvas.drawRect(frame.left + frame.width() * inset, frame.top + frame.height() * inset,
                    frame.right - frame.width() * inset, frame.bottom - frame.height() * inset, paint)
            }
            paint.style = Paint.Style.FILL
        }
        drawSelection(canvas)
        if (!showTimecode) return
        paint.typeface = Typeface.MONOSPACE
        paint.textSize = 9 * d
        val label = timecode(time)
        paint.color = 0xAA000000.toInt()
        canvas.drawRect(frame.left + 3 * d, frame.bottom - 15 * d, frame.left + 9 * d + paint.measureText(label), frame.bottom - 3 * d, paint)
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawText(label, frame.left + 6 * d, frame.bottom - 6 * d, paint)
    }

    /** Shows a clip's box at a new place before the picture itself is ready. */
    fun showBox(id: Int, cx: Float, cy: Float, w: Float, h: Float) {
        boxes = boxes.map { if (it.id == id) LayerBox(id, RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)) else it }
        invalidate()
    }

    private fun onScreen(box: RectF) = RectF(frame.left + box.left * frame.width(), frame.top + box.top * frame.height(),
        frame.left + box.right * frame.width(), frame.top + box.bottom * frame.height())

    private fun drawSelection(canvas: Canvas) {
        val e = editor ?: return
        val box = live ?: boxes.firstOrNull { it.id == e.selected() }?.box ?: return
        val d = resources.displayMetrics.density
        val r = onScreen(box)
        canvas.save()
        if (live != null && turn != 0f) canvas.rotate(turn, r.centerX(), r.centerY())
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * d
        paint.color = 0xFFE5B94E.toInt()
        canvas.drawRect(r, paint)
        paint.style = Paint.Style.FILL
        for (x in floatArrayOf(r.left, r.right)) for (y in floatArrayOf(r.top, r.bottom)) {
            // keep the handles on the screen, so a full-size picture can still be grabbed
            val px = Math.max(5 * d, Math.min(width - 5 * d, x))
            val py = Math.max(5 * d, Math.min(height - 5 * d, y))
            canvas.drawCircle(px, py, 5 * d, paint)
        }
        canvas.restore()
    }

    private fun onCorner(r: RectF, x: Float, y: Float): Boolean {
        val d = resources.displayMetrics.density
        val reach = 18 * d
        for (cx in floatArrayOf(r.left, r.right)) for (cy in floatArrayOf(r.top, r.bottom)) {
            val px = Math.max(5 * d, Math.min(width - 5 * d, cx))
            val py = Math.max(5 * d, Math.min(height - 5 * d, cy))
            val near = Math.hypot((x - px).toDouble(), (y - py).toDouble())
            if (near < reach && near < Math.hypot((x - r.centerX()).toDouble(), (y - r.centerY()).toDouble())) return true
        }
        return false
    }

    /** Chooses what a finger at ([x], [y]) takes hold of. */
    private fun grabAt(x: Float, y: Float): LayerBox? {
        val e = editor ?: return null
        val chosen = boxes.firstOrNull { it.id == e.selected() }
        val slack = 6 * resources.displayMetrics.density
        fun inside(b: LayerBox) = onScreen(b.box).apply { inset(-slack, -slack) }.contains(x, y)
        if (chosen != null) {
            corner = onCorner(onScreen(chosen.box), x, y)
            if (corner || inside(chosen)) return chosen
        }
        corner = false
        // another layer under the finger, else keep hold of the chosen one (handy when it is tiny)
        val other = boxes.firstOrNull { inside(it) }
        if (other != null) e.select(other.id)
        return other ?: chosen
    }

    private fun startGesture(x: Float, y: Float): Boolean {
        val e = editor ?: return false
        val target = grabAt(x, y) ?: return false
        val r = onScreen(target.box)
        if (!e.begin(target.id, r.centerX() - frame.left, r.centerY() - frame.top, frame.width(), frame.height())) return false
        held = RectF(target.box)
        live = RectF(target.box)
        active = true
        moved = false
        downX = x
        downY = y
        baseDx = 0f
        baseDy = 0f
        baseFactor = 1f
        baseTurn = 0f
        dx = 0f
        dy = 0f
        factor = 1f
        turn = 0f
        invalidate()
        return true
    }

    private fun apply() {
        val start = held ?: return
        val w = start.width() * factor
        val h = start.height() * factor
        val cx = start.centerX() + dx / frame.width()
        val cy = start.centerY() + dy / frame.height()
        live = RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        editor?.change(dx, dy, factor, turn)
        invalidate()
    }

    private fun finish() {
        if (!active) return
        active = false
        val last = live
        val e = editor
        // keep the box where it was let go until the new picture is ready
        if (last != null && e != null) boxes = boxes.map { if (it.id == e.selected()) LayerBox(it.id, last) else it }
        held = null
        live = null
        turn = 0f
        e?.end()
        invalidate()
    }

    /** Distance and angle between the first two fingers. */
    private fun measure(event: MotionEvent): Pair<Float, Float> {
        val ax = event.getX(1) - event.getX(0)
        val ay = event.getY(1) - event.getY(0)
        return Pair(Math.hypot(ax.toDouble(), ay.toDouble()).toFloat(), Math.toDegrees(Math.atan2(ay.toDouble(), ax.toDouble())).toFloat())
    }

    private fun editTouch(event: MotionEvent) {
        val d = resources.displayMetrics.density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                finish()
                startGesture(event.x, event.y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (event.pointerCount == 2) {
                val middleX = (event.getX(0) + event.getX(1)) / 2
                val middleY = (event.getY(0) + event.getY(1)) / 2
                if (!active && !startGesture(middleX, middleY)) return
                val m = measure(event)
                spread = Math.max(1f, m.first)
                angle = m.second
                corner = false
                moved = true
                downX = middleX
                downY = middleY
                baseDx = dx
                baseDy = dy
                baseFactor = factor
                baseTurn = turn
            }
            MotionEvent.ACTION_MOVE -> {
                if (!active) return
                if (event.pointerCount >= 2) {
                    val m = measure(event)
                    factor = baseFactor * (m.first / spread)
                    var twist = m.second - angle
                    while (twist > 180f) twist -= 360f
                    while (twist < -180f) twist += 360f
                    // small twists are ignored, so pinching does not tilt the picture by accident
                    turn = baseTurn + if (Math.abs(twist) < 8f) 0f else twist - Math.signum(twist) * 8f
                    dx = baseDx + (event.getX(0) + event.getX(1)) / 2 - downX
                    dy = baseDy + (event.getY(0) + event.getY(1)) / 2 - downY
                } else {
                    val mx = event.x - downX
                    val my = event.y - downY
                    if (!moved && Math.hypot(mx.toDouble(), my.toDouble()) < 4 * d) return
                    moved = true
                    if (corner) {
                        val start = held ?: return
                        val r = onScreen(start)
                        val before = Math.hypot((downX - r.centerX()).toDouble(), (downY - r.centerY()).toDouble())
                        val now = Math.hypot((event.x - r.centerX()).toDouble(), (event.y - r.centerY()).toDouble())
                        factor = baseFactor * (now / Math.max(1.0, before)).toFloat()
                    } else {
                        dx = baseDx + mx
                        dy = baseDy + my
                    }
                }
                apply()
            }
            MotionEvent.ACTION_POINTER_UP -> if (active && event.pointerCount == 2) {
                // carry on with the finger that stays
                val stays = if (event.actionIndex == 0) 1 else 0
                downX = event.getX(stays)
                downY = event.getY(stays)
                baseDx = dx
                baseDy = dy
                baseFactor = factor
                baseTurn = turn
                corner = false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> finish()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (frame.width() <= 0) return false
        if (editor != null && !picking()) {
            parent.requestDisallowInterceptTouchEvent(true)
            editTouch(event)
            return true
        }
        val callback = onTouchFrame ?: return false
        val x = Math.max(0f, Math.min(1f, (event.x - frame.left) / frame.width()))
        val y = Math.max(0f, Math.min(1f, (event.y - frame.top) / frame.height()))
        parent.requestDisallowInterceptTouchEvent(true)
        callback(x, y, event.actionMasked)
        return true
    }
}
