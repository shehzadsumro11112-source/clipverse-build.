package com.clipverse.app.studio

import android.app.Dialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

/** The editor screen itself: it opens, every clip menu item opens without a crash, sequences work. */
@RunWith(RobolectricTestRunner::class)
class EditorScreenTest {

    private fun open(): StudioActivity {
        val a = Robolectric.buildActivity(StudioActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        return a
    }

    private fun closeDialogs() {
        for (d in ShadowDialog.getShownDialogs()) if (d.isShowing) d.dismiss()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun editorOpens() {
        val a = open()
        assertTrue("no media in the bin", a.project.assets.isNotEmpty())
    }

    @Test
    fun everyClipMenuItemOpens() {
        val a = open()
        a.project.clips.clear()
        val v = a.project.assets.first { it.type == VIDEO }
        val clip = a.project.add(v, V1, 0f, 0f, 4f)
        a.timeline.selectedId = clip.id
        a.changed()
        // items that change the clip at once or need a camera / file picker are left out
        val skip = setOf(7, 18, 19, 24, 25, 26, 27, 28, 29, 31, 35, 37, 38)
        for (i in 0..39) {
            if (i in skip) continue
            a.timeline.selectedId = a.project.clips.firstOrNull()?.id ?: -1
            try {
                a.clipAction(i)
                ShadowLooper.idleMainLooper()
            } catch (e: Throwable) {
                throw AssertionError("Clip menu item $i crashed: $e", e)
            }
            closeDialogs()
        }
    }

    @Test
    fun sequenceTabAndNesting() {
        val a = open()
        a.project.clips.clear()
        val v = a.project.assets.first { it.type == VIDEO }
        val c1 = a.project.add(v, V1, 0f, 0f, 3f)
        a.timeline.selectedId = c1.id
        a.changed()
        a.sequenceMenu()
        ShadowLooper.idleMainLooper()
        val menu: Dialog? = ShadowDialog.getLatestDialog()
        assertNotNull("sequence menu did not open", menu)
        closeDialogs()
        val q = a.project.newSequence("B")
        a.openSequence(q.id)
        assertEquals(q.id, a.project.current)
        assertEquals(0, a.project.clips.size)
        a.openSequence(1)
        assertEquals(1, a.project.clips.size)
        // put B into sequence 1: refused while B is empty (a message), then allowed with a clip
        a.openSequence(q.id)
        a.project.add(v, V1, 0f, 0f, 2f)
        a.openSequence(1)
        val asset = a.project.ensureNestAsset(q.id)!!
        a.onDropAsset(asset.id, V1 - 1, 0f)
        assertTrue(a.project.clips.any { it.assetId == asset.id })
        // the open sequence cannot go into itself
        val own = a.project.ensureNestAsset(1)!!
        val before = a.project.clips.size
        a.onDropAsset(own.id, V1 - 1, 5f)
        assertEquals(before, a.project.clips.size)
        closeDialogs()
    }

    @Test
    fun toolsAndSettingsMenus() {
        val a = open()
        a.loudnessMeter()
        ShadowLooper.idleMainLooper()
        closeDialogs()
        a.addAdjustmentClip()
        ShadowLooper.idleMainLooper()
        closeDialogs()
        a.markerList()
        ShadowLooper.idleMainLooper()
        closeDialogs()
    }
}
