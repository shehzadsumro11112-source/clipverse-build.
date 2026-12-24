package com.clipverse.app.core.safe

import java.security.MessageDigest
import java.text.Normalizer

/*
 * Decides which comments are hidden (Safe Mode). Everything happens on the phone.
 * The words are not written down here: only a short fingerprint of each word is kept, and a comment is compared word by word.
 */
object SafeText {
    /** A word the way it is compared: small letters, no accents, "0" is o, "@" is a ... */
    fun plain(word: String): String {
        val s = Normalizer.normalize(word.lowercase(), Normalizer.Form.NFKD)
        val b = StringBuilder(s.length)
        val latin = s.any { it in 'a'..'z' }
        for (ch in s) {
            val c = when (ch) {
                in '\u0300'..'\u036F', in '\u064B'..'\u065F', '\u0640', '\u0670', '\u200B', '\u200C', '\u200D', '\u200E', '\u200F', '\uFEFF' -> continue
                '\u064A', '\u0649', '\u06D2' -> '\u06CC'                      // the different ye
                '\u0643' -> '\u06A9'                                          // kaf
                '\u0647', '\u06D5', '\u06BE' -> '\u06C1'                      // the different he
                else -> ch
            }
            b.append(if (!latin) c else when (c) { '0' -> 'o'; '1', '!' -> 'i'; '3' -> 'e'; '4', '@' -> 'a'; '5', '$' -> 's'; '7' -> 't'; '8' -> 'b'; else -> c })
        }
        return b.toString()
    }

    private fun runs(s: String, max: Int): String {
        val b = StringBuilder(); var n = 0
        for (i in s.indices) { n = if (i > 0 && s[i] == s[i - 1]) n + 1 else 1; if (n <= max) b.append(s[i]) }
        return b.toString()
    }

    /** "kuttaaa" is tried as kutta and kuta */
    fun forms(word: String): Set<String> {
        val p = plain(word); val out = linkedSetOf(p, runs(p, 2)); val one = runs(p, 1)
        // a doubled letter only disappears in longer words ("ass" is not "as")
        if (one.length >= 4) out += one else if (p.length > one.length + 2) out += one
        return out
    }

    fun print(form: String): String = MessageDigest.getInstance("SHA-256").digest(("cv:$form").toByteArray()).take(5).joinToString("") { "%02x".format(it) }

    private fun part(c: Char) = c.isLetterOrDigit() || c == '@' || c == '$' || c == '!' || Character.getType(c).let { it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt() }

    /** the words of a comment, also "b h e n" or "b.h.e.n" as one word and two neighbours as one word */
    fun words(text: String): List<String> {
        val w = ArrayList<String>(); val b = StringBuilder()
        for (c in text) if (part(c)) b.append(c) else { if (b.isNotEmpty()) w += b.toString(); b.clear() }
        if (b.isNotEmpty()) w += b.toString()
        val clean = w.map { it.trim('!', '@', '$') }.filter { it.isNotEmpty() }
        val out = ArrayList(clean); var single = StringBuilder()
        for (x in clean + "  ") if (x.length == 1) single.append(x) else { if (single.length >= 3) out += single.toString(); single = StringBuilder() }
        for (i in 0 until clean.size - 1) if (clean[i].length >= 3 && clean[i + 1].length >= 3) out += clean[i] + clean[i + 1]
        return out
    }

    private fun hits(text: String, prints: Set<String>): Boolean = prints.isNotEmpty() && words(text).any { w -> forms(w).any { print(it) in prints } }

    /** insults and sexual words (English, Roman Urdu, Urdu, Hindi, Indonesian) */
    fun rude(text: String): Boolean {
        if (hits(text, RUDE)) return true
        // "nude lipstick" is a colour, "nude pic" is not
        val w = words(text).map { plain(it) }.toSet()
        return "nude" in w && w.any { it in PICTURE }
    }
    private val PICTURE = setOf("pic", "pics", "pix", "photo", "photos", "video", "videos", "send", "bhejo", "selfie", "dikhao")

    /** a phone number, or somebody asks for one ("number do", "inbox me") */
    fun asksForContact(text: String): Boolean {
        val digits = Regex("[+(]?[0-9\u06F0-\u06F9\u0660-\u0669][0-9\u06F0-\u06F9\u0660-\u0669\\s().\\-]{7,}[0-9\u06F0-\u06F9\u0660-\u0669]").findAll(text).any { m -> m.value.count { it.isDigit() } >= 10 }
        if (digits) return true
        val w = words(text).map { plain(it) }.toSet()
        val num = w.any { it in NUMBER }; val app = w.any { it in APP }
        return (num && app) || ((num || app) && w.any { it in GIVE }) || (w.any { it == "inbox" || it == "dm" } && w.any { it in COME })
    }
    private val NUMBER = setOf("number", "numbr", "nmbr", "nmber", "nomber", "namber", "num", "نمبر", "नंबर", "नम्बर").map { plain(it) }.toSet()
    private val APP = setOf("whatsapp", "whatsap", "watsapp", "whtsapp", "watsap").map { plain(it) }.toSet()
    private val GIVE = setOf("do", "dedo", "de", "dy", "den", "dein", "dijiye", "dijye", "send", "bhejo", "bhej", "bhejdo", "please", "plz", "pls", "plzz", "share", "apna", "your", "ur", "give", "contact", "milega", "chahiye", "دو", "دیں", "دے", "بھیجو", "بھیجیں", "اپنا", "दो", "भेजो", "अपना", "kirim", "minta").map { plain(it) }.toSet()
    private val COME = setOf("me", "aao", "ao", "aana", "karo", "kro", "kardo", "please", "plz", "pls", "check").map { plain(it) }.toSet()

    /** the user's own words: one word or a few; the fingerprint of the whole text is kept */
    fun ownPrint(word: String): String = print(forms(word.trim().filter { part(it) }).first())
    fun hasOwn(text: String, prints: Set<String>): Boolean = hits(text, prints)

    private val RUDE: Set<String> = (
        "005ea5d49f00d1f1a91601b9f152af01d5897abe05c0184a1906444c4fe0064f3803b20a42dee70a0c20d78e550d3ee277f00f06ff06300f32358985102e60f882109d8d313610ca35b237" +
        "13297bda38134f2edc19142b823b5215f723b457162eef0c0218718d7e3718af80f49e1b51003cdf1c7ea1b9c21cdeb082661d36caaad01ee32fb2791ef097c55f1f925f7e881fa3e167b1" +
        "1fb955b00b20b820ebb2218dfa6fad24c78c2521251708644e25aaf12c96265354861e2660ecd97d27d4b0f910290ab1a0152918afb4cc2a5b5bddd02a6aeb37122afef508082b1766abe2" +
        "2c6fef3bfa2c9a47e8502d697bdc1a2d848be0d02eb663d4b42f3e1108da2f5f6146c03135d0706631a5694e4033832c75cb34290daaa7345d4e6bc535f57f4a9036947284893727b76dc0" +
        "38405fd0f2389f122ea839d629784e3a6098bf433b9067833b3b999310513c307501cf3cfb835cb33dafc86cdb406ffae1264599b49a8b46d472620e478571e44747ba21b92248145a5648" +
        "48bf6f29ec4946871bb4499ade35b04b18d8a3734b3bd782994c2a00d59c4e2a6445f34ee78280fa4f42d9c1384fc7d92ab84ff8797fea5039044c5a50e8b63f5a5152e0e7ec5311019268" +
        "5497aba7f154a8d8aa78551781c3f3553abf5a2b56138fc19f565126110957ff1f0afc591f393c3c596ab780065a5089f3dd5aa17f03735e6d135f455fa2881d535fb85bf1a76024a70785" +
        "622f87f0c8630e40ec2d67796207bf67c9d9870d6818efad0769137b023a6a75507b3b6a9aa069cd6b193338f76fd52b9542720c44d800745422ae1074c9e813ba755c67de827614af1689" +
        "769a4b548f77b6b909f7786bf540bd78c8b4dc1b79ec6e9f6f7bc406dbe482575614d182b4f39d0c84062f97e5843db0b735870af25b42873fd10870882ad34520887b44bd4d89cc76bc93" +
        "8a75c6205c8b8aef09368c024ff5628d69b6b2cb8d942a834f8ebd68d0668ed70c292b9368e4e80394ae45006b9537097db196927894059692d8a88e99b717138a9ae78bad7a9c1caa65c3" +
        "9d1125c0f29d4c85ac639d624217ef9ebf75629d9f26df6640a1d5c6b86fa2604277e6a388f0aa2ca3ffe791f7a42754ae33a6b9d6f83daba2adb829ac53a5591fac63f50fb6b227620908" +
        "b22f98f754b30c9eff95b4234177a1b4900e1e94b55fc9d90db81c3d0d8ab951f507fdbac07f05cfbb72eb8de5bd3caa51f4be92c80b47bf523b792ebfcdefcaeec03dc29f9dc04b30e3a3" +
        "c0c3ad3e22c26b1b86a6c65bc37351c6bbc4bb41c75922afe0c91aaf714dc9263a0632c9911ef629cb12b797f5cc8bf48ebccd224b5a73ce45494059ceef5f1c9ecf411b5c90cf7f9292f6" +
        "d0b44eaa99d1438fd56ed1daee28aad2addd0e0cd30da230b1d3ecd87ed9d43bce41b9d62a274aa3d7e1a57d86d8762bef33e0176d4756e04b02a7f3e07913682fe083afb77ee1ffe4fbf8" +
        "e2d40fd450e32e36bdd4e37f115ad4e6e394ddd1e6ecdb97c3e6fd932fcfe90e4fe46ee99a8daf2fea4128126bea4570bb41ecdf46a5a5ed1f952429edbce9838aede19c296aee65e74fff" +
        "f0008ef187f1a6408d3df2a1a9fd98f34c3cb607f37cf7c831f37fe64ab6f3b584a2b6f416b9b3f5f4a8e316d6f52d268a2ff55a0e46edf5ff84c0e6f715b4f99df7939d3933f7fc736e13" +
        "f929c3f2ecfa8757b14afbb6ba9195fc8a00e7fbfdc251ec10fe5cea1248fe839cbaeefea4fa63ec"
    ).chunked(10).toSet()
}
