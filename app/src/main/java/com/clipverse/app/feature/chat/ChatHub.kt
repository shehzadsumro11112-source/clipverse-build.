package com.clipverse.app.feature.chat

import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.push.ChatPush
import com.clipverse.app.core.util.UserCache
import com.clipverse.app.data.model.Chat
import com.clipverse.app.data.model.Chats
import com.clipverse.app.data.repository.ChatProblem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** The messages of the person who is logged in: the list of chats is live as long as the app is open. */
object ChatHub {
    data class Box(val chats: List<Chat> = emptyList(), val requests: List<Chat> = emptyList(), val loading: Boolean = true, val problem: String? = null) {
        /** new messages, without the ones of strangers */
        val unread: Int get() = chats.sumOf { it.unread.coerceAtMost(99) }
        val news: Boolean get() = unread > 0 || requests.any { it.unread > 0 }
    }

    private val now = MutableStateFlow(Box()); val box: StateFlow<Box> = now
    /** whom I follow and whom I blocked: decides what is a request and what is not shown */
    private val follow = MutableStateFlow<Set<String>>(emptySet()); val following: StateFlow<Set<String>> = follow
    private val block = MutableStateFlow<Set<String>>(emptySet()); val blocked: StateFlow<Set<String>> = block
    /** the person whose chat is on the screen: no notification for that one */
    @Volatile var openWith: String? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var who = ""; private var asked = 0L

    /** Runs while the app is in front; [me] = null: logged out. */
    suspend fun watch(me: String?) {
        if (me == null) { who = ""; now.value = Box(loading = false); follow.value = emptySet(); block.value = emptySet(); return }
        // asked again only after a while: the app comes to the front many times a day
        if (me != who || System.currentTimeMillis() - asked > 10 * 60_000L) { who = me; asked = System.currentTimeMillis(); people(me) }
        var bad = 0; var closed = false
        while (true) {
            try {
                combine(ServiceLocator.chats.chats(me), follow, block) { l, f, b -> sort(l, me, f, b) }.collect { now.value = it; bad = 0 }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { closed = (e as? ChatProblem)?.closed == true; now.value = now.value.copy(loading = false, problem = if (closed) CLOSED else e.message) }
            bad++; delay(if (closed) 600_000L else 4000L * bad.coerceAtMost(15))
        }
    }

    internal fun sort(l: List<Chat>, me: String, following: Set<String>, blocked: Set<String>): Box {
        val seen = l.filter { !it.hidden && it.other !in blocked && it.lastId.isNotEmpty() }.sortedByDescending { it.lastAt }
        val (yes, ask) = seen.partition { me in it.ok || it.other in following }; return Box(yes, ask, false)
    }

    private fun people(me: String) { scope.launch { val f = ServiceLocator.videos.loadFollowing(me); val b = ServiceLocator.videos.loadBlocked(me); if (who == me) { follow.value = f; block.value = b } } }
    fun followed(uid: String, on: Boolean) { follow.value = if (on) follow.value + uid else follow.value - uid }
    fun blocked(uid: String, on: Boolean = true) { block.value = if (on) block.value + uid else block.value - uid }

    /** Whom a video can be sent to: the people of the last chats, then the ones I follow. */
    fun friends(): List<String> = (now.value.chats.map { it.other } + follow.value).distinct()

    /** Sends words or a video and tells the phone of the other person. */
    suspend fun send(other: String, text: String, video: String = "", chat: Chat? = now.value.let { b -> (b.chats + b.requests).firstOrNull { it.other == other } }): Result<Unit> {
        val me = ServiceLocator.auth.user.value?.uid ?: return Result.failure(ChatProblem("Log in first."))
        if (me == other) return Result.failure(ChatProblem("This is you."))
        val r = ServiceLocator.chats.send(me, other, chat, text, video).map { id -> scope.launch { ChatPush.send(Chats.id(me, other), id) }; Unit }
        // the database does not know messages yet: then it is not the other person who says no
        return if ((r.exceptionOrNull() as? ChatProblem)?.closed == true && now.value.problem == CLOSED) Result.failure(ChatProblem(CLOSED, closed = true)) else r
    }

    suspend fun name(uid: String): String = UserCache.get(uid)?.name.orEmpty().ifBlank { "ClipVerse user" }

    const val CLOSED = "Messages are not open yet. They come in the next days."
}
