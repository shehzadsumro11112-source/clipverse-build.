package com.clipverse.app.feature.play

import android.app.Application
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.clipverse.app.core.theme.ClipVerseTheme
import com.clipverse.app.core.theme.CvColors
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/** Pictures of the pages of Catch It and One Roof on a normal and on a small phone. Only with UI_TEST=1 and one test per run; SHOTS_OUT = a folder for pictures. */
@RunWith(RobolectricTestRunner::class)
class PlayPagesTest {
    private val out = System.getenv("SHOTS_OUT")?.let { File(it).apply { mkdirs() } }
    @org.junit.Before fun alone() = assumeTrue(System.getenv("UI_TEST") != null && out != null)
    private fun live(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { Snapshot.sendApplyNotifications(); ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS); Thread.sleep(12) } }
    private fun open(size: String, content: @Composable () -> Unit): ComponentActivity {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware"); ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16)); RuntimeEnvironment.setQualifiers("+$size")
        val a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get(); a.setContent { ClipVerseTheme { content() } }; live(2500); return a
    }
    private fun shot(name: String, w: Window) { val v = w.decorView; if (v.width == 0) return; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); PixelCopy.request(w, b, {}, Handler(Looper.getMainLooper())); ShadowLooper.idleMainLooper(); File(out ?: return, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }; println("SHOT $name ${v.width}x${v.height}") }
    private val app get() = RuntimeEnvironment.getApplication() as Application
    private val size = System.getenv("PLAY_SIZE") ?: "w393dp-h852dp-420dpi"; private val tag = System.getenv("PLAY_TAG") ?: "n"

    @Test fun doors() { val a = open(size) { Column(Modifier.fillMaxSize().background(CvColors.Background).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { CatchBanner(); RoofBanner(); ShadowBanner(); PlayCards() } }; shot("doors_$tag", a.window) }
    @Test fun shadowCard() { val a = open("w600dp-h640dp-320dpi") { androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFFE08A3C))) { DancingShadow(Modifier.fillMaxSize()) } }; shot("shadow_$tag", a.window) }
    @Test fun catchHome() { val vm = CatchViewModel(app); vm.name("Shehzad"); vm.city("Karachi"); val a = open(size) { CatchScreen(null, {}, {}, vm) }; shot("catch_$tag", a.window) }
    @Test fun roofHome() { val vm = RoofViewModel(app); vm.name("Shehzad"); vm.place("Karachi"); val a = open(size) { RoofScreen(null, {}, {}, vm) }; shot("roof_$tag", a.window) }
    @Test fun roofHouse() {
        val vm = RoofViewModel(app); vm.name("Shehzad"); vm.place("Karachi"); vm.open()
        for ((i, n) in listOf("lady", "man", "lady").withIndex()) {
            assumeTrue(GlTest.photos != null); val f = File(GlTest.photos, "${n}_face.txt").readText().trim().split(' ').map { it.toFloat() }; val m = GlTest.load(File(GlTest.photos, "${n}_mask.png")).let { Bitmap.createScaledBitmap(it, 360, 640, true) }; val c = GlTest.load(File(GlTest.photos, "$n.png")).let { Bitmap.createScaledBitmap(it, 360, 640, true) }
            val px = IntArray(360 * 640) { k -> ((m.getPixel(k % 360, k / 360) and 255) shl 24) or (c.getPixel(k % 360, k / 360) and 0xFFFFFF) }; if (i > 0) { vm.sit(true); vm.otherName = listOf("", "Abbu", "Ammi")[i]; vm.otherPlace = listOf("", "Lahore", "Dubai")[i] }
            val file = vm.newFile().also { it.writeBytes(ByteArray(10)) }; Thread.sleep(5); vm.taken(file, GuestInfo(FaceBox(f[0], f[1], f[2], f[3]), longArrayOf(0, 3000, 6000, 9000)), Bitmap.createBitmap(px, 360, 640, Bitmap.Config.ARGB_8888))
        }
        val a = open(size) { RoofScreen(null, {}, {}, vm) }; shot("house_$tag", a.window)
    }
}
