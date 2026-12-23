package com.clipverse.app.feature.wish

import android.graphics.Bitmap
import java.util.Calendar

/**
 * Wish videos: a short animated video with a friend's name (New Year, birthday, Eid ...), made on the phone.
 *
 * Time is counted in beats of the music: 106.67 BPM, one beat = 0.5625 s. 16 beats of story, then the end card.
 */
object WishTime {
    const val BEAT = 0.5625f
    const val END = 16 * BEAT          // 9.0 s: the end card starts
    const val TOTAL = 10.5f
    const val POSTER = 8.2f            // the moment of the story that shows everything (cover, thumbnails)
    const val FPS = 30
    fun beat(n: Float) = n * BEAT
}

enum class WishLang(val label: String, val rtl: Boolean = false) {
    EN("English"), RU("Roman Urdu"), UR("اردو", true), ID("Indonesia"), HI("हिन्दी")
}

enum class WishOccasion(val label: String, val emoji: String) {
    NEW_YEAR("New Year", "🎆"), BIRTHDAY("Birthday", "🎂"), EID("Eid", "🌙"), JUMMA("Jumma", "🕌"), WEDDING("Wedding", "💍");

    fun title(l: WishLang): String = when (this) {
        NEW_YEAR -> when (l) {
            WishLang.EN -> "Happy New Year"; WishLang.RU -> "Naya Saal Mubarak"; WishLang.UR -> "نیا سال مبارک"
            WishLang.ID -> "Selamat Tahun Baru"; WishLang.HI -> "नया साल मुबारक"
        }
        BIRTHDAY -> when (l) {
            WishLang.EN -> "Happy Birthday"; WishLang.RU -> "Salgirah Mubarak"; WishLang.UR -> "سالگرہ مبارک"
            WishLang.ID -> "Selamat Ulang Tahun"; WishLang.HI -> "जन्मदिन मुबारक"
        }
        EID -> when (l) {
            WishLang.EN, WishLang.RU -> "Eid Mubarak"; WishLang.UR -> "عید مبارک"
            WishLang.ID -> "Selamat Idul Fitri"; WishLang.HI -> "ईद मुबारक"
        }
        JUMMA -> when (l) {
            WishLang.EN, WishLang.RU -> "Jumma Mubarak"; WishLang.UR -> "جمعہ مبارک"
            WishLang.ID -> "Jumat Mubarak"; WishLang.HI -> "जुमा मुबारक"
        }
        WEDDING -> when (l) {
            WishLang.EN -> "Congratulations"; WishLang.RU -> "Shaadi Mubarak"; WishLang.UR -> "شادی مبارک"
            WishLang.ID -> "Selamat Menikah"; WishLang.HI -> "शादी मुबारक"
        }
    }

    /** Ready messages; the first one is used until the person picks or writes another. */
    fun messages(l: WishLang): List<String> = when (this) {
        NEW_YEAR -> when (l) {
            WishLang.EN -> listOf("May this year bring you joy, health and success.", "New year, new dreams. So glad you are in my life!", "Thank you for being such a good friend.")
            WishLang.RU -> listOf("Allah kare yeh saal aap ke liye khushiyan laye.", "Naya saal, nayi umeedein. Hamesha khush raho!", "Tum jaisa dost kismat se milta hai.")
            WishLang.UR -> listOf("اللہ کرے یہ سال آپ کے لیے خوشیاں لائے۔", "نیا سال، نئی امیدیں، ہمیشہ خوش رہیں۔", "آپ جیسا دوست قسمت سے ملتا ہے۔")
            WishLang.ID -> listOf("Semoga tahun ini membawa bahagia dan sukses untukmu.", "Tahun baru, harapan baru. Sehat selalu!", "Terima kasih sudah menjadi sahabat terbaik.")
            WishLang.HI -> listOf("यह साल आपके लिए खुशियाँ लाए।", "नया साल, नई उम्मीदें। हमेशा खुश रहो!", "तुम जैसा दोस्त किस्मत से मिलता है।")
        }
        BIRTHDAY -> when (l) {
            WishLang.EN -> listOf("Wishing you a day full of smiles and cake!", "Another year older, even more amazing.", "May all your wishes come true today.")
            WishLang.RU -> listOf("Hamesha muskurate raho, lambi umar pao!", "Aaj ka din sirf aap ka hai. Cake kahan hai?", "Allah aap ki har dua qabool kare.")
            WishLang.UR -> listOf("ہمیشہ مسکراتے رہیں، لمبی عمر پائیں۔", "آج کا دن صرف آپ کا ہے۔", "اللہ آپ کی ہر دعا قبول کرے۔")
            WishLang.ID -> listOf("Semoga panjang umur dan selalu bahagia!", "Hari ini milikmu. Mana kuenya?", "Semoga semua impianmu terwujud.")
            WishLang.HI -> listOf("हमेशा मुस्कुराते रहो!", "आज का दिन सिर्फ़ तुम्हारा है।", "आपकी हर दुआ पूरी हो।")
        }
        EID -> when (l) {
            WishLang.EN -> listOf("May your home be full of peace, love and joy.", "May Allah accept our prayers and good deeds.", "Wishing you and your family a blessed Eid.")
            WishLang.RU -> listOf("Allah aap ke ghar ko khushiyon se bhar de.", "Allah hamari ibadat qabool farmaye.", "Aap ko aur aap ke ghar walon ko Eid mubarak.")
            WishLang.UR -> listOf("اللہ آپ کے گھر کو خوشیوں سے بھر دے۔", "اللہ ہماری عبادت قبول فرمائے۔", "آپ کو اور آپ کے گھر والوں کو عید مبارک۔")
            WishLang.ID -> listOf("Mohon maaf lahir dan batin.", "Semoga amal ibadah kita diterima.", "Semoga keluargamu selalu bahagia.")
            WishLang.HI -> listOf("आपका घर खुशियों से भर जाए।", "हमारी दुआएँ क़बूल हों।", "आपको और आपके परिवार को ईद मुबारक।")
        }
        JUMMA -> when (l) {
            WishLang.EN -> listOf("May this Friday bring you peace and blessings.", "Remember me in your prayers today.", "May Allah accept all your prayers.")
            WishLang.RU -> listOf("Allah aap ke din ko barkaton se bhar de.", "Aaj apni duaon mein yaad rakhna.", "Allah aap ki har dua qabool kare.")
            WishLang.UR -> listOf("اللہ آپ کے دن کو برکتوں سے بھر دے۔", "آج اپنی دعاؤں میں یاد رکھیں۔", "اللہ آپ کی ہر دعا قبول کرے۔")
            WishLang.ID -> listOf("Semoga Jumat ini penuh berkah.", "Jangan lupa doakan aku hari ini.", "Semoga semua doamu dikabulkan.")
            WishLang.HI -> listOf("यह जुमा आपके लिए बरकत लाए।", "आज अपनी दुआओं में याद रखना।", "आपकी हर दुआ क़बूल हो।")
        }
        WEDDING -> when (l) {
            WishLang.EN -> listOf("Wishing you a lifetime of love and happiness.", "Two hearts, one beautiful journey.", "May your home always be full of love.")
            WishLang.RU -> listOf("Allah aap ki jodi salamat rakhe.", "Naya safar mubarak, hamesha khush rahein.", "Aap ka ghar mohabbat se bhara rahe.")
            WishLang.UR -> listOf("اللہ آپ کی جوڑی سلامت رکھے۔", "نیا سفر مبارک، ہمیشہ خوش رہیں۔", "آپ کا گھر محبت سے بھرا رہے۔")
            WishLang.ID -> listOf("Semoga bahagia selamanya.", "Dua hati, satu perjalanan indah.", "Semoga rumah kalian penuh cinta.")
            WishLang.HI -> listOf("आपकी जोड़ी सलामत रहे।", "नया सफ़र मुबारक, हमेशा खुश रहें।", "आपका घर प्यार से भरा रहे।")
        }
    }

    val nameHint: String get() = if (this == WEDDING) "Ali & Sara" else "Ali"
}

/** "From Shehzad" in the language of the greeting. */
fun WishLang.from(name: String): String = when (this) {
    WishLang.EN -> "From $name"; WishLang.RU -> "$name ki taraf se"; WishLang.UR -> "منجانب $name"
    WishLang.ID -> "Dari $name"; WishLang.HI -> "$name की तरफ़ से"
}

/** The invitation on the end card (this is what brings the next person). */
val WishLang.invite: String get() = when (this) {
    WishLang.EN -> "Make one for your friend"; WishLang.RU -> "Aap bhi apne dost ke liye banayein"
    WishLang.UR -> "آپ بھی اپنے دوست کے لیے بنائیں"; WishLang.ID -> "Buat juga untuk temanmu"; WishLang.HI -> "आप भी अपने दोस्त के लिए बनाएँ"
}
val WishLang.free: String get() = when (this) {
    WishLang.EN -> "Free on Google Play"; WishLang.RU -> "Google Play par muft"; WishLang.UR -> "گوگل پلے پر مفت"
    WishLang.ID -> "Gratis di Google Play"; WishLang.HI -> "Google Play पर मुफ़्त"
}

/** The tunes in assets/wish/music (composed for ClipVerse). */
enum class WishTune(val label: String, val file: String?) {
    SPARKLE("Sparkle", "sparkle"), PARTY("Party", "party"), NEON("Neon", "neon"), WARM("Piano", "warm"), DAFF("Daff", "daff"), NONE("No music", null);
    val asset: String? get() = file?.let { "wish/music/$it.m4a" }
}

data class WishDesign(val id: String, val name: String, val occasion: WishOccasion, val tune: WishTune, val sample: String)

object WishDesigns {
    val all = listOf(
        WishDesign("midnight", "Midnight", WishOccasion.NEW_YEAR, WishTune.SPARKLE, "Ali"),
        WishDesign("gold", "Gold Party", WishOccasion.NEW_YEAR, WishTune.PARTY, "Sara"),
        WishDesign("neon", "Neon", WishOccasion.NEW_YEAR, WishTune.NEON, "Hamza"),
        WishDesign("lanterns", "Lanterns", WishOccasion.NEW_YEAR, WishTune.SPARKLE, "Ayesha"),
        WishDesign("pop", "Party Pop", WishOccasion.NEW_YEAR, WishTune.PARTY, "Bilal"),
        WishDesign("memories", "Memories", WishOccasion.NEW_YEAR, WishTune.WARM, "Zara"),
        WishDesign("balloons", "Balloons", WishOccasion.BIRTHDAY, WishTune.PARTY, "Ahmed"),
        WishDesign("rosegold", "Rose Gold", WishOccasion.BIRTHDAY, WishTune.SPARKLE, "Hina"),
        WishDesign("crescent", "Crescent", WishOccasion.EID, WishTune.DAFF, "Usman"),
        WishDesign("sunrise", "Sunrise", WishOccasion.JUMMA, WishTune.DAFF, "Fatima"),
        WishDesign("petals", "Rose Petals", WishOccasion.WEDDING, WishTune.WARM, "Ali & Sara"),
    )

    fun byId(id: String?): WishDesign? = all.firstOrNull { it.id == id }

    /** New Year comes first from December to the first week of January, afterwards it moves to the end. */
    fun occasions(now: Calendar = Calendar.getInstance()): List<WishOccasion> {
        val m = now.get(Calendar.MONTH)
        val season = m == Calendar.DECEMBER || (m == Calendar.JANUARY && now.get(Calendar.DAY_OF_MONTH) <= 7)
        val rest = WishOccasion.entries - WishOccasion.NEW_YEAR
        return if (season) listOf(WishOccasion.NEW_YEAR) + rest else rest + WishOccasion.NEW_YEAR
    }

    /** The year people wish each other: from October on it is the next one. */
    fun year(now: Calendar = Calendar.getInstance()): Int =
        now.get(Calendar.YEAR) + if (now.get(Calendar.MONTH) >= Calendar.OCTOBER) 1 else 0
}

/** Everything that can be different from one wish video to the next. */
data class WishInput(
    val design: WishDesign,
    val to: String,
    val from: String,
    val message: String,
    val lang: WishLang = WishLang.EN,
    val photo: Bitmap? = null,
    /** the small "ClipVerse" at the bottom (Go Pro removes it; the end card always stays) */
    val mark: Boolean = true,
    val year: Int = WishDesigns.year()
) {
    val title: String get() = design.occasion.title(lang)
}
