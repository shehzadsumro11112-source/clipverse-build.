package com.clipverse.app.data.repository

import com.clipverse.app.data.model.CvComment
import com.clipverse.app.data.model.ShortVideo

/** One page of Shorts. [cursor] is opaque: pass it back to get the next page. */
data class ShortsPage(
    val items: List<ShortVideo>,
    val cursor: Any?,
    val endReached: Boolean
)

/** Everything the Shorts feed needs from the server. Screens only know this interface. */
interface VideoRepository {
    suspend fun loadShorts(cursor: Any?, pageSize: Int): ShortsPage

    /** Same paging, but only Long videos (Home). */
    suspend fun loadLongs(cursor: Any?, pageSize: Int): ShortsPage

    /** One video by its document id (null if it does not exist). */
    suspend fun getVideo(id: String): ShortVideo?

    /** Long videos with the most views (Home > Trending Clips). */
    suspend fun loadTrending(limit: Int): List<ShortVideo>

    suspend fun setSave(videoId: String, uid: String, save: Boolean): Result<Unit>
    suspend fun setLike(videoId: String, uid: String, like: Boolean): Result<Unit>
    suspend fun countView(videoId: String)

    /** The uids I follow (website stores them in users/{myUid}.following). */
    suspend fun loadFollowing(myUid: String): Set<String>
    suspend fun setFollow(myUid: String, targetUid: String, follow: Boolean): Result<Unit>

    /** The public name from users/{uid}.name (same name the website shows). Empty if not found. */
    suspend fun loadProfileName(uid: String): String

    /** Saves a new video document (same fields as the website). Returns the new document id. */
    suspend fun createVideo(
        url: String,
        caption: String,
        title: String,
        user: String,
        uid: String,
        type: String,
        durationSec: Int,
        thumbAtSec: Int,
        soundUrl: String = "",
        soundBy: String = "",
        soundId: String = "",
        pro: Boolean = false
    ): Result<String>

    /** Adds one comment to the video (same `comments` array the website uses). */
    suspend fun addComment(videoId: String, comment: CvComment): Result<Unit>

    /** Likes / unlikes one comment (adds or removes [uid] in the comment's `lk` list, like the website). */
    suspend fun toggleCommentLike(videoId: String, cid: String, uid: String, like: Boolean): Result<Unit>

    /** Deletes my own video (the website does the same: removes the `videos` document). */
    suspend fun deleteVideo(videoId: String): Result<Unit>
    /** Creator Earning Program: monetization switch of one video. */
    suspend fun setMonetized(videoId: String, on: Boolean): Result<Unit>

    /** Report a video (same `reports/{uid_videoId}` document as the website). */
    suspend fun reportVideo(videoId: String, owner: String, by: String, reason: String): Result<Unit>

    /** The creators I blocked (website: users_private/{uid}.blocked). */
    suspend fun loadBlocked(myUid: String): Set<String>
    suspend fun setBlocked(myUid: String, target: String, block: Boolean): Result<Unit>

    /** Sounds I saved to use later (users_private/{uid}.savedSounds, a ClipVerse app field). */
    suspend fun loadSavedSounds(myUid: String): List<com.clipverse.app.data.model.SoundRef>
    suspend fun setSavedSound(myUid: String, sound: com.clipverse.app.data.model.SoundRef, save: Boolean): Result<Unit>

    /** Writes a bell notification for [to] (type: "comment" or "follow"). Never throws. */
    suspend fun notify(to: String, from: String, fromName: String, type: String, videoId: String, text: String)
}
