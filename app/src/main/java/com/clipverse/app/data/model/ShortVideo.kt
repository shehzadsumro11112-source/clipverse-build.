package com.clipverse.app.data.model

/** One comment inside the `comments` array of a video document (written by the website). */
data class CvComment(
    val uid: String,
    val user: String,
    val text: String,
    val time: Long,
    /** Id of the parent comment when this is a reply (website field `re`), else empty. */
    val re: String = "",
    /** Uids that liked this comment (website field `lk`). */
    val lk: List<String> = emptyList()
) {
    /** Same id the website uses: uid + "_" + time. */
    val cid: String get() = uid + "_" + time
}

/** A Short, read from Firestore `videos/{id}`. Every field is parsed defensively (missing = default). */
data class ShortVideo(
    val id: String,
    val url: String,
    val caption: String,
    val title: String,
    val user: String,
    val uid: String,
    val views: Long,
    val likedBy: List<String>,
    val comments: List<CvComment>,
    val soundBy: String,
    val createdAt: Long,
    val savedBy: List<String> = emptyList(),
    val type: String = "short",
    val duration: Int = 0,
    val soundUrl: String = "",
    val soundId: String = "",
    /** Posted by a Go Pro person (shows the Go Pro badge). */
    val pro: Boolean = false,
    /** Second of the video chosen as the cover (0 = none chosen). */
    val thumbAt: Int = 0,
    /** Monetization switch of the creator for this video. OFF by default; it only counts after the creator is approved. */
    val monetized: Boolean = false,
    /** The music in this video is someone else's copyrighted song: everyone except the uploader hears it silent. */
    val crMuted: Boolean = false,
    /** Safe Mode: who may comment, and whether others may make a Duet with it. */
    val commentRule: CommentRule = CommentRule.EVERYONE,
    val noDuet: Boolean = false,
    /** The person who made it does not want that others save it to their phones. */
    val noSave: Boolean = false
) {
    /** Who can watch it (Safe Mode). Only a public video can be shared, saved or used for a Duet by others. */
    val audience: Audience get() = VideoPlace.audience(id)
    val isPublic: Boolean get() = audience == Audience.EVERYONE
    /** May others use the sound of this video? A song that everybody may use always; the maker's own sound only with "Allow Duet". */
    val soundOpen: Boolean get() = soundUrl.isNotBlank() || !noDuet

    /** Text shown as the video title: the optional title, else the caption. */
    val headline: String get() = title.ifBlank { caption }
}

/** A person's public profile, read from `users/{uid}` (the same document the website uses). */
data class ProfileUser(
    val uid: String,
    val name: String,
    val photo: String,
    val cover: String,
    val bio: String,
    val verified: Boolean,
    val isPrivate: Boolean,
    val following: List<String>,
    val exists: Boolean
)
