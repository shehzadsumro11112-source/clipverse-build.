package com.clipverse.app.feature.auth

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.core.di.ServiceLocator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class AuthUiState(
    val signUp: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val info: String? = null,
    val done: Boolean = false
)

class AuthViewModel : ViewModel() {
    private val repo = ServiceLocator.auth

    var state by mutableStateOf(AuthUiState())
        private set

    fun setSignUp(value: Boolean) {
        state = state.copy(signUp = value, error = null, info = null)
    }

    fun submit(name: String, email: String, password: String) {
        if (state.loading) return
        val mail = email.trim()
        when {
            !mail.contains("@") || !mail.contains(".") -> return fail("Please enter a valid email.")
            password.length < 6 -> return fail("Password must be at least 6 characters.")
            state.signUp && name.isBlank() -> return fail("Please enter your name.")
        }
        launchAuth {
            if (state.signUp) repo.signUpWithEmail(name, mail, password) else repo.signInWithEmail(mail, password)
        }
    }

    fun forgotPassword(email: String) {
        if (state.loading) return
        val mail = email.trim()
        if (!mail.contains("@")) return fail("Type your email above first, then tap \"Forgot password?\".")
        viewModelScope.launch {
            state = state.copy(loading = true, error = null, info = null)
            val r = repo.sendPasswordReset(mail)
            state = if (r.isSuccess) {
                state.copy(loading = false, info = "Password reset email sent. Check your inbox (and spam).")
            } else {
                state.copy(loading = false, error = r.exceptionOrNull()?.let { friendlyAuthError(it) })
            }
        }
    }

    /** [activityContext] is only used during this call and is not stored. */
    fun signInWithGoogle(activityContext: Context) {
        if (state.loading) return
        viewModelScope.launch {
            state = state.copy(loading = true, error = null, info = null)
            try {
                val token = GoogleSignInHelper.getIdToken(activityContext)
                val r = repo.signInWithGoogle(token)
                state = if (r.isSuccess) state.copy(loading = false, done = true)
                else state.copy(loading = false, error = r.exceptionOrNull()?.let { friendlyAuthError(it) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // null message = the user just closed the picker: no error text.
                state = state.copy(loading = false, error = friendlyAuthError(e))
            }
        }
    }

    private fun launchAuth(block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            state = state.copy(loading = true, error = null, info = null)
            val r = block()
            state = if (r.isSuccess) state.copy(loading = false, done = true)
            else state.copy(loading = false, error = r.exceptionOrNull()?.let { friendlyAuthError(it) })
        }
    }

    private fun fail(message: String) {
        state = state.copy(error = message, info = null)
    }
}
