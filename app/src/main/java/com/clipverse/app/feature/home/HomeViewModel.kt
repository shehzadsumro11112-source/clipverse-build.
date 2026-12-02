package com.clipverse.app.feature.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.feature.upload.UploadManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Home = the list of Long videos (newest first), loaded page by page. */
class HomeViewModel : ViewModel() {
    private val repo = ServiceLocator.videos

    var items by mutableStateOf<List<ShortVideo>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var cursor: Any? = null
    private var endReached = false
    private var loadingMore = false

    init {
        load()
        // a new video was just uploaded: refresh the list
        viewModelScope.launch {
            var first = true
            UploadManager.published.collect { if (first) first = false else load() }
        }
    }

    fun load() {
        viewModelScope.launch {
            loading = true
            error = null
            try {
                cursor = null
                endReached = false
                val acc = LinkedHashMap<String, ShortVideo>()
                fetchInto(acc, 8)
                items = acc.values.toList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Could not load videos. Check your internet and try again."
            }
            loading = false
        }
    }

    fun loadMore() {
        if (loadingMore || endReached || loading) return
        loadingMore = true
        viewModelScope.launch {
            try {
                val acc = LinkedHashMap<String, ShortVideo>()
                items.forEach { acc[it.id] = it }
                fetchInto(acc, acc.size + 6)
                items = acc.values.toList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // next scroll tries again
            }
            loadingMore = false
        }
    }

    private suspend fun fetchInto(acc: MutableMap<String, ShortVideo>, wanted: Int) {
        var tries = 0
        while (acc.size < wanted && !endReached && tries < 6) {
            val page = repo.loadLongs(cursor, 20)
            page.items.forEach { acc[it.id] = it }
            cursor = page.cursor
            endReached = page.endReached
            tries++
        }
    }
}
