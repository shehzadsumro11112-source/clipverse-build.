package com.clipverse.app.core.push

import com.clipverse.app.core.di.ServiceLocator
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receives pushes from Firebase Cloud Messaging.
 * - App closed / in the background: Android shows the notification by itself (the server sends a "notification" message).
 * - App open: this service gets the message and shows the same notification.
 */
class ClipFcmService : FirebaseMessagingService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        val uid = ServiceLocator.auth.user.value?.uid ?: return
        scope.launch { PushRegistrar.save(uid, token) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val n = message.notification
        val title = n?.title ?: message.data["title"] ?: "ClipVerse"
        val body = n?.body ?: message.data["body"] ?: return
        // the chat with this person is on the screen: the message is already there
        if (message.data["chat"].let { it != null && it == com.clipverse.app.feature.chat.ChatHub.openWith }) return
        PushChannel.show(applicationContext, title, body, message.data[PendingOpen.EXTRA_VID].orEmpty(), message.data.filterKeys { it == "catch" || it == "roof" || it == "chat" })
    }
}
