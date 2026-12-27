package com.clipverse.app.core.util

/**
 * Turns the url saved in Firestore into the list of links the player tries, in order.
 * Same rules as the website:
 *  - Bunny files: start at 360p (fast on slow 4G), then 240p, 480p, 720p; always through video.clipverse.click.
 *  - Mux files (new uploads): stream.mux.com mp4, with the other file names as backups.
 *  - Old Oracle files: through the Cloudinary fetch link first (cached, fast), then straight from Oracle.
 *  - Cloudflare R2 files (newest uploads, .../videos/<uid>/<time>-<id>.mp4): straight from R2; if R2 does not have the
 *    file any more (moved to the Oracle server to keep R2 free), the same file name on Oracle, then via Cloudinary.
 *    The person never sees where the video comes from.
 *  - Settings > Video quality (Auto / 720p / 480p) decides which size is tried first, where the host has sizes.
 *  - anything else: as it is.
 */
object VideoUrls {
    private const val BUNNY_HOST = "https://video.clipverse.click"
    private const val CLOUDINARY_FETCH = "https://res.cloudinary.com/up8sahxs/video/fetch/"
    private const val ORACLE_HOST = "https://clipverse.duckdns.org"

    private val bunny = Regex(
        "^https://(?:vz-[a-z0-9-]+\\.b-cdn\\.net|video\\.clipverse\\.click)/([0-9a-f-]{30,40})/play_(\\d+)p\\.mp4",
        RegexOption.IGNORE_CASE
    )
    private val mux = Regex("^https://stream\\.mux\\.com/([A-Za-z0-9]+)/[A-Za-z0-9-]+\\.mp4", RegexOption.IGNORE_CASE)
    private val muxFiles = listOf("highest.mp4", "capped-1080p.mp4", "high.mp4", "720p.mp4", "medium.mp4", "480p.mp4", "low.mp4")
    private val oracle = Regex("^https?://[^/]+/uploads/videos/([A-Za-z0-9._-]+)")
    private val r2 = Regex("^https?://[^/]+/videos/[A-Za-z0-9_-]+/(\\d{10,}-[0-9a-f]+\\.mp4)(?:\\?.*)?$", RegexOption.IGNORE_CASE)

    /** "auto", "720" or "480" (Settings > Video quality). Set when the app starts and when the setting changes. */
    @Volatile var quality: String = "auto"

    private val bunnySteps: List<Int>
        get() = when (quality) {
            "720" -> listOf(720, 480, 360, 240)
            "480" -> listOf(480, 360, 720, 240)
            else -> listOf(360, 240, 480, 720)      // Auto: starts fast on slow 4G
        }

    private val muxOrder: List<String>
        get() = when (quality) {
            "720" -> listOf("720p.mp4", "high.mp4", "capped-1080p.mp4", "highest.mp4", "medium.mp4", "480p.mp4", "low.mp4")
            "480" -> listOf("480p.mp4", "medium.mp4", "720p.mp4", "low.mp4", "high.mp4", "capped-1080p.mp4", "highest.mp4")
            else -> muxFiles
        }

    fun isR2(url: String): Boolean = r2.containsMatchIn(url)

    /** Picture of a Bunny video for grids (null for other hosts). */
    fun thumbnail(url: String, atSec: Int = 0): String? {
        // Mux can give the picture at a chosen second (the cover the person picked): ...thumbnail.jpg?time=SECONDS
        mux.find(url)?.let {
            val t = if (atSec > 0) "?time=$atSec" else ""
            return "https://image.mux.com/${it.groupValues[1]}/thumbnail.jpg$t"
        }
        val b = bunny.find(url) ?: return null
        return "$BUNNY_HOST/${b.groupValues[1]}/thumbnail.jpg"
    }

    fun isBunny(url: String): Boolean = bunny.containsMatchIn(url)

    /** The links for "Save video": a good picture first (720p), then whatever there is. */
    fun forSaving(url: String): List<String> {
        mux.find(url)?.let { m ->
            val own = listOf("720p.mp4", "high.mp4", "capped-1080p.mp4", "highest.mp4").map { "https://stream.mux.com/${m.groupValues[1]}/$it" }
            return (own + url + listOf("medium.mp4", "480p.mp4", "low.mp4").map { "https://stream.mux.com/${m.groupValues[1]}/$it" }).distinct()
        }
        bunny.find(url)?.let { b -> return (listOf(720, 480, 360, 240).map { "$BUNNY_HOST/${b.groupValues[1]}/play_${it}p.mp4" } + url).distinct() }
        return candidates(url)
    }

    fun candidates(url: String): List<String> {
        val m = mux.find(url)
        if (m != null) {
            val id = m.groupValues[1]
            val sized = muxOrder.map { "https://stream.mux.com/$id/$it" }
            return (if (quality == "auto") listOf(url) + sized else sized + url).distinct()
        }
        val b = bunny.find(url)
        if (b != null) {
            val id = b.groupValues[1]
            val own = bunnySteps.map { "$BUNNY_HOST/$id/play_${it}p.mp4" }
            // last resorts: the link as saved (older host), then Cloudinary fetching the file for us
            return own + listOf(url, CLOUDINARY_FETCH + "$BUNNY_HOST/$id/play_480p.mp4").distinct()
        }
        val r = r2.find(url)
        if (r != null) {
            val direct = "$ORACLE_HOST/uploads/videos/${r.groupValues[1]}"
            return listOf(url, direct, CLOUDINARY_FETCH + direct)
        }
        val o = oracle.find(url)
        if (o != null) {
            val direct = "$ORACLE_HOST/uploads/videos/${o.groupValues[1]}"
            return listOf(CLOUDINARY_FETCH + direct, direct)
        }
        return listOf(url)
    }
}
