package com.clipverse.app

import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.feature.proeditor.queryMedia
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The Videos tab must list ONLY videos and the Photos tab ONLY photos (two separate MediaStore queries). */
@RunWith(AndroidJUnit4::class)
class PickerQueryTest {
    @Test fun videos_and_photos_are_separate_lists() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        for (p in listOf("android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_IMAGES")) {
            runCatching { inst.uiAutomation.grantRuntimePermission(ctx.packageName, p) }
        }
        val r = ctx.contentResolver
        val v = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "cv_test_video.mp4"); put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/CvTest")
        }
        val vu = r.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v)!!
        r.openOutputStream(vu)!!.use { o -> inst.context.assets.open("test.mp4").use { it.copyTo(o) } }
        val i = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "cv_test_photo.png"); put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CvTest")
        }
        val iu = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, i)!!
        r.openOutputStream(iu)!!.use { o -> Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, o) }

        val videos = queryMedia(ctx, true)
        val photos = queryMedia(ctx, false)
        assertTrue("our video is in the Videos list", videos.any { it.uri == vu })
        assertTrue("our photo is in the Photos list", photos.any { it.uri == iu })
        assertTrue("Videos list has a photo in it", videos.none { it.uri.toString().contains("/images/") })
        assertTrue("Photos list has a video in it", photos.none { it.uri.toString().contains("/video/") })
        var d = 0L
        for (k in 0 until 50) { d = queryMedia(ctx, true).firstOrNull { it.uri == vu }?.durationMs ?: 0L; if (d > 0) break; Thread.sleep(200) }
        assertTrue("video duration is read (got $d ms)", d in 4000L..8000L)
        assertTrue("photos have no duration", photos.all { it.durationMs == 0L })
        r.delete(vu, null, null); r.delete(iu, null, null)
    }
}
