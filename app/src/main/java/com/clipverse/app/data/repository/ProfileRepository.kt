package com.clipverse.app.data.repository

import com.clipverse.app.data.model.ProfileUser
import com.clipverse.app.data.model.ShortVideo

/** Everything the Profile screen needs (all from the website's own Firestore). */
interface ProfileRepository {
    /** `users/{uid}`; null when the person has no document yet (e.g. signed up only in the app). */
    suspend fun loadUser(uid: String): ProfileUser?
    suspend fun countFollowers(uid: String): Long

    /** The people who follow [uid] (at most 300), and the ones [uid] follows (the newest first, at most 300). They throw without internet. */
    suspend fun followersOf(uid: String): List<com.clipverse.app.core.find.Person>
    suspend fun followedBy(uid: String): List<com.clipverse.app.core.find.Person>

    /** People whose name begins with these letters (the way they are written, with a capital, or all small or large). */
    suspend fun peopleNamed(start: String): List<com.clipverse.app.core.find.Person>

    /** The newest people who joined (Home stories row, like the website). Cover pictures are not filled in here. */
    suspend fun loadRecentUsers(limit: Int): List<ProfileUser>
    suspend fun videosBy(uid: String): List<ShortVideo>
    suspend fun likedBy(uid: String): List<ShortVideo>
    suspend fun savedBy(uid: String): List<ShortVideo>

    /**
     * Saves name/bio and, when not null, photo / cover (data URLs like the website).
     * Creates the user document when it does not exist yet.
     */
    suspend fun setPrivate(uid: String, value: Boolean): Result<Unit>
    suspend fun loadNotifications(uid: String): List<com.clipverse.app.data.model.CvNotification>
    suspend fun markNotificationRead(id: String)

    suspend fun saveProfile(uid: String, name: String, bio: String, photo: String?, cover: String?): Result<Unit>

    /**
     * After the login: the same user document that the website makes for a new person (name and photo of the Google account), so
     * others see the photo next to the videos. What is already there stays as it is. True = something was added.
     */
    suspend fun ensureProfile(uid: String): Boolean

    /**
     * Which member this is, counted by the day of joining (1 = the first), and when that was (ms). The own number ([mine]) is written down once,
     * so it stays the same when somebody else leaves. Null = nobody can tell (no profile yet, or no date in it).
     */
    suspend fun member(uid: String, mine: Boolean): Pair<Long, Long>?

    /** How many people have joined so far; null = not known now. */
    suspend fun membersSoFar(): Long?
}
