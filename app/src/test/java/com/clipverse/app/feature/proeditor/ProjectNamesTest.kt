package com.clipverse.app.feature.proeditor

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The projects of the people must open after every update: the names in the file are the ones of the app on Google Play (5.4 to 5.10), whatever R8 does later. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ProjectNamesTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var video: File
    private lateinit var layer: File

    @Before fun files() {
        File(ctx.filesDir, "projects").deleteRecursively()
        video = File(ctx.filesDir, "main.mp4").apply { writeText("x") }; layer = File(ctx.filesDir, "layer.mp4").apply { writeText("x") }
    }

    private fun state() = EditorState(
        clips = listOf(Clip(1L, Uri.fromFile(video), 14_000L, 0L, 14_000L, 720, 1624)),
        overlays = listOf(OverlayClip(2L, Uri.fromFile(layer), 9_000L, 0L, 9_000L, 1080, 1920, timelineStartMs = 500L)),
        texts = listOf(TextItem(id = 3L, text = "Hello", kind = TextKind.TEXT, startMs = 0L, endMs = 2_000L, y = .5f, sizeFrac = .08f, track = listOf(TrackPt(40L, .25f, -.5f))))
    )
    private fun json(id: String) = File(ctx.filesDir, "projects/$id/project.json")

    @Test fun theNamesInTheFileAreThoseOfTheAppOnPlay() {
        ProjectStore.save(ctx, "p1", video.path, state())
        val o = com.google.gson.JsonParser.parseString(json("p1").readText()).asJsonObject
        assertEquals(setOf("a", "b", "c", "d", "e", "f", "g", "h", "i"), o.keySet())
        assertEquals("p1", o["a"].asString); assertEquals(video.path, o["e"].asString); assertEquals(720, o["f"].asInt); assertEquals(14_000L, o["h"].asLong)
        val p = o["i"].asJsonObject["texts"].asJsonArray[0].asJsonObject["track"].asJsonArray[0].asJsonObject
        assertEquals(setOf("a", "b", "c"), p.keySet()); assertEquals(40L, p["a"].asLong)
    }

    @Test fun aProjectOfTheAppOnPlayOpens() {
        ProjectStore.save(ctx, "p2", video.path, state())
        val m = ProjectStore.meta(ctx, "p2"); assertNotNull(m); assertEquals(1, m!!.clipCount); assertEquals(14_000L, m.durationMs)
        val s = ProjectStore.load(ctx, "p2")!!
        assertEquals(1, s.overlays.size); assertEquals(500L, s.overlays[0].timelineStartMs); assertEquals(TrackPt(40L, .25f, -.5f), s.texts[0].trackPts[0])
    }

    /** What 5.10.0 from Google Play really wrote (29 December 2026, on a test phone, with two test pictures); only the places of the two films are other ones here. */
    @Test fun aRealProjectOfTheAppOnPlayOpens() {
        val text = javaClass.getResource("/projects/play-5.10.0.json")!!.readText()
            .replace(Regex("/data/user/0/com.clipverse.app/files/editor/[^\"]*mp4"), video.path).replace(Regex("content://[^\"]*"), Uri.fromFile(layer).toString())
        val id = "p1798557941009"; json(id).apply { parentFile!!.mkdirs(); writeText(text) }
        val m = ProjectStore.meta(ctx, id); assertNotNull(m); assertEquals("1229-01", m!!.name); assertEquals(video.path, m.sourcePath); assertEquals(14_021L, m.durationMs)
        val s = ProjectStore.load(ctx, id)!!
        assertEquals("9:16", s.crop); assertEquals(1, s.clips.size); assertEquals(14_021L, s.clips[0].endMs)
        assertEquals(1, s.overlays.size); assertEquals(1080, s.overlays[0].width); assertEquals(9_021L, s.overlays[0].endMs)
    }

    @Test fun aProjectOfATestCopyOpensToo() {
        ProjectStore.save(ctx, "p3", video.path, state())
        val long = mapOf("a" to "id", "b" to "name", "c" to "created", "d" to "saved", "e" to "sourcePath", "f" to "width", "g" to "height", "h" to "durationMs", "i" to "state")
        val o = com.google.gson.JsonParser.parseString(json("p3").readText()).asJsonObject
        val old = com.google.gson.JsonObject(); o.entrySet().forEach { (k, v) -> old.add(long.getValue(k), v) }
        val p = old["state"].asJsonObject["texts"].asJsonArray[0].asJsonObject["track"].asJsonArray[0].asJsonObject
        listOf("a" to "tMs", "b" to "dx", "c" to "dy").forEach { (n, l) -> p.add(l, p.remove(n)) }
        json("p3").writeText(old.toString())
        val m = ProjectStore.meta(ctx, "p3"); assertNotNull(m); assertEquals(video.path, m!!.sourcePath)
        val s = ProjectStore.load(ctx, "p3")!!; assertEquals(1, s.overlays.size); assertEquals(.25f, s.texts[0].trackPts[0].dx, 0f)
    }

    @Test fun aBackupComesBackAsANewProject() {
        ProjectStore.save(ctx, "p4", video.path, state())
        val zip = ProjectStore.exportBackup(ctx, "p4"); assertNotNull(zip)
        val id = ProjectStore.importBackup(ctx, Uri.fromFile(zip!!)); assertNotNull(id); assertTrue(id != "p4")
        val m = ProjectStore.meta(ctx, id!!); assertNotNull(m); assertEquals(id, m!!.id)
        assertTrue(m.sourcePath, File(m.sourcePath).exists() && m.sourcePath.contains("imported"))
        assertEquals(1, ProjectStore.load(ctx, id)!!.overlays.size)
    }
}
