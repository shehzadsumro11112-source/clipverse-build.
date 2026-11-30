package com.clipverse.app.data.model

/** The logged-in person, reduced to what the screens need. Any field except uid may be empty. */
data class CvUser(
    val uid: String,
    val name: String,
    val email: String,
    val photoUrl: String?
)
