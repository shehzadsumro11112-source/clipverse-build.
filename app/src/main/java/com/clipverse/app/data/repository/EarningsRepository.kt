package com.clipverse.app.data.repository

import com.clipverse.app.core.pay.BankDetails
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/** An application for the Creator Earning Program (`creator_applications/{uid}`). [money] = what ClipVerse owes this creator, in dollars, set by an admin. */
data class CreatorApplication(val uid: String, val name: String, val whatsapp: String, val status: String, val followers: Long, val views: Long, val money: Double = 0.0, val at: Long = 0L) {
    val approved: Boolean get() = status == "approved"
}

/** The Creator Earning Program. Bank details can only be written while withdrawals are open; the database rules see to it as well. */
interface EarningsRepository {
    suspend fun mine(uid: String): CreatorApplication?
    suspend fun apply(a: CreatorApplication): Result<Unit>
    /** an admin opened the withdrawals */
    suspend fun open(): Boolean
    suspend fun bank(uid: String): BankDetails?
    suspend fun saveBank(uid: String, b: BankDetails): Result<Unit>
    suspend fun removeBank(uid: String): Result<Unit>

    // only for an admin
    suspend fun applications(): List<CreatorApplication>
    suspend fun setOpen(on: Boolean): Result<Unit>
    suspend fun setStatus(uid: String, status: String): Result<Unit>
    suspend fun setMoney(uid: String, money: Double): Result<Unit>
}

class FirestoreEarningsRepository : EarningsRepository {
    private val db get() = FirebaseFirestore.getInstance()
    private val apps get() = db.collection("creator_applications"); private val config get() = db.collection("config").document("earnings"); private val pay get() = db.collection("payouts")
    private suspend fun safe(f: suspend () -> Unit): Result<Unit> = try { f(); Result.success(Unit) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }

    private fun read(d: DocumentSnapshot) = CreatorApplication(
        d.id, d.getString("name").orEmpty(), d.getString("whatsapp").orEmpty(), d.getString("status") ?: "pending", (d.get("verscribers") as? Number)?.toLong() ?: 0L, (d.get("views") as? Number)?.toLong() ?: 0L,
        (d.get("money") as? Number)?.toDouble() ?: 0.0, (d.get("createdAt") as? Timestamp)?.toDate()?.time ?: 0L
    )

    override suspend fun mine(uid: String): CreatorApplication? = apps.document(uid).get().await().takeIf { it.exists() }?.let(::read)
    override suspend fun apply(a: CreatorApplication) = safe {
        apps.document(a.uid).set(hashMapOf<String, Any>("uid" to a.uid, "name" to a.name, "whatsapp" to a.whatsapp, "videosAreMine" to true, "verscribers" to a.followers, "views" to a.views, "status" to "pending", "createdAt" to FieldValue.serverTimestamp())).await()
    }
    override suspend fun open(): Boolean = config.get().await().getBoolean("payouts") == true
    override suspend fun bank(uid: String): BankDetails? {
        val d = pay.document(uid).get().await(); if (!d.exists()) return null; fun s(k: String) = d.getString(k).orEmpty()
        return BankDetails(s("country"), s("name"), s("bank"), s("account"), s("code"), s("swift"))
    }
    override suspend fun saveBank(uid: String, b: BankDetails) = safe {
        pay.document(uid).set(mapOf("country" to b.country, "name" to b.name, "bank" to b.bank, "account" to b.account, "code" to b.code, "swift" to b.swift, "at" to FieldValue.serverTimestamp())).await()
    }
    override suspend fun removeBank(uid: String) = safe { pay.document(uid).delete().await() }

    override suspend fun applications(): List<CreatorApplication> = apps.limit(300).get().await().documents.map(::read).sortedByDescending { it.at }
    override suspend fun setOpen(on: Boolean) = safe { config.set(mapOf("payouts" to on, "at" to FieldValue.serverTimestamp()), SetOptions.merge()).await() }
    override suspend fun setStatus(uid: String, status: String) = safe { apps.document(uid).update("status", status).await() }
    override suspend fun setMoney(uid: String, money: Double) = safe { apps.document(uid).update("money", money).await() }
}
