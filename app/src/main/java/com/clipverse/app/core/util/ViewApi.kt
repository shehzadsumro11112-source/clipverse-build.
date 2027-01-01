package com.clipverse.app.core.util

import com.clipverse.app.core.di.ServiceLocator
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Views are counted by ClipVerse's server. It decides which ones are REAL (a person with a login who watched for 3 seconds, once for each video);
 * points and money come only from those. The app only says which video was watched and for how long.
 */
object ViewApi {
    private const val URL = "https://account.clipverse.duckdns.org/views"
    internal const val WATCH = 3_000L
    private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val clock = WatchClock(scope, send = { id, ms -> send(id, ms) })

    /** the creator's own numbers */
    data class Mine(val real: Long, val earn: Long, val today: Long)
    /** for an admin; [odd] = tries that look like cheating */
    data class Creator(val real: Long, val earn: Long, val odd: Long)

    /** Somebody began to watch the public video [id]. The view goes to the server after 3 seconds, or when the next video begins. */
    fun begin(id: String) = clock.begin(id)

    private suspend fun token(): String = try { FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token.orEmpty() } catch (e: CancellationException) { throw e } catch (e: Exception) { "" }

    private suspend fun send(id: String, ms: Long) {
        val body = JSONObject().put("id", id).put("ms", ms).put("d", VisitTracker.deviceId(ServiceLocator.appContext)).toString()
        val req = Request.Builder().url(URL).post(body.toRequestBody("application/json".toMediaType()))
        token().let { if (it.isNotBlank()) req.header("Authorization", "Bearer $it") }
        val code = withContext(Dispatchers.IO) { try { client.newCall(req.build()).execute().use { it.code } } catch (e: IOException) { 0 } }
        // the server sleeps: the number under the video still goes up (never the real views)
        if (code == 0 || code == 404 || code >= 500) try { FirebaseFirestore.getInstance().document("videos/$id").update("views", FieldValue.increment(1)).await() } catch (e: CancellationException) { throw e } catch (e: Exception) { /* not important */ }
    }

    private suspend fun get(path: String): JSONObject? {
        val t = token(); if (t.isBlank()) return null
        return withContext(Dispatchers.IO) {
            try { client.newCall(Request.Builder().url(URL + path).header("Authorization", "Bearer $t").build()).execute().use { r -> if (r.isSuccessful) JSONObject(r.body?.string().orEmpty()) else null } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        }
    }

    suspend fun mine(): Mine? = get("/mine")?.let { Mine(it.optLong("real"), it.optLong("earn"), it.optLong("today")) }
    suspend fun creators(): Map<String, Creator>? = get("/creators")?.optJSONObject("creators")?.let { all ->
        all.keys().asSequence().associateWith { k -> all.getJSONObject(k).let { Creator(it.optLong("real"), it.optLong("earn"), it.optLong("odd")) } }
    }
}

/** One video at a time: [send] is called once for each begun video, after [WATCH] milliseconds or when the next one begins. */
internal class WatchClock(private val scope: CoroutineScope, private val now: () -> Long = System::currentTimeMillis, private val watch: Long = ViewApi.WATCH, private val send: suspend (String, Long) -> Unit) {
    private var job: Job? = null; private var id = ""; private var from = 0L

    @Synchronized fun begin(next: String) {
        if (next == id) return
        finish(); id = next; from = now()
        job = scope.launch { delay(watch + 100); done(next) }
    }
    @Synchronized private fun done(which: String) { if (id == which) finish() }
    private fun finish() {
        val was = id; if (was.isBlank()) return
        val ms = now() - from; id = ""; val old = job; job = null
        scope.launch { send(was, ms) }; old?.cancel()
    }
}
