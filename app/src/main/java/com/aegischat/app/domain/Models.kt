package com.aegischat.app.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

object Timestamp {
    fun parse(element: JsonElement?): Long? {
        if (element == null) return null
        val primitive = runCatching { element.jsonPrimitive }.getOrNull() ?: return null
        val content = primitive.contentOrNull ?: return null
        content.toLongOrNull()?.let { value ->
            // Heuristic: values below 10^11 are seconds, above are milliseconds.
            return if (value < 100_000_000_000L) value * 1000 else value
        }
        return parseIso(content)
    }

    fun parse(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        value.toLongOrNull()?.let { raw ->
            return if (raw < 100_000_000_000L) raw * 1000 else raw
        }
        return parseIso(value)
    }

    private fun parseIso(value: String): Long? {
        return try {
            Instant.parse(value).toEpochMilli()
        } catch (e: Exception) {
            try {
                OffsetDateTime.parse(value).toInstant().toEpochMilli()
            } catch (e2: DateTimeParseException) {
                null
            }
        }
    }

    fun nowIso(): String = Instant.now().toString()
}

@Serializable
data class User(
    val id: String = "",
    val username: String = "",
    @SerialName("main_number") val mainNumber: String = "",
)

@Serializable
data class Profile(
    val id: String? = null,
    val user_id: String? = null,
    val username: String? = null,
    @SerialName("main_number") val mainNumber: String? = null,
    @SerialName("display_name") val displayName: String? = null,
    val bio: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("share_profile") val shareProfile: Boolean = false,
    @SerialName("read_receipts_enabled") val readReceiptsEnabled: Boolean = true,
    @SerialName("public_key") val publicKey: String? = null,
    @SerialName("encrypted_private_key") val encryptedPrivateKey: String? = null,
    @SerialName("is_admin") val isAdmin: Boolean = false,
    @SerialName("is_support") val isSupport: Boolean = false,
    @SerialName("is_burner") val isBurner: Boolean = false,
    @SerialName("is_disabled") val isDisabled: Boolean = false,
) {
    val number: String get() = mainNumber ?: ""
    val isAdminOrNull: Boolean? get() = if (isAdmin) true else null
}

@Serializable
data class AuthResponse(
    val user: User = User(),
    val profile: Profile = Profile(),
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("expires_in") val expiresIn: Long? = null,
    @SerialName("expires_at") val expiresAt: JsonElement? = null,
    @SerialName("token_expires_at") val tokenExpiresAt: String? = null,
)

@Serializable
data class PublicSettings(
    @SerialName("require_invite_code") val requireInviteCode: Boolean = false,
    val banner: String? = null,
    val bannerConfig: BannerConfig? = null,
    @SerialName("maintenance_mode") val maintenanceMode: Boolean = false,
    @SerialName("maintenance_message") val maintenanceMessage: String? = null,
    val vapidPublicKey: String? = null,
) {
    val effectiveBannerText: String? get() = bannerConfig?.takeIf { it.enabled }?.text?.takeIf { it.isNotBlank() } ?: banner
    val effectiveBannerType: String get() = bannerConfig?.type ?: "info"
    val effectiveBannerLocation: String get() = bannerConfig?.location ?: "global"
    val effectiveMaintenance: Boolean get() = maintenanceMode || bannerConfig?.let { false } == true
    val effectiveMaintenanceMessage: String? get() = maintenanceMessage

    @Serializable
    data class BannerConfig(
        val enabled: Boolean = false,
        val text: String = "",
        val type: String = "info",
        val location: String = "global",
    )

    companion object {
        /** Tolerant parser because field naming of the public settings endpoint is not documented in detail. */
        fun parse(obj: JsonObject): PublicSettings {
            fun str(vararg keys: String): String? {
                for (key in keys) {
                    val v = obj[key] ?: continue
                    if (v is JsonPrimitive) {
                        v.contentOrNull?.let { return it }
                    } else if (v is JsonObject) {
                        v["text"]?.jsonPrimitive?.contentOrNull?.let { return it }
                    }
                }
                return null
            }
            fun bool(vararg keys: String): Boolean {
                for (key in keys) {
                    val v = obj[key] ?: continue
                    if (v is JsonPrimitive) v.booleanOrNull?.let { return it }
                    if (v is JsonObject) v["enabled"]?.let { (it as? JsonPrimitive)?.booleanOrNull?.let { b -> return b } }
                }
                return false
            }
            val rawBanner = (obj["banner_config"] as? JsonObject)?.let { b ->
                BannerConfig(
                    enabled = b["enabled"]?.let { (it as? JsonPrimitive)?.booleanOrNull } ?: true,
                    text = b["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    type = b["type"]?.jsonPrimitive?.contentOrNull ?: "info",
                    location = b["location"]?.jsonPrimitive?.contentOrNull ?: "global",
                )
            }
            val maintenanceObj = obj["maintenance_mode"] as? JsonObject
            return PublicSettings(
                requireInviteCode = bool("require_invite_code", "invite_required", "invite_only"),
                banner = str("banner", "banner_text", "announcement"),
                bannerConfig = rawBanner,
                maintenanceMode = bool("maintenance_mode", "maintenance", "maintenance_enabled"),
                maintenanceMessage = str("maintenance_message", "maintenance_text")
                    ?: maintenanceObj?.get("message")?.let { (it as? JsonPrimitive)?.contentOrNull },
                vapidPublicKey = str("vapidPublicKey"),
            )
        }
    }
}

@Serializable
data class MessageDto(
    val id: String = "",
    @SerialName("room_id") val roomId: String = "",
    @SerialName("sender_id") val senderId: String? = null,
    @SerialName("recipient_id") val recipientId: String? = null,
    @SerialName("sender_number") val senderNumber: String = "",
    @SerialName("recipient_number") val recipientNumber: String = "",
    @SerialName("encrypted_payload") val encryptedPayload: String = "",
    val ciphertext: String? = null,
    val iv: String? = null,
    @SerialName("created_at") val createdAt: JsonElement? = null,
    @SerialName("expires_at") val expiresAt: JsonElement? = null,
    @SerialName("view_once") val viewOnce: Boolean = false,
    @SerialName("viewed_at") val viewedAt: JsonElement? = null,
    @SerialName("delivered_at") val deliveredAt: JsonElement? = null,
    @SerialName("read_at") val readAt: JsonElement? = null,
    @SerialName("message_type") val messageType: String? = null,
) {
    val createdAtMillis: Long get() = Timestamp.parse(createdAt) ?: 0L
    val expiresAtMillis: Long? get() = Timestamp.parse(expiresAt)
    val viewedAtMillis: Long? get() = Timestamp.parse(viewedAt)
    val deliveredAtMillis: Long? get() = Timestamp.parse(deliveredAt)
    val readAtMillis: Long? get() = Timestamp.parse(readAt)
    val payloadString: String get() = encryptedPayload.ifBlank { ciphertext ?: "" }
}

@Serializable
data class ConversationResponse(
    @SerialName("room_id") val roomId: String = "",
    val messages: List<MessageDto> = emptyList(),
    @SerialName("has_more") val hasMore: Boolean = false,
    @SerialName("next_before") val nextBefore: String? = null,
    val peer: JsonElement? = null,
    @SerialName("retention_mode") val retentionMode: String? = null,
    @SerialName("retention_seconds") val retentionSeconds: Long? = null,
    @SerialName("read_receipts_enabled") val readReceiptsEnabled: Boolean? = null,
) {
    val peerString: String get() = peer.asString()

    companion object {
        fun parse(obj: JsonObject): ConversationResponse {
            val json = Json { ignoreUnknownKeys = true; isLenient = true }
            return json.decodeFromJsonElement(ConversationResponse.serializer(), obj)
        }
    }
}

fun JsonElement?.asString(): String {
    val el = this ?: return ""
    if (el is JsonPrimitive) return el.contentOrNull ?: ""
    if (el is JsonObject) {
        for (key in listOf("main_number", "number", "username", "id", "name")) {
            val v = el[key]
            if (v is JsonPrimitive) v.contentOrNull?.takeIf { it.isNotBlank() }?.let { return it }
        }
    }
    return el.toString()
}

fun JsonElement?.asObject(): JsonObject? = this as? JsonObject

@Serializable
data class ChatDto(
    @SerialName("room_id") val roomId: String = "",
    val peer: JsonElement? = null,
    @SerialName("last_message_at") val lastMessageAt: JsonElement? = null,
    @SerialName("message_count") val messageCount: Int? = null,
    @SerialName("retention_mode") val retentionMode: String? = null,
    @SerialName("retention_seconds") val retentionSeconds: Long? = null,
) {
    val peerString: String get() = peer.asString()
    val lastMessageAtMillis: Long? get() = Timestamp.parse(lastMessageAt)
}

@Serializable
data class ChatsResponse(val chats: List<ChatDto> = emptyList())

@Serializable
data class ContactDto(
    val id: String? = null,
    @SerialName("contact_number") val contactNumber: String = "",
    val nickname: String? = null,
    val username: String? = null,
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("public_key") val publicKey: String? = null,
)

@Serializable
data class BurnerDto(
    val id: String = "",
    @SerialName("burner_number") val burnerNumber: String = "",
    @SerialName("main_number") val mainNumber: String? = null,
    val active: Boolean = true,
    @SerialName("expires_at") val expiresAt: JsonElement? = null,
)

@Serializable
data class PendingResponse(val messages: List<MessageDto> = emptyList())

@Serializable
data class UploadResponse(
    @SerialName("file_url") val fileUrl: String = "",
    @SerialName("file_id") val fileId: String = "",
)

@Serializable
data class Group(
    val id: String,
    val name: String,
    val members: List<String>,
)

@Serializable
data class LocalContact(
    val number: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val publicKey: String,
    val nickname: String? = null,
) {
    val display: String get() = nickname?.takeIf { it.isNotBlank() } ?: displayName.ifBlank { username.ifBlank { number } }
}

data class ChatItem(
    val roomId: String,
    val peer: String,
    val title: String,
    val lastMessageAt: Long,
    val preview: String,
    val unreadCount: Int,
    val online: Boolean = false,
)
