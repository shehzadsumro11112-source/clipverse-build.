package com.clipverse.app.feature.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/**
 * Opens the Google account picker (Credential Manager) and returns a Google ID token for Firebase.
 * [activityContext] must be an Activity context (the picker is a bottom sheet).
 *
 * NOTE: needs the app's SHA-1 added in Firebase (Project settings > your Android app > Add fingerprint),
 * then a fresh google-services.json. See README.
 */
object GoogleSignInHelper {
    /** The "Web client" id of the Firebase project (public, taken from google-services.json, client_type 3). */
    const val WEB_CLIENT_ID = "135900373061-0fs3fmucppk366eu0cqlqo2lii7r3ivl.apps.googleusercontent.com"

    suspend fun getIdToken(activityContext: Context): String {
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(WEB_CLIENT_ID)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val result = CredentialManager.create(activityContext).getCredential(activityContext, request)
        val credential = result.credential
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            return GoogleIdTokenCredential.createFrom(credential.data).idToken
        }
        throw IllegalStateException("Unexpected credential type")
    }
}
