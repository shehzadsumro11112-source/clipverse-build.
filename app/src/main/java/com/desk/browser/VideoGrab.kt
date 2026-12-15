package com.desk.browser

import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Finds the videos of a page (like UC Browser): a ⬇ button on every video, plus the video files
 * the page loads. YouTube is left out: its terms (and Google Play) do not allow downloading.
 */
object VideoGrab {

    private val blockedHosts = listOf("youtube.com", "youtu.be", "googlevideo.com", "youtube-nocookie.com", "ytimg.com")
    private val videoExt = listOf(".mp4", ".webm", ".m4v", ".mov", ".mkv", ".3gp", ".m3u8")

    fun blocked(url: String?): Boolean {
        val host = try { Uri.parse(url ?: return false).host?.lowercase() } catch (e: Exception) { null } ?: return false
        return blockedHosts.any { host == it || host.endsWith(".$it") }
    }

    /** Is this request a video file or stream (not a small piece of one)? */
    fun isMedia(url: String): Boolean {
        if (!url.startsWith("http")) return false
        if (blocked(url)) return false
        val lower = url.lowercase()
        val path = lower.substringBefore('?').substringBefore('#')
        if (videoExt.any { path.endsWith(it) }) return true
        return lower.contains("mime=video%2f") || lower.contains("mime=video/")
    }

    /** Some sites ask for a video in pieces (bytestart / byteend); without those it is the whole file. */
    fun whole(url: String): String {
        if (!url.contains("bytestart=") && !url.contains("byteend=")) return url
        return try {
            val u = Uri.parse(url)
            val b = u.buildUpon().clearQuery()
            for (name in u.queryParameterNames) {
                if (name == "bytestart" || name == "byteend") continue
                for (v in u.getQueryParameters(name)) b.appendQueryParameter(name, v)
            }
            b.build().toString()
        } catch (e: Exception) {
            url
        }
    }

    /** Height of the picture guessed from the address (720, 1080 …), 0 when unknown. */
    fun height(text: String): Int {
        val patterns = listOf(
            Regex("(\\d{3,4})[pP](?![a-zA-Z])"),
            Regex("[xX](\\d{3,4})(?!\\d)"),
            Regex("[_/\\-](\\d{3,4})(?:\\.mp4|/|_|$)"),
            Regex("height=(\\d{3,4})")
        )
        var best = 0
        for (p in patterns) for (m in p.findAll(text)) {
            val h = m.groupValues[1].toIntOrNull() ?: continue
            if (h in 144..4320 && h > best) best = h
        }
        return best
    }

    data class Found(val url: String, val height: Int, val stream: Boolean) {
        val label: String
            get() {
                val q = when {
                    height >= 2160 -> "4K · ${height}p"
                    height >= 720 -> "HD · ${height}p"
                    height > 0 -> "${height}p"
                    stream -> "Best quality"
                    else -> "Video"
                }
                return q + if (stream) "  (stream)" else "  (MP4 / file)"
            }
    }

    /** The videos to offer, best first. [js] is what the ⬇ button sent; [loaded] are the video files the page loaded. */
    fun candidates(js: String?, loaded: List<String>): List<Found> {
        val out = LinkedHashMap<String, Found>()
        try {
            if (js != null) {
                val o = JSONObject(js)
                val shown = o.optInt("h", 0)
                val arr = o.optJSONArray("sources")
                if (arr != null) for (i in 0 until arr.length()) {
                    val raw = arr.optString(i)
                    val url = raw.substringBefore('|')
                    if (!url.startsWith("http") || blocked(url)) continue
                    val tag = raw.substringAfter('|', "")
                    var h = height(tag).takeIf { it > 0 } ?: tag.filter { it.isDigit() }.toIntOrNull()?.takeIf { it in 144..4320 } ?: 0
                    if (h == 0 && i == 0) h = shown
                    if (h == 0) h = height(url)
                    val w = whole(url)
                    out[w] = Found(w, h, w.substringBefore('?').lowercase().endsWith(".m3u8"))
                }
            }
        } catch (_: Exception) {
        }
        for (u in loaded) {
            val w = whole(u)
            if (out.containsKey(w)) continue
            out[w] = Found(w, height(w), w.substringBefore('?').lowercase().endsWith(".m3u8"))
        }
        return out.values.sortedWith(compareByDescending<Found> { it.height }.thenBy { it.stream })
    }

    /** Puts a ⬇ button on the top right of every video on the page; it calls ClipVideo.grab(). */
    const val BUTTON_JS = """
(function(){
if (window.__cvGrab) return; window.__cvGrab = true;
function info(v){
  var s = [];
  if (v.currentSrc) s.push(v.currentSrc);
  if (v.src && v.src !== v.currentSrc) s.push(v.src);
  var ss = v.querySelectorAll('source');
  for (var i = 0; i < ss.length; i++) {
    if (ss[i].src) s.push(ss[i].src + '|' + (ss[i].getAttribute('size') || ss[i].getAttribute('res') || ss[i].getAttribute('label') || ss[i].getAttribute('title') || ''));
  }
  return JSON.stringify({sources: s, w: v.videoWidth || 0, h: v.videoHeight || 0, title: document.title || ''});
}
function place(){
  var vids = document.querySelectorAll('video');
  for (var i = 0; i < vids.length; i++) {
    var v = vids[i];
    if (!v.__cvBtn) {
      var b = document.createElement('div');
      b.textContent = '⬇';
      b.setAttribute('style', 'position:fixed;z-index:2147483647;width:44px;height:44px;border-radius:22px;background:rgba(26,115,232,0.93);color:#fff;font:bold 24px/44px sans-serif;text-align:center;box-shadow:0 2px 8px rgba(0,0,0,.45);display:none;cursor:pointer;user-select:none;');
      (function(vv, bb){
        bb.addEventListener('click', function(e){ e.preventDefault(); e.stopPropagation(); try { ClipVideo.grab(info(vv)); } catch(x) {} }, true);
      })(v, b);
      (document.body || document.documentElement).appendChild(b);
      v.__cvBtn = b;
    }
    var r = v.getBoundingClientRect(), btn = v.__cvBtn;
    if (r.width < 120 || r.height < 70 || r.bottom < 0 || r.top > window.innerHeight) { btn.style.display = 'none'; continue; }
    btn.style.display = 'block';
    btn.style.left = (Math.min(r.right, window.innerWidth) - 54) + 'px';
    btn.style.top = (Math.max(r.top, 0) + 10) + 'px';
  }
}
setInterval(place, 700);
place();
})();
"""
}

/**
 * Downloads an HLS stream (.m3u8): the best quality, every piece in order, joined into one file.
 * Protected (encrypted) and live streams are not downloaded.
 */
class HlsDownload(
    private val url: String,
    private val headers: Map<String, String>,
    private val out: File,
    private val progress: (Int) -> Unit,
    private val done: (error: String?, ext: String) -> Unit
) : Thread() {

    @Volatile
    var cancelled = false
    private var ext = "ts"

    private fun open(u: String): HttpURLConnection {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 20000
        c.readTimeout = 30000
        c.instanceFollowRedirects = true
        for ((k, v) in headers) c.setRequestProperty(k, v)
        if (c.responseCode !in 200..299) throw Exception("server said ${c.responseCode}")
        return c
    }

    private fun text(u: String): String = open(u).inputStream.bufferedReader().use { it.readText() }

    private fun copy(u: String, os: OutputStream) {
        val c = open(u)
        c.inputStream.use { it.copyTo(os, 64 * 1024) }
    }

    private fun resolve(base: String, rel: String): String = URL(URL(base), rel.trim()).toString()

    override fun run() {
        try {
            var base = url
            var list = text(base)
            if (!list.contains("#EXTM3U")) throw Exception("not a video stream")
            if (list.contains("#EXT-X-STREAM-INF")) {
                // master list: take the stream with the most bits per second (best quality)
                val lines = list.lines()
                var best: String? = null
                var bestRate = -1L
                for (i in lines.indices) {
                    val l = lines[i]
                    if (!l.startsWith("#EXT-X-STREAM-INF")) continue
                    val rate = Regex("BANDWIDTH=(\\d+)").find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    val uri = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: continue
                    if (rate > bestRate) {
                        bestRate = rate
                        best = uri
                    }
                }
                base = resolve(base, best ?: throw Exception("no stream found"))
                list = text(base)
            }
            val key = Regex("#EXT-X-KEY:[^\\n]*METHOD=([A-Z0-9\\-]+)").find(list)?.groupValues?.get(1)
            if (key != null && key != "NONE") throw Exception("this video is protected (encrypted), it can't be saved")
            if (list.contains("#EXT-X-BYTERANGE")) throw Exception("this kind of stream is not supported")
            if (!list.contains("#EXT-X-ENDLIST")) throw Exception("this is a live stream, it can't be saved")
            val map = Regex("#EXT-X-MAP:[^\\n]*URI=\"([^\"]+)\"").find(list)?.groupValues?.get(1)
            if (map != null) ext = "mp4"
            val parts = list.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map { resolve(base, it) }
            if (parts.isEmpty()) throw Exception("the stream is empty")
            FileOutputStream(out).use { os ->
                if (map != null) copy(resolve(base, map), os)
                for (i in parts.indices) {
                    if (cancelled) throw Exception("cancelled")
                    copy(parts[i], os)
                    progress((i + 1) * 100 / parts.size)
                }
            }
            done(null, ext)
        } catch (e: Exception) {
            out.delete()
            done(e.message ?: "download failed", ext)
        }
    }
}
