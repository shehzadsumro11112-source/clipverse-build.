package com.clipverse.app.feature.join

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.clipverse.app.core.util.TestPhone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Calendar
import java.util.TimeZone

/** The rules of joining: how often people are asked, how long the gift lasts, who is new, which phones are not people. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class JoinTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private val day = 86_400_000L

    @Test fun invitationComesSeldom() {
        val t0 = 1_800_000_000_000L
        assertTrue("the first time", JoinInvite.take(ctx, t0)); assertFalse("not twice on one day", JoinInvite.take(ctx, t0 + 5 * 3600_000L))
        for (i in 1..4) assertTrue("day $i", JoinInvite.take(ctx, t0 + i * day)); for (i in 5..40) assertFalse("five times are enough (day $i)", JoinInvite.take(ctx, t0 + i * day))
        assertTrue("a clock that was set back does not lock it", JoinInvite.due(1000L, t0, 1))
    }

    /** Older versions promised seven days without ads: who got the promise keeps it, new members see ads from the start. */
    @Test fun onlyAnOldPromiseIsKept() {
        val t0 = 1_800_000_000_000L; val before = Gift.madeAt; val old = Gift.promised; val p = ctx.getSharedPreferences("cv_join", android.content.Context.MODE_PRIVATE)
        try {
            Gift.madeAt = { t0 }; p.edit().remove("promised").apply()
            Gift.begin(ctx, ""); assertEquals("a new phone", "", p.getString("promised", null)); assertFalse("a new member", Gift.adFree(t0 + 60_000)); assertEquals(0L, Gift.until())
            Gift.begin(ctx, "later"); assertEquals("asked only once, at the first start", "", p.getString("promised", null))
            p.edit().remove("promised").apply(); Gift.begin(ctx, "old"); assertEquals("logged in when the update came", "old", p.getString("promised", null))
            Gift.promised = { true }
            Gift.madeAt = { 0L }; assertFalse("no account, no gift", Gift.adFree(t0))
            Gift.madeAt = { t0 }; assertTrue(Gift.adFree(t0 + 60_000)); assertTrue("the last hour", Gift.adFree(t0 + 7 * day - 3600_000)); assertFalse("then ads again", Gift.adFree(t0 + 7 * day)); assertEquals(t0 + 7 * day, Gift.until())
        } finally { Gift.madeAt = before; Gift.promised = old }
        assertTrue("made a moment ago", Gift.isNew(t0, t0 + 900)); assertFalse("an old account logs in again", Gift.isNew(t0 - 30 * day, t0)); assertFalse("no date", Gift.isNew(0, 0))
    }

    @Test fun testPhonesAreNotPeople() {
        for (m in listOf("sdk_gphone64_x86_64", "Android SDK built for x86_64", "sdk_gphone_x86", "Android SDK built for x86")) assertTrue(m, TestPhone.looksLikeOne(m, "sdk_phone", "ranchu", "google/sdk_gphone64_x86_64/emu64x:14/UE1A/1:userdebug/dev-keys"))
        for ((m, p, h) in listOf(Triple("TECNO BE7", "BE7-GL", "mt6761"), Triple("Infinix X693", "X693-GL", "mt6769"), Triple("CPH2035", "CPH2035", "mt6765"), Triple("SM-S918U", "dm3qsqw", "qcom"), Triple("Pixel 8", "shiba", "shiba"), Triple("moto g power 5G", "devonn_g", "mt6833"))) assertFalse(m, TestPhone.looksLikeOne(m, p, h, "brand/$p/x:14/UP1A.231005.007/1:user/release-keys"))
    }

    @Test fun everyReasonHasItsWords() {
        for (w in JoinWhy.values()) for (n in listOf("Hina", "")) { val a = JoinAsk(w, n); assertTrue(a.title.isNotBlank() && a.text.length in 20..160); assertFalse("no empty name: ${a.title} ${a.text}", a.title.contains("  ") || a.title.contains(" ?") || a.text.contains(" .")) }
        assertEquals("Follow Hina?", JoinAsk(JoinWhy.FOLLOW, "Hina").title); assertEquals("Follow this creator?", JoinAsk(JoinWhy.FOLLOW).title)
        val all = (JoinWhy.values().map { JoinAsk(it, "Hina") }.map { it.title + " " + it.text } + PLAIN_WORDS.map { it.first + " " + it.second }).joinToString(" "); assertTrue("only English letters", all.all { it.code < 0x600 || it.code > 0x6FF })
    }

    @Test fun cardIsDrawn() {
        val out = System.getenv("SHOTS_OUT")?.let { File(it).apply { mkdirs() } }
        val dec = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { set(2026, 11, 26, 12, 0, 0) }.timeInMillis
        val face = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).also { val c = Canvas(it); c.drawColor(Color.rgb(90, 160, 200)); c.drawCircle(150f, 90f, 50f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(240, 200, 160) }); c.drawOval(70f, 140f, 230f, 300f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(40, 60, 120) }) }
        val all = listOf(Triple("Emily Carter", Member(34, dec), face), Triple("Muhammad Abdur Rehman Siddiqui-Khan", Member(1000, dec), null), Triple("", Member(8, 0L), null), Triple("Ali 🔥", Member(12345, dec), null))
        for ((i, x) in all.withIndex()) {
            val b = MemberCard.draw(ctx, x.first, x.second, x.third); assertEquals(MemberCard.W, b.width); assertEquals(MemberCard.H, b.height); assertTrue("the background is there", Color.alpha(b.getPixel(600, 380)) == 255)
            out?.let { b.compress(Bitmap.CompressFormat.PNG, 100, File(it, "card_$i.png").outputStream()); if (i != 2) MemberCard.poster(ctx, b, x.second).compress(Bitmap.CompressFormat.PNG, 100, File(it, "poster_$i.png").outputStream()) }
        }
        out?.let { MemberCard.draw(ctx, "Your name", null).compress(Bitmap.CompressFormat.PNG, 100, File(it, "card_guest.png").outputStream()) }
    }
}
