package com.clipverse.app.feature.glam

/*
 * Glam Camera and Hide My Face (5.3.0): what the user can choose.
 * Everything works on the phone itself: the face is found by Google's ML Kit inside the app, no picture leaves the phone.
 */

/** Jewellery that sits on the face. [tikka] on the forehead, [ear] on both ears, [nath] on the nose; null = not worn. */
data class Jewel(val id: String, val name: String, val tikka: String? = null, val ear: String? = null, val nath: String? = null) {
    val empty: Boolean get() = tikka == null && ear == null && nath == null
}

/** One make-up look. Colours are 0xRRGGBB; every strength is 0..1 (0 = not used). */
data class GlamLook(
    val id: String,
    val name: String,
    val lip: Int = 0, val lipA: Float = 0f,
    val blush: Int = 0, val blushA: Float = 0f,
    val shadow: Int = 0, val shadowA: Float = 0f, val shimmer: Float = 0f,
    val liner: Float = 0f, val wing: Float = 0f,
    val lashes: Float = 0f, val kajal: Float = 0f,
    val glow: Float = 0f,
    val jewel: String = "none"
) {
    val empty: Boolean get() = lipA <= 0f && blushA <= 0f && shadowA <= 0f && liner <= 0f && lashes <= 0f && kajal <= 0f && glow <= 0f
}

data class LipShade(val id: String, val name: String, val rgb: Int)

/** How the face is hidden. [sprite] = the drawn mask on top; under every mask the face is blurred as well. */
enum class HideStyle(val label: String, val sprite: String?) {
    OFF("Off", null),
    BLUR("Blur", null),
    MOSAIC("Mosaic", null),
    FLOWERS("Flowers", "flowers"),
    GOLD("Gold mask", "gold"),
    KITTY("Kitten", "kitty"),
    PANDA("Panda", "panda"),
    BUTTERFLY("Butterfly", "butterfly"),
    HEART("Heart", "heart")
}

/** The voice of the finished video. */
enum class VoiceStyle(val label: String, val hint: String) {
    ORIGINAL("My voice", "As recorded"),
    DEEP("Deep", "Lower voice"),
    HIGH("High", "Higher voice"),
    ROBOT("Robot", "Robot voice"),
    MUTE("No sound", "Removes the sound")
}

object Glam {
    val looks = listOf(
        GlamLook("none", "None"),
        GlamLook("natural", "Natural", 0xC4566A, .42f, 0xEE7F86, .26f, liner = .35f, lashes = .40f, kajal = .15f, glow = .35f),
        GlamLook("rose", "Rose", 0xCF2F66, .58f, 0xF0688C, .34f, 0xD0809C, .34f, 0f, .60f, .30f, .70f, .15f, .45f),
        GlamLook("red", "Red Glam", 0xB40E28, .74f, 0xDE5C68, .30f, 0xB07F4C, .36f, .25f, .92f, .85f, .90f, .35f, .50f),
        GlamLook("nude", "Soft Nude", 0xA55E50, .58f, 0xD98468, .30f, 0x9C6B4C, .38f, 0f, .60f, .40f, .70f, .20f, .45f),
        GlamLook("smokey", "Smokey", 0x8C4353, .58f, 0xC97A7C, .26f, 0x35303A, .62f, 0f, .92f, .60f, .95f, .85f, .40f),
        GlamLook("bridal", "Bridal", 0x9E0A26, .80f, 0xE05A68, .40f, 0xC8902E, .62f, 1f, .95f, .80f, 1f, .60f, .70f, "ruby"),
        GlamLook("mehndi", "Mehndi", 0xD03A62, .64f, 0xEE7480, .36f, 0xB99A2C, .46f, .55f, .80f, .60f, .85f, .35f, .55f, "flowers"),
        GlamLook("eid", "Eid", 0xB23C62, .60f, 0xE9788C, .34f, 0xA57CB8, .42f, .45f, .75f, .55f, .85f, .25f, .60f, "pearl"),
        GlamLook("berry", "Berry", 0x7D1440, .74f, 0xC95B7C, .32f, 0x7B4A6E, .46f, .20f, .85f, .70f, .90f, .40f, .45f),
        GlamLook("kajal", "Kajal", liner = .70f, wing = .25f, lashes = .70f, kajal = 1f, glow = .25f)
    )

    /** "look" = the lipstick that belongs to the look. */
    val shades = listOf(
        LipShade("look", "Look", 0), LipShade("off", "None", 0),
        LipShade("red", "Red", 0xB90F24), LipShade("maroon", "Maroon", 0x6E0E1E), LipShade("rose", "Rose", 0xC93C62),
        LipShade("pink", "Hot Pink", 0xDC2478), LipShade("coral", "Coral", 0xE2563F), LipShade("peach", "Peach", 0xE08A6C),
        LipShade("nude", "Nude", 0xA9685A), LipShade("brown", "Brown", 0x7A3F30), LipShade("plum", "Plum", 0x6B1D4A),
        LipShade("berry", "Berry", 0x9A1650), LipShade("mauve", "Mauve", 0xA6587A)
    )

    /** "look" = the jewellery that belongs to the look. */
    val jewels = listOf(
        Jewel("look", "Look"), Jewel("none", "None"),
        Jewel("ruby", "Ruby Gold", "tikka_ruby", "jhumka_ruby", "nath_gold"),
        Jewel("emerald", "Emerald", "tikka_emerald", "jhumka_emerald"),
        Jewel("pearl", "Pearl Chand", "tikka_chand", "chandbali"),
        Jewel("flowers", "Flowers", "tikka_flower", "ear_flower"),
        Jewel("silver", "Silver", null, "jhumka_silver"),
        Jewel("jhumke", "Jhumke", null, "jhumka_ruby"),
        Jewel("tikka", "Tikka", "tikka_ruby")
    )

    fun look(id: String) = looks.firstOrNull { it.id == id } ?: looks[0]
    fun jewel(id: String) = jewels.firstOrNull { it.id == id } ?: jewels[1]
    fun shade(id: String) = shades.firstOrNull { it.id == id } ?: shades[0]
}

/** Everything the camera needs to know, in one piece (a new copy for every change, so the drawing thread never sees half of a change). */
data class GlamSettings(
    val lookId: String = "none",
    val shadeId: String = "look",
    val jewelId: String = "look",
    val smooth: Float = .45f,
    val makeup: Float = 1f,
    val hide: HideStyle = HideStyle.OFF,
    /** the filter (see [Filters]), its strength, and how bright the skin is (.5 = as the filter says) */
    val filterId: String = "none",
    val filterMix: Float = 1f,
    val bright: Float = .5f
) {
    val filter: LookFilter = Filters.of(filterId)
    val look: GlamLook get() = Glam.look(lookId)
    val jewel: Jewel get() = if (jewelId == "look") Glam.jewel(look.jewel) else Glam.jewel(jewelId)
    /** the lipstick to draw: colour and strength */
    val lipRgb: Int get() = if (shadeId == "look" || shadeId == "off") look.lip else Glam.shade(shadeId).rgb
    val lipStrength: Float get() = when (shadeId) { "look" -> look.lipA; "off" -> 0f; else -> maxOf(look.lipA, .62f) } * makeup
    val hiding: Boolean get() = hide != HideStyle.OFF
    /** true = nothing to draw: the camera picture stays as it is and no face is searched */
    val plain: Boolean get() = !hiding && look.empty && jewel.empty && smooth <= 0f && lipStrength <= 0f && filter.none && bright == .5f

    companion object {
        /** how smooth the skin is when a filter is chosen for the first time: clean, but still real skin */
        const val SMOOTH = .62f
    }
}
