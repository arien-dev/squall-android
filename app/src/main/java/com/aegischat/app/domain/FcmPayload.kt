package com.aegischat.app.domain

/**
 * Pure parser for privacy-preserving FCM pushes.
 * Only type, room_id and message_id are accepted. Sender names, numbers, message texts,
 * titles and bodies are never read from push data.
 */
data class FcmPayload(
    val type: String,
    val roomId: String?,
    val messageId: String?,
    val support: Boolean = false,
) {
    val isCall: Boolean get() = type == "call"
    val isSupport: Boolean get() = support

    /** Generic notification title, never derived from push content. */
    val title: String
        get() = if (isCall) "Eingehender Anruf" else "SQUALL"

    /** Generic notification body, never derived from push content. */
    val body: String
        get() = if (isCall) "Eingehender Anruf" else "Neue Nachricht"
}

object FcmParser {
    private val allowedTypes = setOf("message", "call", "support")

    fun parse(
        data: Map<String, String>,
        notificationTitle: String? = null,
        notificationBody: String? = null,
        fallbackMessageId: String? = null,
    ): FcmPayload {
        // notificationTitle/notificationBody are intentionally ignored: the server sends generic
        // values and older payloads may still contain PII which must not reach UI or storage.
        val rawType = data["type"]?.lowercase()
        val type = if (rawType in allowedTypes) rawType!! else "message"
        val roomId = data["room_id"]?.takeIf { it.isNotBlank() }
        val messageId = data["message_id"]?.takeIf { it.isNotBlank() }
            ?: fallbackMessageId?.takeIf { it.isNotBlank() }
        return FcmPayload(
            type = type,
            roomId = roomId,
            messageId = messageId,
            support = type == "support",
        )
    }

    /** Always generic; message previews are not taken from push payloads. */
    fun previewBody(body: String, previewEnabled: Boolean): String = "Neue Nachricht"

    /** Always generic call title, never a sender name. */
    fun callTitle(senderName: String?, groupIdPresent: Boolean = false): String =
        if (groupIdPresent) "Gruppenanruf" else "Eingehender Anruf"
}
