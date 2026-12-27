package com.clipverse.app.core.find

import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.data.model.ProfileUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** People that this app start already knows (Home loads them for its first row); Search looks here first and asks the server only for more. */
object PeoplePool {
    private val map = LinkedHashMap<String, Person>(); private val flow = MutableStateFlow<List<Person>>(emptyList()); val people: StateFlow<List<Person>> = flow
    private val one = Mutex(); private var begun = false

    fun put(list: Collection<Person>) { if (list.isEmpty()) return; synchronized(map) { for (p in list) { val old = map[p.uid]; if (old == null || p.photo.isNotBlank() || p.bio.isNotBlank()) map[p.uid] = p }; flow.value = map.values.toList() } }
    fun putUsers(list: Collection<ProfileUser>) { begun = begun || list.isNotEmpty(); put(list.filter { it.uid.isNotBlank() && it.name.isNotBlank() }.map { Person(it.uid, it.name, it.photo, it.verified, it.bio) }) }
    suspend fun start() = one.withLock { if (!begun) putUsers(ServiceLocator.profiles.loadRecentUsers(300)) }
    internal fun clear() { synchronized(map) { map.clear(); flow.value = emptyList() }; begun = false }
}
