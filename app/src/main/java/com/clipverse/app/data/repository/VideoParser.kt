package com.clipverse.app.data.repository

import com.clipverse.app.data.model.CvComment
import com.clipverse.app.data.model.ShortVideo
import com.google.firebase.firestore.DocumentSnapshot

/** One Firestore `videos` document -> ShortVideo. Every field is read defensively; a broken document gives null. */
internal fun parseVideo(d: DocumentSnapshot, onlyShort: Boolean): ShortVideo? {
    return try {
        val type = d.getString("type").orEmpty().ifBlank { "short" }
        if (onlyShort && type != "short") return null
        val url = d.getString("url").orEmpty()
        if (url.isBlank() || url.startsWith("demo:")) return null
        val sound = d.get("sound") as? Map<*, *>
        ShortVideo(
            id = com.clipverse.app.data.model.VideoPlace.fromPath(d.reference.path),
            url = url,
            caption = d.getString("caption").orEmpty(),
            title = d.getString("title").orEmpty(),
            user = d.getString("user").orEmpty().ifBlank { "ClipVerse user" },
            uid = d.getString("uid").orEmpty(),
            views = (d.get("views") as? Number)?.toLong() ?: 0L,
            likedBy = (d.get("likedBy") as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
            comments = parseComments(d.get("comments")),
            soundBy = (sound?.get("by") as? String).orEmpty(),
            createdAt = try {
                d.getTimestamp("createdAt")?.toDate()?.time ?: 0L
            } catch (e: Exception) {
                0L
            },
            savedBy = (d.get("savedBy") as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
            type = type,
            duration = (d.get("duration") as? Number)?.toInt() ?: 0,
            soundUrl = (sound?.get("url") as? String).orEmpty(),
            soundId = (sound?.get("id") as? String).orEmpty(),
            pro = d.getBoolean("pro") == true,
            thumbAt = (d.get("thumbAt") as? Number)?.toInt() ?: 0,
            monetized = d.getBoolean("monetized") == true,
            crMuted = d.getBoolean("crMuted") == true,
            commentRule = com.clipverse.app.data.model.CommentRule.of(d.getString("cmt")),
            noDuet = d.getBoolean("noDuet") == true,
            noSave = d.getBoolean("noSave") == true
        )
    } catch (e: Exception) {
        null // one broken document must never break a list
    }
}

private fun parseComments(raw: Any?): List<CvComment> =
    (raw as? List<*>)?.mapNotNull { item ->
        val m = item as? Map<*, *> ?: return@mapNotNull null
        CvComment(
            uid = m["uid"] as? String ?: "",
            user = m["user"] as? String ?: "",
            text = m["text"] as? String ?: "",
            time = (m["time"] as? Number)?.toLong() ?: 0L,
            re = m["re"] as? String ?: "",
            lk = (m["lk"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        )
    } ?: emptyList()
