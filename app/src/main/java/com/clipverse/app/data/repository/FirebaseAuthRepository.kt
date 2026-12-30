package com.clipverse.app.data.repository

import com.clipverse.app.data.model.CvUser
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.userProfileChangeRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await

class FirebaseAuthRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) : AuthRepository {

    private val _user = MutableStateFlow(auth.currentUser.toCv())
    override val user: StateFlow<CvUser?> = _user.asStateFlow()

    private val _forcedOut = MutableStateFlow(false)
    override val forcedOut: StateFlow<Boolean> = _forcedOut.asStateFlow()
    override fun clearForcedOut() { _forcedOut.value = false }

    /** Set while the user's own "Log out" runs, so only a logout the user did NOT ask for is reported. */
    @Volatile private var leaving = false

    init {
        // Login / logout from anywhere updates the app at once.
        auth.addAuthStateListener {
            val now = it.currentUser
            if (now == null && _user.value != null && !leaving) _forcedOut.value = true
            if (now == null) leaving = false else _forcedOut.value = false
            _user.value = now.toCv()
        }
    }

    override suspend fun signInWithEmail(email: String, password: String): Result<Unit> = safe {
        auth.signInWithEmailAndPassword(email.trim(), password).await()
    }

    override suspend fun signUpWithEmail(name: String, email: String, password: String): Result<Unit> = safe {
        val result = auth.createUserWithEmailAndPassword(email.trim(), password).await()
        val u = result.user
        if (u != null && name.isNotBlank()) {
            u.updateProfile(userProfileChangeRequest { displayName = name.trim() }).await()
            // The listener does not fire for a name change, so publish the fresh user by hand.
            _user.value = auth.currentUser.toCv()
        }
    }

    override suspend fun sendPasswordReset(email: String): Result<Unit> = safe {
        auth.sendPasswordResetEmail(email.trim()).await()
    }

    override suspend fun signInWithGoogle(idToken: String?, accessToken: String?): Result<Unit> = safe {
        auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, accessToken)).await()
    }

    override fun signOut() {
        leaving = true
        val uid = auth.currentUser?.uid
        if (uid == null) {
            auth.signOut()
            return
        }
        // Forget this phone's push address first (so the next person on this phone gets nobody's old pushes), then log out.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            withTimeoutOrNull(3000) { com.clipverse.app.core.push.PushRegistrar.unregister(uid) }
            auth.signOut()
        }
    }

    override suspend fun getIdToken(): String? = try {
        auth.currentUser?.getIdToken(false)?.await()?.token
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun safe(block: suspend () -> Unit): Result<Unit> = try {
        block()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}

private fun FirebaseUser?.toCv(): CvUser? {
    if (this == null) return null
    val mail = email.orEmpty()
    val shownName = displayName?.takeIf { it.isNotBlank() } ?: mail.substringBefore("@").ifBlank { "ClipVerse user" }
    return CvUser(uid = uid, name = shownName, email = mail, photoUrl = photoUrl?.toString())
}
