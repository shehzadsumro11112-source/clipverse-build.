package com.clipverse.app.core.push

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * Keeps this phone's push address (FCM token) in users_private/{uid}.fcm so the server knows where to send pushes.
 * Removed again when the person logs out, so the next person on this phone does not get the old person's pushes.
 */
object PushRegistrar {
    private val db get() = FirebaseFirestore.getInstance()

    suspend fun register(uid: String) {
        try {
            val token = FirebaseMessaging.getInstance().token.await()
            save(uid, token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // no Google Play services / offline: push simply stays off
        }
    }

    suspend fun save(uid: String, token: String) {
        try {
            db.collection("users_private").document(uid)
                // push.app: this version can switch every kind off and is quiet at night, so the server may send it news about new videos
                .set(mapOf("fcm" to FieldValue.arrayUnion(token), "push" to mapOf("app" to com.clipverse.app.BuildConfig.VERSION_CODE)), SetOptions.merge()).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
        }
    }

    /** "New videos from people you follow" on or off, for all phones of this person: the server does not even send it then. */
    suspend fun wantNew(uid: String, on: Boolean): Boolean = try {
        db.collection("users_private").document(uid).set(mapOf("push" to mapOf("new" to on)), SetOptions.merge()).await(); true
    } catch (e: CancellationException) { throw e } catch (e: Exception) { false }

    /** what was chosen on another phone; null = nothing or no internet */
    suspend fun wantsNew(uid: String): Boolean? = try {
        (db.collection("users_private").document(uid).get().await().get("push") as? Map<*, *>)?.get("new") as? Boolean
    } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    suspend fun unregister(uid: String) {
        try {
            val token = FirebaseMessaging.getInstance().token.await()
            db.collection("users_private").document(uid)
                .set(mapOf("fcm" to FieldValue.arrayRemove(token)), SetOptions.merge()).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
        }
    }
}
