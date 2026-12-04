package com.clipverse.app.core.util

/**
 * Turns the url saved in Firestore into the list of links the player tries, in order.
 * Same rules as the website:
 *  - Bunny files: start at 360p (fast on slow 4G), then 240p, 480p, 720p; always through video.clipverse.click.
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
    private val oracle = Regex("^https?://[^/]+/uploads/videos/([A-Za-z0-9._-]+)")
    private val bunnySteps = listOf(360, 240, 480, 720)

    /** Mux videos: https://stream.mux.com/<playbackId>.m3u8 (HLS, adapts to the connection). */
    private val mux = Regex("^https://stream\\.mux\\.com/([A-Za-z0-9]+)", RegexOption.IGNORE_CASE)

    /** Picture of a Bunny video for grids (null for other hosts). */
    fun thumbnail(url: String): String? {
        mux.find(url)?.let { return "https://image.mux.com/${it.groupValues[1]}/thumbnail.jpg?width=480" }
        val b = bunny.find(url) ?: return null
        return "$BUNNY_HOST/${b.groupValues[1]}/thumbnail.jpg"
    }

    fun isBunny(url: String): Boolean = bunny.containsMatchIn(url)

    fun isMux(url: String): Boolean = mux.containsMatchIn(url)

    /** The play link a new Mux video is saved with. */
    fun muxUrl(playbackId: String): String = "https://stream.mux.com/$playbackId.m3u8"

    fun candidates(url: String): List<String> {
        mux.find(url)?.let { return listOf("https://stream.mux.com/${it.groupValues[1]}.m3u8?max_resolution=720p") }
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
