package com.clipverse.app.core.di

import android.content.Context
import com.clipverse.app.data.repository.AuthRepository
import com.clipverse.app.data.repository.FirebaseAuthRepository
import com.clipverse.app.data.repository.FirestoreProfileRepository
import com.clipverse.app.data.repository.FirestoreVideoRepository
import com.clipverse.app.data.repository.ProfileRepository
import com.clipverse.app.data.repository.VideoRepository

/**
 * Tiny dependency container (no Hilt, to keep the build simple).
 * Later slices add their repositories here (VideoRepository ...) and screens read them from this object.
 */
object ServiceLocator {
    lateinit var appContext: Context
        private set

    val auth: AuthRepository by lazy { FirebaseAuthRepository() }
    val videos: VideoRepository by lazy { FirestoreVideoRepository() }
    val profiles: ProfileRepository by lazy { FirestoreProfileRepository() }
    val chats: com.clipverse.app.data.repository.ChatRepository by lazy { com.clipverse.app.data.repository.FirestoreChatRepository() }
    val earnings: com.clipverse.app.data.repository.EarningsRepository by lazy { com.clipverse.app.data.repository.FirestoreEarningsRepository() }

    fun init(context: Context) {
        appContext = context.applicationContext
    }
}
