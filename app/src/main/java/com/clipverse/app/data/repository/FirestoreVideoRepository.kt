package com.clipverse.app.data.repository

import com.clipverse.app.data.model.CvComment
import com.clipverse.app.data.model.ShortVideo
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.clipverse.app.core.util.VideoUrls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.tasks.await

/** Reads the SAME `videos` collection as the website (nothing in the backend changes). */
class FirestoreVideoRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) : VideoRepository {

    override suspend fun loadShorts(cursor: Any?, pageSize: Int): ShortsPage = loadFeed(cursor, pageSize, "short")

    override suspend fun loadLongs(cursor: Any?, pageSize: Int): ShortsPage = loadFeed(cursor, pageSize, "long")

    private suspend fun loadFeed(cursor: Any?, pageSize: Int, type: String): ShortsPage {
        // Newest first. The type is filtered here (no extra Firestore index needed).
        var q: Query = db.collection("videos")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(pageSize.toLong())
        if (cursor is DocumentSnapshot) q = q.startAfter(cursor)
        val snap = q.get().await()
        // A video uploaded in the last 15 minutes is shown only when its file is ready on the server
        // (same rule as the website's "Processing" check), so nobody sees a black video.
        val now = System.currentTimeMillis()
        val items = snap.documents.mapNotNull { parseVideo(it, onlyShort = false) }.filter { v ->
            val fresh = v.createdAt > 0 && now - v.createdAt < 15 * 60_000L
            v.type == type && (!fresh || !VideoUrls.isBunny(v.url) || isReady(v.url))
        }
        return ShortsPage(items = items, cursor = snap.documents.lastOrNull(), endReached = snap.size() < pageSize)
    }

    override suspend fun loadTrending(limit: Int): List<ShortVideo> = try {
        db.collection("videos").orderBy("views", Query.Direction.DESCENDING).limit(limit.toLong())
            .get().await().documents
            .mapNotNull { parseVideo(it, onlyShort = false) }
            .filter { it.type == "long" }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    override suspend fun getVideo(id: String): ShortVideo? = try {
        val d = db.collection("videos").document(id).get().await()
        if (d.exists()) parseVideo(d, onlyShort = false) else null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    override suspend fun setSave(videoId: String, uid: String, save: Boolean): Result<Unit> = safe {
        db.collection("videos").document(videoId)
            .update("savedBy", if (save) FieldValue.arrayUnion(uid) else FieldValue.arrayRemove(uid))
            .await()
    }

    override suspend fun setLike(videoId: String, uid: String, like: Boolean): Result<Unit> = safe {
        db.collection("videos").document(videoId)
            .update("likedBy", if (like) FieldValue.arrayUnion(uid) else FieldValue.arrayRemove(uid))
            .await()
    }

    override suspend fun countView(videoId: String) {
        try {
            db.collection("videos").document(videoId).update("views", FieldValue.increment(1)).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // a missed view count is not important
        }
    }

    override suspend fun loadFollowing(myUid: String): Set<String> = try {
        val doc = db.collection("users").document(myUid).get().await()
        (doc.get("following") as? List<*>)?.filterIsInstance<String>()?.toSet() ?: emptySet()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptySet()
    }

    override suspend fun setFollow(myUid: String, targetUid: String, follow: Boolean): Result<Unit> = safe {
        db.collection("users").document(myUid)
            .set(
                mapOf("following" to if (follow) FieldValue.arrayUnion(targetUid) else FieldValue.arrayRemove(targetUid)),
                SetOptions.merge()
            ).await()
    }

    private suspend fun safe(block: suspend () -> Unit): Result<Unit> = try {
        block()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun addComment(videoId: String, comment: CvComment): Result<Unit> = safe {
        val item = hashMapOf<String, Any>(
            "uid" to comment.uid,
            "user" to comment.user,
            "text" to comment.text,
            "time" to comment.time
        )
        if (comment.re.isNotBlank()) item["re"] = comment.re
        db.collection("videos").document(videoId)
            .update("comments", FieldValue.arrayUnion(item)).await()
    }

    override suspend fun toggleCommentLike(videoId: String, cid: String, uid: String, like: Boolean): Result<Unit> = safe {
        val ref = db.collection("videos").document(videoId)
        db.runTransaction { tx ->
            val snap = tx.get(ref)
            val list = (snap.get("comments") as? List<*>) ?: emptyList<Any>()
            val out = list.map { item ->
                val m = item as? Map<*, *> ?: return@map item
                val id = (m["uid"] as? String ?: "") + "_" + ((m["time"] as? Number)?.toLong() ?: 0L)
                if (id != cid) return@map item
                val lk = ((m["lk"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()).toMutableList()
                if (like) { if (uid !in lk) lk.add(uid) } else lk.remove(uid)
                val copy = HashMap<Any?, Any?>(m)
                copy["lk"] = lk
                copy
            }
            tx.update(ref, "comments", out)
            null
        }.await()
    }

    /** Same notification document the website writes (the creator sees it in the web bell). */
    override suspend fun notify(to: String, from: String, fromName: String, type: String, videoId: String, text: String) {
        if (to.isBlank() || to == from) return
        try {
            val data = hashMapOf<String, Any>(
                "to" to to,
                "from" to from,
                "fromName" to fromName,
                "type" to type,
                "vid" to videoId,
                "text" to text.take(80),
                "createdAt" to FieldValue.serverTimestamp(),
                "read" to false
            )
            val notifId: String
            if (type == "follow") {
                notifId = "follow_${from}_$to"
                db.collection("notifications").document(notifId).set(data).await()
            } else {
                notifId = db.collection("notifications").add(data).await().id
            }
            // Push to the receiver's phone (the server sends it; a failure is ignored).
            com.clipverse.app.core.push.PushApi.send(notifId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // a missed notification is not important
        }
    }

    override suspend fun setMonetized(videoId: String, on: Boolean): Result<Unit> = safe {
        db.collection("videos").document(videoId).update("monetized", on).await()
    }

    override suspend fun deleteVideo(videoId: String): Result<Unit> = safe {
        db.collection("videos").document(videoId).delete().await()
    }

    override suspend fun reportVideo(videoId: String, owner: String, by: String, reason: String): Result<Unit> = safe {
        db.collection("reports").document(by + "_" + videoId).set(
            hashMapOf<String, Any>(
                "vid" to videoId,
                "owner" to owner,
                "by" to by,
                "reason" to reason,
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    override suspend fun loadBlocked(myUid: String): Set<String> = try {
        val doc = db.collection("users_private").document(myUid).get().await()
        (doc.get("blocked") as? List<*>)?.filterIsInstance<String>()?.toSet() ?: emptySet()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptySet()
    }

    override suspend fun setBlocked(myUid: String, target: String, block: Boolean): Result<Unit> = safe {
        db.collection("users_private").document(myUid)
            .set(
                mapOf("blocked" to if (block) FieldValue.arrayUnion(target) else FieldValue.arrayRemove(target)),
                SetOptions.merge()
            ).await()
    }

    override suspend fun loadSavedSounds(myUid: String): List<com.clipverse.app.data.model.SoundRef> = try {
        val doc = db.collection("users_private").document(myUid).get().await()
        (doc.get("savedSounds") as? List<*>)?.mapNotNull { m ->
            val map = m as? Map<*, *> ?: return@mapNotNull null
            val url = map["url"] as? String ?: return@mapNotNull null
            com.clipverse.app.data.model.SoundRef(map["id"] as? String ?: "", url, map["by"] as? String ?: "")
        } ?: emptyList()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    override suspend fun setSavedSound(myUid: String, sound: com.clipverse.app.data.model.SoundRef, save: Boolean): Result<Unit> = safe {
        val entry = hashMapOf("id" to sound.id, "url" to sound.url, "by" to sound.by)
        db.collection("users_private").document(myUid)
            .set(
                mapOf("savedSounds" to if (save) FieldValue.arrayUnion(entry) else FieldValue.arrayRemove(entry)),
                SetOptions.merge()
            ).await()
    }

    private suspend fun isReady(url: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val c = URL(VideoUrls.candidates(url).last()).openConnection() as HttpURLConnection
            c.requestMethod = "HEAD"
            c.connectTimeout = 5000
            c.readTimeout = 5000
            val ok = c.responseCode in 200..299
            c.disconnect()
            ok
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun loadProfileName(uid: String): String = try {
        db.collection("users").document(uid).get().await().getString("name").orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ""
    }

    override suspend fun createVideo(
        url: String,
        caption: String,
        title: String,
        user: String,
        uid: String,
        type: String,
        durationSec: Int,
        thumbAtSec: Int,
        soundUrl: String,
        soundBy: String,
        soundId: String,
        pro: Boolean
    ): Result<String> = try {
        val data = hashMapOf<String, Any>(
            "url" to url,
            "caption" to caption,
            "user" to user,
            "uid" to uid,
            "type" to type,
            "duration" to durationSec,
            "views" to 0,
            "likedBy" to emptyList<String>(),
            "comments" to emptyList<Any>(),
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (title.isNotBlank()) data["title"] = title
        if (pro) data["pro"] = true
        if (thumbAtSec > 0) data["thumbAt"] = thumbAtSec
        if (soundUrl.isNotBlank()) data["sound"] = hashMapOf("url" to soundUrl, "by" to soundBy, "id" to soundId)
        val ref = db.collection("videos").add(data).await()
        Result.success(ref.id)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}
