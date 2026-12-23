package com.aegischat.app.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Plaintext payloads that are encrypted with the shared chat key before sending. */
sealed class MessagePayload {
    abstract fun encode(): String

    data class Text(val text: String) : MessagePayload() {
        override fun encode(): String = text
    }

    data class File(
        val fileUrl: String,
        val fileId: String,
        val fileName: String,
        val fileSize: Long,
        val mimeType: String,
        val caption: String? = null,
        val viewOnce: Boolean = false,
    ) : MessagePayload() {
        override fun encode(): String = buildJsonObject {
            put("type", "file")
            put("file_url", fileUrl)
            put("file_id", fileId)
            put("file_name", fileName)
            put("file_size", fileSize)
            put("mime_type", mimeType)
            put("caption", caption ?: "")
            put("view_once", viewOnce)
        }.toString()
    }

    data class Voice(
        val fileUrl: String,
        val fileId: String,
        val durationMs: Long,
        val mimeType: String = "audio/mp4",
        val viewOnce: Boolean = false,
    ) : MessagePayload() {
        override fun encode(): String = buildJsonObject {
            put("type", "voice")
            put("file_url", fileUrl)
            put("file_id", fileId)
            put("duration", durationMs)
            put("mime_type", mimeType)
            put("view_once", viewOnce)
        }.toString()
    }

    data class Location(
        val lat: Double,
        val lon: Double,
        val label: String? = null,
        val address: String? = null,
    ) : MessagePayload() {
        override fun encode(): String = buildJsonObject {
            put("type", "location")
            put("lat", lat)
            put("lon", lon)
            put("label", label ?: "")
            put("address", address ?: "")
        }.toString()
    }

    data class GroupChat(
        val groupId: String,
        val groupName: String,
        val text: String,
        val sender: String,
        val members: List<String> = emptyList(),
    ) : MessagePayload() {
        override fun encode(): String = buildJsonObject {
            put("type", "group_chat")
            put("groupId", groupId)
            put("groupName", groupName)
            put("text", text)
            put("sender", sender)
            if (members.isNotEmpty()) {
                put("members", buildJsonArray { members.forEach { add(JsonPrimitive(it)) } })
            }
        }.toString()
    }

    data class Event(
        val title: String,
        val date: String? = null,
        val time: String? = null,
        val location: String? = null,
        val description: String? = null,
    ) : MessagePayload() {
        override fun encode(): String = buildJsonObject {
            put("type", "event")
            put("title", title)
            put("date", date ?: "")
            put("time", time ?: "")
            put("location", location ?: "")
            put("description", description ?: "")
        }.toString()
    }

    data class CallEvent(
        val callType: String,
        val event: String,
        val duration: Int = 0,
    ) : MessagePayload() {
        override fun encode(): String = buildJsonObject {
            put("type", "call_event")
            put("call_type", callType)
            put("event", event)
            put("duration", duration)
        }.toString()
    }

    data class CallSignal(
        val event: String,
        val sender: String,
        val recipient: String,
        val callId: String,
        val callType: String? = null,
        val sdp: String? = null,
        val candidate: JsonElement? = null,
        val reason: String? = null,
        val groupId: String? = null,
        val groupName: String? = null,
        val groupCall: Boolean? = null,
        val participants: List<String>? = null,
        val members: List<String>? = null,
    ) : MessagePayload() {
        override fun encode(): String = buildJsonObject {
            put("type", "call-signal")
            put("event", event)
            put("sender", sender)
            put("recipient", recipient)
            val data = buildJsonObject {
                put("callId", callId)
                callType?.let { put("callType", it) }
                sdp?.let { put("sdp", it) }
                candidate?.let { put("candidate", it) }
                reason?.let { put("reason", it) }
                groupId?.let { put("groupId", it) }
                groupName?.let { put("groupName", it) }
                groupCall?.let { put("groupCall", it) }
                participants?.let { list ->
                    put("participants", buildJsonArray { list.forEach { add(JsonPrimitive(it)) } })
                }
                members?.let { list ->
                    put("members", buildJsonArray { list.forEach { add(JsonPrimitive(it)) } })
                }
            }
            put("data", data)
        }.toString()
    }
}

@Serializable
data class ParsedCallData(
    val callId: String = "",
    val callType: String? = null,
    val sdp: String? = null,
    val candidate: JsonElement? = null,
    val reason: String? = null,
    val groupId: String? = null,
    val groupName: String? = null,
    val groupCall: Boolean? = null,
    val participants: List<String>? = null,
    val members: List<String>? = null,
)

@Serializable
data class ParsedPayload(
    val type: String? = null,
    @SerialName("file_url") val fileUrl: String? = null,
    @SerialName("file_id") val fileId: String? = null,
    @SerialName("file_name") val fileName: String? = null,
    @SerialName("file_size") val fileSize: Long? = null,
    @SerialName("mime_type") val mimeType: String? = null,
    val caption: String? = null,
    @SerialName("view_once") val viewOnce: Boolean? = null,
    val duration: Long? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val label: String? = null,
    val address: String? = null,
    val groupId: String? = null,
    val groupName: String? = null,
    val text: String? = null,
    val sender: String? = null,
    val event: String? = null,
    val recipient: String? = null,
    val data: ParsedCallData? = null,
    val members: List<String>? = null,
    val date: String? = null,
    val time: String? = null,
    val location: String? = null,
    val description: String? = null,
    val title: String? = null,
    @SerialName("call_type") val callType: String? = null,
)

object PayloadParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    fun parse(plaintext: String): ParsedPayload {
        val trimmed = plaintext.trim()
        if (!trimmed.startsWith("{")) {
            return ParsedPayload(type = "text", text = plaintext)
        }
        return try {
            val obj = json.parseToJsonElement(trimmed).jsonObject
            val type = obj["type"]?.jsonPrimitive?.contentOrNull
            if (type == null) {
                return ParsedPayload(type = "text", text = plaintext)
            }
            if (type !in setOf("file", "voice", "location", "event", "group_chat", "call-signal", "call_event")) {
                return ParsedPayload(type = "text", text = plaintext)
            }
            json.decodeFromJsonElement(ParsedPayload.serializer(), obj)
        } catch (e: Exception) {
            ParsedPayload(type = "text", text = plaintext)
        }
    }

    fun previewText(payload: ParsedPayload): String = when (payload.type) {
        "file" -> payload.caption?.takeIf { it.isNotBlank() } ?: "[Datei]"
        "voice" -> "[Sprachnachricht]"
        "location" -> payload.label?.takeIf { it.isNotBlank() } ?: "[Standort]"
        "event" -> payload.title?.takeIf { it.isNotBlank() } ?: "[Termin]"
        "group_chat" -> payload.text.orEmpty()
        "call-signal" -> ""
        "call_event" -> if (payload.event == "missed") "[Verpasster Anruf]" else "[Anruf]"
        else -> payload.text.orEmpty()
    }
}

