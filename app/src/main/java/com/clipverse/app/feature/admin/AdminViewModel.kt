package com.clipverse.app.feature.admin

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.core.di.ServiceLocator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class AdminViewModel : ViewModel() {
    internal val repo = AdminRepository()

    /** "loading", "denied" or "ready" */
    var phase by mutableStateOf("loading")
        private set
    var stats by mutableStateOf<AdminStats?>(null)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    init {
        refresh()
    }

    fun refresh() {
        if (refreshing) return
        val me = ServiceLocator.auth.user.value
        if (me == null) {
            phase = "denied"
            return
        }
        refreshing = true
        error = null
        viewModelScope.launch {
            try {
                if (!repo.isAdmin(me.uid)) {
                    phase = "denied"
                } else {
                    stats = repo.load()
                    phase = "ready"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Could not load the numbers. Check your internet and try again."
                if (stats != null) phase = "ready"
            }
            refreshing = false
        }
    }
}
