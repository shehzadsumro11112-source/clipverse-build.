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
            post { done(result) }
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
        paint.typeface = Typeface.MONOSPACE
        paint.textSize = 9 * d
        val label = timecode(time)
        paint.color = 0xAA000000.toInt()
        canvas.drawRect(frame.left + 3 * d, frame.bottom - 15 * d, frame.left + 9 * d + paint.measureText(label), frame.bottom - 3 * d, paint)
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawText(label, frame.left + 6 * d, frame.bottom - 6 * d, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val callback = onTouchFrame ?: return false
        if (frame.width() <= 0) return false
        val x = Math.max(0f, Math.min(1f, (event.x - frame.left) / frame.width()))
        val y = Math.max(0f, Math.min(1f, (event.y - frame.top) / frame.height()))
        parent.requestDisallowInterceptTouchEvent(true)
        callback(x, y, event.actionMasked)
        return true
    }
}
