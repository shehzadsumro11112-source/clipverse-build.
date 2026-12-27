package com.clipverse.app.feature.library

import com.clipverse.app.core.di.ServiceLocator
import kotlinx.coroutines.CancellationException

/** Creator Earning Program: the status of a person's application (`creator_applications/{uid}.status`). */
object CreatorProgram {
    /** null = never applied, "pending" = applied and waiting, "approved" = approved by ClipVerse (Admin > Creator earnings). */
    suspend fun status(uid: String): String? = if (uid.isBlank()) null else try { ServiceLocator.earnings.mine(uid)?.status } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
}
