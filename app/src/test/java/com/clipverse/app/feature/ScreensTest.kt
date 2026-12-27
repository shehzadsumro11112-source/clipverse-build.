package com.clipverse.app.feature

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.clipverse.app.core.safe.SafeMode
import com.clipverse.app.core.theme.ClipVerseTheme
import com.clipverse.app.data.model.Audience
import com.clipverse.app.data.model.CommentRule
import com.clipverse.app.data.model.SafePrefs
import com.clipverse.app.feature.safe.AudienceBadge
import com.clipverse.app.feature.safe.PostPrivacy
import com.clipverse.app.feature.safe.SafeModeScreen
import com.clipverse.app.feature.safe.SafetyChooser
import com.clipverse.app.feature.style.StyleKind
import com.clipverse.app.feature.style.StyleSamples
import com.clipverse.app.feature.style.StyleScreen
import com.clipverse.app.feature.style.StyleViewModel
import com.clipverse.app.feature.wish.WishDesigns
import com.clipverse.app.feature.wish.WishScreen
import com.clipverse.app.feature.wish.WishViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/** SHOTS_OUT = a folder: pictures of the new pages, drawn on the computer, to look at them without a phone. */
@RunWith(RobolectricTestRunner::class)
class ScreensTest {
    private val out = System.getenv("SHOTS_OUT")?.let { File(it).apply { mkdirs() } }

    private fun shot(name: String, size: String = "w393dp-h852dp-420dpi", waitMs: Long = 2500, content: @Composable () -> Unit) {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        // pages with a running video: pictures only come when the clock goes on (otherwise the test never ends)
        org.robolectric.shadows.ShadowChoreographer.setPaused(true); org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
        RuntimeEnvironment.setQualifiers("+$size")
        val c = Robolectric.buildActivity(ComponentActivity::class.java).setup(); val a = c.get()
        a.setContent { ClipVerseTheme { content() } }
        // drawing jobs run on other threads: give them real time and let the page's clock run
        val end = System.currentTimeMillis() + waitMs; while (System.currentTimeMillis() < end) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); ShadowLooper.idleMainLooper(32, TimeUnit.MILLISECONDS); Thread.sleep(12) }
        val v = a.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); var code = -1
        PixelCopy.request(a.window, b, { code = it }, Handler(Looper.getMainLooper())); ShadowLooper.idleMainLooper()
        println("SHOT $name ${v.width}x${v.height} code $code"); File(out!!, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
        c.pause().stop().destroy()
    }

    @Test fun createCards() {
        assumeTrue(out != null)
        shot("create_all", "w393dp-h1000dp-420dpi", 6500) { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { for (i in 0..5) { val st = rememberLazyListState(i); CreateRowAt(st) } } }
        shot("create_small", "w330dp-h1000dp-320dpi", 6500) { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { for (i in 0..5) { val st = rememberLazyListState(i); CreateRowAt(st) } } }
    }
    /** the parts of the camera page over a picture, Photo filters and Photo effects. SHOTS_FACE = a picture and its points (name.png, name.txt) */
    @Test @org.robolectric.annotation.Config(shadows = [com.clipverse.app.feature.glam.RealGl.Gles::class, com.clipverse.app.feature.glam.RealGl.Utils::class, com.clipverse.app.feature.glam.RealGl.Egl::class])
    fun filterPages() {
        assumeTrue(out != null); val app = ApplicationProvider.getApplicationContext<Application>()
        val face = System.getenv("SHOTS_FACE")?.let { android.graphics.BitmapFactory.decodeFile("$it.png", android.graphics.BitmapFactory.Options().apply { inScaled = false }) } ?: com.clipverse.app.feature.photofx.PhotoFxSamples.get(app)[0].bitmap
        for ((n, id) in listOf("a" to "none", "b" to "lavender", "c" to "gl")) shot("filters_camera_$n", if (n == "c") "w360dp-h640dp-320dpi" else "w393dp-h852dp-420dpi", 4500) {
            var f by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(if (id == "gl") "glasses" else id) }; val thumbs = androidx.compose.runtime.remember { com.clipverse.app.feature.glam.FilterThumbs() }
            androidx.compose.runtime.LaunchedEffect(Unit) { thumbs.update(app, face) }
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                androidx.compose.foundation.Image(face.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                com.clipverse.app.feature.glam.FilterName(f, Modifier.align(androidx.compose.ui.Alignment.Center))
                Column(Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(bottom = 40.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    com.clipverse.app.feature.glam.FilterGroups(f, { f = it }); com.clipverse.app.feature.glam.FilterWheel(f, { f = it }, thumbs, "Record", {})
                }
            }
        }
        val lab = com.clipverse.app.feature.photo.PhotoLabViewModel(app); com.clipverse.app.feature.photo.PhotoDoor.photo = face; com.clipverse.app.feature.photo.PhotoDoor.settings = com.clipverse.app.feature.glam.GlamSettings(filterId = "golden", smooth = .62f)
        shot("photolab", waitMs = 7000) { com.clipverse.app.feature.photo.PhotoLabScreen({}, {}, {}, lab) }
        println("SHOT photolab: faces ${lab.faces}, shown ${lab.shown?.width}, problem ${lab.problem}")
        shot("photolab_empty", waitMs = 5000) { com.clipverse.app.feature.photo.PhotoLabScreen({}, {}, {}, com.clipverse.app.feature.photo.PhotoLabViewModel(app)) }
        val fx = com.clipverse.app.feature.photofx.PhotoFxViewModel(app); shot("photofx_empty", waitMs = 7000) { com.clipverse.app.feature.photofx.PhotoFxScreen({}, {}, fx) }
        for (p in com.clipverse.app.feature.photofx.PhotoFxSamples.get(app)) fx.addBitmap(p.bitmap); fx.choose(com.clipverse.app.feature.photofx.PhotoFxKind.GARDEN); shot("photofx_small", "w360dp-h640dp-320dpi", 7000) { com.clipverse.app.feature.photofx.PhotoFxScreen({}, {}, fx) }
        shot("photo_cards", "w393dp-h260dp-420dpi", 4500) { Column(Modifier.padding(24.dp)) { com.clipverse.app.feature.home.PhotoCards() } }
    }

    /** the camera page itself (there is no camera here, so it stays black): nothing may lie on top of something else, on high and low screens */
    @Test fun cameraPage() {
        assumeTrue(out != null); val app = ApplicationProvider.getApplicationContext<Application>()
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.CAMERA, android.Manifest.permission.RECORD_AUDIO)
        for ((n, size) in listOf("high" to "w393dp-h852dp-420dpi", "cheap" to "w360dp-h780dp-320dpi", "older" to "w360dp-h650dp-320dpi", "low" to "w360dp-h592dp-320dpi", "narrow" to "w320dp-h568dp-320dpi"))
            shot("camera_$n", size, 3500) { com.clipverse.app.feature.upload.CameraScreen({}, {}, {}, onPhoto = { _, _ -> }) }
    }

    @Composable private fun CreateRowAt(st: LazyListState) = com.clipverse.app.feature.home.CreateRow({}, {}, {}, list = st)

    private fun photos(k: StyleKind): List<Uri> = StyleSamples.of(k).mapIndexed { i, p -> File.createTempFile("photo$i", ".jpg").also { f -> f.outputStream().use { p.bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) } }.let(Uri::fromFile) }
    private fun live(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS); Thread.sleep(10) } }

    @Test fun stylePages() {
        assumeTrue(out != null); val app = ApplicationProvider.getApplicationContext<Application>()
        shot("style_1_pick", waitMs = 6000) { StyleScreen(null, {}, {}, StyleViewModel(app)) }
        for (k in StyleKind.entries) {
            val vm = StyleViewModel(app); vm.choose(k)
            if (k == StyleKind.OUTFIT) shot("style_2_empty_$k", waitMs = 5000) { StyleScreen(null, {}, {}, vm) }
            vm.add(photos(k)); live(2500); if (k == StyleKind.RECIPE) { vm.setTitleText("Chicken Biryani"); vm.setTimeText("45 min"); vm.setServesText("4 people"); vm.setIngredientsText(StyleSamples.ingredients.joinToString("\n")); vm.photos.zip(StyleSamples.of(k)).forEach { (a, b) -> vm.write(a.id, b.text) } }; vm.setByText("@sara.designs")
            println("STYLE $k ${vm.photos.size} photos, problem ${vm.problem}")
            shot("style_3_$k", if (k == StyleKind.RECIPE) "w393dp-h1500dp-420dpi" else "w393dp-h1250dp-420dpi", 7000) { StyleScreen(null, {}, {}, vm) }
        }
        val vm = StyleViewModel(app); vm.choose(StyleKind.MEHNDI); vm.step = StyleViewModel.Step.MAKING; shot("style_4_making", waitMs = 4000) { StyleScreen(null, {}, {}, vm) }
        val small = StyleViewModel(app); small.choose(StyleKind.GLOW); small.add(photos(StyleKind.GLOW).take(1)); live(1500); shot("style_5_small", "w320dp-h570dp-320dpi", 5000) { StyleScreen(null, {}, {}, small) }
    }

    @Suppress("UNCHECKED_CAST") private fun safe(p: SafePrefs) { val f = SafeMode::class.java.getDeclaredField("_prefs").apply { isAccessible = true }; (f.get(SafeMode) as MutableStateFlow<SafePrefs>).value = p }
    @Test fun safePages() {
        assumeTrue(out != null)
        safe(SafePrefs()); shot("safe_1_off", "w393dp-h1300dp-420dpi", 1200) { SafeModeScreen("me", false, {}, {}, {}) }
        safe(SafePrefs(true, Audience.FOLLOWERS, CommentRule.FOLLOWERS, false, hideContact = true, words = listOf("moti", "kaali", "ugly dress"))); shot("safe_2_on", "w393dp-h1300dp-420dpi", 1200) { SafeModeScreen("me", true, {}, {}, {}) }
        safe(SafePrefs())
        shot("safe_3_post", "w393dp-h620dp-420dpi", 1200) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PostPrivacy(Audience.EVERYONE, {}, CommentRule.EVERYONE, {}, true, {}, true, {}); PostPrivacy(Audience.FOLLOWERS, {}, CommentRule.OFF, {}, true, {}, true, {}); PostPrivacy(Audience.ONLY_ME, {}, CommentRule.OFF, {}, true, {}, true, {})
            SafetyChooser(Audience.FOLLOWERS, {}, CommentRule.OFF, {}, true, {}, true, {}); AudienceBadge(Audience.FOLLOWERS); AudienceBadge(Audience.ONLY_ME) } }
    }

    @Test fun wishPages() {
        assumeTrue(out != null); val app = ApplicationProvider.getApplicationContext<Application>()
        for (id in listOf("henna", "twohearts", "littlestar", "formom")) { val vm = WishViewModel(app); vm.choose(WishDesigns.byId(id)!!); vm.step = WishViewModel.Step.EDIT; shot("wish_$id", "w393dp-h852dp-320dpi", 3500) { WishScreen(null, {}, {}, vm) } }
        val vm = WishViewModel(app); shot("wish_pick", "w393dp-h2600dp-320dpi", 6000) { WishScreen(null, {}, {}, vm) }
    }
}
