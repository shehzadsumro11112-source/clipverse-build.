package com.clipverse.app.feature.shorts

import com.clipverse.app.data.model.CvComment
import com.clipverse.app.data.model.ShortVideo
import com.clipverse.app.data.repository.VideoRepository

/** Shared comment logic (same data + notifications as the website) used by Shorts, Watch and the profile viewer. */
object CommentOps {
    fun build(uid: String, name: String, text: String, replyTo: CvComment?): CvComment =
        CvComment(uid = uid, user = name, text = text.trim().take(200), time = System.currentTimeMillis(), re = replyTo?.cid.orEmpty())

    /** Saves the comment, then notifies the video owner ("comment") and the replied person ("reply"). */
    suspend fun send(repo: VideoRepository, v: ShortVideo, c: CvComment, replyTo: CvComment?): Result<Unit> {
        val r = repo.addComment(v.id, c)
        if (r.isSuccess) {
            repo.notify(v.uid, c.uid, c.user, "comment", "v_" + v.id, c.text)
            if (replyTo != null && replyTo.uid != v.uid) {
                repo.notify(replyTo.uid, c.uid, c.user, "reply", "v_" + v.id, c.text)
            }
        }
        return r
    }

    /** Saves a comment like, notifying the comment's author only when a like is added. */
    suspend fun like(repo: VideoRepository, v: ShortVideo, c: CvComment, uid: String, name: String, on: Boolean): Result<Unit> {
        val r = repo.toggleCommentLike(v.id, c.cid, uid, on)
        if (r.isSuccess && on) repo.notify(c.uid, uid, name, "clike", "v_" + v.id, c.text)
        return r
    }

    /** Returns the comments with [uid] added to / removed from the likes of comment [cid]. */
    fun withLike(list: List<CvComment>, cid: String, uid: String, on: Boolean): List<CvComment> =
        list.map { c ->
            if (c.cid != cid) c
            else c.copy(lk = if (on) (c.lk - uid) + uid else c.lk - uid)
        }
}
