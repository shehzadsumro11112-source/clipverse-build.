package com.clipverse.app

import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.clipverse.app.core.ui.WholeScreen
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Pages with a window of their own (the camera, the gallery, the sounds) must not lie under the clock or the buttons of the phone. On Android 15 the lower end of the camera
 * page did: the record button was half covered. The first test shows what the camera page looks like in such a window without and with [WholeScreen].
 */
@RunWith(AndroidJUnit4::class)
class WindowPhoneTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val ctx = ins.targetContext; private val dev = UiDevice.getInstance(ins)
    private val dir = File(ctx.filesDir, "glam-check").apply { mkdirs() }
    private fun say(s: String) { Log.i("GLAMCHECK", s) }
    private fun shot(n: String) { Thread.sleep(900); dev.takeScreenshot(File(dir, "win_$n.png")) }
    private fun show(page: @Composable () -> Unit) { PageHostActivity.page = page; ctx.startActivity(Intent(ctx, PageHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); Thread.sleep(2500) }

    /** where the clock ends and the buttons of the phone begin (screen pixels) */
    private fun free(): Pair<Int, Int> {
        var r = 0 to 0; val a = PageHostActivity.now!!
        ins.runOnMainSync {
            val v = a.window.decorView; val i = ViewCompat.getRootWindowInsets(v)!!.getInsets(WindowInsetsCompat.Type.systemBars())
            val h = if (Build.VERSION.SDK_INT >= 30) a.windowManager.maximumWindowMetrics.bounds.height() else { val p = android.graphics.Point(); @Suppress("DEPRECATION") a.windowManager.defaultDisplay.getRealSize(p); p.y }
            r = i.top to h - i.bottom
        }
        return r
    }
    private fun bounds(text: String): android.graphics.Rect? = (dev.wait(Until.findObject(By.text(text)), 8000) ?: dev.findObject(By.desc(text)))?.visibleBounds

    @Test fun cameraPageIsBetweenTheBars() {
        for (p in listOf("CAMERA", "RECORD_AUDIO")) ins.uiAutomation.executeShellCommand("pm grant ${ctx.packageName} android.permission.$p").close()
        for (fixed in listOf(false, true)) {
            show { Dialog({ }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { if (fixed) WholeScreen(); com.clipverse.app.feature.upload.CameraScreen({}, {}, {}, onPhoto = { _, _ -> }) } }
            Thread.sleep(2500); val (top, bottom) = free(); val low = bounds("Tap to record"); val x = bounds("Close"); shot("camera_${Build.VERSION.SDK_INT}_$fixed")
            say("camera page, whole screen $fixed: free from $top to $bottom, Tap to record at $low, Close at $x")
            if (fixed) { assertNotNull("Tap to record can be seen", low); assertTrue("above the buttons of the phone: $low, $bottom", low!!.bottom <= bottom + 2); assertTrue("not high above them: $low, $bottom", low.bottom > bottom - 160 * ctx.resources.displayMetrics.density) }
            // the page before is closed only now and then: it must not take the camera away from this one
            val t = System.currentTimeMillis(); while (com.clipverse.app.feature.upload.CameraInfo.seen < 5 && System.currentTimeMillis() - t < 15_000) Thread.sleep(200)
            Thread.sleep(1500); com.clipverse.app.feature.upload.CameraInfo.seen = 0; Thread.sleep(1200); say("pictures of the camera in 1.2 s: ${com.clipverse.app.feature.upload.CameraInfo.seen}"); shot("camera_${Build.VERSION.SDK_INT}_${fixed}_later")
            assertTrue("the camera works", com.clipverse.app.feature.upload.CameraInfo.seen > 5); dev.pressBack(); Thread.sleep(500)
        }
    }

    @Test fun otherPagesAreBetweenTheBars() {
        ins.uiAutomation.executeShellCommand("pm grant ${ctx.packageName} android.permission.READ_MEDIA_VIDEO").close(); ins.uiAutomation.executeShellCommand("pm grant ${ctx.packageName} android.permission.READ_MEDIA_IMAGES").close()
        show { com.clipverse.app.feature.sounds.SoundSheet({ _, _ -> }, {}) }; var f = free(); val c = bounds("Close"); shot("sounds_${Build.VERSION.SDK_INT}"); say("sounds: free ${f.first} to ${f.second}, Close at $c"); assertTrue("$c", c!!.top >= f.first - 2)
        show { Dialog({ }, DialogProperties(usePlatformDefaultWidth = false)) { WholeScreen(); com.clipverse.app.feature.pro.PaywallScreen {} } }; shot("paywall_${Build.VERSION.SDK_INT}")
        show { com.clipverse.app.feature.proeditor.MediaPickerSheet(onPicked = {}, onDismiss = {}, onSystemPicker = {}) }; f = free(); val v = bounds("Videos") ?: bounds("Photos"); shot("gallery_${Build.VERSION.SDK_INT}"); say("gallery: free ${f.first} to ${f.second}, Videos at $v")
        if (v != null) assertTrue("$v", v.top >= f.first - 2)
    }
}
