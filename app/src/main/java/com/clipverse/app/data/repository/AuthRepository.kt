package com.clipverse.app.data.repository

import com.clipverse.app.data.model.CvUser
import kotlinx.coroutines.flow.StateFlow

/** Login contract. Screens only know this interface (easy to test / replace). */
interface AuthRepository {
    /** The current user, or null when logged out. Updates by itself on login/logout. */
    val user: StateFlow<CvUser?>

    suspend fun signInWithEmail(email: String, password: String): Result<Unit>
    suspend fun signUpWithEmail(name: String, email: String, password: String): Result<Unit>
    suspend fun sendPasswordReset(email: String): Result<Unit>

    /** One of the two comes from Google's window. */
    suspend fun signInWithGoogle(idToken: String?, accessToken: String? = null): Result<Unit>

    fun signOut()

    /** True after Firebase logged the user out by itself (password changed on another phone, account changed). */
    val forcedOut: StateFlow<Boolean> get() = kotlinx.coroutines.flow.MutableStateFlow(false)
    fun clearForcedOut() {}

    /** Firebase ID token (needed later for the upload API). Null when logged out. */
    suspend fun getIdToken(): String?
}
