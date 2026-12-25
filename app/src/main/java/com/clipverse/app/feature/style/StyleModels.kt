package com.clipverse.app.feature.style

import android.graphics.Bitmap
import com.clipverse.app.feature.wish.WishTime

/*
 * Style videos (5.3.0): the user's own photos become a finished video with music: mehndi designs, outfits, before & after, a recipe.
 * Drawn and written on the phone with the same tools as the Wish videos.
 */

/** Tunes in assets/style/music (composed for ClipVerse, 31.5 s; the app fades them out where the video ends). */
enum class StyleTune(val label: String, val file: String?) {
    MEHNDI("Dholki", "mehndi"), CHIC("Chic", "chic"), COZY("Cozy", "cozy"), ROMANCE("Romance", "romance"), HYPE("Hype", "hype"), NONE("No music", null);
    val asset: String? get() = file?.let { "style/music/$it.m4a" }
}

/** Colours of one design. [back] = the background from top to bottom. */
class StylePalette(val name: String, val back: IntArray, val accent: Int, val accent2: Int, val ink: Int, val paper: Int, val dot: Int = accent)

private fun h(v: Long) = v.toInt()

enum class StyleKind(
    val label: String, val sub: String, val title: String, val last: String, val tune: StyleTune,
    val min: Int, val max: Int, val word: String, val beats: Float, val palettes: List<StylePalette>
) {
    MEHNDI("Mehndi Designs", "Your henna designs, one by one", "Mehndi Designs", "Which design do you like?", StyleTune.MEHNDI, 1, 10, "Design", 4f, listOf(
        StylePalette("Green", intArrayOf(h(0xFF06301F), h(0xFF0A4A2E), h(0xFF031A10)), h(0xFFFFC04A), h(0xFFE0A030), h(0xFFFFF6DC), h(0xFF0A4A2E)),
        StylePalette("Maroon", intArrayOf(h(0xFF3A0716), h(0xFF64122B), h(0xFF1C030B)), h(0xFFFFC46A), h(0xFFE39A3A), h(0xFFFFEFE4), h(0xFF5E0F26)),
        StylePalette("Purple", intArrayOf(h(0xFF240A45), h(0xFF451A78), h(0xFF120426)), h(0xFFFFCB62), h(0xFFE7A03C), h(0xFFF8EEFF), h(0xFF451A78)))),
    OUTFIT("My Outfits", "Dresses and looks like in a magazine", "My Outfits", "Which look is your favourite?", StyleTune.CHIC, 1, 10, "Look", 4f, listOf(
        StylePalette("Pink", intArrayOf(h(0xFFFFF3F6), h(0xFFFFE1EA), h(0xFFFFC9DB)), h(0xFFE8336D), h(0xFFFF86AC), h(0xFF2B1420), h(0xFFFFFFFF)),
        StylePalette("Black", intArrayOf(h(0xFF1B1A20), h(0xFF26242D), h(0xFF0E0D12)), h(0xFFE9C46A), h(0xFFB98A2E), h(0xFFFFFFFF), h(0xFFF7F3EA)),
        StylePalette("Olive", intArrayOf(h(0xFFF6F3E7), h(0xFFE9E5D0), h(0xFFD6D3B4)), h(0xFF6B7A3A), h(0xFFC99A4B), h(0xFF24281A), h(0xFFFFFFFF)))),
    GLOW("Before & After", "Makeup, hair, dress or room: the big reveal", "Glow Up", "What do you think?", StyleTune.CHIC, 2, 8, "", 8f, listOf(
        StylePalette("Rose", intArrayOf(h(0xFF5B1234), h(0xFFB43A6B), h(0xFF3A0A24)), h(0xFFFFB3CB), h(0xFFFF6F9F), h(0xFFFFFFFF), h(0xFFFFE9F0)),
        StylePalette("Gold", intArrayOf(h(0xFF2A1B08), h(0xFF7A5420), h(0xFF170E04)), h(0xFFFFD98A), h(0xFFE0A030), h(0xFFFFFAEE), h(0xFFFFF2D8)),
        StylePalette("Lilac", intArrayOf(h(0xFF2C1B5A), h(0xFF7458C4), h(0xFF1A0F3A)), h(0xFFE0D0FF), h(0xFFB18CFF), h(0xFFFFFFFF), h(0xFFF1EAFF)))),
    RECIPE("Recipe", "Every step with a photo and a line", "My Recipe", "Enjoy! Save it for later.", StyleTune.COZY, 1, 10, "Step", 5f, listOf(
        StylePalette("Tomato", intArrayOf(h(0xFFFFF9EF), h(0xFFFFF1DD), h(0xFFFFE6C8)), h(0xFFE2472E), h(0xFFF29A38), h(0xFF4A2314), h(0xFFFFFFFF)),
        StylePalette("Mint", intArrayOf(h(0xFFF3FBF3), h(0xFFE1F4E3), h(0xFFCDEAD2)), h(0xFF2F8F5B), h(0xFFF2B13C), h(0xFF173A26), h(0xFFFFFFFF)),
        StylePalette("Berry", intArrayOf(h(0xFFFFF4F8), h(0xFFFCE3EC), h(0xFFF6CBDC)), h(0xFFB52A5E), h(0xFFEE8A5A), h(0xFF471327), h(0xFFFFFFFF))));

    /** what stands on photo number [i] when the user writes nothing */
    fun label(i: Int): String = if (this == GLOW) (if (i % 2 == 0) "Before" else "After") else "$word ${i + 1}"
}

/** One photo with its line of text (a step, a design name). */
class StylePhoto(val id: Long, val bitmap: Bitmap, val text: String = "") {
    fun with(t: String) = StylePhoto(id, bitmap, t)
}

data class StyleInput(
    val kind: StyleKind,
    val palette: Int = 0,
    val title: String = kind.title,
    val last: String = kind.last,
    val by: String = "",
    val time: String = "", val serves: String = "", val ingredients: List<String> = emptyList(),
    val photos: List<StylePhoto> = emptyList(),
    val mark: Boolean = true
) {
    val colors: StylePalette get() = kind.palettes[palette.mod(kind.palettes.size)]
}

/** What happens when. Everything begins on a beat of the music. */
class StylePlan(inp: StyleInput) {
    enum class What { TITLE, LIST, PHOTO, LAST, END }
    class Part(val what: What, val index: Int, val at: Float, val len: Float)
    val parts: List<Part>
    val total: Float
    init {
        val list = ArrayList<Part>(); var b = 0f
        fun add(w: What, i: Int, beats: Float) { list += Part(w, i, WishTime.beat(b), WishTime.beat(beats)); b += beats }
        add(What.TITLE, 0, 4f)
        if (inp.kind == StyleKind.RECIPE && inp.ingredients.isNotEmpty()) add(What.LIST, 0, (3f + inp.ingredients.size * .5f).coerceIn(4f, 8f).let { kotlin.math.ceil(it) })
        val shots = if (inp.kind == StyleKind.GLOW) inp.photos.size / 2 else inp.photos.size
        for (i in 0 until shots) {
            var n = inp.kind.beats
            // many photos: a little quicker; a long step: a little longer, so it can be read
            if (inp.kind == StyleKind.GLOW) { if (shots > 2) n = 7f } else if (inp.kind == StyleKind.RECIPE) { val l = inp.photos[i].text.length; n = if (l > 70) 6f else if (l > 28 || shots <= 6) 5f else 4f } else if (shots > 7) n = 3f
            add(What.PHOTO, i, n)
        }
        add(What.LAST, 0, 4f); add(What.END, 0, 3f)
        parts = list; total = WishTime.beat(b)
    }
    fun at(t: Float): Int = parts.indexOfLast { t >= it.at }.coerceAtLeast(0)
}
