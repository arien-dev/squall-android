package com.aegischat.app.domain

/** Pure parser for FCM data/notification payloads (unit-testable without Firebase). */
data class FcmPayload(
    val type: String,
    val chatNumber: String?,
    val roomId: String?,
    val messageId: String?,
    val senderName: String?,
    val title: String,
    val body: String,
    val support: Boolean = false,
) {
    val isCall: Boolean get() = type == "call"
    val isSupport: Boolean get() = support
}

object FcmParser {
    fun parse(
        data: Map<String, String>,
        notificationTitle: String? = null,
        notificationBody: String? = null,
        fallbackMessageId: String? = null,
    ): FcmPayload {
        val hasNotification = notificationTitle != null || notificationBody != null
        val type = data["type"] ?: if (hasNotification) "message" else "message"
        val chatNumber = data["chat_number"]?.takeIf { it.isNotBlank() }
        val roomId = data["room_id"]?.takeIf { it.isNotBlank() }
        val messageId = data["message_id"]?.takeIf { it.isNotBlank() } ?: fallbackMessageId?.takeIf { it.isNotBlank() }
        val senderName = data["sender_name"]?.takeIf { it.isNotBlank() }
        val title = notificationTitle ?: data["title"] ?: "SQUALL"
        val body = notificationBody ?: data["body"] ?: ""
        val support = data["support"] == "true" || data["type"] == "support" ||
            (title.contains("Support", ignoreCase = true) && chatNumber == null)
        return FcmPayload(
            type = type,
            chatNumber = chatNumber,
            roomId = roomId,
            messageId = messageId,
            senderName = senderName,
            title = title,
            body = body,
            support = support,
        )
    }

    /** Preview text max 140 chars with normalized whitespace; only when unlocked + setting on. */
    fun previewBody(body: String, previewEnabled: Boolean): String {
        if (!previewEnabled) return "Neue Nachricht"
        val normalized = body.replace(Regex("\\s+"), " ").trim().take(140)
        return normalized.ifBlank { "Neue Nachricht" }
    }

    /** Call banner title: sender name only if server supplied it (share_profile), else generic. */
    fun callTitle(senderName: String?, groupIdPresent: Boolean = false): String {
        if (!senderName.isNullOrBlank()) return senderName
        return if (groupIdPresent) "Gruppenanruf" else "Eingehender Anruf"
    }
}
