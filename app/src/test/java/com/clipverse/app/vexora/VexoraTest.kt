package com.clipverse.app.vexora

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** VEXORA as its own app, and how it hands videos to ClipVerse (and ClipVerse opens VEXORA). */
@RunWith(RobolectricTestRunner::class)
class VexoraTest {
    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun install(pkg: String) {
        val pm = shadowOf(app.packageManager)
        val info = PackageInfo().apply { packageName = pkg; applicationInfo = ApplicationInfo().apply { packageName = pkg } }
        pm.installPackage(info)
        val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
        val act = ActivityInfo().apply { packageName = pkg; name = "$pkg.Main"; applicationInfo = info.applicationInfo }
        pm.addActivityIfNotPresent(ComponentName(pkg, "$pkg.Main"))
        pm.addIntentFilterForActivity(ComponentName(pkg, "$pkg.Main"),
            android.content.IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        shadowOf(app.packageManager).addResolveInfoForIntent(launch, android.content.pm.ResolveInfo().apply { activityInfo = act })
    }

    @Test
    fun homeScreenOpens() {
        // the real app starts Firebase by itself (FirebaseInitProvider); Robolectric does not
        if (com.google.firebase.FirebaseApp.getApps(app).isEmpty()) com.google.firebase.FirebaseApp.initializeApp(app,
            com.google.firebase.FirebaseOptions.Builder().setApplicationId("1:1:android:1").setApiKey("AIzaTest000000000000000000000000000000").setProjectId("test").build())
        val a = Robolectric.buildActivity(VexoraHomeActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        assertFalse(a.isFinishing)
    }

    @Test
    fun postWithoutClipVerseOpensItsStorePage() {
        // "Post to ClipVerse" exists only in the VEXORA app
        org.junit.Assume.assumeTrue(com.clipverse.app.BuildConfig.IS_VEXORA)
        val f = File(app.filesDir, "studio/post/post_1.mp4").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(10)) }
        val ok = VexoraLink.postToClipVerse(app, f)
        assertFalse(ok)
        val next = shadowOf(app).nextStartedActivity
        assertNotNull(next)
        assertTrue(next.data.toString(), next.data.toString().contains("id=com.clipverse.app"))
    }

    @Test
    fun postHandsTheVideoToClipVerse() {
        // "Post to ClipVerse" exists only in the VEXORA app
        org.junit.Assume.assumeTrue(com.clipverse.app.BuildConfig.IS_VEXORA)
        install("com.clipverse.app")
        val f = File(app.filesDir, "studio/post/post_2.mp4").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(10)) }
        val ok = VexoraLink.postToClipVerse(app, f)
        assertTrue(ok)
        val next = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_SEND, next.action)
        assertEquals("com.clipverse.app", next.`package`)
        assertEquals("video/mp4", next.type)
        assertTrue((next.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        @Suppress("DEPRECATION") val u = next.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        assertNotNull(u)
        assertEquals("content", u!!.scheme)
        assertTrue(u.toString().endsWith("post_2.mp4"))
        // and ClipVerse reads it back from that intent
        SharedVideo.uri.value = null
        SharedVideo.fromIntent(next)
        assertEquals(u, SharedVideo.uri.value)
    }

    @Test
    fun clipVerseIgnoresOtherIntents() {
        SharedVideo.uri.value = null
        SharedVideo.fromIntent(Intent(Intent.ACTION_VIEW))
        SharedVideo.fromIntent(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, Uri.parse("content://x/y.png")))
        assertNull(SharedVideo.uri.value)
    }

    @Test
    fun clipVerseButtonOpensVexoraOrItsStorePage() {
        // (in the VEXORA test build the test app itself is com.vexora.studio.test, so VEXORA counts as installed)
        if (!app.packageName.startsWith("com.vexora")) {
            VexoraLink.openVexora(app)
            val store = shadowOf(app).nextStartedActivity
            assertTrue(store.data.toString().contains("id=com.vexora.studio"))
        }
        install("com.vexora.studio")
        VexoraLink.openVexora(app)
        val open = shadowOf(app).nextStartedActivity
        assertTrue((open.`package` ?: open.component?.packageName ?: "").startsWith("com.vexora.studio"))
    }
}
