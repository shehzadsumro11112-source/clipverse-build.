package com.clipverse.app.feature.play

import com.clipverse.app.core.push.InstallNote
import com.clipverse.app.core.push.PendingOpen
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Links between friends, and what is kept on the phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LinksTest {
    private fun open(host: String, vararg p: String) { PendingOpen.catchCode.value = null; PendingOpen.roofCode.value = null; PendingOpen.shadow.value = false; PendingOpen.videoId.value = null; PendingOpen.fromLink(host, p.toList()) }

    @Test fun linksOpenTheRightPage() {
        open("v.clipverse.click", "c", "aB3xY7k2"); assertEquals("aB3xY7k2", PendingOpen.catchCode.value); assertNull(PendingOpen.videoId.value)
        open("v.clipverse.click", "r", "Zz99kk22"); assertEquals("Zz99kk22", PendingOpen.roofCode.value); assertNull(PendingOpen.catchCode.value)
        open("v.clipverse.click", "c", "<script>"); assertEquals("", PendingOpen.catchCode.value); open("v.clipverse.click", "shadow"); assertTrue(PendingOpen.shadow.value)
        open("evil.example", "c", "aB3xY7k2"); assertNull(PendingOpen.catchCode.value); open("v.clipverse.click", "s", "abcdef12"); assertEquals("abcdef12", PendingOpen.videoId.value)
    }
    @Test fun theAppAcceptsAllOurLinks() {
        val app = RuntimeEnvironment.getApplication()
        for (u in listOf("c", "c/aB3xY7k2", "r", "r/Zz99kk22", "shadow", "w", "w/neon", "s/abcdef12", "u/abc/name")) {
            val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://v.clipverse.click/$u")).addCategory(android.content.Intent.CATEGORY_BROWSABLE).setPackage(app.packageName)
            assertTrue(u, app.packageManager.queryIntentActivities(i, 0).any { it.activityInfo.name.endsWith(".MainActivity") })
        }
    }
    @Test fun theNoteOfGooglePlay() {
        assertEquals("aB3xY7k2" to null, InstallNote.codes("utm_source=catch&utm_medium=link&utm_campaign=c&cv_c=aB3xY7k2")); assertEquals(null to "Zz99kk22", InstallNote.codes("utm_source=roof&cv_r=Zz99kk22"))
        assertEquals(null to null, InstallNote.codes("utm_source=google-play&utm_medium=organic")); assertEquals(null to null, InstallNote.codes(null)); assertEquals(null to null, InstallNote.codes("cv_c=../../x"))
    }
    @Test fun theAnswerOfTheServer() {
        val n = TogetherApi.node(JSONObject("""{"code":"k2k2k2k2","thing":"rose","ended":false,"path":[{"code":"a1a1a1a1","name":"Shehzad","city":"Karachi","way":"right","y":0.4,"turn":0.2,"ms":5200,"url":"https://v.clipverse.click/together/clip/c1.mp4"},{"code":"k2k2k2k2","name":"Ali","city":"","way":null,"y":0.45,"turn":0,"ms":4000,"url":"https://v.clipverse.click/together/clip/c2.mp4"}],"kids":[{"code":"m3m3m3m3","name":"Sara","city":"Lahore","ended":true,"at":5}]}"""))
        assertEquals(Thing.ROSE, n.thing); assertEquals(Way.RIGHT, n.path[0].leave!!.way); assertEquals(.4f, n.path[0].leave!!.y, .001f); assertNull("Ali kept it", n.path[1].leave); assertEquals("Sara", n.kids[0].name)
        val r = TogetherApi.roof(JSONObject("""{"code":"r1r1r1r1","room":"living","title":"Family Time","host":"Ammi","guests":[{"id":"x1","name":"Ammi","place":"Karachi","info":{"face":[360,480,150,195],"parts":[0,3000,7000,9800],"light":[0.6,0.5,0.4],"child":false},"url":"u"}]}""")); assertEquals("living", r.room); assertEquals(4000L, GuestInfo.of(r.guests[0].info)!!.say)
    }
    @Test fun chainsAreKept() {
        val dir = File(RuntimeEnvironment.getApplication().filesDir, "t${System.nanoTime()}"); val b = CatchBox(dir); b.clip("a.mp4").writeText("x"); b.clip("b.mp4").writeText("x"); b.clip("old.mp4").apply { writeText("x"); setLastModified(System.currentTimeMillis() - 7200_000) }
        val c = Chain("c1", Thing.CHAI, listOf(Clip("a.mp4", "Shehzad", "Karachi", Leave(Way.UP, .3f, .5f), 5000, "k1", "key"), Clip("b.mp4", "Ali", "karachi ", null, 3000)), 7L, listOf(NodeKid("z9", "Sara", "", false, 1L)))
        b.save(listOf(c)); val r = b.load().single(); assertEquals(Thing.CHAI, r.thing); assertEquals(Way.UP, r.clips[0].leave!!.way); assertNull(r.clips[1].leave); assertEquals(false, r.open); assertEquals("key", r.clips[0].key); assertEquals("Sara", r.kids[0].name); assertEquals(1, r.cities.size); assertEquals(2, r.people); assertEquals("a file nobody needs is gone", false, b.clip("old.mp4").exists())
    }
}
