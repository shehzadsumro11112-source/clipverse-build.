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
    val done: Boolean = false,
    /** Forgot password inside the app: 0 = closed, 1 = type the email, 2 = type the code + new password */
    val resetStep: Int = 0,
    val resetEmail: String = "",
    val resetBusy: Boolean = false,
    val resetError: String? = null,
    val resetInfo: String? = null,
    /** when "Send again" works again (ms) */
    val resendAt: Long = 0L
)

class AuthViewModel : ViewModel() {
    private val repo = ServiceLocator.auth

    var state by mutableStateOf(AuthUiState())
        private set

    /** another question on the join sheet: old error texts go */
    fun fresh(signUp: Boolean = state.signUp) { if (!state.loading) state = AuthUiState(signUp = signUp) }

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

    /** Opens the in-app "new password" steps (the email from the login box is filled in). */
    fun openReset(email: String) {
        state = state.copy(resetStep = 1, resetEmail = email.trim(), resetError = null, resetInfo = null, error = null, info = null)
    }

    fun closeReset() {
        state = state.copy(resetStep = 0, resetBusy = false, resetError = null)
    }

    /** Step 1: a 6-digit code goes to the email. */
    fun sendResetCode(email: String) {
        if (state.resetBusy) return
        val mail = email.trim()
        if (!mail.contains("@") || !mail.contains(".")) {
            state = state.copy(resetError = "Please enter a valid email.")
            return
        }
        viewModelScope.launch {
            state = state.copy(resetBusy = true, resetError = null, resetInfo = null, resetEmail = mail)
            when (val r = PasswordCodeApi.sendCode(mail)) {
                PasswordCodeApi.Result.Ok -> state = state.copy(
                    resetBusy = false, resetStep = 2, resendAt = System.currentTimeMillis() + 60_000,
                    resetInfo = "If $mail has a ClipVerse account, a 6-digit code was sent to it."
                )
                PasswordCodeApi.Result.NotSetUp -> {
                    // the server cannot send codes yet: the old reset email still works
                    state = state.copy(resetBusy = false, resetStep = 0)
                    forgotPassword(mail)
                }
                is PasswordCodeApi.Result.Failed -> state = state.copy(resetBusy = false, resetError = r.message)
            }
        }
    }

    /** Step 2: the code + the new password; then logs straight in with the new password. */
    fun setNewPassword(code: String, password: String, repeat: String) {
        if (state.resetBusy) return
        val digits = code.filter { it.isDigit() }
        when {
            digits.length != 6 -> { state = state.copy(resetError = "Type the 6-digit code from the email."); return }
            password.length < 6 -> { state = state.copy(resetError = "The new password needs at least 6 characters."); return }
            password != repeat -> { state = state.copy(resetError = "The two passwords are not the same."); return }
        }
        val mail = state.resetEmail
        viewModelScope.launch {
            state = state.copy(resetBusy = true, resetError = null)
            when (val r = PasswordCodeApi.setPassword(mail, digits, password)) {
                PasswordCodeApi.Result.Ok -> {
                    state = state.copy(resetBusy = false, resetStep = 0, info = "Password changed. Logging you in…")
                    launchAuth { repo.signInWithEmail(mail, password) }
                }
                PasswordCodeApi.Result.NotSetUp -> state = state.copy(resetBusy = false, resetError = "Password codes are not set up yet.")
                is PasswordCodeApi.Result.Failed -> state = state.copy(resetBusy = false, resetError = r.message)
            }
        }
    }

    /** The old way (a reset link by email) - used only if the server cannot send codes. */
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
