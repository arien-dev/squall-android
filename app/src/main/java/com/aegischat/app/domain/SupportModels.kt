package com.aegischat.app.domain

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

data class SupportTicket(
    val id: String,
    val subject: String,
    val status: String,
    val category: String?,
    val createdAt: Long?,
    val updatedAt: Long?,
    val lastMessage: String?,
)

data class SupportMessage(
    val id: String,
    val ticketId: String,
    val message: String,
    val fromSupport: Boolean,
    val createdAt: Long?,
)

/**
 * Tolerant parser for support endpoints because their exact field naming is not part of the
 * documented worker contract in this repository. See README for the assumed endpoints.
 */
object SupportParser {
    private fun str(obj: JsonObject, vararg keys: String): String? {
        for (key in keys) {
            val el = obj[key] ?: continue
            if (el is JsonPrimitive) {
                el.contentOrNull?.let { return it }
            }
        }
        return null
    }

    private fun bool(obj: JsonObject, vararg keys: String): Boolean? {
        for (key in keys) {
            val el = obj[key] ?: continue
            if (el is JsonPrimitive) {
                el.booleanOrNull?.let { return it }
                el.contentOrNull?.toBooleanStrictOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun time(obj: JsonObject, vararg keys: String): Long? {
        for (key in keys) {
            val el = obj[key] ?: continue
            Timestamp.parse(el)?.let { return it }
        }
        return null
    }

    fun parseTicket(element: JsonElement?): SupportTicket? {
        val obj = element as? JsonObject ?: return null
        val id = str(obj, "id", "ticket_id", "_id").orEmpty()
        val subject = str(obj, "subject", "title", "topic").orEmpty()
        if (id.isBlank() && subject.isBlank()) return null
        val status = str(obj, "status", "state").orEmpty().ifBlank { "open" }
        val category = str(obj, "category", "type", "department")
        val last = str(obj, "last_message", "last_message_preview", "preview", "message")
        val nestedMessages = obj["messages"] as? JsonArray
        val firstMessage = nestedMessages?.firstOrNull()?.let { parseMessage(it, id) }
        return SupportTicket(
            id = id,
            subject = subject.ifBlank { "Ticket" },
            status = status,
            category = category,
            createdAt = time(obj, "created_at", "createdAt"),
            updatedAt = time(obj, "updated_at", "updatedAt", "last_message_at"),
            lastMessage = last ?: firstMessage?.message,
        )
    }

    fun parseMessage(element: JsonElement?, ticketId: String = ""): SupportMessage? {
        val obj = element as? JsonObject ?: return null
        val message = str(obj, "message", "body", "text", "content") ?: return null
        val senderType = str(obj, "sender_type", "senderType", "author_type", "author", "sender")
        val fromSupport = bool(obj, "from_support", "fromSupport", "is_staff", "isStaff", "staff")
            ?: senderType?.lowercase()?.let { it == "support" || it == "staff" || it == "admin" || it == "agent" }
            ?: false
        return SupportMessage(
            id = str(obj, "id", "message_id", "_id").orEmpty(),
            ticketId = str(obj, "ticket_id", "ticketId") ?: ticketId,
            message = message,
            fromSupport = fromSupport,
            createdAt = time(obj, "created_at", "createdAt", "timestamp"),
        )
    }
}
