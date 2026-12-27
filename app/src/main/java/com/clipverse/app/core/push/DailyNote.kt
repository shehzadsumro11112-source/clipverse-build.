package com.clipverse.app.core.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.taste.TasteStore
import com.clipverse.app.core.util.ShareLinks
import com.clipverse.app.core.util.TestPhone
import com.clipverse.app.data.model.ShortVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * One note a day, and only for somebody who has not been in the app: a video of the own that passed a round number of views, or else a video this
 * person may like. It is chosen here on the phone, with what the phone has learned (see [com.clipverse.app.core.taste.Taste]); nobody is told
 * what was chosen. Who does not come back hears less and less, and after eight notes nothing more. When: see [NotePlan].
 */
object DailyNote {
    private const val WORK = "daily_note"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("cv_notes", Context.MODE_PRIVATE)

    private fun hours(c: Context): IntArray { val l = p(c).getString("hours", "").orEmpty().split(','); return IntArray(24) { l.getOrNull(it)?.toIntOrNull() ?: 0 } }

    /** The app is in front: the person is here, so there is nothing to tell before tomorrow. */
    fun opened(ctx: Context) {
        val app = ctx.applicationContext; val s = p(app); val now = System.currentTimeMillis()
        PushChannel.clear(app, Note.PICKS, Note.MINE)
        if (now - s.getLong("last_open", 0L) in 0 until 600_000L) return
        val h = hours(app); h[Calendar.getInstance().get(Calendar.HOUR_OF_DAY)]++; if (h.sum() > 80) for (i in h.indices) h[i] /= 2      // what is long ago counts less
        s.edit().putString("hours", h.joinToString(",")).putLong("last_open", now).putInt("ignored", 0).apply()
        scope.launch { runCatching { plan(app) } }
    }

    /** The next look. [after] = asked for by the job that is running: the new one waits for its end. */
    fun plan(ctx: Context, after: Boolean = false) {
        val app = ctx.applicationContext
        // the computers that try a new version get no note, unless they are there to try just this
        if (TestPhone.here(app) && android.provider.Settings.Global.getInt(app.contentResolver, "clipverse_try_notes", 0) != 1) return
        val work = WorkManager.getInstance(app)
        if (!Notes.on(app, Note.PICKS) && !Notes.on(app, Note.MINE)) { if (!after) work.cancelUniqueWork(WORK); return }
        val s = p(app); val now = System.currentTimeMillis()
        // not all phones ask in the same minute
        val minute = s.getInt("minute", -1).takeIf { it >= 0 } ?: (0..54).random().also { s.edit().putInt("minute", it).apply() }
        val at = NotePlan.next(now, s.getLong("last_open", now), s.getLong("last_note", 0L), s.getInt("ignored", 0), hours(app), minute, TimeZone.getDefault()) ?: return
        val job = OneTimeWorkRequest.Builder(DailyNoteWorker::class.java).setInitialDelay(at - now, TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        work.enqueueUniqueWork(WORK, if (after) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE, job)
    }

    /** The job: which note came, or null. Throws when there is no internet. */
    internal suspend fun run(ctx: Context, now: Long = System.currentTimeMillis()): Note? {
        val s = p(ctx); if (!PushChannel.may(ctx) || !NotePlan.now(now, s.getLong("last_open", now), s.getLong("last_note", 0L), TimeZone.getDefault())) return null
        val me = ServiceLocator.auth.user.value?.uid
        val came = (if (me != null && Notes.on(ctx, Note.MINE)) mine(ctx, me) else null) ?: (if (Notes.on(ctx, Note.PICKS)) pick(ctx, me, now) else null)
        if (came != null) s.edit().putLong("last_note", now).putInt("ignored", s.getInt("ignored", 0) + 1).apply()
        return came
    }

    /** Settings > "See an example": the same note at once. */
    suspend fun example(ctx: Context): Boolean = try { pick(ctx.applicationContext, ServiceLocator.auth.user.value?.uid, System.currentTimeMillis(), example = true) != null } catch (e: CancellationException) { throw e } catch (e: Exception) { false }

    // ---------------------------------------------------------------- the own videos

    private suspend fun mine(ctx: Context, me: String): Note? {
        val s = p(ctx); val key = "marks_$me"
        val old = s.getString(key, null)?.split(';')?.mapNotNull { l -> l.split('=').takeIf { it.size == 2 }?.let { it[0] to (it[1].toLongOrNull() ?: 0L) } }?.toMap()
        val list = ServiceLocator.profiles.videosBy(me); val new = list.associate { it.id to NotePlan.mark(it.views) }.filterValues { it > 0 }
        s.edit().putString(key, new.entries.joinToString(";") { "${it.key}=${it.value}" }).apply()
        if (old == null) return null                                                            // the first look: what was there before is no news
        val v = list.filter { (new[it.id] ?: 0L) > (old[it.id] ?: 0L) }.maxByOrNull { it.views } ?: return null
        val n = String.format(Locale.US, "%,d", new[v.id]); val words = v.headline.trim().take(60)
        val body = (if (words.isEmpty()) "It has " else "\"$words\" has ") + String.format(Locale.US, "%,d views now.", v.views)
        return if (PushChannel.note(ctx, Note.MINE, "Your video passed $n views 🎉", body, v.id, picture(v.id))) Note.MINE else null
    }

    // ---------------------------------------------------------------- a video this person may like

    private suspend fun pick(ctx: Context, me: String?, now: Long, example: Boolean = false): Note? {
        val s = p(ctx); val before = s.getString("picked", "").orEmpty().split(',').filter { it.isNotBlank() }
        val shut = if (me == null) emptySet() else ServiceLocator.videos.loadBlocked(me); val follows = if (me == null) emptySet() else ServiceLocator.videos.loadFollowing(me)
        val taste = TasteStore.of(ctx, me).copy(); val newest = ServiceLocator.videos.loadNewest(null, 30).items
        fun allowed(v: ShortVideo) = v.isPublic && v.uid != me && v.uid !in shut && v.id !in taste.never && !v.crMuted && v.url.isNotBlank()
        fun fits(v: ShortVideo) = allowed(v) && v.id !in taste.seen && v.id !in before
        var list = newest.filter(::fits); if (list.size < 3) list = (list + ServiceLocator.videos.loadTop(20).filter(::fits)).distinctBy { it.id }
        if (list.isEmpty() && example) list = newest.filter(::allowed)
        val v = taste.line(list, follows, now, emptyList(), (now / 86_400_000L).toInt()).firstOrNull() ?: return null
        val since = s.getLong("last_open", now); val fresh = newest.count { it.createdAt > since && allowed(it) }
        val title = if (fresh >= 2) "$fresh${if (fresh >= newest.size && fresh >= 30) "+" else ""} new videos on ClipVerse" else "A video you may like"
        val words = v.headline.replace('\n', ' ').trim(); val who = "@" + v.user.ifBlank { "somebody" }
        val body = if (words.isEmpty()) "$who made it. Tap to watch." else "$who: $words".let { if (it.length > 110) it.take(108).trimEnd() + "…" else it }
        if (!PushChannel.note(ctx, Note.PICKS, title, body, v.id, picture(v.id))) return null
        if (!example) s.edit().putString("picked", (before + v.id).takeLast(80).joinToString(",")).apply()
        return Note.PICKS
    }

    suspend fun picture(id: String): Bitmap? = pictures(id)
    /** tests put something else here, so they ask no server */
    @Volatile internal var pictures: suspend (String) -> Bitmap? = ::fromServer

    /** The wide picture of a public video from ClipVerse's server (the one that WhatsApp shows too); null when there is none. */
    private suspend fun fromServer(id: String): Bitmap? = withTimeoutOrNull(16_000) {
        withContext(Dispatchers.IO) {
            runCatching {
                val c = URL("${ShareLinks.BASE}/t/$id.jpg").openConnection() as HttpURLConnection; c.connectTimeout = 5000; c.readTimeout = 11_000
                try { val b = c.inputStream.use { it.readBytes() }; if (b.size > 2_000_000) null else BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })?.takeIf { it.width > it.height } } finally { c.disconnect() }
            }.getOrNull()
        }
    }
}

class DailyNoteWorker(c: Context, w: WorkerParameters) : Worker(c, w) {
    override fun doWork(): Result = runBlocking {
        try { DailyNote.run(applicationContext) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { if (runAttemptCount < 2) return@runBlocking Result.retry() }      // no internet: once more a little later
        DailyNote.plan(applicationContext, after = true); Result.success()
    }
}

/** "Turn these off" on the note itself */
class NoteOff : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val n = Note.entries.firstOrNull { it.key == i.getStringExtra("note") } ?: return
        Notes.set(c, n, false); NotificationManagerCompat.from(c).cancel(n.key, 0); runCatching { DailyNote.plan(c) }
        Toast.makeText(c, "\"${n.title}\" is off. You can turn it on again in Settings › Notifications.", Toast.LENGTH_LONG).show()
    }
}
