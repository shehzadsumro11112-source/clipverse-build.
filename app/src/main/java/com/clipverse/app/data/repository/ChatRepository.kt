package com.clipverse.app.data.repository

import com.clipverse.app.data.model.Chat
import com.clipverse.app.data.model.Chats
import com.clipverse.app.data.model.Msg
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/** the message that was not accepted, in words for the person who wrote it */
class ChatProblem(message: String, val closed: Boolean = false) : Exception(message)

/** Messages between two people. All flows are live; they end with a [ChatProblem] when the database says no. */
interface ChatRepository {
    fun chats(me: String): Flow<List<Chat>>
    /** null = nobody has written yet */
    fun chat(me: String, other: String): Flow<Chat?>
    fun messages(id: String, count: Int): Flow<List<Msg>>
    suspend fun send(me: String, other: String, chat: Chat?, text: String, video: String = ""): Result<String>
    suspend fun accept(me: String, id: String): Result<Unit>
    suspend fun read(me: String, id: String)
    suspend fun heart(me: String, id: String, msg: String, on: Boolean): Result<Unit>
    /** takes my own message back (for both) */
    suspend fun takeBack(me: String, chat: Chat, msg: Msg): Result<Unit>
    /** the chat disappears for me; the other person keeps it */
    suspend fun clear(me: String, id: String): Result<Unit>
    suspend fun report(me: String, other: String, id: String, reason: String, words: String): Result<Unit>
}

class FirestoreChatRepository(private val db: FirebaseFirestore = FirebaseFirestore.getInstance()) : ChatRepository {
    private fun ref(id: String) = db.collection("chats").document(id)

    override fun chats(me: String): Flow<List<Chat>> = callbackFlow {
        val l = db.collection("chats").whereArrayContains("u", me).limit(200).addSnapshotListener { s, e ->
            if (e != null) close(problem(e)) else if (s != null) trySend(s.documents.mapNotNull { parse(it, me) }.sortedByDescending { it.lastAt })
        }
        awaitClose { l.remove() }
    }

    override fun chat(me: String, other: String): Flow<Chat?> = callbackFlow {
        val l = ref(Chats.id(me, other)).addSnapshotListener { s, e -> if (e != null) close(problem(e)) else if (s != null) trySend(if (s.exists()) parse(s, me) else null) }
        awaitClose { l.remove() }
    }

    override fun messages(id: String, count: Int): Flow<List<Msg>> = callbackFlow {
        val l = ref(id).collection("msgs").orderBy("at", Query.Direction.DESCENDING).limit(count.toLong()).addSnapshotListener(MetadataChanges.INCLUDE) { s, e ->
            if (e != null) close(problem(e)) else if (s != null) trySend(s.documents.mapNotNull(::message).sortedBy { it.at })
        }
        awaitClose { l.remove() }
    }

    override suspend fun send(me: String, other: String, chat: Chat?, text: String, video: String): Result<String> {
        val id = Chats.id(me, other)
        val first = try { write(me, other, id, chat, text, video) } catch (e: CancellationException) { throw e } catch (e: Exception) { e }
        if (first is String) return Result.success(first)
        // both wrote at the same moment, or this phone knew an older state: look again and try once more
        val again = if ((first as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) try { ref(id).get(Source.SERVER).await().let { if (it.exists()) parse(it, me) else null } } catch (e: CancellationException) { throw e } catch (e: Exception) { null } else null
        if (again != null && again != chat) try { return Result.success(write(me, other, id, again, text, video)) } catch (e: CancellationException) { throw e } catch (e: Exception) { return Result.failure(problem(e)) }
        return Result.failure(problem(first as Exception))
    }

    private suspend fun write(me: String, other: String, id: String, chat: Chat?, text: String, video: String): String {
        val m = ref(id).collection("msgs").document(); val kind = if (video.isBlank()) "t" else "v"; val words = text.trim().take(Chats.LONGEST)
        val last = mapOf("id" to m.id, "by" to me, "t" to words.take(90), "k" to kind, "at" to FieldValue.serverTimestamp())
        val b = db.batch()
        if (chat == null) b.set(ref(id), mapOf("u" to id.split('_'), "by" to me, "ok" to listOf(me), "n" to mapOf(me to 0, other to 1), "last" to last, "wait" to 1, "made" to FieldValue.serverTimestamp()))
        else {
            val c = ArrayList<Any?>(); c += FieldPath.of("last"); c += last; c += FieldPath.of("n", other); c += FieldValue.increment(1); c += FieldPath.of("n", me); c += 0
            if (me !in chat.ok) { c += FieldPath.of("ok"); c += FieldValue.arrayUnion(me) } else if (other !in chat.ok) { c += FieldPath.of("wait"); c += FieldValue.increment(1) }
            b.update(ref(id), c[0] as FieldPath, c[1], *c.drop(2).toTypedArray())
        }
        val body = hashMapOf<String, Any>("from" to me, "t" to words, "k" to kind, "at" to FieldValue.serverTimestamp()); if (video.isNotBlank()) body["v"] = video
        b.set(m, body); b.commit().await(); return m.id
    }

    override suspend fun accept(me: String, id: String) = safe { ref(id).update("ok", FieldValue.arrayUnion(me)).await() }
    override suspend fun read(me: String, id: String) { safe { ref(id).update(FieldPath.of("n", me), 0).await() } }
    override suspend fun heart(me: String, id: String, msg: String, on: Boolean) = safe { ref(id).collection("msgs").document(msg).update("lk", if (on) FieldValue.arrayUnion(me) else FieldValue.arrayRemove(me)).await() }
    override suspend fun takeBack(me: String, chat: Chat, msg: Msg) = safe {
        val b = db.batch(); b.delete(ref(chat.id).collection("msgs").document(msg.id))
        if (chat.lastId == msg.id) b.update(ref(chat.id), FieldPath.of("last", "t"), "Message deleted", FieldPath.of("last", "k"), "x")
        b.commit().await()
    }
    override suspend fun clear(me: String, id: String) = safe { ref(id).update(FieldPath.of("gone", me), FieldValue.serverTimestamp(), FieldPath.of("n", me), 0).await() }
    override suspend fun report(me: String, other: String, id: String, reason: String, words: String) = safe {
        db.collection("reports").document(me + "_chat_" + other).set(hashMapOf<String, Any>("vid" to "", "owner" to other, "by" to me, "reason" to reason, "comment" to words.take(600), "kind" to "chat", "createdAt" to FieldValue.serverTimestamp())).await()
    }

    private suspend fun safe(f: suspend () -> Unit): Result<Unit> = try { f(); Result.success(Unit) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(problem(e)) }

    private fun problem(e: Exception): ChatProblem = when ((e as? FirebaseFirestoreException)?.code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED -> ChatProblem("This message could not be sent. The person may not take new messages.", closed = true)
        else -> ChatProblem("Check your internet and try again.")
    }

    companion object {
        private fun time(x: Any?): Long = (x as? com.google.firebase.Timestamp)?.toDate()?.time ?: 0L
        internal fun parse(d: DocumentSnapshot, me: String): Chat? = try { read(d.id, d.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE).orEmpty(), me) } catch (e: Exception) { null }

        internal fun read(id: String, m: Map<String, Any?>, me: String): Chat? {
            val u = (m["u"] as? List<*>)?.filterIsInstance<String>().orEmpty(); if (u.size != 2 || me !in u) return null; val other = u.first { it != me }
            val n = m["n"] as? Map<*, *>; val last = m["last"] as? Map<*, *> ?: return null
            return Chat(id, other, m["by"] as? String ?: "", (m["ok"] as? List<*>)?.filterIsInstance<String>()?.toSet() ?: emptySet(), (n?.get(me) as? Number)?.toInt() ?: 0, (n?.get(other) as? Number)?.toInt() ?: 0,
                last["id"] as? String ?: "", last["by"] as? String ?: "", last["t"] as? String ?: "", last["k"] as? String ?: "t", time(last["at"]), (m["wait"] as? Number)?.toInt() ?: 0, time((m["gone"] as? Map<*, *>)?.get(me)))
        }
        internal fun message(d: DocumentSnapshot): Msg? = try {
            val m = d.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE).orEmpty()
            Msg(d.id, m["from"] as? String ?: "", m["t"] as? String ?: "", m["v"] as? String ?: "", time(m["at"]), (m["lk"] as? List<*>)?.filterIsInstance<String>()?.toSet() ?: emptySet(), d.metadata.hasPendingWrites())
        } catch (e: Exception) { null }
    }
}
