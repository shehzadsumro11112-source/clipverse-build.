package com.clipverse.app.feature.auth

import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException

/** All messages are English (the app is global). Returns null when the user simply cancelled. */
fun friendlyAuthError(e: Throwable): String? = when (e) {
    is GetCredentialCancellationException -> null
    is NoCredentialException ->
        "No Google account was found on this phone. Add a Google account in your phone settings and try again."
    is GetCredentialException -> googleReason(e)
    is FirebaseAuthWeakPasswordException -> "Password must be at least 6 characters."
    is FirebaseAuthUserCollisionException -> "This email already has an account. Please log in instead."
    is FirebaseAuthInvalidUserException -> "No account was found for this email."
    is FirebaseAuthInvalidCredentialsException -> "Wrong email or password."
    is FirebaseTooManyRequestsException -> "Too many attempts. Please wait a few minutes and try again."
    is FirebaseNetworkException -> "No internet connection. Please check your network."
    is FirebaseAuthException ->
        if (e.errorCode == "ERROR_OPERATION_NOT_ALLOWED") "This login method is not enabled yet."
        else "Login failed. Please try again."
    else -> "Something went wrong. Please try again."
}

/**
 * Google's own reason, in plain words, so the real problem can be fixed (not a vague "not ready").
 * "Developer console is not set up correctly" / code 10 = this app's signing SHA-1 is missing in Firebase
 * (for the Play Store copy: the "App signing key" SHA-1 from Play Console > App integrity).
 */
private fun googleReason(e: GetCredentialException): String {
    val msg = (e.message ?: "").lowercase()
    return when {
        "developer console" in msg || "[10]" in msg || " 10:" in msg || "10: " in msg ->
            "Google login is blocked for this copy of the app (its key is not added in Firebase yet). Please use email for now."
        "network" in msg || "[7]" in msg ->
            "No internet connection. Please check your network."
        "reauth" in msg || "[16]" in msg ->
            "Google needs you to sign in again on this phone. Open phone Settings > Google, then try again."
        else -> "Google login failed (${e.type.substringAfterLast('.').take(40)}). Please use email, or try again later."
    }
}
