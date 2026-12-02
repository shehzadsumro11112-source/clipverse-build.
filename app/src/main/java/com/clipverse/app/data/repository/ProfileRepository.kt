package com.clipverse.app.data.repository

import com.clipverse.app.data.model.ProfileUser
import com.clipverse.app.data.model.ShortVideo

/** Everything the Profile screen needs (all from the website's own Firestore). */
interface ProfileRepository {
    /** `users/{uid}`; null when the person has no document yet (e.g. signed up only in the app). */
    suspend fun loadUser(uid: String): ProfileUser?
    suspend fun countFollowers(uid: String): Long
    suspend fun videosBy(uid: String): List<ShortVideo>
    suspend fun likedBy(uid: String): List<ShortVideo>
    suspend fun savedBy(uid: String): List<ShortVideo>

    /**
     * Saves name/bio and, when not null, photo / cover (data URLs like the website).
     * Creates the user document when it does not exist yet.
     */
    suspend fun saveProfile(uid: String, name: String, bio: String, photo: String?, cover: String?): Result<Unit>
}
