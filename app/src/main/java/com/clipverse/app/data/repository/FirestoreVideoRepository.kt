package com.clipverse.app.data.repository

import com.clipverse.app.data.model.Audience
import com.clipverse.app.data.model.CommentRule
import com.clipverse.app.data.model.CvComment
import com.clipverse.app.data.model.SafePrefs
import com.clipverse.app.data.model.SafePublic
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.data.model.VideoPlace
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

    override suspend fun loadNewest(cursor: Any?, pageSize: Int): ShortsPage = loadFeed(cursor, pageSize, null)

    /** The list changes slowly: it is asked for every six hours, between that the copy on the phone is used. */
    override suspend fun loadTop(limit: Int): List<ShortVideo> = try {
        val q = db.collection("videos").orderBy("views", Query.Direction.DESCENDING).limit(limit.toLong())
        val p = com.clipverse.app.core.di.ServiceLocator.appContext.getSharedPreferences("cv_lists", android.content.Context.MODE_PRIVATE); val now = System.currentTimeMillis()
        val here = if (now - p.getLong("top_at", 0L) in 0..6 * 3600_000L) runCatching { q.get(com.google.firebase.firestore.Source.CACHE).await() }.getOrNull()?.takeIf { it.size() >= limit / 2 } else null
        val snap = here ?: q.get().await().also { p.edit().putLong("top_at", now).apply() }
        snap.documents.mapNotNull { parseVideo(it, onlyShort = false) }
    } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }

    override suspend fun videosWithTag(tag: String, limit: Int): List<ShortVideo> = try {
        db.collection("videos").whereArrayContains("tags", tag).limit(limit.toLong()).get().await().documents.mapNotNull { parseVideo(it, onlyShort = false) }
    } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }

    private suspend fun loadFeed(cursor: Any?, pageSize: Int, type: String?): ShortsPage {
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
            (type == null || v.type == type) && (!fresh || !VideoUrls.isBunny(v.url) || isReady(v.url))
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
        val d = ref(id).get().await()
        if (d.exists()) parseVideo(d, onlyShort = false) else null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    override suspend fun setSave(videoId: String, uid: String, save: Boolean): Result<Unit> = safe {
        ref(videoId)
            .update("savedBy", if (save) FieldValue.arrayUnion(uid) else FieldValue.arrayRemove(uid))
            .await()
    }

    override suspend fun setLike(videoId: String, uid: String, like: Boolean): Result<Unit> = safe {
        ref(videoId)
            .update("likedBy", if (like) FieldValue.arrayUnion(uid) else FieldValue.arrayRemove(uid))
            .await()
    }

    override suspend fun countView(videoId: String) {
        if (com.clipverse.app.core.util.TestPhone.here(com.clipverse.app.core.di.ServiceLocator.appContext)) return
        // a public video: the server counts, and finds out which views are real. One for followers: only a number, never money.
        if (VideoPlace.audience(videoId) == Audience.EVERYONE) { com.clipverse.app.core.util.ViewApi.begin(videoId); return }
        try {
            ref(videoId).update("views", FieldValue.increment(1)).await()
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
        ref(videoId)
            .update("comments", FieldValue.arrayUnion(item)).await()
    }

    override suspend fun toggleCommentLike(videoId: String, cid: String, uid: String, like: Boolean): Result<Unit> = safe {
        val ref = ref(videoId)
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
        ref(videoId).update("monetized", on).await()
    }

    override suspend fun deleteVideo(videoId: String): Result<Unit> = safe {
        ref(videoId).delete().await()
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
        pro: Boolean,
        audience: Audience,
        comments: CommentRule,
        noDuet: Boolean,
        noSave: Boolean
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
        if (comments != CommentRule.EVERYONE) data["cmt"] = comments.key
        if (noDuet) data["noDuet"] = true
        if (noSave) data["noSave"] = true
        com.clipverse.app.core.find.Tags.of("$title $caption").take(20).let { if (it.isNotEmpty()) data["tags"] = it }
        val ref = place(audience, uid).add(data).await()
        Result.success(VideoPlace.id(audience, uid, ref.id))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    // ---------- Safe Mode ----------

    /** the document of a video, wherever it lies */
    private fun ref(id: String) = db.document(VideoPlace.path(id))
    private fun place(a: Audience, owner: String) =
        if (a == Audience.EVERYONE) db.collection("videos") else db.collection("users").document(owner).collection(a.folder)

    override suspend fun videosNotPublic(owner: String, audience: Audience): List<ShortVideo> = try {
        if (audience == Audience.EVERYONE || owner.isBlank()) emptyList()
        else place(audience, owner).limit(100).get().await().documents.mapNotNull { parseVideo(it, onlyShort = false) }.sortedByDescending { it.createdAt }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList() // not a follower, blocked, or no internet
    }

    override suspend fun setSafety(v: ShortVideo, audience: Audience, comments: CommentRule, noDuet: Boolean, noSave: Boolean): Result<String> = try {
        val old = ref(v.id)
        val set = hashMapOf<String, Any>(
            "cmt" to if (comments == CommentRule.EVERYONE) FieldValue.delete() else comments.key,
            "noDuet" to if (noDuet) true else FieldValue.delete(),
            "noSave" to if (noSave) true else FieldValue.delete()
        )
        if (audience == v.audience) {
            old.update(set).await()
            Result.success(v.id)
        } else {
            val snap = old.get().await()
            val data = HashMap<String, Any>(snap.data ?: throw IllegalStateException("The video was not found."))
            data.remove("cmt"); data.remove("noDuet"); data.remove("noSave")
            if (comments != CommentRule.EVERYONE) data["cmt"] = comments.key
            if (noDuet) data["noDuet"] = true
            if (noSave) data["noSave"] = true
            // the copyright marks belong to the server, it checks every public video itself
            data["monetized"] = false; for (k in listOf("cr", "crAt", "crOk", "crMuted", "crMusic", "crMusicOk")) data.remove(k)
            if (audience == Audience.EVERYONE) {
                // in the public list every video starts new and at zero (the database rules want it so)
                data["savedBy"] = emptyList<String>(); data["views"] = 0; data["likedBy"] = emptyList<String>(); data["comments"] = emptyList<Any>()
                data["createdAt"] = FieldValue.serverTimestamp()
            }
            val doc = VideoPlace.doc(v.id)
            // both steps or none: the video is never in two places and never lost
            val batch = db.batch()
            batch.set(place(audience, v.uid).document(doc), data); batch.delete(old); batch.commit().await()
            Result.success(VideoPlace.id(audience, v.uid, doc))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    override suspend fun deleteComment(videoId: String, cid: String): Result<Unit> = safe {
        val r = ref(videoId)
        db.runTransaction { tx ->
            val list = (tx.get(r).get("comments") as? List<*>) ?: emptyList<Any>()
            tx.update(r, "comments", list.filterNot { item ->
                val m = item as? Map<*, *> ?: return@filterNot false
                (m["uid"] as? String ?: "") + "_" + ((m["time"] as? Number)?.toLong() ?: 0L) == cid || m["re"] == cid
            })
            null
        }.await()
    }

    override suspend fun reportComment(videoId: String, c: CvComment, by: String, reason: String): Result<Unit> = safe {
        db.collection("reports").document(by + "_c_" + c.cid).set(
            hashMapOf<String, Any>(
                "vid" to videoId, "owner" to c.uid, "by" to by, "reason" to reason, "comment" to c.text.take(200), "kind" to "comment",
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    override suspend fun loadSafe(myUid: String): SafePrefs = try {
        val m = db.collection("users_private").document(myUid).get().await().get("safe") as? Map<*, *>
        if (m == null) SafePrefs() else SafePrefs(
            on = m["on"] == true, watch = Audience.of(m["watch"] as? String), comments = CommentRule.of(m["cmt"] as? String),
            duet = m["duet"] != false, save = m["save"] != false, chat = com.clipverse.app.data.model.ChatRule.of(m["dm"] as? String), hideContact = m["num"] == true, words = (m["words"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        SafePrefs()
    }

    override suspend fun saveSafe(myUid: String, p: SafePrefs): Result<Unit> = safe {
        val mine = mapOf("on" to p.on, "watch" to p.watch.key, "cmt" to p.comments.key, "duet" to p.duet, "save" to p.save, "dm" to p.chat.key, "num" to p.hideContact, "words" to p.words)
        db.collection("users_private").document(myUid).set(mapOf("safe" to mine), SetOptions.mergeFields("safe")).await()
        // for everybody's app: only the fingerprints of my words
        val open = mapOf("num" to p.hideContact, "hw" to p.words.map { com.clipverse.app.core.safe.SafeText.ownPrint(it) }.distinct())
        db.collection("users").document(myUid).set(mapOf("safe" to open), SetOptions.mergeFields("safe")).await()
    }

    override suspend fun safeOf(uid: String): SafePublic = try {
        val m = if (uid.isBlank()) null else db.collection("users").document(uid).get().await().get("safe") as? Map<*, *>
        SafePublic(m?.get("num") == true, (m?.get("hw") as? List<*>)?.filterIsInstance<String>()?.toSet() ?: emptySet())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        SafePublic()
    }
}
