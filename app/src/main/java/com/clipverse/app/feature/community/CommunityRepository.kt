package com.clipverse.app.feature.community

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await

data class CPComment(val uid: String, val name: String, val text: String, val ts: Long)

data class CPost(
    val id: String,
    val uid: String,
    val name: String,
    val text: String,
    val img: String?,
    val likedBy: List<String>,
    val comments: List<CPComment>,
    val createdAt: Long
)

/** Verse Book posts: the SAME `community_posts` collection as the website (nothing changes in the backend). */
object CommunityRepository {
    private const val COLLECTION = "community_posts"
    private val db get() = FirebaseFirestore.getInstance()

    suspend fun load(): List<CPost> {
        val snap = db.collection(COLLECTION).orderBy("createdAt", Query.Direction.DESCENDING).limit(80).get().await()
        return snap.documents.map { d ->
            val liked = (d.get("likedBy") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            val comments = (d.get("comments") as? List<*>)?.mapNotNull { c ->
                val m = c as? Map<*, *> ?: return@mapNotNull null
                CPComment(
                    uid = m["uid"] as? String ?: "",
                    name = m["name"] as? String ?: "User",
                    text = m["text"] as? String ?: "",
                    ts = (m["ts"] as? Number)?.toLong() ?: 0L
                )
            } ?: emptyList()
            CPost(
                id = d.id,
                uid = d.getString("uid").orEmpty(),
                name = d.getString("name").orEmpty().ifBlank { "User" },
                text = d.getString("text").orEmpty(),
                img = d.getString("img")?.ifBlank { null },
                likedBy = liked,
                comments = comments,
                createdAt = d.getTimestamp("createdAt")?.toDate()?.time ?: System.currentTimeMillis()
            )
        }
    }

    suspend fun create(uid: String, name: String, text: String, img: String?) {
        val data = hashMapOf<String, Any?>(
            "uid" to uid,
            "name" to name,
            "text" to text,
            "img" to img,
            "likedBy" to emptyList<String>(),
            "comments" to emptyList<Any>(),
            "createdAt" to FieldValue.serverTimestamp()
        )
        db.collection(COLLECTION).add(data).await()
    }

    suspend fun setLike(id: String, uid: String, like: Boolean) {
        db.collection(COLLECTION).document(id)
            .update("likedBy", if (like) FieldValue.arrayUnion(uid) else FieldValue.arrayRemove(uid)).await()
    }

    suspend fun addComment(id: String, c: CPComment) {
        db.collection(COLLECTION).document(id)
            .update("comments", FieldValue.arrayUnion(hashMapOf<String, Any>("uid" to c.uid, "name" to c.name, "text" to c.text, "ts" to c.ts)))
            .await()
    }

    suspend fun delete(id: String) {
        db.collection(COLLECTION).document(id).delete().await()
    }
}
