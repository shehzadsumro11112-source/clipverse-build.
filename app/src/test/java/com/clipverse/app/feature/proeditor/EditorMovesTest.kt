package com.clipverse.app.feature.proeditor

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the upright editor does with the project: carry a clip, clip <-> layer, sound edges, the playhead after a cut edge. */
@RunWith(RobolectricTestRunner::class)
class EditorMovesTest {
    private fun clip(id: Long, ms: Long, from: Long = 0L) = Clip(id, Uri.parse("file:///pretend/$id.mp4"), 12_000L, from, from + ms, 720, 1280)

    @Suppress("UNCHECKED_CAST")
    private fun vm(s: EditorState) = EditorViewModel(ApplicationProvider.getApplicationContext<Application>()).also { v ->
        (EditorViewModel::class.java.getDeclaredField("_state").apply { isAccessible = true }.get(v) as MutableStateFlow<EditorState>).value = s
    }

    @Test fun aCarriedClipTakesItsTransitionAlong() {
        val v = vm(EditorState(clips = normalizeOverlaps(listOf(clip(1, 3000).copy(transition = 2, transitionMs = 600), clip(2, 4000), clip(3, 5000)))))
        assertEquals("the cut after clip 1 overlaps by 0.6 s", 11_400L, v.state.value.totalMs)
        v.moveClip(1, 1)
        val s = v.state.value
        assertEquals(listOf(2L, 1L, 3L), s.clips.map { it.id }); assertEquals(1L, s.selectedClipId); assertEquals(11_400L, s.totalMs)
        assertEquals("clip 2 has its beginning back", 0L, s.clips[0].startMs); assertEquals(600L, s.clips[2].ovSrcMs)
        v.moveClip(1, 2); assertEquals("a transition after the last clip does nothing", 12_000L, v.state.value.totalMs)
        v.undo(); v.undo(); assertEquals(listOf(1L, 2L, 3L), v.state.value.clips.map { it.id })
        val same = v.state.value; v.moveClip(1, 0); v.moveClip(1, 9); v.moveClip(77, 1); assertTrue("nothing to do", v.state.value === same)
    }

    @Test fun aClipBecomesALayerAndComesBack() {
        val v = vm(EditorState(clips = listOf(clip(1, 3000), clip(2, 2000, from = 1000).copy(speed = 2f, volume = 0.5f), clip(3, 6000))))
        v.clipToLayer(2)
        val o = v.state.value.overlays.single()
        assertEquals(listOf(1L, 3L), v.state.value.clips.map { it.id }); assertEquals(3000L, o.timelineStartMs); assertEquals(1000L, o.startMs); assertEquals(3000L, o.endMs)
        assertEquals("twice as fast, still one second", 1000L, o.lengthMs); assertEquals(0.5f, o.volume, 0f); assertEquals(o.id, v.state.value.selectedOverlayId); assertNull(v.state.value.selectedClipId)
        v.layerToMain(o.id)
        val s = v.state.value
        assertTrue(s.overlays.isEmpty()); assertEquals(3, s.clips.size); assertEquals("between the other two again", 1000L, s.clips[1].timelineMs); assertEquals(1000L, s.clips[1].startMs); assertEquals(s.clips[1].id, s.selectedClipId)
        // the last clip stays on the main track
        val one = vm(EditorState(clips = listOf(clip(1, 3000)))); one.clipToLayer(1); assertEquals(1, one.state.value.clips.size); assertTrue(one.state.value.overlays.isEmpty())
        // a long last clip is as long as what is left under it
        val long = vm(EditorState(clips = listOf(clip(1, 2000), clip(2, 9000)))); long.clipToLayer(2); val l = long.state.value.overlays.single(); assertTrue("${l.timelineStartMs} ${l.lengthMs}", l.timelineEndMs <= 2000L && l.lengthMs >= 300L)
    }

    @Test fun soundEdges() {
        val a = AudioItem(20, Uri.parse("file:///pretend/song.mp3"), "song", 8000, startMs = 1000, inMs = 500)
        val v = vm(EditorState(clips = listOf(clip(1, 12_000)), audio = a, extraAudios = listOf(a.copy(id = 21, startMs = 0, inMs = 0))))
        v.resizeSound(0, 1500, 9000); v.state.value.audio!!.let { assertEquals(1500L, it.startMs); assertEquals(1000L, it.inMs); assertEquals(7500L, it.durationMs) }
        v.resizeSound(0, 1500, 5000); assertEquals(3500L, v.state.value.audio!!.durationMs)
        // back to the left: not before the start of the file (1.0 s of it lies before the bar)
        v.resizeSound(0, 0, 5000); v.state.value.audio!!.let { assertEquals(500L, it.startMs); assertEquals(0L, it.inMs); assertEquals(4500L, it.durationMs) }
        v.resizeSound(21, 0, 100); assertEquals("0.3 s at least", 300L, v.state.value.extraAudios[0].durationMs); assertEquals("the other track stays", 4500L, v.state.value.audio!!.durationMs)
    }

    @Test fun thePlayheadStaysOnItsPicture() {
        // clip from 3 s to 8 s; playhead before / inside / behind
        assertEquals(1000L, playheadAfter(1000, 3000, 5000, 4000, left = true)); assertEquals(4000L, playheadAfter(5000, 3000, 5000, 4000, left = true)); assertEquals(3000L, playheadAfter(3400, 3000, 5000, 4000, left = true))
        assertEquals(8000L, playheadAfter(9000, 3000, 5000, 4000, left = true)); assertEquals(5000L, playheadAfter(5000, 3000, 5000, 4000, left = false)); assertEquals(6999L, playheadAfter(7800, 3000, 5000, 4000, left = false)); assertEquals(8000L, playheadAfter(9000, 3000, 5000, 4000, left = false))
        assertEquals("longer again", 6000L, playheadAfter(5000, 3000, 5000, 6000, left = true))
    }

    @Test fun everythingSilentAndBack() {
        val v = vm(EditorState(clips = listOf(clip(1, 3000), clip(2, 2000).copy(volume = 0.4f)))); v.muteAll(true); assertTrue(v.state.value.clips.all { it.volume == 0f }); v.muteAll(false); assertTrue(v.state.value.clips.all { it.volume == 1f }); v.undo(); v.undo(); assertEquals(0.4f, v.state.value.clips[1].volume, 0f)
    }

    /** the picture of a sound: 40 values a second, a loud place stays where it is, one bang does not make the rest flat */
    @Test fun theSoundIsDrawnWhereItIsLoud() {
        val hop = 12f                                                    // ms, like BeatDetector.loudness gives them
        val rms = FloatArray(1000) { i -> val t = i * hop; if (t in 6000f..6200f) 0.4f else if (i == 100) 0.95f else 0.05f }          // 12 seconds
        val p = SoundPicture.fromLoudness(rms, hop)!!
        assertEquals(480, p.size)
        assertEquals(1f, p[6100 * 40 / 1000], 0.001f)
        assertTrue("soft parts are low, but there: ${p[300]}", p[300] in 0.05f..0.45f)
        assertTrue(p.all { it in 0f..1f })
        assertEquals(null, SoundPicture.fromLoudness(FloatArray(0), hop))
        assertTrue("silence is no error", SoundPicture.fromLoudness(FloatArray(500), hop)!!.all { it == 0f })
    }
}
