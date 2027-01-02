package com.clipverse.app.feature.proeditor

import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.clipverse.app.core.theme.ClipVerseTheme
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

/** Pictures of "Movie" and "My effects" (UI_TEST=1, SHOTS_OUT = folder). */
@RunWith(RobolectricTestRunner::class)
class MoviePagesTest {
    private fun clip(id: Long, ms: Long) = Clip(id, Uri.parse("file:///x/$id.mp4"), ms, 0L, ms, 1920, 1080)
    private fun page(name: String, size: String, ui: @Composable () -> Unit) {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
        RuntimeEnvironment.setQualifiers("+$size")
        val a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        a.setContent { ClipVerseTheme { CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Color.White) {
            Column(Modifier.fillMaxSize().background(Color(0xFF1B1B27)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { ui() } } } }
        val end = System.currentTimeMillis() + 2500; while (System.currentTimeMillis() < end) { Snapshot.sendApplyNotifications(); ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS); Thread.sleep(4) }
        val v = a.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(a.window, b, {}, Handler(Looper.getMainLooper())); ShadowLooper.idleMainLooper()
        System.getenv("SHOTS_OUT")?.let { File(it, "$name.png").outputStream().use { o -> b.compress(Bitmap.CompressFormat.PNG, 90, o) } }
        println("SHOT $name ${v.width}x${v.height}")
    }

    @Test fun pages() {
        assumeTrue(System.getenv("UI_TEST") != null)
        val ctx = RuntimeEnvironment.getApplication()
        val s = Movie.wear(EditorState(clips = listOf(clip(1, 60_000), clip(2, 40_000)), audio = AudioItem(7, Uri.parse("file:///m.mp3"), "Sad piano with a long name", 90_000, volume = 0.6f),
            voice = AudioItem(8, Uri.parse("file:///v.m4a"), "Voice", 20_000), overlays = listOf(OverlayClip(9, Uri.parse("file:///o.mp4"), 5000, 0, 5000, 1920, 1080)), duck = 0.65f, bars = 2.39f), Movie.looks[0])
        page("movie", "w400dp-h880dp-port-320dpi") { MovieTools(s, false, { _, _ -> }) {} }
        page("movie_ur", "w880dp-h800dp-land-320dpi") { MovieTools(Movie.toBlack(EditorState(clips = s.clips), true), false, { _, _ -> }) {} }
        val dir = MyFx.dir(ctx)
        for ((n, c) in listOf("picture__Film frame.png" to 0xFFCC5522.toInt(), "picture__Dust.png" to 0xFF556677.toInt())) File(dir, n).outputStream().use { o -> Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply { eraseColor(c) }.compress(Bitmap.CompressFormat.PNG, 90, o) }
        for (n in listOf("sound__Thunder.mp3", "lut__Teal film look.cube", "screen__Fire 01.mp4", "green__Dragon.mp4")) File(dir, n).writeText("x")
        page("fx_empty", "w400dp-h880dp-port-320dpi") { MyFxTools(emptyList(), 0, null, {}, {}, {}, {}) }
        page("fx", "w400dp-h880dp-port-320dpi") { MyFxTools(MyFx.list(ctx), null, File(dir, "lut__Teal film look.cube").path, {}, {}, {}, {}) }
    }
}
