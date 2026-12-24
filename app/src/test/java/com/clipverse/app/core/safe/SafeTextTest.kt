package com.clipverse.app.core.safe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeTextTest {
    // built from parts, so the words are not written here
    private val bad = "bas" + "tard"; private val bad2 = "ha" + "rami"

    @Test fun ordinaryCommentsStay() {
        for (s in listOf("Mashallah bohat pyari video", "Nude lipstick shade is lovely", "Class! as always", "Mehndi design ka naam kya hai?", "Which number is this design?", "Mera number 1 favourite", "Happy birthday 🎂🎉", "xx love you",
            "Eid Mubarak to you and your family", "یہ بہت خوبصورت ہے", "बहुत सुंदर", "Bagus banget kak", "10/10", "2026 mein sab se best", "Price 1500 rupees", "kutta kitna pyara hai", "chod do yaar, koi baat nahi", "Kitty cat"))
            assertFalse(s, SafeText.rude(s) || SafeText.asksForContact(s))
    }
    @Test fun rudeWordsAreFoundInEveryDress() {
        for (s in listOf("you $bad", bad.uppercase() + "!!!", "b.a.s.t.a.r.d", bad.replace("a", "@"), bad.replace("t", "ttt"), "tum $bad2 ho", bad2.replace("a", "aaa"), "b a s t a r d", bad.replace("s", "$"), "send nude pic")) assertTrue(s, SafeText.rude(s))
    }
    @Test fun phoneNumbersAndRequests() {
        for (s in listOf("0300-1234567", "call +92 300 1234567", "number do", "apna whatsapp number do na", "inbox me", "Plz send your number", "نمبر دو")) assertTrue(s, SafeText.asksForContact(s))
        for (s in listOf("Order 12345", "video number 3 is best", "25 December 2026", "50% off", "9:16 ya 16:9?")) assertFalse(s, SafeText.asksForContact(s))
    }
    @Test fun ownWords() {
        val p = setOf(SafeText.ownPrint("Aunty"), SafeText.ownPrint("moti"))
        assertTrue(SafeText.hasOwn("AUNTY ji", p)); assertTrue(SafeText.hasOwn("kitni mooti", setOf(SafeText.ownPrint("mooti")))); assertTrue(SafeText.hasOwn("moti!!", p)); assertFalse(SafeText.hasOwn("motion graphics", p))
        assertFalse(SafeText.hasOwn("anything", emptySet()))
    }
}
