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
            else -> "sent you a notification"
        }
}
