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
    is GetCredentialException ->
        "Google login is not ready yet. Please use email, or try again later."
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
