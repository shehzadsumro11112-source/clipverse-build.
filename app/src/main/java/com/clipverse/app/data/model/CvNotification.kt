package com.clipverse.app.data.model

/** One bell notification, from the website's `notifications` collection. */
data class CvNotification(
    val id: String,
    val from: String,
    val name: String,
    val type: String,
    val videoId: String,
    val text: String,
    val read: Boolean,
    val ts: Long
) {
    val message: String
        get() = when (type) {
            "like" -> "liked your video"
            "comment" -> "commented on your video"
            "reply" -> "replied to your comment"
            "clike" -> "liked your comment"
            "follow" -> "started following you"
            "copyright" -> "hid your video because it looks like copyrighted content. Only you can see it now, in your profile."
            "copyright_removed" -> "removed your video because it looks like copyrighted content."
            "music_muted" -> "turned off the sound of your video for others because its music is a copyrighted song. Use original sound or ClipVerse sounds."
            // from ClipVerse itself: the words come from the server
            "admin" -> text.ifBlank { "sent you a notification" }
            else -> "sent you a notification"
        }
}
