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
                .set(mapOf("fcm" to FieldValue.arrayUnion(token)), SetOptions.merge()).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
        }
    }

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
