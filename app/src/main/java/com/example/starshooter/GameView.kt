package com.example.starshooter

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.SurfaceView
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private val COL_BG = Color.parseColor("#0B0E1F")
private val COL_SHIP = Color.parseColor("#4DE1FF")
private val COL_SMALL = Color.parseColor("#FF5D73")
private val COL_BIG = Color.parseColor("#FF9F43")
private val COL_SHOT = Color.parseColor("#FFE66D")
private val COL_EVIL = Color.parseColor("#FF4FA3")

class GameView(ctx: Context) : SurfaceView(ctx), Runnable {

    private class Shot(var x: Float, var y: Float, val vx: Float, val vy: Float)
    private class Enemy(var x: Float, var y: Float, val vy: Float, var hp: Int,
                        val big: Boolean, val ph: Float, var cd: Float)
    private class Spark(var x: Float, var y: Float, val vx: Float, val vy: Float,
                        var life: Float, val color: Int)
    private class Star(val x: Float, val y: Float, val s: Float)

    private val d = ctx.resources.displayMetrics.density
    private val prefs = ctx.getSharedPreferences("starshooter", Context.MODE_PRIVATE)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile private var tx = 0f
    @Volatile private var ty = 0f
    @Volatile private var wantStart = false

    private val shots = ArrayList<Shot>()
    private val evilShots = ArrayList<Shot>()
    private val enemies = ArrayList<Enemy>()
    private val sparks = ArrayList<Spark>()
    private val stars = List(70) { Star(Random.nextFloat(), Random.nextFloat(), Random.nextFloat() * 2f + 0.5f) }

    private var state = 0            // 0 menu, 1 playing, 2 game over
    private var px = 0f
    private var py = 0f
    private val r = 18f * d
    private var fire = 0f
    private var spawn = 0f
    private var inv = 0f
    private var t = 0f
    private var score = 0
    private var lives = 3
    private var best = prefs.getInt("best", 0)
    private var overAt = 0L
    private var starOff = 0f

    fun resume() {
        running = true
        thread = Thread(this).also { it.start() }
    }

    fun pause() {
        running = false
        thread?.join()
        thread = null
    }

    override fun run() {
        var last = System.nanoTime()
        while (running) {
            if (!holder.surface.isValid) { Thread.sleep(10); continue }
            val now = System.nanoTime()
            val dt = min((now - last) / 1e9f, 0.05f)
            last = now
            update(dt)
            val c = holder.lockCanvas() ?: continue
            try { drawGame(c) } finally { holder.unlockCanvasAndPost(c) }
            val spent = (System.nanoTime() - now) / 1_000_000
            if (spent < 16) Thread.sleep(16 - spent)
        }
    }

    private fun startGame(w: Float, h: Float) {
        shots.clear(); evilShots.clear(); enemies.clear(); sparks.clear()
        score = 0; lives = 3; t = 0f; spawn = 0.5f; inv = 0f
        px = w / 2; py = h * 0.8f; tx = px; ty = py
        state = 1
    }

    private fun boom(x: Float, y: Float, n: Int, color: Int) {
        repeat(n) {
            val a = Random.nextFloat() * 6.283f
            val sp = (60f + Random.nextFloat() * 220f) * d
            sparks.add(Spark(x, y, cos(a) * sp, sin(a) * sp, 0.4f + Random.nextFloat() * 0.4f, color))
        }
    }

    private fun hit() {
        if (inv > 0f) return
        lives--
        inv = 1.5f
        boom(px, py, 18, COL_SHIP)
        if (lives <= 0) {
            state = 2
            overAt = System.currentTimeMillis()
            if (score > best) {
                best = score
                prefs.edit().putInt("best", best).apply()
            }
        }
    }

    private fun update(dt: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f) return
        if (px == 0f) { px = w / 2; py = h * 0.8f; tx = px; ty = py }

        starOff += dt * 40f * d
        val si = sparks.iterator()
        while (si.hasNext()) {
            val s = si.next()
            s.x += s.vx * dt; s.y += s.vy * dt; s.life -= dt
            if (s.life <= 0f) si.remove()
        }

        if (wantStart) {
            wantStart = false
            if (state != 1 && System.currentTimeMillis() - overAt > 700) startGame(w, h)
        }
        if (state != 1) return

        t += dt
        px += (tx - px) * min(1f, dt * 14f)
        py += (ty - py) * min(1f, dt * 14f)
        px = px.coerceIn(r, w - r)
        py = py.coerceIn(h * 0.35f, h - r * 2)
        inv = max(0f, inv - dt)

        fire -= dt
        if (fire <= 0f) { shots.add(Shot(px, py - r, 0f, -760f * d)); fire = 0.17f }

        spawn -= dt
        if (spawn <= 0f) {
            spawn = max(0.35f, 1.0f - t * 0.01f)
            val big = Random.nextFloat() < 0.2f + min(t * 0.004f, 0.2f)
            enemies.add(Enemy(
                Random.nextFloat() * (w - 60f * d) + 30f * d, -30f * d,
                (95f + t * 2f) * d * (if (big) 0.75f else 1f),
                if (big) 4 else 1, big, Random.nextFloat() * 6f, 1f + Random.nextFloat() * 1.5f
            ))
        }

        val bi = shots.iterator()
        while (bi.hasNext()) {
            val b = bi.next()
            b.x += b.vx * dt; b.y += b.vy * dt
            if (b.y < -20f) bi.remove()
        }

        val ei = enemies.iterator()
        while (ei.hasNext()) {
            val e = ei.next()
            e.y += e.vy * dt
            if (!e.big) {
                e.x += sin(t * 2f + e.ph) * 45f * d * dt
            } else {
                e.cd -= dt
                if (e.cd <= 0f && e.y > 0f) {
                    e.cd = 1.8f
                    val dx = px - e.x
                    val dy = py - e.y
                    val l = max(1f, hypot(dx, dy))
                    evilShots.add(Shot(e.x, e.y, dx / l * 260f * d, dy / l * 260f * d))
                }
            }
            val er = if (e.big) 22f * d else 15f * d
            var dead = false
            val sit = shots.iterator()
            while (sit.hasNext()) {
                val b = sit.next()
                if (hypot(b.x - e.x, b.y - e.y) < er + 4f * d) {
                    sit.remove()
                    e.hp--
                    boom(b.x, b.y, 2, COL_SHOT)
                    if (e.hp <= 0) {
                        dead = true
                        score += if (e.big) 30 else 10
                        boom(e.x, e.y, 14, if (e.big) COL_BIG else COL_SMALL)
                        break
                    }
                }
            }
            if (!dead && hypot(px - e.x, py - e.y) < er + r * 0.7f) {
                dead = true
                boom(e.x, e.y, 14, COL_SMALL)
                hit()
            }
            if (dead || e.y > h + 40f * d) ei.remove()
        }

        val vi = evilShots.iterator()
        while (vi.hasNext()) {
            val b = vi.next()
            b.x += b.vx * dt; b.y += b.vy * dt
            if (b.y > h + 20f || b.x < -20f || b.x > w + 20f) { vi.remove(); continue }
            if (hypot(b.x - px, b.y - py) < r * 0.7f + 4f * d) { vi.remove(); hit() }
        }
    }

    private fun drawGame(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        c.drawColor(COL_BG)
        paint.style = Paint.Style.FILL

        paint.color = Color.argb(150, 255, 255, 255)
        for (s in stars) {
            val y = (s.y * h + starOff * s.s) % h
            c.drawCircle(s.x * w, y, s.s * d * 0.6f, paint)
        }

        paint.color = COL_SHOT
        for (b in shots) c.drawRoundRect(b.x - 2f * d, b.y - 8f * d, b.x + 2f * d, b.y + 8f * d, 2f * d, 2f * d, paint)
        paint.color = COL_EVIL
        for (b in evilShots) c.drawCircle(b.x, b.y, 4.5f * d, paint)

        for (e in enemies) {
            if (e.big) {
                paint.color = COL_BIG
                c.drawCircle(e.x, e.y, 22f * d, paint)
                paint.color = COL_BG
                c.drawCircle(e.x, e.y, 12f * d, paint)
                paint.color = COL_BIG
                c.drawCircle(e.x, e.y, 5f * d + e.hp * 1.5f * d, paint)
            } else {
                val s = 15f * d
                path.reset()
                path.moveTo(e.x, e.y + s); path.lineTo(e.x - s, e.y)
                path.lineTo(e.x, e.y - s); path.lineTo(e.x + s, e.y); path.close()
                paint.color = COL_SMALL
                c.drawPath(path, paint)
            }
        }

        for (s in sparks) {
            paint.color = s.color
            paint.alpha = (min(1f, s.life * 2f) * 255).toInt()
            c.drawCircle(s.x, s.y, 2.5f * d, paint)
        }
        paint.alpha = 255

        if (state == 1 && !(inv > 0f && (inv * 12f).toInt() % 2 == 0)) {
            path.reset()
            path.moveTo(px, py - r); path.lineTo(px - r, py + r * 0.8f)
            path.lineTo(px, py + r * 0.4f); path.lineTo(px + r, py + r * 0.8f); path.close()
            paint.color = COL_SHIP
            c.drawPath(path, paint)
        }

        paint.textAlign = Paint.Align.LEFT
        paint.color = Color.WHITE
        paint.textSize = 22f * d
        c.drawText("Score $score", 16f * d, 44f * d, paint)
        paint.textSize = 13f * d
        paint.color = Color.argb(180, 255, 255, 255)
        c.drawText("Best $best", 16f * d, 64f * d, paint)
        paint.color = COL_SMALL
        for (i in 0 until lives) c.drawCircle(w - (22f + i * 22f) * d, 38f * d, 7f * d, paint)

        if (state != 1) {
            paint.color = Color.argb(150, 5, 7, 20)
            c.drawRect(0f, 0f, w, h, paint)
            paint.textAlign = Paint.Align.CENTER
            paint.color = COL_SHIP
            paint.textSize = 36f * d
            c.drawText(if (state == 0) "STAR SHOOTER" else "Game Over", w / 2, h * 0.38f, paint)
            paint.color = Color.WHITE
            paint.textSize = 18f * d
            if (state == 2) c.drawText("Score $score   Best $best", w / 2, h * 0.38f + 40f * d, paint)
            else c.drawText("Ungli se ship ko ghumayein, goli khud chalti hai", w / 2, h * 0.38f + 40f * d, paint)
            paint.color = COL_SHOT
            c.drawText(if (state == 0) "Shuru karne ke liye tap karein" else "Dobara khelne ke liye tap karein",
                w / 2, h * 0.38f + 80f * d, paint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { tx = e.x; ty = e.y - 90f * d; wantStart = true }
            MotionEvent.ACTION_MOVE -> { tx = e.x; ty = e.y - 90f * d }
        }
        return true
    }
}
