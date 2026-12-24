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
import com.aegischat.app.domain.SupportMessage
import com.aegischat.app.domain.SupportParser
import com.aegischat.app.domain.SupportTicket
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
        if (response.code == 401 || response.code == 403) {
            response.close()
            onUnauthorized()
            throw UnauthorizedException(statusCode = response.code)
        }
        if (!response.isSuccessful) {
            val raw = runCatching { response.body?.string() }.getOrNull()
            response.close()
            if (raw != null && raw.contains("session_revoked")) {
                onUnauthorized()
                throw SessionRevokedException()
            }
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

    /** Registers the FCM token. Returns the server's fcmConfigured flag, or null if absent. */
    fun registerPushToken(token: String): Boolean? {
        val body = buildJsonObject {
            put("token", token)
            put("platform", "android")
        }
        request("POST", "/api/push/fcm", body = jsonBody(body)).use { response ->
            val obj = runCatching { json.parseToJsonElement(response.bodyString()) as? JsonObject }.getOrNull()
            val flag = obj?.get("fcmConfigured") as? JsonPrimitive
            return flag?.contentOrNull?.toBooleanStrictOrNull()
        }
    }

    fun deletePushToken(token: String) {
        val body = buildJsonObject { put("token", token) }
        request("DELETE", "/api/push/fcm", body = jsonBody(body)).use { }
    }

    // ------------------------------------------------------------ support tickets

    // NOTE: src/worker.js is not present in this repository. These endpoints are an assumed
    // contract; the UI shows a clear message when the deployed worker does not implement them.
    fun getSupportTickets(): List<SupportTicket> {
        return request("GET", "/api/support/tickets").use { response ->
            val element = runCatching { json.parseToJsonElement(response.bodyString()) }.getOrNull()
            val array = when (element) {
                is JsonArray -> element
                is JsonObject -> (element["tickets"] as? JsonArray)
                    ?: (element["data"] as? JsonArray)
                    ?: JsonArray(emptyList())
                else -> JsonArray(emptyList())
            }
            array.mapNotNull { SupportParser.parseTicket(it) }
        }
    }

    fun createSupportTicket(
        subject: String,
        message: String,
        category: String?,
        encryptedPayload: String? = null,
    ): SupportTicket? {
        val body = buildJsonObject {
            put("subject", subject)
            if (!category.isNullOrBlank()) put("category", category)
            if (!encryptedPayload.isNullOrBlank()) {
                put("encrypted_payload", encryptedPayload)
            } else {
                put("message", message)
            }
        }
        return request("POST", "/api/support/tickets", body = jsonBody(body)).use { response ->
            val element = runCatching { json.parseToJsonElement(response.bodyString()) }.getOrNull()
            val obj = when (element) {
                is JsonObject -> (element["ticket"] as? JsonObject) ?: element
                else -> null
            }
            obj?.let { SupportParser.parseTicket(it) }
        }
    }

    fun getSupportMessages(ticketId: String): List<SupportMessage> {
        return request("GET", "/api/support/tickets/${encodePath(ticketId)}/messages").use { response ->
            val element = runCatching { json.parseToJsonElement(response.bodyString()) }.getOrNull()
            val array = when (element) {
                is JsonArray -> element
                is JsonObject -> (element["messages"] as? JsonArray)
                    ?: (element["data"] as? JsonArray)
                    ?: JsonArray(emptyList())
                else -> JsonArray(emptyList())
            }
            array.mapNotNull { SupportParser.parseMessage(it, ticketId) }
        }
    }

    fun sendSupportMessage(ticketId: String, message: String): SupportMessage? {
        val body = buildJsonObject { put("message", message) }
        return request("POST", "/api/support/tickets/${encodePath(ticketId)}/messages", body = jsonBody(body)).use { response ->
            val element = runCatching { json.parseToJsonElement(response.bodyString()) }.getOrNull()
            val obj = when (element) {
                is JsonObject -> (element["message"] as? JsonObject) ?: element
                else -> null
            }
            obj?.let { SupportParser.parseMessage(it, ticketId) }
        }
    }

    // ------------------------------------------------------------ avatars

    /** Uploads a raw image body (max 512 KB) to POST /api/avatar. Returns the server avatar_url. */
    fun uploadAvatar(bytes: ByteArray, mimeType: String): String {
        if (!mimeType.startsWith("image/")) throw ApiException("Bitte eine Bilddatei auswählen.")
        if (bytes.isEmpty()) throw ApiException("Bitte eine Bilddatei auswählen.")
        if (bytes.size > AVATAR_MAX_BYTES) throw ApiException("Profilbild ist zu groß (max. 512 KB).")
        val media = mimeType.toMediaType()
        val body = bytes.toRequestBody(media)
        return request("POST", "/api/avatar", body = body).use { response ->
            val obj = runCatching { json.parseToJsonElement(response.bodyString()).jsonObject }.getOrNull()
            val avatarUrl = obj?.get("avatar_url")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: throw ApiException("Profilbild-Upload fehlgeschlagen.")
            AvatarUrls.normalize(avatarUrl) ?: throw ApiException("Ungültige Avatar-URL.")
        }
    }

    /** Authenticated avatar download via GET /api/avatars/<userId> with Bean token. */
    fun downloadAvatar(userId: String): ByteArray {
        val safe = userId.trim()
        if (safe.isEmpty() || !safe.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
            throw ApiException("Ungültige Avatar-ID.")
        }
        return request("GET", "/api/avatars/${encodePath(safe)}", auth = true).use { response ->
            response.body?.bytes() ?: ByteArray(0)
        }
    }

    /** Downloads an internal avatar path returned by the server, with Bearer authentication. */
    fun downloadAvatarPath(path: String): ByteArray {
        val normalized = AvatarUrls.normalize(path) ?: throw ApiException("Ungültiger Avatar-Pfad.")
        return request("GET", normalized, auth = true).use { response ->
            response.body?.bytes() ?: ByteArray(0)
        }
    }

    // ------------------------------------------------------------ realtime & TURN

    /** Exchanges the Bearer token for a short-lived WebSocket ticket (POST /api/ws-ticket). */
    fun createWsTicket(): String {
        return request("POST", "/api/ws-ticket", body = jsonBody(buildJsonObject {}), auth = true).use { response ->
            val obj = runCatching { json.parseToJsonElement(response.bodyString()).jsonObject }.getOrNull()
            obj?.get("ticket")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: throw ApiException("Realtime-Ticket konnte nicht geladen werden.")
        }
    }

    /** Loads ICE servers exclusively from GET /api/turn-credentials. */
    fun turnCredentials(): TurnCredentials {
        return request("GET", "/api/turn-credentials", auth = true).use { response ->
            val root = runCatching { json.parseToJsonElement(response.bodyString()).jsonObject }.getOrNull()
                ?: return TurnCredentials(emptyList(), false)
            val relayRecommended = root["relayRecommended"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
            val servers = (root["iceServers"] as? JsonArray).orEmpty().mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val urls = when (val raw = obj["urls"] ?: obj["url"]) {
                    is JsonArray -> raw.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
                    is JsonPrimitive -> listOfNotNull(raw.contentOrNull?.takeIf { it.isNotBlank() })
                    else -> emptyList()
                }
                if (urls.isEmpty()) null else IceServerDto(
                    urls = urls,
                    username = obj["username"]?.jsonPrimitive?.contentOrNull,
                    credential = obj["credential"]?.jsonPrimitive?.contentOrNull,
                )
            }
            TurnCredentials(servers, relayRecommended)
        }
    }

    // ------------------------------------------------------------ link preview & geo

    fun linkPreview(url: String): com.aegischat.app.domain.LinkPreview {
        return request("GET", "/api/link-preview", query = mapOf("url" to url)).use { response ->
            json.decodeFromString(com.aegischat.app.domain.LinkPreview.serializer(), response.bodyString())
        }
    }

    fun geoSearch(query: String): List<com.aegischat.app.domain.GeoResult> {
        return request("GET", "/api/geo/search", query = mapOf("q" to query)).use { response ->
            val el = runCatching { json.parseToJsonElement(response.bodyString()) }.getOrNull()
            val arr = when (el) {
                is JsonArray -> el
                is JsonObject -> (el["results"] as? JsonArray) ?: JsonArray(emptyList())
                else -> JsonArray(emptyList())
            }
            arr.mapNotNull { runCatching { json.decodeFromJsonElement(com.aegischat.app.domain.GeoResult.serializer(), it) }.getOrNull() }
        }
    }

    fun geoReverse(lat: Double, lon: Double): com.aegischat.app.domain.GeoResult? {
        return request("GET", "/api/geo/reverse", query = mapOf("lat" to lat.toString(), "lon" to lon.toString())).use { response ->
            runCatching {
                json.decodeFromString(com.aegischat.app.domain.GeoResult.serializer(), response.bodyString())
            }.getOrNull()
        }
    }

    // ------------------------------------------------------------ admin

    fun adminStats(): com.aegischat.app.domain.AdminStats {
        return request("GET", "/api/admin/stats").use { response ->
            json.decodeFromString(com.aegischat.app.domain.AdminStats.serializer(), response.bodyString())
        }
    }

    fun adminSettings(): List<com.aegischat.app.domain.AdminSetting> {
        return request("GET", "/api/admin/settings").use { response ->
            val el = com.aegischat.app.domain.AdminParser.parseArray(response.bodyString())
            com.aegischat.app.domain.AdminParser.unwrapArray(el).mapNotNull { obj ->
                runCatching { json.decodeFromJsonElement(com.aegischat.app.domain.AdminSetting.serializer(), obj) }.getOrNull()
            }
        }
    }

    fun updateAdminSetting(key: String, value: String) {
        val body = buildJsonObject { put("key", key); put("value", value) }
        request("POST", "/api/admin/settings", body = jsonBody(body)).use { }
    }

    fun adminUsers(): List<com.aegischat.app.domain.AdminUser> {
        return request("GET", "/api/admin/users").use { response ->
            val el = com.aegischat.app.domain.AdminParser.parseArray(response.bodyString())
            com.aegischat.app.domain.AdminParser.unwrapArray(el).mapNotNull { obj ->
                runCatching { json.decodeFromJsonElement(com.aegischat.app.domain.AdminUser.serializer(), obj) }.getOrNull()
            }
        }
    }

    fun toggleFreezeUser(userId: String, disabled: Boolean) {
        val body = buildJsonObject { put("user_id", userId); put("is_disabled", disabled) }
        request("POST", "/api/admin/users/toggle-freeze", body = jsonBody(body)).use { }
    }

    fun adminInvites(): List<com.aegischat.app.domain.AdminInvite> {
        return request("GET", "/api/admin/invites").use { response ->
            val el = com.aegischat.app.domain.AdminParser.parseArray(response.bodyString())
            com.aegischat.app.domain.AdminParser.unwrapArray(el).mapNotNull { obj ->
                runCatching { json.decodeFromJsonElement(com.aegischat.app.domain.AdminInvite.serializer(), obj) }.getOrNull()
            }
        }
    }

    fun createAdminInvite(maxUses: Int, code: String?): com.aegischat.app.domain.AdminInvite? {
        val body = buildJsonObject {
            put("max_uses", maxUses)
            if (!code.isNullOrBlank()) put("code", code)
        }
        return request("POST", "/api/admin/invites", body = jsonBody(body)).use { response ->
            val el = com.aegischat.app.domain.AdminParser.parseArray(response.bodyString())
            com.aegischat.app.domain.AdminParser.unwrapArray(el).firstOrNull()?.let { obj ->
                runCatching { json.decodeFromJsonElement(com.aegischat.app.domain.AdminInvite.serializer(), obj) }.getOrNull()
            }
        }
    }

    fun deleteAdminInvite(code: String) {
        request("DELETE", "/api/admin/invites", query = mapOf("code" to code)).use { }
    }

    fun adminSupportTickets(): List<com.aegischat.app.domain.AdminSupportTicket> {
        return request("GET", "/api/admin/support/tickets").use { response ->
            val el = com.aegischat.app.domain.AdminParser.parseArray(response.bodyString())
            com.aegischat.app.domain.AdminParser.unwrapArray(el).mapNotNull { obj ->
                runCatching { json.decodeFromJsonElement(com.aegischat.app.domain.AdminSupportTicket.serializer(), obj) }.getOrNull()
            }
        }
    }

    fun updateAdminSupportTicket(ticketId: String?, ticketRef: String?, status: String?, replyMessage: String?) {
        val body = buildJsonObject {
            if (!ticketId.isNullOrBlank()) put("ticket_id", ticketId)
            if (!ticketRef.isNullOrBlank()) put("ticket_ref", ticketRef)
            if (!status.isNullOrBlank()) put("status", status)
            if (!replyMessage.isNullOrBlank()) put("reply_message", replyMessage)
        }
        request("PATCH", "/api/admin/support/tickets", body = jsonBody(body)).use { }
    }

    // ------------------------------------------------------------ account

    fun deactivateAccount(userId: String) {
        val body = buildJsonObject { put("user_id", userId) }
        request("POST", "/api/auth/deactivate", body = jsonBody(body)).use { }
    }

    fun deleteAccount(userId: String) {
        val body = buildJsonObject { put("user_id", userId) }
        request("POST", "/api/auth/delete-account", body = jsonBody(body)).use { }
    }

    private fun encodePath(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** Test helper: performs an authenticated GET through the shared request pipeline. */
    internal fun requestForTest(path: String) {
        request("GET", path, auth = true).close()
    }

    companion object {
        const val AVATAR_MAX_BYTES = 512 * 1024

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .pingInterval(0, TimeUnit.SECONDS)
            .build()
    }
}


data class IceServerDto(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null,
)

data class TurnCredentials(
    val iceServers: List<IceServerDto>,
    val relayRecommended: Boolean,
)

/** Only internal avatar paths are allowed. External URLs are rejected. */
object AvatarUrls {
    private val allowed = Regex("^/api/avatars/[A-Za-z0-9_-]+$")

    fun normalize(url: String?): String? {
        val value = url?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (allowed.matches(value)) return value
        if (value.startsWith("/api/avatars/")) {
            val id = value.removePrefix("/api/avatars/").substringBefore('?').substringBefore('#')
            if (id.isNotEmpty() && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
                return "/api/avatars/$id"
            }
        }
        return null
    }

    fun isSafe(url: String?): Boolean = normalize(url) != null
}
