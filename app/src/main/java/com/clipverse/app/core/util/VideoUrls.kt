package com.clipverse.app.core.util

/**
 * Turns the url saved in Firestore into the list of links the player tries, in order.
 * Same rules as the website:
 *  - Bunny files: start at 360p (fast on slow 4G), then 240p, 480p, 720p; always through video.clipverse.click.
 *  - Mux files (new uploads): stream.mux.com mp4, with the other file names as backups.
 *  - Old Oracle files: through the Cloudinary fetch link first (cached, fast), then straight from Oracle.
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
    private val bunnySteps = listOf(360, 240, 480, 720)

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

    fun candidates(url: String): List<String> {
        val m = mux.find(url)
        if (m != null) {
            val id = m.groupValues[1]
            return (listOf(url) + muxFiles.map { "https://stream.mux.com/$id/$it" }).distinct()
        }
        val b = bunny.find(url)
        if (b != null) {
            val id = b.groupValues[1]
            val own = bunnySteps.map { "$BUNNY_HOST/$id/play_${it}p.mp4" }
            // last resorts: the link as saved (older host), then Cloudinary fetching the file for us
            return own + listOf(url, CLOUDINARY_FETCH + "$BUNNY_HOST/$id/play_480p.mp4").distinct()
        }
        val o = oracle.find(url)
        if (o != null) {
            val direct = "$ORACLE_HOST/uploads/videos/${o.groupValues[1]}"
            return listOf(CLOUDINARY_FETCH + direct, direct)
        }
        return listOf(url)
    }
}
