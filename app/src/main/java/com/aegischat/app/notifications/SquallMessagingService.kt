package com.aegischat.app.notifications

import com.aegischat.app.SquallApp
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SquallMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val app = application as? SquallApp ?: return
        val container = app.container
        container.settings.fcmToken = token
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            if (container.repository.session != null && container.settings.pushEnabled.value) {
                container.repository.registerPushToken(token)
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val app = application as? SquallApp ?: return
        val container = app.container
        if (!container.settings.pushEnabled.value) return
        val data = message.data
        val type = data["type"] ?: "message"
        val chatNumber = data["chat_number"]
        val roomId = data["room_id"]
        val messageId = data["message_id"]
        val title = message.notification?.title ?: data["title"] ?: "SQUALL"
        val body = message.notification?.body ?: data["body"] ?: ""

        if (type == "call") {
            container.notifications.showCallNotification(chatNumber ?: title)
            return
        }

        // Do not show a duplicate notification when the chat is currently open and app is in foreground.
        val active = container.repository.activeRoomId
        val isActiveChat = container.repository.appInForeground && (
            (active != null && active == roomId) ||
                (chatNumber != null && active == chatNumber) ||
                (chatNumber != null && active == container.repository.session?.mainNumber)
            )
        if (isActiveChat) return
        container.notifications.showMessageNotification(title, body, chatNumber, roomId, messageId)
    }
}
