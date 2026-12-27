package com.clipverse.app.core.taste

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** Keeps the [Taste] of every person who uses this phone in a small file of the app (also of somebody without an account). */
object TasteStore {
    private const val GUEST = "guest"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var who = ""; private var now: Taste? = null; private var saving: Job? = null

    private fun file(c: Context, id: String) = File(c.applicationContext.filesDir, "taste_${id.filter { it.isLetterOrDigit() }}.txt")
    private fun today() = System.currentTimeMillis() / 86_400_000L

    /** The taste of this person. Who joins after watching as a guest takes the taste along. */
    @Synchronized fun of(c: Context, uid: String?): Taste {
        val id = uid?.ifBlank { null } ?: GUEST; now?.let { if (who == id) return it }
        flush(c)
        val f = file(c, id); val g = file(c, GUEST); val from = if (!f.exists() && id != GUEST && g.exists()) g else f
        val t = runCatching { if (from.exists()) Taste.read(from.readText()) else Taste() }.getOrDefault(Taste()); t.fade(today())
        who = id; now = t; return t
    }

    /** A few seconds after the last change it is written down. */
    @Synchronized fun changed(c: Context) { saving?.cancel(); val app = c.applicationContext; saving = scope.launch { delay(2500); flush(app) } }

    @Synchronized fun flush(c: Context) {
        val t = now ?: return; val f = file(c, who); runCatching { val part = File(f.path + ".part"); part.writeText(t.write()); if (!part.renameTo(f)) { part.copyTo(f, true); part.delete() } }
    }

    /** Settings > "Start For You again" */
    @Synchronized fun forget(c: Context) { saving?.cancel(); val t = now; if (t != null) { t.people.clear(); t.tags.clear(); t.sounds.clear(); t.seen.clear(); t.never.clear() }; file(c, who.ifEmpty { GUEST }).delete() }
}
