package com.aegischat.app.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

@Serializable
data class AdminStats(
    @SerialName("activeUsers") val activeUsers: Int = 0,
    @SerialName("burnerNumbers") val burnerNumbers: Int = 0,
    @SerialName("messageCount") val messageCount: Int = 0,
    @SerialName("storageCount") val storageCount: Int = 0,
    @SerialName("storageSizeBytes") val storageSizeBytes: Long = 0,
)

@Serializable
data class AdminUser(
    val id: String = "",
    val username: String = "",
    @SerialName("main_number") val mainNumber: String = "",
    @SerialName("is_disabled") val isDisabled: Boolean = false,
    @SerialName("is_admin") val isAdmin: Boolean = false,
    @SerialName("created_at") val createdAt: JsonElement? = null,
)

@Serializable
data class AdminInvite(
    val code: String = "",
    @SerialName("max_uses") val maxUses: Int? = null,
    @SerialName("used_count") val usedCount: Int? = null,
    @SerialName("uses") val uses: Int? = null,
    @SerialName("created_at") val createdAt: JsonElement? = null,
)

@Serializable
data class AdminSetting(val key: String = "", val value: String = "")

@Serializable
data class AdminSupportTicket(
    val id: String = "",
    @SerialName("ticket_id") val ticketId: String? = null,
    @SerialName("ticket_ref") val ticketRef: String? = null,
    @SerialName("ticket_status") val ticketStatus: String? = null,
    val ciphertext: String? = null,
    @SerialName("user_number") val userNumber: String? = null,
    val username: String? = null,
    val subject: String? = null,
    val category: String? = null,
    val message: String? = null,
    val status: String = "open",
    @SerialName("created_at") val createdAt: JsonElement? = null,
    @SerialName("updated_at") val updatedAt: JsonElement? = null,
) {
    val effectiveId: String get() = ticketId?.takeIf { it.isNotBlank() } ?: ticketRef?.takeIf { it.isNotBlank() } ?: id
    val displayRef: String get() = ticketRef?.takeIf { it.isNotBlank() } ?: effectiveId
    val effectiveStatus: String get() = ticketStatus?.takeIf { it.isNotBlank() } ?: status
    val createdMillis: Long get() = Timestamp.parse(createdAt) ?: 0L
    val updatedMillis: Long get() = Timestamp.parse(updatedAt) ?: createdMillis
}

@Serializable
data class LinkPreview(
    val url: String = "",
    @SerialName("final_url") val finalUrl: String? = null,
    @SerialName("site_name") val siteName: String? = null,
    val title: String? = null,
    val description: String? = null,
    val image: String? = null,
    val favicon: String? = null,
    val type: String? = null,
)

@Serializable
data class GeoResult(
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    @SerialName("display_name") val displayName: String? = null,
    val name: String? = null,
)

object AdminParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false }

    fun parseArray(raw: String): JsonElement? = runCatching { json.parseToJsonElement(raw) }.getOrNull()

    fun unwrapArray(element: JsonElement?): List<JsonObject> {
        val arr = when (element) {
            is JsonArray -> element
            is JsonObject -> (element["data"] as? JsonArray)
                ?: (element["items"] as? JsonArray)
                ?: (element["settings"] as? JsonArray)
                ?: (element["users"] as? JsonArray)
                ?: (element["invites"] as? JsonArray)
                ?: (element["tickets"] as? JsonArray)
                ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return arr.mapNotNull { it as? JsonObject }
    }

    fun str(obj: JsonObject, key: String): String? =
        (obj[key] as? JsonPrimitive)?.contentOrNull

    fun bool(obj: JsonObject, key: String): Boolean? =
        (obj[key] as? JsonPrimitive)?.booleanOrNull
}
