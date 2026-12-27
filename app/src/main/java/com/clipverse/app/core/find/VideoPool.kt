package com.clipverse.app.core.find

import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.data.model.ShortVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The public videos that Search and the hashtag pages look through. They are asked for once and stay while the app is open: first the newest
 * and the most watched ones, older ones only when somebody looks for something that is not there yet. What the feeds load is added too.
 */
object VideoPool {
    private const val PAGE = 60; private const val MOST = 700
    private val map = LinkedHashMap<String, ShortVideo>(); private val flow = MutableStateFlow<List<ShortVideo>>(emptyList())
    val videos: StateFlow<List<ShortVideo>> = flow
    private var cursor: Any? = null; private var begun = false; private val one = Mutex()
    /** every video of ClipVerse is here (or as many as a phone should hold) */
    @Volatile var complete = false; private set

    fun put(list: Collection<ShortVideo>) { if (list.isEmpty()) return; synchronized(map) { list.forEach { if (it.isPublic) map[it.id] = it }; flow.value = map.values.toList() } }
    fun change(id: String, f: (ShortVideo) -> ShortVideo) { synchronized(map) { map[id]?.let { map[id] = f(it); flow.value = map.values.toList() } } }
    fun drop(id: String) { synchronized(map) { if (map.remove(id) != null) flow.value = map.values.toList() } }
    fun get(id: String): ShortVideo? = synchronized(map) { map[id] }

    /** the first load; throws when there is no internet */
    suspend fun start() = one.withLock {
        if (begun) return@withLock
        coroutineScope { val top = async { ServiceLocator.videos.loadTop(40) }; page(); put(top.await()) }; begun = true
    }

    /** the next older ones; false = there is nothing more */
    suspend fun more(): Boolean = one.withLock { if (complete) false else { page(); true } }

    private suspend fun page() {
        val p = ServiceLocator.videos.loadNewest(cursor, PAGE); cursor = p.cursor ?: cursor; put(p.items); complete = p.endReached || p.cursor == null || synchronized(map) { map.size } >= MOST
    }

    /** One video, from here or from the server. */
    suspend fun find(id: String): ShortVideo? = get(id) ?: try { ServiceLocator.videos.getVideo(id)?.also { put(listOf(it)) } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    internal fun clear() { synchronized(map) { map.clear(); flow.value = emptyList() }; cursor = null; begun = false; complete = false }
}
