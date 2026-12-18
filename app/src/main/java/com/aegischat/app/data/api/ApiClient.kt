package com.aegischat.app.data.api

import com.aegischat.app.domain.AuthResponse
import com.aegischat.app.domain.BurnerDto
import com.aegischat.app.domain.ChatDto
import com.aegischat.app.domain.ChatsResponse
import com.aegischat.app.domain.ContactDto
import com.aegischat.app.domain.ConversationResponse
import com.aegischat.app.domain.MessageDto
import com.aegischat.app.domain.PendingResponse
import com.aegischat.app.domain.Profile
import com.aegischat.app.domain.PublicSettings
import com.aegischat.app.domain.UploadResponse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class ApiClient(
    val baseUrl: String,
    val httpClient: OkHttpClient,
    @Volatile var tokenProvider: () -> String? = { null },
    @Volatile var onUnauthorized: () -> Unit = {},
) {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        encodeDefaults = true
    }

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val octetMedia = "application/octet-stream".toMediaType()

    val wsUrl: String
        get() {
            val base = baseUrl.trimEnd('/')
            return when {
                base.startsWith("https://") -> "wss://" + base.removePrefix("https://") + "/ws"
                base.startsWith("http://") -> "ws://" + base.removePrefix("http://") + "/ws"
                else -> base + "/ws"
            }
        }

    // ------------------------------------------------------------ core request

    private fun url(path: String, query: Map<String, String?> = emptyMap()): String {
        val sb = StringBuilder(baseUrl.trimEnd('/')).append(path)
        val parts = query.filterValues { it != null }.map { (k, v) ->
            URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v!!, "UTF-8")
        }
        if (parts.isNotEmpty()) sb.append("?").append(parts.joinToString("&"))
        return sb.toString()
    }

    private fun request(
        method: String,
        path: String,
        query: Map<String, String?> = emptyMap(),
        body: RequestBody? = null,
        auth: Boolean = true,
        parseError: Boolean = true,
    ): Response {
        val builder = Request.Builder().url(url(path, query))
        if (auth) {
            tokenProvider()?.takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }
        }
        if (body != null) builder.method(method, body) else builder.method(method, null)
        val response = try {
            httpClient.newCall(builder.build()).execute()
        } catch (e: IOException) {
            throw ApiException(ErrorMapper.networkMessage(e))
        }
        if (response.code == 401) {
            response.close()
            onUnauthorized()
            throw UnauthorizedException()
        }
        if (!response.isSuccessful) {
            val raw = runCatching { response.body?.string() }.getOrNull()
            response.close()
            val serverError = if (parseError) extractError(raw) else null
            throw ApiException(ErrorMapper.httpMessage(response.code, serverError), response.code, serverError)
        }
        return response
    }

    private fun extractError(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return try {
            val obj = json.parseToJsonElement(raw).jsonObject
            obj["error"]?.jsonPrimitive?.contentOrNull
                ?: obj["message"]?.jsonPrimitive?.contentOrNull
        } catch (e: Exception) {
            null
        }
    }

    private fun Response.bodyString(): String = body?.string().orEmpty()

    private inline fun <reified T> Response.decode(): T {
        val text = bodyString()
        return try {
            json.decodeFromString<T>(text)
        } catch (e: Exception) {
            throw ApiException("Unerwartete Antwort vom Server.")
        }
    }

    private fun jsonBody(obj: JsonObject): RequestBody = obj.toString().toRequestBody(jsonMedia)

    // ------------------------------------------------------------ auth

    fun register(
        username: String,
        password: String,
        mainNumber: String,
        encryptedPrivateKey: String,
        publicKey: String,
        inviteCode: String?,
    ): AuthResponse {
        val body = buildJsonObject {
            put("username", username)
            put("password", password)
            put("main_number", mainNumber)
            put("encrypted_private_key", encryptedPrivateKey)
            put("public_key", publicKey)
            if (!inviteCode.isNullOrBlank()) put("invite_code", inviteCode)
        }
        return request("POST", "/api/auth/register", body = jsonBody(body), auth = false).use { it.decode() }
    }

    fun login(identifier: String, password: String): AuthResponse {
        val body = buildJsonObject {
            put("identifier", identifier)
            put("password", password)
        }
        return request("POST", "/api/auth/login", body = jsonBody(body), auth = false).use { it.decode() }
    }

    fun verifyInvite(code: String): Boolean {
        val body = buildJsonObject { put("code", code) }
        return request("POST", "/api/invite/verify", body = jsonBody(body), auth = false).use { response ->
            val obj = runCatching { json.parseToJsonElement(response.bodyString()).jsonObject }.getOrNull()
            val valid = obj?.get("valid")?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
            valid ?: response.isSuccessful
        }
    }

    fun publicSettings(): PublicSettings {
        return request("GET", "/api/settings/public", auth = false).use { response ->
            val obj = runCatching { json.parseToJsonElement(response.bodyString()).jsonObject }.getOrNull()
            if (obj == null) PublicSettings() else PublicSettings.parse(obj)
        }
    }

    // ------------------------------------------------------------ profiles

    fun resolveProfile(number: String? = null, username: String? = null, id: String? = null): Profile {
        val query = buildMap {
            number?.let { put("number", it) }
            username?.let { put("username", it) }
            id?.let { put("id", it) }
        }
        return request("GET", "/api/profiles/resolve", query = query).use { response ->
            val element = json.parseToJsonElement(response.bodyString())
            val obj = when (element) {
                is JsonArray -> element.firstOrNull()?.jsonObject
                is JsonObject -> element["profile"]?.let { if (it is JsonArray) it.firstOrNull()?.jsonObject else it.jsonObject } ?: element
                else -> null
            } ?: throw ApiException("Profil nicht gefunden.")
            json.decodeFromJsonElement(Profile.serializer(), obj)
        }
    }

    fun updateProfile(fields: Map<String, JsonElement>): Profile {
        val body = JsonObject(fields)
        return request("PATCH", "/api/profiles/update", body = jsonBody(body)).use { response ->
            val element = json.parseToJsonElement(response.bodyString())
            val obj = when (element) {
                is JsonArray -> element.firstOrNull()?.jsonObject
                is JsonObject -> element["profile"]?.let { if (it is JsonArray) it.firstOrNull()?.jsonObject else it.jsonObject } ?: element
                else -> null
            } ?: throw ApiException("Profil konnte nicht aktualisiert werden.")
            json.decodeFromJsonElement(Profile.serializer(), obj)
        }
    }

    // ------------------------------------------------------------ contacts

    fun getContacts(): List<ContactDto> {
        return request("GET", "/api/contacts").use { response ->
            val element = json.parseToJsonElement(response.bodyString())
            val array = when (element) {
                is JsonArray -> element
                is JsonObject -> (element["contacts"] as? JsonArray) ?: JsonArray(emptyList())
                else -> JsonArray(emptyList())
            }
            array.mapNotNull { runCatching { json.decodeFromJsonElement(ContactDto.serializer(), it) }.getOrNull() }
        }
    }

    fun addContact(contactNumber: String, nickname: String?) {
        val body = buildJsonObject {
            put("contact_number", contactNumber)
            if (!nickname.isNullOrBlank()) put("nickname", nickname)
        }
        request("POST", "/api/contacts", body = jsonBody(body)).use { }
    }

    fun deleteContact(contactNumber: String) {
        request("DELETE", "/api/contacts", query = mapOf("contact_number" to contactNumber)).use { }
    }

    // ------------------------------------------------------------ burners

    fun getBurners(): List<BurnerDto> {
        return request("GET", "/api/burners").use { response ->
            val element = json.parseToJsonElement(response.bodyString())
            val array = when (element) {
                is JsonArray -> element
                is JsonObject -> (element["burners"] as? JsonArray) ?: JsonArray(emptyList())
                else -> JsonArray(emptyList())
            }
            array.mapNotNull { runCatching { json.decodeFromJsonElement(BurnerDto.serializer(), it) }.getOrNull() }
        }
    }

    fun createBurner(burnerNumber: String, id: String? = null, active: Boolean? = null, expiresAt: String? = null): BurnerDto? {
        val body = buildJsonObject {
            put("burner_number", burnerNumber)
            id?.let { put("id", it) }
            active?.let { put("active", it) }
            expiresAt?.let { put("expires_at", it) }
        }
        return request("POST", "/api/burners", body = jsonBody(body)).use { response ->
            val text = response.bodyString()
            runCatching {
                val el = json.parseToJsonElement(text)
                val obj = if (el is JsonArray) el.firstOrNull()?.jsonObject else el.jsonObject
                obj?.let { json.decodeFromJsonElement(BurnerDto.serializer(), it) }
            }.getOrNull()
        }
    }

    fun deleteBurner(id: String) {
        request("DELETE", "/api/burners", query = mapOf("id" to id)).use { }
    }

    // ------------------------------------------------------------ messages

    fun sendMessage(
        senderNumber: String,
        recipientNumber: String,
        encryptedPayload: String,
        messageType: String? = null,
    ): MessageDto? {
        val body = buildJsonObject {
            put("sender_number", senderNumber)
            put("recipient_number", recipientNumber)
            put("encrypted_payload", encryptedPayload)
            if (!messageType.isNullOrBlank()) put("message_type", messageType)
        }
        return request("POST", "/api/messages", body = jsonBody(body)).use { response ->
            val text = response.bodyString()
            runCatching {
                val el = json.parseToJsonElement(text)
                val obj = when (el) {
                    is JsonObject -> (el["message"] as? JsonObject) ?: el
                    is JsonArray -> el.firstOrNull()?.jsonObject
                    else -> null
                }
                obj?.let { json.decodeFromJsonElement(MessageDto.serializer(), it) }
            }.getOrNull()
        }
    }

    fun getConversationMessages(peer: String, limit: Int = 30, before: String? = null): ConversationResponse {
        val query = buildMap {
            put("limit", limit.toString())
            if (!before.isNullOrBlank()) put("before", before)
        }
        return request("GET", "/api/conversations/${encodePath(peer)}/messages", query = query).use { response ->
            val obj = json.parseToJsonElement(response.bodyString()).jsonObject
            ConversationResponse.parse(obj)
        }
    }

    fun getRoomMessages(roomId: String, limit: Int = 30, before: String? = null): ConversationResponse {
        val query = buildMap {
            put("limit", limit.toString())
            if (!before.isNullOrBlank()) put("before", before)
        }
        return request("GET", "/api/rooms/${encodePath(roomId)}/messages", query = query).use { response ->
            val obj = json.parseToJsonElement(response.bodyString()).jsonObject
            ConversationResponse.parse(obj)
        }
    }

    fun markDelivered(messageIds: List<String>) {
        if (messageIds.isEmpty()) return
        val body = buildJsonObject {
            put("message_ids", buildJsonArray { messageIds.forEach { add(JsonPrimitive(it)) } })
        }
        request("POST", "/api/messages/delivered", body = jsonBody(body)).use { }
    }

    fun markRead(roomId: String) {
        val body = buildJsonObject { put("room_id", roomId) }
        request("POST", "/api/messages/read", body = jsonBody(body)).use { }
    }

    fun markViewed(messageId: String) {
        request("POST", "/api/messages/${encodePath(messageId)}/viewed").use { }
    }

    fun deleteMessage(messageId: String) {
        request("DELETE", "/api/messages", query = mapOf("id" to messageId)).use { }
    }

    fun getPending(sinceIso: String): List<MessageDto> {
        return request("GET", "/api/messages/pending", query = mapOf("since" to sinceIso)).use { response ->
            val text = response.bodyString()
            runCatching {
                val el = json.parseToJsonElement(text)
                val array = when (el) {
                    is JsonArray -> el
                    is JsonObject -> (el["messages"] as? JsonArray) ?: JsonArray(emptyList())
                    else -> JsonArray(emptyList())
                }
                array.mapNotNull { runCatching { json.decodeFromJsonElement(MessageDto.serializer(), it) }.getOrNull() }
            }.getOrDefault(emptyList())
        }
    }

    // ------------------------------------------------------------ chats

    fun getChats(): List<ChatDto> {
        return request("GET", "/api/chats").use { response ->
            val text = response.bodyString()
            runCatching {
                val el = json.parseToJsonElement(text)
                val array = when (el) {
                    is JsonArray -> el
                    is JsonObject -> (el["chats"] as? JsonArray) ?: JsonArray(emptyList())
                    else -> JsonArray(emptyList())
                }
                array.mapNotNull { runCatching { json.decodeFromJsonElement(ChatDto.serializer(), it) }.getOrNull() }
            }.getOrDefault(emptyList())
        }
    }

    fun setRetention(roomId: String, mode: String, seconds: Long?) {
        val body = buildJsonObject {
            put("retention_mode", mode)
            if (seconds != null) put("retention_seconds", seconds)
        }
        request("PUT", "/api/chats/${encodePath(roomId)}/retention", body = jsonBody(body)).use { }
    }

    fun deleteChat(roomId: String) {
        request("DELETE", "/api/chats/${encodePath(roomId)}").use { }
    }

    fun deleteAllChats() {
        request("DELETE", "/api/chats").use { }
    }

    // ------------------------------------------------------------ files

    fun uploadFile(bytes: ByteArray, folder: String, onProgress: (Float) -> Unit = {}): UploadResponse {
        val body = object : RequestBody() {
            override fun contentType() = octetMedia
            override fun contentLength(): Long = bytes.size.toLong()
            override fun writeTo(sink: okio.BufferedSink) {
                val chunk = 16 * 1024
                var offset = 0
                while (offset < bytes.size) {
                    val count = minOf(chunk, bytes.size - offset)
                    sink.write(bytes, offset, count)
                    offset += count
                    onProgress(offset.toFloat() / bytes.size.coerceAtLeast(1))
                }
            }
        }
        return request("POST", "/api/upload", query = mapOf("folder" to folder), body = body).use { it.decode() }
    }

    fun downloadFile(fileUrl: String): ByteArray {
        val full = if (fileUrl.startsWith("http://") || fileUrl.startsWith("https://")) fileUrl
        else baseUrl.trimEnd('/') + "/" + fileUrl.trimStart('/')
        val request = Request.Builder().url(full).get().build()
        val response = try {
            httpClient.newCall(request).execute()
        } catch (e: IOException) {
            throw ApiException(ErrorMapper.networkMessage(e))
        }
        response.use {
            if (!it.isSuccessful) throw ApiException(ErrorMapper.httpMessage(it.code, null), it.code)
            return it.body?.bytes() ?: ByteArray(0)
        }
    }

    fun burnFile(fileId: String) {
        val body = buildJsonObject { put("file_id", fileId) }
        request("POST", "/api/files/burn", body = jsonBody(body)).use { }
    }

    // ------------------------------------------------------------ push

    fun registerPushToken(token: String) {
        val body = buildJsonObject {
            put("token", token)
            put("platform", "android")
        }
        request("POST", "/api/push/fcm", body = jsonBody(body)).use { }
    }

    fun deletePushToken(token: String) {
        val body = buildJsonObject { put("token", token) }
        request("DELETE", "/api/push/fcm", body = jsonBody(body)).use { }
    }

    // ------------------------------------------------------------ account

    // NOTE: src/worker.js is not present in this repository. These two endpoints are the
    // conventional account endpoints; verify against the deployed worker before release.
    fun deactivateAccount() {
        request("POST", "/api/account/deactivate").use { }
    }

    fun deleteAccount() {
        request("POST", "/api/account/delete").use { }
    }

    private fun encodePath(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    companion object {
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .pingInterval(0, TimeUnit.SECONDS)
            .build()
    }
}
