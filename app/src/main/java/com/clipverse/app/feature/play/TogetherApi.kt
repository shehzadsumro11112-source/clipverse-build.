package com.clipverse.app.feature.play

import com.clipverse.app.core.util.ShareLinks
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/** A message for the person, in plain words. */
class TogetherProblem(message: String, val code: Int = 0) : Exception(message)

/** One clip of a chain as the server knows it. */
class NodeClip(val code: String, val name: String, val city: String, val leave: Leave?, val ms: Long, val url: String)
class NodeKid(val code: String, val name: String, val city: String, val ended: Boolean, val at: Long)
class CatchNode(val code: String, val thing: Thing, val ended: Boolean, val path: List<NodeClip>, val kids: List<NodeKid>)

/** One guest of a room. */
class RoofGuest(val id: String, val name: String, val place: String, val url: String, val info: JSONObject)
class RoofRoom(val code: String, val room: String, val title: String, val host: String, val guests: List<RoofGuest>)

/**
 * The part of ClipVerse's own server that connects friends (Catch It, One Roof). No login: a clip is sent in small pieces (a weak network only
 * loses one piece), the server answers with a short code. Only who has the link can see a clip; after 30 days the server deletes it.
 */
object TogetherApi {
    private const val BASE = "${ShareLinks.BASE}/together"
    private const val PIECE = 384 * 1024
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
    private val JSON = "application/json".toMediaType(); private val BYTES = "application/octet-stream".toMediaType()

    fun link(kind: String, code: String) = "${ShareLinks.BASE}/$kind/$code"
    /** a code as people type or paste it: the code alone or the whole link */
    fun codeOf(text: String): Pair<String?, String>? {
        val t = text.trim(); Regex("/(c|r)/([A-Za-z0-9]{6,12})").find(t)?.let { return it.groupValues[1] to it.groupValues[2] }
        return Regex("^[A-Za-z0-9]{6,12}$").find(t)?.let { null to it.value }
    }

    private fun ask(r: Request): JSONObject {
        val (code, text) = client.newCall(r).execute().use { it.code to it.body?.string().orEmpty() }
        val j = try { JSONObject(text) } catch (e: Exception) { JSONObject() }
        if (code in 200..299) return j
        throw TogetherProblem(when {
            j.optString("message").isNotBlank() -> j.optString("message")
            // our server always says why; a bare 404 comes from one that does not know these links yet
            code == 404 -> "Links are not switched on yet on the ClipVerse server. Please try again later."
            code == 429 -> "Too many tries. Please wait a few minutes."
            else -> "The ClipVerse server has a problem ($code). Please try again later."
        }, code)
    }
    private suspend fun <T> net(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        try { block() } catch (e: CancellationException) { throw e } catch (e: TogetherProblem) { throw e } catch (e: IOException) { throw TogetherProblem("No connection to the ClipVerse server. Please check your internet and try again.") }
    }
    private fun post(path: String, j: JSONObject, key: String? = null) = Request.Builder().url("$BASE/$path").post(j.toString().toRequestBody(JSON)).apply { if (key != null) header("X-Key", key) }.build()

    /** where the server can say "somebody caught it"; "" when push messages do not work on this phone */
    private suspend fun push(): String = try { withTimeoutOrNull(4000) { FirebaseMessaging.getInstance().token.await() }.orEmpty() } catch (e: CancellationException) { throw e } catch (e: Throwable) { "" }

    /** Sends a file; the answer is its number on the server. */
    suspend fun upload(f: File, kind: String, onProgress: (Int) -> Unit): String = net {
        val size = f.length(); val start = ask(post("up", JSONObject().put("size", size).put("kind", kind))); val id = start.getString("id"); var at = 0L; var bad = 0
        RandomAccessFile(f, "r").use { file ->
            while (at < size) {
                currentCoroutineContext().ensureActive()
                val n = minOf(PIECE.toLong(), size - at).toInt(); val b = ByteArray(n); file.seek(at); file.readFully(b)
                try { at = ask(Request.Builder().url("$BASE/up/$id?at=$at").put(b.toRequestBody(BYTES)).build()).getLong("at"); bad = 0; onProgress((at * 100 / size).toInt()) }
                catch (e: IOException) { if (++bad > 5) throw e; delay(700L * bad); at = runCatching { ask(Request.Builder().url("$BASE/up/$id").build()).getLong("at") }.getOrDefault(at) }
                catch (e: TogetherProblem) { if (e.code != 409 && e.code < 500 || ++bad > 5) throw e; delay(700L * bad); at = ask(Request.Builder().url("$BASE/up/$id").build()).getLong("at") }
            }
        }
        id
    }

    /** Saves a file from the server. */
    suspend fun download(url: String, to: File, onProgress: (Int) -> Unit = {}): File = net {
        if (to.length() > 0) return@net to
        if (!url.startsWith("${ShareLinks.BASE}/together/clip/")) throw TogetherProblem("This link does not work.")
        to.parentFile?.mkdirs(); val part = File(to.path + ".part"); var bad = 0
        while (true) {
            currentCoroutineContext().ensureActive(); val have = part.length()
            try {
                client.newCall(Request.Builder().url(url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()).execute().use { r ->
                    if (r.code == 416) { part.delete(); throw IOException("range") }
                    if (!r.isSuccessful) throw TogetherProblem(if (r.code == 404) "This clip is not there any more." else "The clip could not be loaded (${r.code}).", r.code)
                    val body = r.body ?: throw IOException("empty"); val on = r.code == 206; val all = body.contentLength() + (if (on) have else 0L); var got = if (on) have else 0L
                    java.io.FileOutputStream(part, on).use { o -> val b = ByteArray(32 * 1024); body.byteStream().use { s -> while (true) { val n = s.read(b); if (n < 0) break; o.write(b, 0, n); got += n; if (all > 0) onProgress((got * 100 / all).toInt()); currentCoroutineContext().ensureActive() } } }
                    if (all > 0 && got < all) throw IOException("cut")
                }
                if (!part.renameTo(to)) { part.copyTo(to, true); part.delete() }; return@net to
            } catch (e: IOException) { if (++bad > 4) throw e; delay(800L * bad) }
        }
        @Suppress("UNREACHABLE_CODE") to
    }

    // ---------------------------------------------------------------- Catch It

    /** Hangs a clip into the chain; [parent] = the code of the clip that was caught. The answer: its code and the key to delete it. */
    suspend fun addCatch(upload: String, parent: String?, thing: Thing, name: String, city: String, leave: Leave?, ms: Long): Pair<String, String> {
        val token = push()
        return net {
            val j = JSONObject().put("up", upload).put("thing", thing.id).put("name", name).put("city", city).put("ms", ms).put("push", token); if (parent != null) j.put("parent", parent)
            if (leave != null) j.put("way", leave.way.id).put("y", leave.y.toDouble()).put("turn", leave.turn.toDouble()) else j.put("end", true)
            val r = ask(post("catch", j)); r.getString("code") to r.optString("key")
        }
    }
    suspend fun getCatch(code: String): CatchNode = net { node(ask(Request.Builder().url("$BASE/catch/$code").build())) }
    internal fun node(j: JSONObject): CatchNode {
        val path = j.getJSONArray("path").objects().map { o -> NodeClip(o.getString("code"), o.optString("name"), o.optString("city"), if (o.isNull("way")) null else Leave(Way.of(o.optString("way")), o.optDouble("y", .45).toFloat(), o.optDouble("turn", .0).toFloat()), o.optLong("ms"), o.getString("url")) }
        return CatchNode(j.getString("code"), Thing.of(j.optString("thing")), j.optBoolean("ended"), path, (j.optJSONArray("kids") ?: JSONArray()).objects().map { NodeKid(it.getString("code"), it.optString("name"), it.optString("city"), it.optBoolean("ended"), it.optLong("at")) })
    }
    suspend fun report(kind: String, code: String): Unit = net { ask(post("$kind/$code/report", JSONObject())); Unit }
    suspend fun delete(kind: String, code: String, key: String): Unit = net { ask(Request.Builder().url("$BASE/$kind/$code").delete().header("X-Key", key).build()); Unit }

    // ---------------------------------------------------------------- One Roof

    suspend fun newRoof(room: String, title: String, host: String): Pair<String, String> { val token = push(); return net { val r = ask(post("roof", JSONObject().put("room", room).put("title", title).put("host", host).put("push", token))); r.getString("code") to r.optString("key") } }
    /** a guest's clip comes into the room; the answer: the guest's number and the key to take it out again */
    suspend fun addGuest(code: String, upload: String, name: String, place: String, info: JSONObject): Pair<String, String> = net { val r = ask(post("roof/$code/guest", JSONObject().put("up", upload).put("name", name).put("place", place).put("info", info))); r.getString("id") to r.optString("key") }
    suspend fun getRoof(code: String): RoofRoom = net { roof(ask(Request.Builder().url("$BASE/roof/$code").build())) }
    internal fun roof(j: JSONObject) = RoofRoom(j.getString("code"), j.optString("room"), j.optString("title"), j.optString("host"), j.getJSONArray("guests").objects().map { RoofGuest(it.getString("id"), it.optString("name"), it.optString("place"), it.getString("url"), it.optJSONObject("info") ?: JSONObject()) })
    suspend fun removeGuest(code: String, id: String, key: String): Unit = net { ask(Request.Builder().url("$BASE/roof/$code/guest/$id").delete().header("X-Key", key).build()); Unit }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
}
