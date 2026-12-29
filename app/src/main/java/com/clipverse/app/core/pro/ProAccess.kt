package com.clipverse.app.core.pro

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Go Pro status.
 *  - FREE_TRIAL_FOR_ALL = true: every logged-in person has all Pro features unlocked (free trial period).
 *    Set it to false when payments are ready; then only people with users/{uid}.pro == true stay Pro.
 *  - Admin accounts (users/{uid}.admin == true) always have Pro.
 *  - users/{uid}.pro (true) is set by the owner in the Firebase console (paid Pro). Videos posted by a paid Pro person get a "Go Pro" badge.
 */
object ProAccess {
    const val FREE_TRIAL_FOR_ALL = true
    const val PRICE_TEXT = "Rs 499 / Month"

    private val _paid = MutableStateFlow(false)
    val paid: StateFlow<Boolean> = _paid

    private val _admin = MutableStateFlow(false)
    /** this account is an admin: it sees "Remove (admin)" at every video (the server asks again who it is) */
    val admin: StateFlow<Boolean> = _admin
    internal fun putAdmin(on: Boolean) { _admin.value = on }        // for tests

    private var reg: ListenerRegistration? = null
    private var watching: String? = null

    /** Start / stop watching the signed-in person's Pro flag. */
    fun watch(uid: String?) {
        if (uid == watching) return
        reg?.remove()
        reg = null
        watching = uid
        _paid.value = false; _admin.value = false
        if (uid.isNullOrBlank()) return
        try {
            reg = FirebaseFirestore.getInstance().collection("users").document(uid)
                .addSnapshotListener { snap, _ ->
                    _admin.value = snap?.getBoolean("admin") == true
                    _paid.value = snap?.getBoolean("pro") == true || _admin.value
                }
        } catch (e: Exception) {
            // Pro simply stays off
        }
    }

    val isPaidPro: Boolean get() = _paid.value
    val isPro: Boolean get() = FREE_TRIAL_FOR_ALL || _paid.value
}

/** true while this person can use Pro features (free trial or paid). */
@Composable
fun rememberIsPro(): Boolean {
    val paid by ProAccess.paid.collectAsState()
    return ProAccess.FREE_TRIAL_FOR_ALL || paid
}
