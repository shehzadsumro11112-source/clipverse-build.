package com.clipverse.app.data.repository

import com.clipverse.app.data.model.ProfileUser
import com.clipverse.app.data.model.ShortVideo
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

class FirestoreProfileRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) : ProfileRepository {

    override suspend fun loadUser(uid: String): ProfileUser? {
        val d = db.collection("users").document(uid).get().await()
        if (!d.exists()) return null
        return ProfileUser(
            uid = uid,
            name = d.getString("name").orEmpty().ifBlank { d.getString("displayName").orEmpty() },
            photo = d.getString("photo").orEmpty().ifBlank { d.getString("photoURL").orEmpty() },
            cover = d.getString("cover").orEmpty(),
            bio = d.getString("bio").orEmpty(),
            verified = d.getBoolean("verified") == true,
            isPrivate = d.getBoolean("private") == true,
            following = (d.get("following") as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
            exists = true
        )
    }

    override suspend fun loadRecentUsers(limit: Int): List<ProfileUser> = try {
        db.collection("users").orderBy("joined", Query.Direction.DESCENDING).limit(limit.toLong())
            .get().await().documents.map { d ->
                ProfileUser(
                    uid = d.id,
                    name = d.getString("name").orEmpty().ifBlank { d.getString("displayName").orEmpty() }.ifBlank { "User" },
                    photo = d.getString("photo").orEmpty().ifBlank { d.getString("photoURL").orEmpty() },
                    cover = "",
                    bio = "",
                    verified = d.getBoolean("verified") == true,
                    isPrivate = d.getBoolean("private") == true,
                    following = emptyList(),
                    exists = true
                )
            }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    override suspend fun countFollowers(uid: String): Long = try {
        db.collection("users").whereArrayContains("following", uid)
            .count().get(AggregateSource.SERVER).await().count
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        0L
    }

    override suspend fun videosBy(uid: String): List<ShortVideo> = list(db.collection("videos").whereEqualTo("uid", uid))
    override suspend fun likedBy(uid: String): List<ShortVideo> = list(db.collection("videos").whereArrayContains("likedBy", uid))
    override suspend fun savedBy(uid: String): List<ShortVideo> = list(db.collection("videos").whereArrayContains("savedBy", uid))

    private suspend fun list(q: Query): List<ShortVideo> =
        q.limit(100).get().await().documents
            .mapNotNull { parseVideo(it, onlyShort = false) }
            .sortedByDescending { it.createdAt }

    override suspend fun saveProfile(
        uid: String,
        name: String,
        bio: String,
        photo: String?,
        cover: String?
    ): Result<Unit> = try {
        val ref = db.collection("users").document(uid)
        val exists = ref.get().await().exists()
        val data = hashMapOf<String, Any>("name" to name, "bio" to bio)
        if (photo != null) {
            data["photo"] = photo
            data["photoURL"] = photo
        }
        if (cover != null) data["cover"] = cover
        if (!exists) { // same fields the website writes for a new person
            data["displayName"] = name
            data["following"] = emptyList<String>()
            data["joined"] = FieldValue.serverTimestamp()
            data["createdAt"] = FieldValue.serverTimestamp()
        }
        ref.set(data, SetOptions.merge()).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun setPrivate(uid: String, value: Boolean): Result<Unit> = try {
        db.collection("users").document(uid).set(mapOf("private" to value), SetOptions.merge()).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun loadNotifications(uid: String): List<com.clipverse.app.data.model.CvNotification> = try {
        db.collection("notifications").whereEqualTo("to", uid).limit(60).get().await().documents.map { d ->
            com.clipverse.app.data.model.CvNotification(
                id = d.id,
                from = d.getString("from").orEmpty(),
                name = d.getString("fromName").orEmpty().ifBlank { "Someone" },
                type = d.getString("type").orEmpty(),
                videoId = d.getString("vid").orEmpty(),
                text = d.getString("text").orEmpty(),
                read = d.getBoolean("read") == true,
                ts = try { d.getTimestamp("createdAt")?.toDate()?.time ?: 0L } catch (e: Exception) { 0L }
            )
        }.sortedByDescending { it.ts }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    override suspend fun markNotificationRead(id: String) {
        try {
            db.collection("notifications").document(id).update("read", true).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
        }
    }
}
