package com.aegischat.app.notifications

import android.content.Intent
import com.aegischat.app.SquallApp
import com.aegischat.app.domain.FcmParser
import com.aegischat.app.ui.calls.CallActivity
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * FCM entry point. Works with data-only call pushes (full-screen intent) as well as
 * legacy notification+data message pushes. Safe when Firebase is not configured.
 */
class SquallMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val app = application as? SquallApp ?: return
        val container = app.container
        container.settings.fcmToken = token
        container.preUnlock.update { it.copy(fcmToken = token) }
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
        val parsed = FcmParser.parse(
            data = message.data,
            notificationTitle = message.notification?.title,
            notificationBody = message.notification?.body,
            fallbackMessageId = message.messageId,
        )
        val chatNumber = parsed.chatNumber
        val roomId = parsed.roomId
        val messageId = parsed.messageId

        if (isDuplicate(messageId)) return

        if (parsed.isCall) {
            IncomingCallRinger.start(applicationContext)
            container.notifications.showIncomingCallNotification(
                messageId = messageId,
                chatNumber = chatNumber,
                roomId = roomId,
                senderName = parsed.senderName,
            )
            if (container.repository.session != null) {
                // Warm process: let the pending/WS flow resolve the offer; CallActivity opens the UI.
                runCatching {
                    startActivity(CallActivity.intent(applicationContext, CallActivity.ACTION_OPEN, messageId, chatNumber, roomId, parsed.senderName))
                }
            }
            return
        }

        // Support ticket answer push (no chat_number, title "SQUALL Support"): open ticket area, never chat 11111111.
        if (parsed.isSupport) {
            container.notifications.showMessageNotification(
                title = parsed.title.ifBlank { "SQUALL Support" },
                body = parsed.body.ifBlank { "Neue Support-Antwort erhalten" },
                chatNumber = null,
                roomId = null,
                messageId = messageId,
                support = true,
            )
            return
        }

        // Deduplicate against the currently open chat and WS updates.
        val active = container.repository.activeRoomId
        val isActiveChat = container.repository.appInForeground && (
            (active != null && active == roomId) ||
                (chatNumber != null && active == chatNumber)
            )
        if (isActiveChat) return

        val unlocked = container.repository.session != null
        val previewEnabled = container.settings.notificationPreview.value && unlocked
        container.notifications.showMessageNotification(
            title = if (previewEnabled) parsed.title else "SQUALL",
            body = FcmParser.previewBody(parsed.body, previewEnabled),
            chatNumber = chatNumber,
            roomId = roomId,
            messageId = messageId,
        )
    }

    private fun isDuplicate(messageId: String?): Boolean {
        if (messageId.isNullOrBlank()) return false
        val now = System.currentTimeMillis()
        recent.entries.removeIf { now - it.value > 15_000L }
        val previous = recent[messageId]
        recent[messageId] = now
        return previous != null && now - previous <= 15_000L
    }

    companion object {
        private val recent = ConcurrentHashMap<String, Long>()
    }
}
