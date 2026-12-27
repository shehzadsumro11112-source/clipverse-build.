package com.clipverse.app.data.model

/**
 * One conversation of two people, `chats/{uidA_uidB}`. [ok] = who has said yes to it: somebody who gets a message from a stranger decides first.
 * [wait] = how many messages were written before that (at most [Chats.FIRST]).
 */
data class Chat(
    val id: String,
    val other: String,
    val by: String,
    val ok: Set<String>,
    val unread: Int,
    /** messages that the other person has not read yet */
    val notSeen: Int,
    val lastId: String,
    val lastBy: String,
    val lastText: String,
    val lastKind: String,
    val lastAt: Long,
    val wait: Int,
    /** I deleted this chat for myself: only newer messages are shown */
    val goneAt: Long = 0L
) {
    val hidden: Boolean get() = goneAt > 0 && lastAt <= goneAt
}

/** One message, `chats/{id}/msgs/{id}`: words, or a ClipVerse video ([video] = its id). */
data class Msg(
    val id: String,
    val from: String,
    val text: String,
    val video: String,
    val at: Long,
    val hearts: Set<String> = emptySet(),
    val sending: Boolean = false
)

object Chats {
    /** a stranger can write so many messages until the other person says yes */
    const val FIRST = 3
    const val LONGEST = 1000
    fun id(a: String, b: String) = if (a < b) "${a}_$b" else "${b}_$a"
    fun other(id: String, me: String) = id.split('_').firstOrNull { it != me }.orEmpty()
    fun chat(id: String): Boolean = Regex("^[A-Za-z0-9]{4,128}_[A-Za-z0-9]{4,128}$").matches(id)
}

/** Safe Mode: who may start to write to me. People I already talk with are not touched by it. */
enum class ChatRule(val key: String, val label: String) {
    EVERYONE("all", "Everyone"), FOLLOWED("followed", "People I follow"), OFF("off", "No one");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: EVERYONE }
}
