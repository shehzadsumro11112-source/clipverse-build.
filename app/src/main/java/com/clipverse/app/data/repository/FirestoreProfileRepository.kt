package com.clipverse.app.data.repository

import com.clipverse.app.core.find.Person
import com.clipverse.app.data.model.ProfileUser
import com.clipverse.app.data.model.ShortVideo
import com.google.firebase.Timestamp
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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

    /**
     * Every user, newest first. Old accounts made before the "joined" date was saved are kept too (at the end), so no one
     * is left out of the Home row. No orderBy on purpose: Firestore would drop every document without "joined".
     */
    override suspend fun loadRecentUsers(limit: Int): List<ProfileUser> = try {
        db.collection("users").limit(limit.toLong()).get().await().documents
            .map { d ->
                val joined = (d.get("joined") as? com.google.firebase.Timestamp)?.toDate()?.time
                    ?: (d.get("joined") as? Number)?.toLong() ?: 0L
                joined to ProfileUser(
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
            .sortedByDescending { it.first }
            .map { it.second }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    override suspend fun ensureProfile(uid: String): Boolean {
        val u = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.takeIf { it.uid == uid } ?: return false
        val ref = db.collection("users").document(uid)
        val d = ref.get(com.google.firebase.firestore.Source.SERVER).await()
        val data = missingFields(uid, d.exists(), d.data.orEmpty(), u.displayName.orEmpty().trim(), u.photoUrl?.toString().orEmpty())
        // an account whose first step was a follow, or a very old one, has no date yet
        val made = u.metadata?.creationTimestamp ?: 0L
        if (d.exists() && d.get("joined") == null && made > 0L) data["joined"] = Timestamp(java.util.Date(made))
        if (data.isEmpty()) return false
        if (!d.exists()) { data["joined"] = FieldValue.serverTimestamp(); data["createdAt"] = FieldValue.serverTimestamp() }
        ref.set(data, SetOptions.merge()).await()
        return true
    }

    override suspend fun member(uid: String, mine: Boolean): Pair<Long, Long>? {
        val users = db.collection("users"); val d = users.document(uid).get().await()
        val joined = d.get("joined") ?: return null
        val at = (joined as? Timestamp)?.toDate()?.time ?: (joined as? Number)?.toLong() ?: return null
        (d.get("founder") as? Number)?.toLong()?.takeIf { it > 0 }?.let { return it to at }
        // everybody who did not come later stands before, also old accounts without a date; dates that are plain numbers are older than real ones
        var later = count(users.whereGreaterThan("joined", joined)); if (joined is Number) later += count(users.whereGreaterThan("joined", Timestamp(0, 0)))
        var n = (count(users) - later).coerceAtLeast(1)
        if (mine) {
            // when somebody has left, the number can be given already: then the next one after the last given number
            if (users.whereEqualTo("founder", n).limit(2).get().await().documents.any { it.id != uid }) {
                n = (users.whereLessThan("founder", n + 500).orderBy("founder", Query.Direction.DESCENDING).limit(1).get().await().documents.firstOrNull()?.get("founder") as? Number)?.toLong()?.plus(1) ?: (n + 1)
            }
            users.document(uid).set(mapOf("founder" to n), SetOptions.merge()).await()
        }
        return n to at
    }

    @Volatile private var members = 0L
    override suspend fun membersSoFar(): Long? = members.takeIf { it > 0 } ?: try { count(db.collection("users")).also { members = it } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    private suspend fun count(q: Query): Long = q.count().get(AggregateSource.SERVER).await().count

    override suspend fun countFollowers(uid: String): Long = try {
        db.collection("users").whereArrayContains("following", uid)
            .count().get(AggregateSource.SERVER).await().count
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        0L
    }

    private fun person(d: com.google.firebase.firestore.DocumentSnapshot): Person? {
        val name = d.getString("name").orEmpty().ifBlank { d.getString("displayName").orEmpty() }.trim(); if (!d.exists() || name.isEmpty()) return null
        return Person(d.id, name, d.getString("photo").orEmpty().ifBlank { d.getString("photoURL").orEmpty() }, d.getBoolean("verified") == true, d.getString("bio").orEmpty())
    }

    override suspend fun followersOf(uid: String): List<Person> = db.collection("users").whereArrayContains("following", uid).limit(300).get().await().documents.filter { it.id != uid }.mapNotNull(::person).sortedBy { it.name.lowercase() }

    override suspend fun followedBy(uid: String): List<Person> {
        val ids = (db.collection("users").document(uid).get().await().get("following") as? List<*>)?.filterIsInstance<String>().orEmpty().asReversed().filter { it.isNotBlank() && it != uid }.distinct().take(300)
        val found = kotlinx.coroutines.coroutineScope {
            ids.chunked(30).map { part -> async { db.collection("users").whereIn(com.google.firebase.firestore.FieldPath.documentId(), part).get().await().documents.mapNotNull(::person) } }.awaitAll().flatten()
        }.associateBy { it.uid }
        return ids.mapNotNull { found[it] }
    }

    override suspend fun peopleNamed(start: String): List<Person> = try {
        val s = start.trim(); val cap = s.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        kotlinx.coroutines.coroutineScope {
            listOf(s, cap, s.lowercase(), s.uppercase()).distinct().filter { it.isNotEmpty() }.map { w -> async { db.collection("users").orderBy("name").startAt(w).endAt(w + "\uf8ff").limit(12).get().await().documents.mapNotNull(::person) } }.awaitAll().flatten().distinctBy { it.uid }
        }
    } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }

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
        val snap = ref.get().await()
        val exists = snap.exists()
        val oldName = snap.getString("name").orEmpty().ifBlank { snap.getString("displayName").orEmpty() }
        val data = hashMapOf<String, Any>("name" to name, "bio" to bio)
        val renamed = exists && name != oldName
        if (renamed) data["displayName"] = name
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
        if (renamed) {
            // the new name also on the login account (new uploads / comments) and on the person's own videos (best effort)
            runCatching {
                com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
                    ?.takeIf { it.uid == uid }
                    ?.updateProfile(com.google.firebase.auth.userProfileChangeRequest { displayName = name })?.await()
            }
            runCatching {
                val mine = db.collection("videos").whereEqualTo("uid", uid).limit(300).get().await().documents
                mine.chunked(400).forEach { part ->
                    val b = db.batch()
                    part.forEach { d -> b.update(d.reference, "user", name) }
                    b.commit().await()
                }
            }
        }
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

/**
 * What a user document still needs. A photo that the person took away (saved as an empty text) does not come back, and a part of the
 * email address is never used as a name.
 */
internal fun missingFields(uid: String, exists: Boolean, now: Map<String, Any?>, name: String, photo: String): HashMap<String, Any> {
    val data = HashMap<String, Any>()
    fun text(k: String) = (now[k] as? String).orEmpty()
    if (name.isNotBlank() && text("name").isBlank() && text("displayName").isBlank()) { data["name"] = name.take(40); data["displayName"] = name.take(40) }
    if (photo.isNotBlank() && "photo" !in now && "photoURL" !in now) {
        // Google gives a very small picture (96 dots); the same address has a larger one
        val p = photo.replace(Regex("=s\\d+-c$"), "=s256-c"); data["photo"] = p; data["photoURL"] = p
    }
    if (!exists) { data["uid"] = uid; data["bio"] = ""; data["following"] = emptyList<String>() }
    return data
}
