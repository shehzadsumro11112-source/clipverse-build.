package com.desk.browser

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

/**
 * Controls for a video that is full screen (like a video app):
 *  - slide up/down on the RIGHT half: volume, on the LEFT half: brightness
 *  - slide left/right: jump back / forward in the video
 *  - double tap on the left / right side: back / forward 10 seconds
 *  - two buttons (top right): turn the screen (landscape / portrait) and playback speed
 * It only WATCHES the touches (they all still reach the page), and the bottom and top edges are left to the
 * page's own player bar. Volume and brightness are done here by the app; jumping and speed are sent to the
 * page's video.
 */
class VideoControls(
    private val act: Activity,
    private val container: FrameLayout,
    /** is the full screen page really showing a video (not a game or a web app) */
    private val isVideo: () -> Boolean,
    /** sends a command to the video of the full screen page */
    private val send: (JSONObject) -> Unit
) {
    private val ui = Handler(Looper.getMainLooper())
    private val density = act.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(act).scaledTouchSlop * 2
    private val audio = act.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val speeds = floatArrayOf(1f, 1.5f, 2f, 0.5f)
    private var speedIdx = 0
    private var active = false
    private var brightnessChanged = false

    // one finger gesture
    private val none = 0
    private val vol = 1
    private val bright = 2
    private val seek = 3
    private var gesture = none
    private var cancelled = false
    private var inBar = false
    private var startX = 0f
    private var startY = 0f
    private var startVol = 0
    private var startBright = 0.5f
    private var lastVol = -1
    private var seekSecs = 0
    private var lastTapTime = 0L
    private var lastTapSide = 0
    private var lastTapX = 0f

    private fun dp(v: Int) = (v * density).toInt()

    private fun pill(): GradientDrawable = GradientDrawable().apply {
        cornerRadius = 14 * density
        setColor(Color.parseColor("#99000000"))
    }

    private val hud = TextView(act).apply {
        textSize = 20f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(22), dp(12), dp(22), dp(12))
        background = pill()
        elevation = 8 * density
        visibility = View.GONE
    }

    private val rotateBtn = TextView(act).apply {
        text = "\u27F3"
        textSize = 20f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(8), dp(14), dp(8))
        setOnClickListener { rotate() }
    }

    private val speedBtn = TextView(act).apply {
        text = "1\u00D7"
        textSize = 16f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(8), dp(14), dp(8))
        setOnClickListener { cycleSpeed() }
    }

    private val panel = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        background = pill()
        elevation = 8 * density
        visibility = View.GONE
        addView(rotateBtn)
        addView(speedBtn)
    }

    private val hideHud = Runnable { hud.visibility = View.GONE }
    private val hidePanel = Runnable { panel.visibility = View.GONE }

    // ---------- on / off ----------
    fun activate() {
        if (active) return
        active = true
        speedIdx = 0
        speedBtn.text = speedLabel()
        if (hud.parent == null) container.addView(hud, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        if (panel.parent == null) {
            val lp = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END)
            lp.topMargin = dp(28)
            lp.marginEnd = dp(14)
            container.addView(panel, lp)
        }
    }

    fun deactivate() {
        if (!active) return
        active = false
        gesture = none
        cancelled = true
        ui.removeCallbacks(hideHud)
        ui.removeCallbacks(hidePanel)
        hud.visibility = View.GONE
        panel.visibility = View.GONE
        if (hud.parent != null) container.removeView(hud)
        if (panel.parent != null) container.removeView(panel)
        if (brightnessChanged) {
            brightnessChanged = false
            val lp = act.window.attributes
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            act.window.attributes = lp
        }
        // the next video starts at normal speed again
        if (speedIdx != 0) {
            speedIdx = 0
            send(JSONObject().put("type", "vctl").put("cmd", "speed").put("value", 1.0))
        }
    }

    // ---------- buttons ----------
    private fun speedLabel(): String {
        val s = speeds[speedIdx]
        return (if (s % 1f == 0f) s.toInt().toString() else s.toString()) + "\u00D7"
    }

    private fun cycleSpeed() {
        speedIdx = (speedIdx + 1) % speeds.size
        speedBtn.text = speedLabel()
        send(JSONObject().put("type", "vctl").put("cmd", "speed").put("value", speeds[speedIdx].toDouble()))
        showPanel()
    }

    private fun rotate() {
        val land = act.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        act.requestedOrientation = if (land) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        showPanel()
    }

    private fun showPanel() {
        panel.visibility = View.VISIBLE
        panel.bringToFront()
        ui.removeCallbacks(hidePanel)
        ui.postDelayed(hidePanel, 3000)
    }

    private fun showHud(text: String, keepMs: Long = 700) {
        hud.text = text
        hud.visibility = View.VISIBLE
        hud.bringToFront()
        ui.removeCallbacks(hideHud)
        ui.postDelayed(hideHud, keepMs)
    }

    // ---------- touches (always answered "not handled": the page gets every touch) ----------
    fun onTouch(v: View, ev: MotionEvent) {
        if (!active) return
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                gesture = none
                cancelled = !isVideo()
                startX = ev.x
                startY = ev.y
                // the page's own player bar (bottom) and top edge are left alone
                inBar = ev.y > v.height * 0.80f || ev.y < v.height * 0.08f
                startVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                lastVol = -1
                startBright = currentBrightness()
                seekSecs = 0
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                cancelled = true   // two fingers = zoom, no gesture
                gesture = none
            }
            MotionEvent.ACTION_MOVE -> {
                if (cancelled || inBar) return
                val dx = ev.x - startX
                val dy = ev.y - startY
                if (gesture == none) {
                    if (Math.abs(dx) < slop && Math.abs(dy) < slop) return
                    gesture = if (Math.abs(dy) > Math.abs(dx)) {
                        if (startX < v.width / 2f) bright else vol
                    } else seek
                }
                val range = v.height * 0.6f
                when (gesture) {
                    vol -> {
                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        val nv = Math.round(startVol + (-dy / range) * max).coerceIn(0, max)
                        if (nv != lastVol) {
                            lastVol = nv
                            try {
                                audio.setStreamVolume(AudioManager.STREAM_MUSIC, nv, 0)
                            } catch (e: Exception) {
                            }
                        }
                        val pct = if (max > 0) nv * 100 / max else 0
                        showHud((if (nv == 0) "\uD83D\uDD07 " else "\uD83D\uDD0A ") + pct + "%")
                    }
                    bright -> {
                        val nb = (startBright - dy / range).coerceIn(0.02f, 1f)
                        val lp = act.window.attributes
                        lp.screenBrightness = nb
                        act.window.attributes = lp
                        brightnessChanged = true
                        showHud("\u2600 " + (nb * 100).toInt() + "%")
                    }
                    seek -> {
                        seekSecs = ((dx / v.width) * 120f).toInt()
                        showHud((if (seekSecs >= 0) "\u23E9 +" else "\u23EA ") + seekSecs + "s", 1500)
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!cancelled && !inBar) {
                    if (gesture == seek && seekSecs != 0) {
                        send(JSONObject().put("type", "vctl").put("cmd", "seek").put("delta", seekSecs))
                        showHud((if (seekSecs >= 0) "\u23E9 +" else "\u23EA ") + seekSecs + "s")
                    } else if (gesture == none) {
                        tap(v, ev)
                    }
                }
                if (!cancelled) showPanel()
                gesture = none
            }
            MotionEvent.ACTION_CANCEL -> {
                gesture = none
                cancelled = true
            }
        }
    }

    /** two quick taps on the left / right third: 10 seconds back / forward */
    private fun tap(v: View, ev: MotionEvent) {
        val side = when {
            ev.x < v.width * 0.33f -> -1
            ev.x > v.width * 0.67f -> 1
            else -> 0
        }
        val now = ev.eventTime
        if (side != 0 && side == lastTapSide && now - lastTapTime < 300 && Math.abs(ev.x - lastTapX) < 80 * density) {
            val d = side * 10
            send(JSONObject().put("type", "vctl").put("cmd", "seek").put("delta", d))
            showHud(if (d > 0) "10s \u23E9" else "\u23EA 10s")
            lastTapTime = 0L
        } else {
            lastTapTime = now
            lastTapSide = side
            lastTapX = ev.x
        }
    }

    private fun currentBrightness(): Float {
        val b = act.window.attributes.screenBrightness
        if (b >= 0f) return b
        return try {
            Settings.System.getInt(act.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        } catch (e: Exception) {
            0.5f
        }
    }
}
