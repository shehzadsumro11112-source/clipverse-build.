package com.clipverse.app.feature.search

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.find.Find
import com.clipverse.app.core.find.PeoplePool
import com.clipverse.app.core.find.Person
import com.clipverse.app.core.find.Tags
import com.clipverse.app.core.find.VideoPool
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.feature.chat.ChatHub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What was looked for lately, on this phone. */
object LastSearches {
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("cv_lists", Context.MODE_PRIVATE)
    fun all(c: Context): List<String> = p(c).getString("searches", "").orEmpty().split('\n').filter { it.isNotBlank() }
    private fun put(c: Context, l: List<String>) = p(c).edit().putString("searches", l.joinToString("\n")).apply()
    fun add(c: Context, q: String): List<String> { val w = q.trim().replace('\n', ' ').take(60); if (w.length < 2) return all(c); return (listOf(w) + all(c).filter { !it.equals(w, true) }).take(12).also { put(c, it) } }
    fun remove(c: Context, q: String): List<String> = all(c).filter { it != q }.also { put(c, it) }
    fun clear(c: Context): List<String> = emptyList<String>().also { put(c, it) }
}

/** the hashtag that the next post starts with ("Use this hashtag") */
object NextPost { var tag: String? = null }

class SearchViewModel : ViewModel() {
    class Results(val query: String, val videos: List<ShortVideo>, val people: List<Person>, val tags: List<Tags.Count>) { val empty: Boolean get() = videos.isEmpty() && people.isEmpty() && tags.isEmpty() }

    var typed by mutableStateOf(""); private set
    var tab by mutableStateOf("Top")
    var results by mutableStateOf<Results?>(null); private set
    /** older videos are being looked through */
    var looking by mutableStateOf(false); private set
    var recent by mutableStateOf(LastSearches.all(ServiceLocator.appContext)); private set
    var trending by mutableStateOf<List<Tags.Count>>(emptyList()); private set
    var popular by mutableStateOf<List<ShortVideo>>(emptyList()); private set
    var loading by mutableStateOf(true); private set
    var problem by mutableStateOf(false); private set
    private var job: Job? = null

    init { load() }

    fun load() {
        loading = true; problem = false
        viewModelScope.launch {
            try { coroutineScope { val p = async { try { PeoplePool.start() } catch (e: CancellationException) { throw e } catch (e: Exception) { } }; VideoPool.start(); first(); p.await() } } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = VideoPool.videos.value.isEmpty(); first() }
            loading = false; if (typed.isNotBlank()) type(typed)
        }
    }
    private suspend fun first() {
        val all = clean(VideoPool.videos.value); val now = System.currentTimeMillis()
        val (t, p) = withContext(Dispatchers.Default) { Tags.trending(all, now, 10) to all.sortedByDescending { (it.views + it.likedBy.size * 5.0 + it.comments.size * 8) * Math.pow(.5, (now - it.createdAt) / 86_400_000.0 / 21) }.take(18) }; trending = t; popular = p
    }
    private fun clean(l: List<ShortVideo>): List<ShortVideo> { val b = ChatHub.blocked.value; return if (b.isEmpty()) l else l.filter { it.uid !in b } }

    fun type(text: String) {
        val new = text.take(60); val same = new.trim() == typed.trim(); typed = new; if (same && results != null) return
        job?.cancel(); looking = false; val q = new.trim(); if (q.isEmpty()) { results = null; tab = "Top"; return }
        job = viewModelScope.launch {
            delay(180); show(q)
            coroutineScope {
                // the database is asked only for what the phone does not know
                launch { if (Find.words(q).any { it.length >= 2 } && (results?.people?.size ?: 0) < 4) { val l = ServiceLocator.profiles.peopleNamed(q.removePrefix("@")); if (l.isNotEmpty()) { PeoplePool.put(l); show(q) } } }
                launch { val t = Tags.clean(q); if (t.length >= 2 && (results?.videos?.size ?: 0) < 12) { delay(350); val l = ServiceLocator.videos.videosWithTag(t, 40); if (l.isNotEmpty()) { VideoPool.put(l); show(q) } } }
            }
            var n = 0; while (n++ < 3 && !VideoPool.complete && (results?.videos?.size ?: 0) < 12) older(q)
        }
    }

    private suspend fun older(q: String): Boolean { looking = true; try { delay(300); val more = VideoPool.more(); show(q); return more } catch (e: CancellationException) { throw e } catch (e: Exception) { return false } finally { looking = false } }
    /** the end of the list was reached */
    fun more() { val q = typed.trim(); if (q.isEmpty() || looking || VideoPool.complete || job?.isActive == true) return; job = viewModelScope.launch { older(q) } }
    val canLookOlder: Boolean get() = !VideoPool.complete

    private suspend fun show(q: String) {
        val all = clean(VideoPool.videos.value); val known = PeoplePool.people.value; val b = ChatHub.blocked.value; val now = System.currentTimeMillis()
        val r = withContext(Dispatchers.Default) {
            val made = all.groupingBy { it.uid }.eachCount(); val people = LinkedHashMap<String, Person>(); known.forEach { people[it.uid] = it }
            all.forEach { if (it.uid.isNotBlank() && it.uid !in people) people[it.uid] = Person(it.uid, it.user) }
            val only = q.startsWith("#")
            Results(q, Find.videos(q, all, now), if (only) emptyList() else Find.people(q, people.values.filter { it.uid !in b }, made), if (q.startsWith("@")) emptyList() else Find.tags(q, all))
        }
        if (q == typed.trim()) results = r
    }

    /** something was opened from the results: that search is worth remembering */
    fun done() { val q = typed.trim(); if (q.isNotEmpty()) recent = LastSearches.add(ServiceLocator.appContext, q) }
    fun forget(q: String) { recent = LastSearches.remove(ServiceLocator.appContext, q) }
    fun forgetAll() { recent = LastSearches.clear(ServiceLocator.appContext) }
}

/** Everything with one hashtag. */
class TagViewModel : ViewModel() {
    var tag by mutableStateOf(""); private set
    var videos by mutableStateOf<List<ShortVideo>>(emptyList()); private set
    var loading by mutableStateOf(true); private set
    var problem by mutableStateOf(false); private set
    private var job: Job? = null

    fun open(t: String) { if (t == tag) return; tag = t; videos = emptyList(); load() }
    fun load() {
        loading = true; problem = false; val t = tag; job?.cancel()
        job = viewModelScope.launch {
            show(t)
            try {
                VideoPool.start(); show(t); VideoPool.put(ServiceLocator.videos.videosWithTag(t, 100)); show(t)
                var n = 0; while (n++ < 5 && !VideoPool.complete && videos.size < 60) { VideoPool.more(); show(t) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = videos.isEmpty() }
            loading = false
        }
    }
    private fun show(t: String) { val b = ChatHub.blocked.value; videos = VideoPool.videos.value.filter { it.uid !in b && t in Tags.of(it) } }
}
