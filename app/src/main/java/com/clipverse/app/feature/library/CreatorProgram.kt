package com.clipverse.app.feature.library

import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/** Creator Earning Program: the status of a person's application (`creator_applications/{uid}.status`). */
object CreatorProgram {
    /** null = never applied, "pending" = applied and waiting, "approved" = approved by ClipVerse (set by the team in Firebase). */
    suspend fun status(uid: String): String? {
        if (uid.isBlank()) return null
        return try {
            val d = FirebaseFirestore.getInstance().collection("creator_applications").document(uid).get().await()
            if (!d.exists()) null else (d.getString("status") ?: "pending")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
}
