package com.desk.browser

/*
 * Streamed videos (HLS, the ".m3u8" playlists): reads the playlists so a stream can be saved as one file.
 * Pure Kotlin, no Android, so it is tested on a computer.
 */

/** One quality of a stream (from the master playlist). */
class HlsVariant(val url: String, val bandwidth: Long, val width: Int, val height: Int, val audioUrl: String?) {
    val label: String
        get() = when {
            height > 0 -> "${height}p"
            bandwidth > 0 -> "${bandwidth / 1000} kbps"
            else -> "Video"
        }
}

/** The parts of one quality: optional start part (fMP4) and the pieces in order. */
class HlsMedia(
    val initUrl: String?,
    val segments: List<String>,
    val seconds: Double,
    val encrypted: Boolean,
    val live: Boolean
)

object Hls {
    fun isPlaylist(text: String) = text.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("#EXTM3U")

    fun isMaster(text: String) = text.contains("#EXT-X-STREAM-INF")

    /** Address [ref] seen from the playlist at [base] (playlists use relative addresses). */
    fun resolve(base: String, ref: String): String {
        val r = ref.trim()
        if (r.startsWith("http://") || r.startsWith("https://")) return r
        try {
            return java.net.URI(base).resolve(java.net.URI(r)).toString()
        } catch (e: Exception) {
        }
        // addresses with characters java.net.URI refuses: join by hand
        if (r.startsWith("//")) return base.substringBefore("//") + r
        val schemeEnd = base.indexOf("://")
        val hostEnd = if (schemeEnd < 0) -1 else base.indexOf('/', schemeEnd + 3)
        if (r.startsWith("/")) return (if (hostEnd < 0) base else base.substring(0, hostEnd)) + r
        val path = base.substringBefore('?').substringBefore('#')
        return path.substring(0, path.lastIndexOf('/') + 1) + r
    }

    /** Attributes of a tag line: KEY=VALUE,KEY="VALUE, with commas" */
    fun attributes(line: String): Map<String, String> {
        val s = line.substringAfter(':', "")
        val out = HashMap<String, String>()
        var i = 0
        while (i < s.length) {
            val eq = s.indexOf('=', i)
            if (eq < 0) break
            val key = s.substring(i, eq).trim()
            var j = eq + 1
            val value: String
            if (j < s.length && s[j] == '"') {
                val end = s.indexOf('"', j + 1).let { if (it < 0) s.length else it }
                value = s.substring(j + 1, end)
                j = end + 1
            } else {
                val end = s.indexOf(',', j).let { if (it < 0) s.length else it }
                value = s.substring(j, end).trim()
                j = end
            }
            out[key] = value
            i = if (j < s.length && s[j] == ',') j + 1 else j + 1
        }
        return out
    }

    /** The qualities of a master playlist, best first. */
    fun variants(text: String, base: String): List<HlsVariant> {
        val lines = text.lines().map { it.trim() }
        val audio = HashMap<String, String>()
        for (l in lines) {
            if (!l.startsWith("#EXT-X-MEDIA:")) continue
            val a = attributes(l)
            val uri = a["URI"] ?: continue
            if (a["TYPE"] != "AUDIO") continue
            val group = a["GROUP-ID"] ?: continue
            // the default audio of the group, else the first one
            if (!audio.containsKey(group) || a["DEFAULT"] == "YES") audio[group] = resolve(base, uri)
        }
        val out = ArrayList<HlsVariant>()
        var i = 0
        while (i < lines.size) {
            val l = lines[i]
            if (l.startsWith("#EXT-X-STREAM-INF:")) {
                val a = attributes(l)
                var j = i + 1
                while (j < lines.size && (lines[j].isEmpty() || lines[j].startsWith("#"))) j++
                if (j < lines.size) {
                    val res = a["RESOLUTION"]?.split('x')
                    out.add(
                        HlsVariant(
                            resolve(base, lines[j]),
                            a["BANDWIDTH"]?.toLongOrNull() ?: 0L,
                            res?.getOrNull(0)?.toIntOrNull() ?: 0,
                            res?.getOrNull(1)?.toIntOrNull() ?: 0,
                            a["AUDIO"]?.let { audio[it] }
                        )
                    )
                }
                i = j + 1
                continue
            }
            i++
        }
        // one entry per height (the highest bit rate), best quality first
        val best = LinkedHashMap<String, HlsVariant>()
        for (v in out.sortedWith(compareByDescending<HlsVariant> { it.height }.thenByDescending { it.bandwidth })) {
            val key = if (v.height > 0) "h${v.height}" else "b${v.bandwidth}"
            if (!best.containsKey(key)) best[key] = v
        }
        return best.values.toList()
    }

    /** The pieces of one quality (a media playlist). */
    fun media(text: String, base: String): HlsMedia {
        val segments = ArrayList<String>()
        var init: String? = null
        var seconds = 0.0
        var encrypted = false
        var ended = false
        var vod = false
        var nextIsSegment = false
        for (raw in text.lines()) {
            val l = raw.trim()
            if (l.isEmpty()) continue
            when {
                l.startsWith("#EXTINF:") -> {
                    seconds += l.substringAfter(':').substringBefore(',').toDoubleOrNull() ?: 0.0
                    nextIsSegment = true
                }
                l.startsWith("#EXT-X-KEY:") -> {
                    val method = attributes(l)["METHOD"] ?: "NONE"
                    if (!method.equals("NONE", true)) encrypted = true
                }
                l.startsWith("#EXT-X-MAP:") -> attributes(l)["URI"]?.let { if (init == null) init = resolve(base, it) }
                l.startsWith("#EXT-X-ENDLIST") -> ended = true
                l.startsWith("#EXT-X-PLAYLIST-TYPE:") -> if (l.endsWith("VOD")) vod = true
                l.startsWith("#") -> {}
                else -> if (nextIsSegment) {
                    segments.add(resolve(base, l))
                    nextIsSegment = false
                }
            }
        }
        return HlsMedia(init, segments, seconds, encrypted, !(ended || vod))
    }
}
