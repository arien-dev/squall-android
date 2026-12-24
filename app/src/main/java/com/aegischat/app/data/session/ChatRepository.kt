package com.aegischat.app.data.session

import com.aegischat.app.data.api.ApiClient
import com.aegischat.app.data.api.ApiException
import com.aegischat.app.data.api.AvatarUrls
import com.aegischat.app.data.api.TurnCredentials
import com.aegischat.app.data.api.ErrorMapper
import com.aegischat.app.data.api.UnauthorizedException
import com.aegischat.app.data.crypto.CryptoEngine
import com.aegischat.app.data.local.AppDatabase
import com.aegischat.app.data.local.BurnerEntity
import com.aegischat.app.data.local.CacheStore
import com.aegischat.app.data.local.ChatEntity
import com.aegischat.app.data.local.ContactEntity
import com.aegischat.app.data.local.GroupEntity
import com.aegischat.app.data.local.MessageEntity
import com.aegischat.app.data.local.SettingsStore
import com.aegischat.app.data.ws.RealtimeClient
import com.aegischat.app.data.ws.WsEvent
import com.aegischat.app.domain.AuthResponse
import com.aegischat.app.domain.ChatItem
import com.aegischat.app.domain.ContactDto
import com.aegischat.app.domain.Group
import com.aegischat.app.domain.LocalContact
import com.aegischat.app.domain.MessageDto
import com.aegischat.app.domain.MessagePayload
import com.aegischat.app.domain.ParsedPayload
import com.aegischat.app.domain.PayloadParser
import com.aegischat.app.domain.Profile
import com.aegischat.app.domain.Retention
import com.aegischat.app.domain.RetentionMode
import com.aegischat.app.domain.Timestamp
import com.aegischat.app.domain.User
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class ChatMessage(
    val entity: MessageEntity,
    val payload: ParsedPayload?,
    val plaintext: String?,
    val failed: Boolean,
) {
    val fromMe: Boolean get() = entity.fromMe
    val id: String get() = entity.id
    val createdAt: Long get() = entity.createdAt
    val viewOnce: Boolean get() = entity.viewOnce || payload?.viewOnce == true
    val isCallSignal: Boolean get() = payload?.type == "call-signal"
}

sealed class RealtimeUpdate {
    data class NewMessage(val message: ChatMessage, val roomId: String, val peer: String, val fromMe: Boolean) : RealtimeUpdate()
    data class Typing(val from: String, val roomId: String?) : RealtimeUpdate()
    data object ChatsChanged : RealtimeUpdate()
    data class CallSignal(val payload: ParsedPayload, val roomId: String, val messageId: String, val peer: String) : RealtimeUpdate()
    data class MessageDeleted(val id: String, val roomId: String?) : RealtimeUpdate()
}

class ChatRepository(
    private val api: ApiClient,
    private val db: AppDatabase,
    private val settings: SettingsStore,
    private val cache: CacheStore,
    private val realtime: RealtimeClient,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false }
    private val messageDao = db.messageDao()
    private val chatDao = db.chatDao()
    private val contactDao = db.contactDao()
    private val burnerDao = db.burnerDao()
    private val groupDao = db.groupDao()

    @Volatile var session: SessionData? = null
    @Volatile var onUnauthorized: () -> Unit = {}
    @Volatile
    private var cachedTurn: TurnCredentials? = null

    suspend fun refreshTurnCredentials() {
        runCatching { withContext(Dispatchers.IO) { api.turnCredentials() } }
            .onSuccess { cachedTurn = it }
    }

    /** ICE servers exclusively from GET /api/turn-credentials (never hardcoded STUN). */
    fun currentTurnCredentials(): TurnCredentials = cachedTurn ?: TurnCredentials(emptyList(), false)

    @Volatile var activeRoomId: String? = null
    @Volatile var appInForeground: Boolean = false
    @Volatile var lastCallOfferCreatedAt: Long? = null
    @Volatile var lastCallOfferMessageId: String? = null

    private val sharedKeys = ConcurrentHashMap<String, ByteArray>()
    private val peerPublicKeys = ConcurrentHashMap<String, String>()
    private val ownNumbers = ConcurrentHashMap.newKeySet<String>()

    private val _updates = MutableSharedFlow<RealtimeUpdate>(extraBufferCapacity = 128)
    val updates: SharedFlow<RealtimeUpdate> = _updates

    private var realtimeJob: Job? = null
    private var pollJob: Job? = null
    private var scopeRef: CoroutineScope? = null

    // ------------------------------------------------------------ session lifecycle

    fun applySession(session: SessionData?) {
        this.session = session
        cachedTurn = null
        sharedKeys.clear()
        peerPublicKeys.clear()
        ownNumbers.clear()
        if (session != null) {
            ownNumbers.add(session.mainNumber)
            api.tokenProvider = { this.session?.accessToken }
        } else {
            api.tokenProvider = { null }
        }
    }

    fun isOwnNumber(number: String): Boolean = number.isNotBlank() && (ownNumbers.contains(number) || number == session?.mainNumber)

    suspend fun refreshOwnNumbers() = withContext(Dispatchers.IO) {
        ownNumbers.clear()
        session?.mainNumber?.let { ownNumbers.add(it) }
        burnerDao.getBurners().forEach { ownNumbers.add(it.burnerNumber) }
    }

    suspend fun login(identifier: String, password: String): SessionData = withContext(Dispatchers.IO) {
        val response = api.login(identifier, password)
        completeLogin(response, identifier, password)
    }

    private fun completeLogin(response: AuthResponse, identifier: String, password: String): SessionData {
        var profile = response.profile
        var publicKey = profile.publicKey
        var encryptedPrivateKey = profile.encryptedPrivateKey
        var privateJwk: String
        if (publicKey.isNullOrBlank() || encryptedPrivateKey.isNullOrBlank()) {
            val pair = CryptoEngine.generateKeyPair()
            val encrypted = CryptoEngine.encryptPrivateKey(pair.privateJwkJson, password)
            val updated = runCatching {
                api.updateProfile(
                    mapOf(
                        "public_key" to JsonPrimitive(pair.publicKeyB64),
                        "encrypted_private_key" to JsonPrimitive(encrypted),
                    ),
                )
            }.getOrNull()
            profile = mergeProfile(profile, updated).copy(
                publicKey = pair.publicKeyB64,
                encryptedPrivateKey = encrypted,
            )
            publicKey = pair.publicKeyB64
            encryptedPrivateKey = encrypted
            privateJwk = pair.privateJwkJson
        } else {
            privateJwk = CryptoEngine.decryptPrivateKey(encryptedPrivateKey, password)
                ?: throw ApiException("Privater Schlüssel konnte nicht entschlüsselt werden.")
            if (CryptoEngine.isLegacyPrivateKeyVault(encryptedPrivateKey)) {
                val rehashed = CryptoEngine.encryptPrivateKey(privateJwk, password)
                val updated = runCatching {
                    api.updateProfile(mapOf("encrypted_private_key" to JsonPrimitive(rehashed)))
                }.getOrNull()
                profile = mergeProfile(profile, updated).copy(
                    publicKey = publicKey,
                    encryptedPrivateKey = updated?.encryptedPrivateKey?.takeIf { it.isNotBlank() } ?: rehashed,
                )
            } else if (AvatarUrls.normalize(profile.avatarUrl) != profile.avatarUrl) {
                profile = profile.copy(avatarUrl = AvatarUrls.normalize(profile.avatarUrl))
            }
        }
        val now = System.currentTimeMillis()
        val session = SessionData(
            accessToken = response.accessToken,
            user = response.user,
            profile = profile,
            privateJwkJson = privateJwk,
            publicKey = publicKey,
            theme = settings.theme.value,
            pushEnabled = settings.pushEnabled.value,
            readReceiptsEnabled = profile.readReceiptsEnabled,
            paddingEnabled = true,
            lastSenderNumber = settings.lastSenderNumber.value,
            accountPassword = password,
            issuedAtMs = now,
            expiresAtMs = tokenExpiry(response, now),
        )
        settings.savedIdentifier = identifier
        settings.displayName = session.displayName
        settings.setReadReceipts(profile.readReceiptsEnabled)
        return session
    }

    private fun tokenExpiry(response: AuthResponse, now: Long): Long {
        val max = now + SessionData.TOKEN_TTL_MS
        val fromExpiresIn = response.expiresIn?.takeIf { it > 0 }?.let { now + it * 1000L }
        val fromTimestamp = Timestamp.parse(response.expiresAt)
            ?: Timestamp.parse(response.tokenExpiresAt)
        val candidate = fromExpiresIn ?: fromTimestamp
        return if (candidate != null && candidate > now) minOf(candidate, max) else max
    }

    private fun mergeProfile(base: Profile, updated: Profile?): Profile {
        if (updated == null) return base
        return base.copy(
            displayName = updated.displayName ?: base.displayName,
            bio = updated.bio ?: base.bio,
            avatarUrl = AvatarUrls.normalize(updated.avatarUrl) ?: base.avatarUrl,
            shareProfile = updated.shareProfile,
            readReceiptsEnabled = updated.readReceiptsEnabled,
            publicKey = updated.publicKey?.takeIf { it.isNotBlank() } ?: base.publicKey,
            encryptedPrivateKey = updated.encryptedPrivateKey?.takeIf { it.isNotBlank() } ?: base.encryptedPrivateKey,
            isAdmin = updated.isAdmin || base.isAdmin,
            isSupport = updated.isSupport || base.isSupport,
        )
    }

    suspend fun register(username: String, password: String, inviteCode: String?): SessionData = withContext(Dispatchers.IO) {
        val pair = CryptoEngine.generateKeyPair()
        val encrypted = CryptoEngine.encryptPrivateKey(pair.privateJwkJson, password)
        val mainNumber = CryptoEngine.generateMainNumber()
        val response = api.register(
            username = username,
            password = password,
            mainNumber = mainNumber,
            encryptedPrivateKey = encrypted,
            publicKey = pair.publicKeyB64,
            inviteCode = inviteCode,
        )
        val profile = response.profile.copy(
            publicKey = response.profile.publicKey ?: pair.publicKeyB64,
            encryptedPrivateKey = response.profile.encryptedPrivateKey ?: encrypted,
            mainNumber = response.profile.mainNumber ?: response.user.mainNumber.ifBlank { mainNumber },
        )
        val session = SessionData(
            accessToken = response.accessToken,
            user = response.user,
            profile = profile,
            privateJwkJson = pair.privateJwkJson,
            publicKey = pair.publicKeyB64,
            theme = settings.theme.value,
            pushEnabled = settings.pushEnabled.value,
            readReceiptsEnabled = profile.readReceiptsEnabled,
            paddingEnabled = true,
            accountPassword = password,
            issuedAtMs = System.currentTimeMillis(),
            expiresAtMs = System.currentTimeMillis() + SessionData.TOKEN_TTL_MS,
        )
        settings.savedIdentifier = username
        settings.displayName = session.displayName
        session
    }

    suspend fun logout(deletePush: Boolean = true) = withContext(Dispatchers.IO) {
        if (deletePush) {
            settings.fcmToken?.takeIf { it.isNotBlank() }?.let { token ->
                runCatching { api.deletePushToken(token) }
            }
        }
        settings.fcmToken = null
        stopRealtime()
        clearLocalData()
    }

    suspend fun clearLocalData() = withContext(Dispatchers.IO) {
        messageDao.clearAll()
        chatDao.clearAll()
        contactDao.clearAll()
        burnerDao.clearAll()
        groupDao.clearAll()
        cache.clear()
        cachedTurn = null
        sharedKeys.clear()
        peerPublicKeys.clear()
        ownNumbers.clear()
        settings.clearSessionScoped()
        session = null
    }

    suspend fun updateSession(session: SessionData, vault: SessionVault) {
        this.session = session
        vault.updateSession(session)
    }

    // ------------------------------------------------------------ realtime

    fun startRealtime(scope: CoroutineScope) {
        scopeRef = scope
        realtimeJob?.cancel()
        pollJob?.cancel()
        realtime.connect()
        realtimeJob = scope.launch(Dispatchers.IO) {
            realtime.events.collect { event -> handleWsEvent(event) }
        }
        pollJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(15_000)
                if (!realtime.connected.value && session != null) {
                    runCatching { syncChats() }
                }
            }
        }
    }

    fun stopRealtime() {
        realtimeJob?.cancel()
        pollJob?.cancel()
        realtimeJob = null
        pollJob = null
        realtime.disconnect()
    }

    fun reconnectRealtime() {
        if (session != null) realtime.reconnectNow()
    }

    suspend fun syncPending() = withContext(Dispatchers.IO) {
        val since = settings.lastPendingSyncIso
        val nowIso = Timestamp.nowIso()
        val pending = runCatching { api.getPending(since) }.getOrDefault(emptyList())
        pending.forEach { processIncoming(it) }
        settings.lastPendingSyncIso = nowIso
    }

    private suspend fun handleWsEvent(event: WsEvent) {
        val obj = event.payload
        try {
            when (event.type) {
                "session_revoked" -> {
                    onUnauthorized()
                }
                "message" -> {
                    val msgObj = (obj["message"] as? JsonObject) ?: obj
                    val dto = json.decodeFromJsonElement(MessageDto.serializer(), msgObj)
                    processIncoming(dto)
                }
                "message_deleted" -> {
                    val id = obj.str("message_id") ?: obj.str("id") ?: return
                    val existing = messageDao.getById(id)
                    messageDao.deleteById(id)
                    _updates.tryEmit(RealtimeUpdate.MessageDeleted(id, existing?.roomId))
                    _updates.tryEmit(RealtimeUpdate.ChatsChanged)
                }
                "messages_deleted" -> {
                    val roomId = obj.str("room_id")
                    if (roomId != null) {
                        messageDao.deleteRoom(roomId)
                    } else {
                        val ids = (obj["message_ids"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                            ?: (obj["ids"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                        ids?.forEach { messageDao.deleteById(it) }
                    }
                    _updates.tryEmit(RealtimeUpdate.ChatsChanged)
                }
                "message_receipt" -> handleReceipt(obj)
                "chat_updated" -> handleChatUpdated(obj)
                "chat_deleted" -> {
                    val roomId = obj.str("room_id") ?: (obj["chat"] as? JsonObject)?.str("room_id") ?: return
                    messageDao.deleteRoom(roomId)
                    chatDao.delete(roomId)
                    _updates.tryEmit(RealtimeUpdate.ChatsChanged)
                }
                "typing" -> {
                    val from = obj.str("sender_number") ?: obj.str("from") ?: obj.str("sender") ?: return
                    val roomId = obj.str("room_id")
                    _updates.tryEmit(RealtimeUpdate.Typing(from, roomId))
                }
            }
        } catch (e: UnauthorizedException) {
            onUnauthorized()
        } catch (e: Exception) {
            // Never crash on malformed events
        }
    }

    private suspend fun handleReceipt(obj: JsonObject) {
        val messageId = obj.str("message_id") ?: obj.str("id")
        val roomId = obj.str("room_id")
        val status = obj.str("status")
        val now = System.currentTimeMillis()
        if (messageId != null) {
            val existing = messageDao.getById(messageId)
            if (existing != null) {
                val updated = when (status) {
                    "read" -> existing.copy(readAt = Timestamp.parse(obj["read_at"]) ?: now, deliveredAt = existing.deliveredAt ?: now)
                    "delivered" -> existing.copy(deliveredAt = Timestamp.parse(obj["delivered_at"]) ?: now)
                    else -> existing.copy(
                        deliveredAt = Timestamp.parse(obj["delivered_at"]) ?: existing.deliveredAt,
                        readAt = Timestamp.parse(obj["read_at"]) ?: existing.readAt,
                    )
                }
                messageDao.upsert(updated)
            }
        } else if (roomId != null) {
            if (status == "read" || obj["read_at"] != null) {
                messageDao.markRead(roomId, Timestamp.parse(obj["read_at"]) ?: now)
            }
        }
    }

    private suspend fun handleChatUpdated(obj: JsonObject) {
        val chatObj = (obj["chat"] as? JsonObject) ?: obj
        val roomId = chatObj.str("room_id") ?: return
        val existing = chatDao.getChat(roomId)
        val mode = chatObj.str("retention_mode") ?: existing?.retentionMode ?: "forever"
        val seconds = chatObj["retention_seconds"]?.let { (it as? JsonPrimitive)?.contentOrNull?.toLongOrNull() }
            ?: existing?.retentionSeconds
        if (existing != null) {
            chatDao.upsert(existing.copy(retentionMode = mode, retentionSeconds = seconds))
        } else {
            val peer = chatObj["peer"].asPeerString()
            if (peer.isNotBlank()) {
                chatDao.upsert(
                    ChatEntity(
                        roomId = roomId,
                        peer = peer,
                        lastMessageAt = Timestamp.parse(chatObj["last_message_at"]) ?: System.currentTimeMillis(),
                        messageCount = chatObj["message_count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
                        retentionMode = mode,
                        retentionSeconds = seconds,
                    ),
                )
            }
        }
        _updates.tryEmit(RealtimeUpdate.ChatsChanged)
    }

    // ------------------------------------------------------------ incoming / sending

    suspend fun processIncoming(dto: MessageDto) = withContext(Dispatchers.IO) {
        if (dto.id.isBlank()) return@withContext
        val fromMe = isOwnNumber(dto.senderNumber)
        val peer = if (fromMe) dto.recipientNumber else dto.senderNumber
        val roomId = dto.roomId.ifBlank { peer }
        val createdAt = dto.createdAtMillis.takeIf { it > 0 } ?: System.currentTimeMillis()
        val existing = messageDao.getById(dto.id)
        // Own messages are stored locally with a self-readable v1 copy created at send time.
        // Never overwrite it with the server's v2 ciphertext (which the sender cannot decrypt).
        val storedPayload = if (fromMe && existing != null) existing.encryptedPayload else dto.payloadString
        val entity = MessageEntity(
            id = dto.id,
            roomId = roomId,
            senderId = dto.senderId,
            recipientId = dto.recipientId,
            senderNumber = dto.senderNumber,
            recipientNumber = dto.recipientNumber,
            encryptedPayload = storedPayload,
            createdAt = createdAt,
            expiresAt = dto.expiresAtMillis,
            viewOnce = dto.viewOnce,
            viewedAt = dto.viewedAtMillis,
            deliveredAt = dto.deliveredAtMillis,
            readAt = dto.readAtMillis,
            messageType = dto.messageType,
            fromMe = fromMe,
        )
        messageDao.upsert(entity)

        if (peer.isNotBlank()) {
            val existingChat = chatDao.getChat(roomId)
            val contact = contactDao.getContact(peer)
            val chat = existingChat?.copy(
                lastMessageAt = maxOf(existingChat.lastMessageAt, createdAt),
                messageCount = maxOf(existingChat.messageCount, 0) + if (existing == null) 1 else 0,
                peerName = existingChat.peerName ?: contact?.displayName,
            ) ?: ChatEntity(
                roomId = roomId,
                peer = peer,
                lastMessageAt = createdAt,
                messageCount = 1,
                retentionMode = "forever",
                retentionSeconds = null,
                peerName = contact?.displayName,
            )
            chatDao.upsert(chat)
        }

        if (!fromMe) {
            runCatching { api.markDelivered(listOf(dto.id)) }
            if (messageDao.getById(dto.id)?.deliveredAt == null) {
                messageDao.upsert(entity.copy(deliveredAt = System.currentTimeMillis()))
            }
            if (activeRoomId == roomId && settings.readReceipts.value) {
                runCatching { markRead(roomId, peer) }
            }
        }

        if (!fromMe && sharedKeys[peer] == null) {
            runCatching { ensureSharedKey(peer) }
        }
        val decrypted = decryptEntity(entity)
        val groupPayload = decrypted.payload
        if (groupPayload?.type == "group_chat") {
            val gid = groupPayload.groupId?.takeIf { it.isNotBlank() }
            if (gid != null && groupDao.getGroup(gid) == null) {
                val name = groupPayload.groupName?.takeIf { it.isNotBlank() } ?: "Gruppe"
                val explicitMembers = groupPayload.members?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
                val members = (explicitMembers + peer + (session?.mainNumber ?: ""))
                    .map { it.trim() } .filter { it.isNotBlank() && it != session?.mainNumber }
                    .distinct()
                groupDao.upsert(
                    GroupEntity(
                        gid,
                        name,
                        json.encodeToString(ListSerializer(String.serializer()), members.takeIf { it.isNotEmpty() } ?: listOf(peer)),
                    ),
                )
                _updates.tryEmit(RealtimeUpdate.ChatsChanged)
            }
        }
        val isCallSignal = decrypted.payload?.type == "call-signal"
        if (isCallSignal) {
            val event = decrypted.payload?.event
            if (event == "call-offer") {
                lastCallOfferCreatedAt = createdAt
                lastCallOfferMessageId = dto.id
            }
            if (!fromMe) {
                _updates.tryEmit(RealtimeUpdate.CallSignal(decrypted.payload!!, roomId, dto.id, peer))
            }
            // Call signals must never appear in the chat history: remove local row and D1 entry.
            runCatching { messageDao.deleteById(dto.id) }
            if (!fromMe) {
                scopeRef?.launch(Dispatchers.IO) { runCatching { api.deleteMessage(dto.id) } }
            }
            _updates.tryEmit(RealtimeUpdate.ChatsChanged)
            return@withContext
        }
        _updates.tryEmit(RealtimeUpdate.NewMessage(decrypted, roomId, peer, fromMe))
    }

    suspend fun sendText(
        peer: String,
        text: String,
        senderNumber: String,
        viewOnce: Boolean = false,
    ): Result<Unit> = sendPayload(
        peer = peer,
        payload = MessagePayload.Text(text),
        senderNumber = senderNumber,
        messageType = if (viewOnce) "view_once" else null,
    )

    suspend fun sendLocation(
        peer: String,
        lat: Double,
        lon: Double,
        label: String?,
        address: String?,
        senderNumber: String,
    ): Result<Unit> = sendPayload(
        peer = peer,
        payload = MessagePayload.Location(lat, lon, label, address),
        senderNumber = senderNumber,
    )

    suspend fun sendFile(
        peer: String,
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        caption: String?,
        viewOnce: Boolean,
        senderNumber: String,
        onProgress: (Float) -> Unit = {},
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val key = ensureSharedKey(peer)
            val encrypted = CryptoEngine.encryptFile(bytes, key)
            val upload = api.uploadFile(encrypted, "files", onProgress)
            sendPayload(
                peer = peer,
                payload = MessagePayload.File(
                    fileUrl = upload.fileUrl,
                    fileId = upload.fileId,
                    fileName = fileName,
                    fileSize = bytes.size.toLong(),
                    mimeType = mimeType,
                    caption = caption,
                    viewOnce = viewOnce,
                ),
                senderNumber = senderNumber,
                messageType = if (viewOnce) "view_once" else null,
            )
        } catch (e: Exception) {
            Result.failure(ErrorMapper.toApiException(e))
        }
    }

    suspend fun sendVoice(
        peer: String,
        bytes: ByteArray,
        durationMs: Long,
        senderNumber: String,
        viewOnce: Boolean = false,
        onProgress: (Float) -> Unit = {},
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val key = ensureSharedKey(peer)
            val encrypted = CryptoEngine.encryptFile(bytes, key)
            val upload = api.uploadFile(encrypted, "audios", onProgress)
            sendPayload(
                peer = peer,
                payload = MessagePayload.Voice(
                    fileUrl = upload.fileUrl,
                    fileId = upload.fileId,
                    durationMs = durationMs,
                    mimeType = "audio/mp4",
                    viewOnce = viewOnce,
                ),
                senderNumber = senderNumber,
                messageType = if (viewOnce) "view_once" else null,
            )
        } catch (e: Exception) {
            Result.failure(ErrorMapper.toApiException(e))
        }
    }

    suspend fun sendGroupMessage(group: Group, text: String, senderNumber: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val allMembers = (group.members + senderNumber).map { it.trim() }.filter { it.isNotBlank() }.distinct()
            // Local echo in the group history (Room), encrypted with the first member's key.
            val firstPeer = group.members.firstOrNull()
            if (firstPeer != null) {
                val key = ensureSharedKey(firstPeer)
                val payload = MessagePayload.GroupChat(group.id, group.name, text, senderNumber, allMembers)
                val localId = "local-${java.util.UUID.randomUUID()}"
                messageDao.upsert(
                    MessageEntity(
                        id = localId,
                        roomId = group.id,
                        senderId = null,
                        recipientId = null,
                        senderNumber = senderNumber,
                        recipientNumber = firstPeer,
                        encryptedPayload = CryptoEngine.encryptPayload(payload.encode(), key, pad = true),
                        createdAt = System.currentTimeMillis(),
                        expiresAt = null,
                        viewOnce = false,
                        viewedAt = null,
                        deliveredAt = System.currentTimeMillis(),
                        readAt = null,
                        messageType = null,
                        fromMe = true,
                    ),
                )
            }
            for (member in group.members) {
                val payload = MessagePayload.GroupChat(
                    groupId = group.id,
                    groupName = group.name,
                    text = text,
                    sender = senderNumber,
                    members = allMembers,
                )
                val result = sendPayload(member, payload, senderNumber)
                if (result.isFailure) return@withContext result
            }
            _updates.tryEmit(RealtimeUpdate.ChatsChanged)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(ErrorMapper.toApiException(e))
        }
    }

    suspend fun sendCallSignal(
        peer: String,
        senderNumber: String,
        signal: MessagePayload.CallSignal,
    ): Result<Unit> = sendPayload(
        peer = peer,
        payload = signal,
        senderNumber = senderNumber,
        messageType = if (signal.event == "call-offer") "call-offer" else "call-signal",
    )

    private suspend fun sendPayload(
        peer: String,
        payload: MessagePayload,
        senderNumber: String,
        messageType: String? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val key = ensureSharedKey(peer)
            val plaintext = payload.encode()
            val encrypted = encryptForPeer(peer, plaintext, key)
            val response = api.sendMessage(senderNumber, peer, encrypted, messageType)
            if (response != null && response.id.isNotBlank()) {
                // Persist a self-readable v1 copy locally; the server keeps the v2 ciphertext.
                val localCopy = CryptoEngine.encryptPayload(plaintext, key, pad = true)
                processIncoming(
                    response.copy(
                        senderNumber = response.senderNumber.ifBlank { senderNumber },
                        recipientNumber = response.recipientNumber.ifBlank { peer },
                        encryptedPayload = localCopy,
                    ),
                )
            } else {
                runCatching { loadConversation(peer) }
            }
            Result.success(Unit)
        } catch (e: UnauthorizedException) {
            onUnauthorized()
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(ErrorMapper.toApiException(e))
        }
    }

    /** Encrypts with the v2 envelope when peer metadata is available, otherwise v1. */
    fun encryptForPeer(peer: String, plaintext: String, sharedKey: ByteArray): String {
        val current = session
        val peerPublicKey = peerPublicKeys[peer]
        return if (current != null && peerPublicKey != null && current.publicKey.isNotBlank()) {
            runCatching {
                CryptoEngine.encryptPayloadV2(
                    plaintext = plaintext,
                    sharedKey = sharedKey,
                    localPublicKeyB64 = current.publicKey,
                    peerPublicKey = peerPublicKey,
                    pad = true,
                )
            }.getOrElse {
                CryptoEngine.encryptPayload(plaintext, sharedKey, pad = true)
            }
        } else {
            CryptoEngine.encryptPayload(plaintext, sharedKey, pad = true)
        }
    }

    /** Optional E2EE support ticket payload encrypted for support account 11111111. */
    suspend fun encryptSupportTicketPayload(subject: String, category: String?, message: String): String? = withContext(Dispatchers.IO) {
        val current = session ?: return@withContext null
        return@withContext try {
            val support = api.resolveProfile(number = "11111111")
            val supportKey = support.publicKey?.takeIf { it.isNotBlank() } ?: return@withContext null
            val shared = CryptoEngine.deriveSharedKey(current.privateJwkJson, supportKey)
            val jsonText = buildJsonObject {
                put("subject", subject)
                if (!category.isNullOrBlank()) put("category", category)
                put("message", message)
            }.toString()
            CryptoEngine.encryptPayloadV2(
                plaintext = jsonText,
                sharedKey = shared,
                localPublicKeyB64 = current.publicKey,
                peerPublicKey = supportKey,
                pad = true,
            )
        } catch (e: Exception) {
            null
        }
    }

    // ------------------------------------------------------------ keys & decryption

    suspend fun ensureSharedKey(peer: String): ByteArray {
        sharedKeys[peer]?.let { return it }
        val session = session ?: throw ApiException("Nicht angemeldet.")
        var contact = contactDao.getContact(peer) ?: contactDao.getByUsername(peer)
        if (contact == null || contact.publicKey.isBlank()) {
            val profile = resolveProfile(peer)
            val publicKey = profile.publicKey?.takeIf { it.isNotBlank() }
                ?: throw ApiException("Öffentlicher Schlüssel des Kontakts fehlt.")
            contact = ContactEntity(
                number = profile.mainNumber ?: peer,
                username = profile.username ?: "",
                displayName = profile.displayName ?: profile.username ?: peer,
                avatarUrl = AvatarUrls.normalize(profile.avatarUrl),
                publicKey = publicKey,
                nickname = contact?.nickname,
            )
            contactDao.upsert(contact)
        }
        val key = CryptoEngine.deriveSharedKey(session.privateJwkJson, contact.publicKey)
        sharedKeys[peer] = key
        sharedKeys[contact.number] = key
        peerPublicKeys[peer] = contact.publicKey
        peerPublicKeys[contact.number] = contact.publicKey
        return key
    }

    fun cachedKey(peer: String): ByteArray? = sharedKeys[peer]

    suspend fun deleteCallSignalMessage(messageId: String) = withContext(Dispatchers.IO) {
        messageDao.deleteById(messageId)
        runCatching { api.deleteMessage(messageId) }
    }

    fun decryptEntity(entity: MessageEntity): ChatMessage {
        if (entity.encryptedPayload.startsWith("LOCAL:")) {
            val plain = entity.encryptedPayload.removePrefix("LOCAL:")
            return ChatMessage(entity, PayloadParser.parse(plain), plain, failed = false)
        }
        val peer = if (entity.fromMe) entity.recipientNumber else entity.senderNumber
        val key = sharedKeys[peer] ?: sharedKeys[entity.roomId]
        if (key == null) {
            return ChatMessage(entity, null, null, failed = true)
        }
        val current = session
        val peerPub = peerPublicKeys[peer] ?: peerPublicKeys[entity.roomId]
        val plain = CryptoEngine.decryptPayloadOrNull(
            encryptedPayloadJson = entity.encryptedPayload,
            sharedKey = key,
            localPrivateJwk = current?.privateJwkJson,
            peerPublicKey = peerPub,
        )
        if (plain == null) {
            return ChatMessage(entity, null, null, failed = true)
        }
        val parsed = PayloadParser.parse(plain)
        return ChatMessage(entity, parsed, plain, failed = false)
    }

    suspend fun resolveProfile(query: String): Profile {
        return try {
            if (query.all { it.isDigit() } && query.length >= 6) {
                api.resolveProfile(number = query)
            } else {
                api.resolveProfile(username = query)
            }
        } catch (e: ApiException) {
            // Fallback to the other identifier type
            if (query.all { it.isDigit() }) api.resolveProfile(username = query) else api.resolveProfile(number = query)
        }
    }

    // ------------------------------------------------------------ conversations & chats

    suspend fun syncChats() = withContext(Dispatchers.IO) {
        val chats = api.getChats()
        for (dto in chats) {
            val peer = dto.peerString
            if (peer.isBlank()) continue
            val existing = chatDao.getChat(dto.roomId)
            val contact = contactDao.getContact(peer)
            chatDao.upsert(
                ChatEntity(
                    roomId = dto.roomId,
                    peer = peer,
                    lastMessageAt = dto.lastMessageAtMillis ?: existing?.lastMessageAt ?: 0L,
                    messageCount = dto.messageCount ?: existing?.messageCount ?: 0,
                    retentionMode = dto.retentionMode ?: existing?.retentionMode ?: "forever",
                    retentionSeconds = dto.retentionSeconds ?: existing?.retentionSeconds,
                    lastReadAt = existing?.lastReadAt ?: 0L,
                    peerName = existing?.peerName ?: contact?.displayName,
                ),
            )
        }
        _updates.tryEmit(RealtimeUpdate.ChatsChanged)
    }

    suspend fun loadConversation(peer: String, before: String? = null): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
        if (session != null) runCatching { ensureSharedKey(peer) }
        val response = api.getConversationMessages(peer, 30, before)
        val roomId = response.roomId.ifBlank { peer }
        val existingChat = chatDao.getChat(roomId)
        val contact = contactDao.getContact(peer)
        var latest = existingChat?.lastMessageAt ?: 0L
        var count = existingChat?.messageCount ?: 0
        val entities = response.messages.map { dto ->
            val fromMe = isOwnNumber(dto.senderNumber)
            val createdAt = dto.createdAtMillis.takeIf { it > 0 } ?: System.currentTimeMillis()
            latest = maxOf(latest, createdAt)
            count++
            val existingEntity = if (fromMe) messageDao.getById(dto.id) else null
            MessageEntity(
                id = dto.id,
                roomId = dto.roomId.ifBlank { roomId },
                senderId = dto.senderId,
                recipientId = dto.recipientId,
                senderNumber = dto.senderNumber.ifBlank { if (fromMe) session?.mainNumber ?: "" else peer },
                recipientNumber = dto.recipientNumber.ifBlank { if (fromMe) peer else session?.mainNumber ?: "" },
                encryptedPayload = if (fromMe && existingEntity != null) existingEntity.encryptedPayload else dto.payloadString,
                createdAt = createdAt,
                expiresAt = dto.expiresAtMillis,
                viewOnce = dto.viewOnce,
                viewedAt = dto.viewedAtMillis,
                deliveredAt = dto.deliveredAtMillis,
                readAt = dto.readAtMillis,
                messageType = dto.messageType,
                fromMe = fromMe,
            )
        }
        messageDao.upsertAll(entities)
        chatDao.upsert(
            ChatEntity(
                roomId = roomId,
                peer = peer,
                lastMessageAt = latest,
                messageCount = count,
                retentionMode = response.retentionMode ?: existingChat?.retentionMode ?: "forever",
                retentionSeconds = response.retentionSeconds ?: existingChat?.retentionSeconds,
                lastReadAt = existingChat?.lastReadAt ?: 0L,
                peerName = existingChat?.peerName ?: contact?.displayName,
            ),
        )
        response.hasMore to response.nextBefore
    }

    fun observeMessages(roomId: String): Flow<List<ChatMessage>> =
        messageDao.observeRoom(roomId).map { list -> list.map { decryptEntity(it) } }

    fun observeChatItems(): Flow<List<ChatItem>> = flow {
        combine(
            chatDao.observeChatsWithUnread(),
            contactDao.observeContacts(),
        ) { chats, contacts -> chats to contacts }.collect { (chats, contacts) ->
            val items = chats.map { item ->
                val latest = messageDao.getLatestForRoom(item.chat.roomId)
                val preview = latest?.let { entity ->
                    val decrypted = decryptEntity(entity)
                    if (decrypted.failed) "Nachricht konnte nicht entschlüsselt werden"
                    else decrypted.payload?.let { PayloadParser.previewText(it) } ?: ""
                } ?: ""
                val contact = contacts.firstOrNull { it.number == item.chat.peer }
                ChatItem(
                    roomId = item.chat.roomId,
                    peer = item.chat.peer,
                    title = contact?.display ?: item.chat.peerName ?: item.chat.peer,
                    lastMessageAt = item.chat.lastMessageAt,
                    preview = preview,
                    unreadCount = item.unread,
                )
            }.toMutableList()
            val chatPeers = chats.map { it.chat.peer }.toSet()
            contacts.filter { it.number !in chatPeers }.forEach { contact ->
                items.add(
                    ChatItem(
                        roomId = "",
                        peer = contact.number,
                        title = contact.display,
                        lastMessageAt = 0L,
                        preview = "",
                        unreadCount = 0,
                    ),
                )
            }
            emit(items)
        }
    }.flowOn(Dispatchers.IO)

    suspend fun markRead(roomId: String, peer: String) = withContext(Dispatchers.IO) {
        if (roomId.isBlank()) return@withContext
        runCatching { api.markRead(roomId) }
        val now = System.currentTimeMillis()
        messageDao.markRead(roomId, now)
        chatDao.setLastRead(roomId, now)
        _updates.tryEmit(RealtimeUpdate.ChatsChanged)
    }

    suspend fun markViewed(messageId: String, fileId: String? = null) = withContext(Dispatchers.IO) {
        runCatching { api.markViewed(messageId) }
        messageDao.markViewed(messageId, System.currentTimeMillis())
        if (!fileId.isNullOrBlank()) runCatching { api.burnFile(fileId) }
    }

    suspend fun consumeViewOnce(messageId: String, fileId: String? = null) = withContext(Dispatchers.IO) {
        runCatching { markViewed(messageId, fileId) }
        messageDao.deleteById(messageId)
        _updates.tryEmit(RealtimeUpdate.MessageDeleted(messageId, null))
        _updates.tryEmit(RealtimeUpdate.ChatsChanged)
    }

    fun observeChat(roomId: String): Flow<ChatEntity?> = chatDao.observeChat(roomId)

    suspend fun getChat(roomId: String): ChatEntity? = chatDao.getChat(roomId)

    /** Resolves a room_id to the direct-chat peer number, using local cache first and a sync fallback. */
    suspend fun resolvePeerForRoom(roomId: String): String? = withContext(Dispatchers.IO) {
        if (roomId.isBlank()) return@withContext null
        chatDao.getChat(roomId)?.peer?.takeIf { it.isNotBlank() }?.let { return@withContext it }
        runCatching { syncChats() }
        chatDao.getChat(roomId)?.peer?.takeIf { it.isNotBlank() }
    }

    suspend fun getChatByPeer(peer: String): ChatEntity? = chatDao.findByPeer(peer)

    suspend fun deleteMessage(id: String) = withContext(Dispatchers.IO) {
        api.deleteMessage(id)
        messageDao.deleteById(id)
        _updates.tryEmit(RealtimeUpdate.MessageDeleted(id, null))
        _updates.tryEmit(RealtimeUpdate.ChatsChanged)
    }

    suspend fun setRetention(roomId: String, mode: RetentionMode, seconds: Long?) = withContext(Dispatchers.IO) {
        api.setRetention(roomId, mode.wire, if (mode == RetentionMode.DURATION) seconds else null)
        chatDao.setRetention(roomId, mode.wire, if (mode == RetentionMode.DURATION) seconds else null)
        _updates.tryEmit(RealtimeUpdate.ChatsChanged)
    }

    suspend fun deleteChat(roomId: String) = withContext(Dispatchers.IO) {
        api.deleteChat(roomId)
        chatDao.delete(roomId)
        messageDao.deleteRoom(roomId)
        _updates.tryEmit(RealtimeUpdate.ChatsChanged)
    }

    suspend fun deleteAllChats() = withContext(Dispatchers.IO) {
        api.deleteAllChats()
        chatDao.clearAll()
        messageDao.clearAll()
        _updates.tryEmit(RealtimeUpdate.ChatsChanged)
    }

    suspend fun deleteExpiredMessages(): Int = withContext(Dispatchers.IO) {
        messageDao.deleteExpired(System.currentTimeMillis())
    }

    /** Local call log entry (call_event), never sent to the peer. */
    suspend fun saveCallEvent(peer: String, callType: String, event: String, duration: Int) = withContext(Dispatchers.IO) {
        if (peer.isBlank()) return@withContext
        val chat = chatDao.findByPeer(peer)
        val roomId = chat?.roomId ?: peer
        val now = System.currentTimeMillis()
        val payload = MessagePayload.CallEvent(callType, event, duration).encode()
        // Store plaintext wrapper as a local-only JSON (decryptEntity falls back to failed otherwise).
        val entity = MessageEntity(
            id = "calllog-${java.util.UUID.randomUUID()}",
            roomId = roomId,
            senderId = null,
            recipientId = null,
            senderNumber = if (event == "missed") peer else (session?.mainNumber ?: ""),
            recipientNumber = if (event == "missed") (session?.mainNumber ?: "") else peer,
            encryptedPayload = "LOCAL:$payload",
            createdAt = now,
            expiresAt = null,
            viewOnce = false,
            viewedAt = null,
            deliveredAt = now,
            readAt = null,
            messageType = "call_event",
            fromMe = event != "missed",
        )
        messageDao.upsert(entity)
        _updates.tryEmit(RealtimeUpdate.NewMessage(ChatMessage(entity, PayloadParser.parse(payload), payload, false), roomId, peer, entity.fromMe))
        _updates.tryEmit(RealtimeUpdate.ChatsChanged)
    }

    // ------------------------------------------------------------ files

    suspend fun downloadDecrypted(fileUrl: String, peer: String): ByteArray = withContext(Dispatchers.IO) {
        val key = ensureSharedKey(peer)
        val encrypted = api.downloadFile(fileUrl)
        CryptoEngine.decryptFile(encrypted, key)
    }

    suspend fun cacheDecrypted(fileUrl: String, peer: String, name: String): File = withContext(Dispatchers.IO) {
        val bytes = downloadDecrypted(fileUrl, peer)
        cache.write(name, bytes)
    }

    // ------------------------------------------------------------ contacts

    suspend fun syncContacts() = withContext(Dispatchers.IO) {
        val remote = runCatching { api.getContacts() }.getOrDefault(emptyList())
        for (dto in remote) {
            val number = dto.contactNumber
            if (number.isBlank()) continue
            val existing = contactDao.getContact(number)
            val publicKey = dto.publicKey ?: existing?.publicKey ?: ""
            contactDao.upsert(
                ContactEntity(
                    number = number,
                    username = dto.username ?: existing?.username ?: "",
                    displayName = dto.displayName ?: existing?.displayName ?: dto.username ?: number,
                    avatarUrl = AvatarUrls.normalize(dto.avatarUrl ?: existing?.avatarUrl),
                    publicKey = publicKey,
                    nickname = dto.nickname ?: existing?.nickname,
                ),
            )
            if (publicKey.isNotBlank()) peerPublicKeys[number] = publicKey
        }
    }

    suspend fun addContactByQuery(query: String, nickname: String?): LocalContact = withContext(Dispatchers.IO) {
        val profile = resolveProfile(query)
        val number = profile.mainNumber?.takeIf { it.isNotBlank() } ?: query
        val publicKey = profile.publicKey?.takeIf { it.isNotBlank() }
            ?: throw ApiException("Profil hat keinen öffentlichen Schlüssel.")
        runCatching { api.addContact(number, nickname) }
        val entity = ContactEntity(
            number = number,
            username = profile.username ?: "",
            displayName = profile.displayName ?: profile.username ?: number,
            avatarUrl = AvatarUrls.normalize(profile.avatarUrl),
            publicKey = publicKey,
            nickname = nickname,
        )
        contactDao.upsert(entity)
        peerPublicKeys[number] = publicKey
        entity.toLocal()
    }

    suspend fun deleteContact(number: String) = withContext(Dispatchers.IO) {
        runCatching { api.deleteContact(number) }
        contactDao.delete(number)
        sharedKeys.remove(number)
    }

    suspend fun renameContact(number: String, nickname: String?) = withContext(Dispatchers.IO) {
        contactDao.setNickname(number, nickname?.takeIf { it.isNotBlank() })
        chatDao.updatePeerName(number, nickname?.takeIf { it.isNotBlank() } ?: number)
    }

    fun observeContacts(): Flow<List<LocalContact>> =
        contactDao.observeContacts().map { list -> list.map { it.toLocal() } }

    // ------------------------------------------------------------ verification

    fun verificationState(number: String, publicKey: String?): com.aegischat.app.domain.KeyVerificationState {
        if (number.isBlank() || number == "11111111" || number == "00000000" || publicKey.isNullOrBlank()) {
            return com.aegischat.app.domain.KeyVerificationState.UNAVAILABLE
        }
        val verified = session?.verifiedContacts?.get(number) ?: return com.aegischat.app.domain.KeyVerificationState.UNVERIFIED
        return if (verified.pubKey == publicKey) com.aegischat.app.domain.KeyVerificationState.VERIFIED
        else com.aegischat.app.domain.KeyVerificationState.CHANGED
    }

    suspend fun markContactVerified(number: String, publicKey: String): SessionData? = withContext(Dispatchers.IO) {
        val current = session ?: return@withContext null
        if (number.isBlank() || publicKey.isBlank()) return@withContext current
        val updated = current.copy(
            verifiedContacts = current.verifiedContacts + (number to com.aegischat.app.domain.VerifiedContact(publicKey, System.currentTimeMillis())),
        )
        session = updated
        _updates.tryEmit(RealtimeUpdate.ChatsChanged)
        updated
    }

    suspend fun unmarkContactVerified(number: String): SessionData? = withContext(Dispatchers.IO) {
        val current = session ?: return@withContext null
        val updated = current.copy(verifiedContacts = current.verifiedContacts - number)
        session = updated
        _updates.tryEmit(RealtimeUpdate.ChatsChanged)
        updated
    }

    suspend fun sendEvent(
        peer: String,
        title: String,
        date: String?,
        time: String?,
        location: String?,
        description: String?,
        senderNumber: String,
    ): Result<Unit> = sendPayload(
        peer = peer,
        payload = MessagePayload.Event(title, date, time, location, description),
        senderNumber = senderNumber,
    )

    private fun ContactEntity.toLocal() = LocalContact(
        number = number,
        username = username,
        displayName = displayName,
        avatarUrl = avatarUrl,
        publicKey = publicKey,
        nickname = nickname,
    )

    // ------------------------------------------------------------ burners

    suspend fun syncBurners() = withContext(Dispatchers.IO) {
        val remote = runCatching { api.getBurners() }.getOrDefault(emptyList())
        burnerDao.upsertAll(
            remote.map {
                BurnerEntity(
                    id = it.id,
                    burnerNumber = it.burnerNumber,
                    active = it.active,
                    expiresAt = Timestamp.parse(it.expiresAt),
                )
            },
        )
        refreshOwnNumbers()
    }

    suspend fun createBurner(): BurnerEntity = withContext(Dispatchers.IO) {
        val number = CryptoEngine.generateMainNumber()
        val dto = api.createBurner(number)
        val entity = BurnerEntity(
            id = dto?.id?.takeIf { it.isNotBlank() } ?: number,
            burnerNumber = dto?.burnerNumber?.takeIf { it.isNotBlank() } ?: number,
            active = dto?.active ?: true,
            expiresAt = Timestamp.parse(dto?.expiresAt),
        )
        burnerDao.upsert(entity)
        refreshOwnNumbers()
        entity
    }

    suspend fun deleteBurner(id: String) = withContext(Dispatchers.IO) {
        api.deleteBurner(id)
        burnerDao.delete(id)
        refreshOwnNumbers()
    }

    fun observeBurners(): Flow<List<BurnerEntity>> = burnerDao.observeBurners()

    // ------------------------------------------------------------ groups

    fun observeGroups(): Flow<List<Group>> =
        groupDao.observeGroups().map { list -> list.map { it.toGroup() } }

    suspend fun createGroup(name: String, members: List<String>): Group = withContext(Dispatchers.IO) {
        val digits = (1..8).joinToString("") { ((System.nanoTime() + it * 7919) % 10).let { d -> kotlin.math.abs(d).toString() } }
        val group = Group(id = "grp-$digits", name = name, members = members)
        groupDao.upsert(GroupEntity(group.id, group.name, json.encodeToString(ListSerializer(String.serializer()), group.members)))
        group
    }

    suspend fun renameGroup(id: String, name: String) = withContext(Dispatchers.IO) {
        val existing = groupDao.getGroup(id) ?: return@withContext
        groupDao.upsert(existing.copy(name = name))
    }

    suspend fun deleteGroup(id: String) = withContext(Dispatchers.IO) {
        groupDao.delete(id)
    }

    suspend fun getGroup(id: String): Group? = withContext(Dispatchers.IO) {
        groupDao.getGroup(id)?.toGroup()
    }

    private fun GroupEntity.toGroup(): Group {
        val members = runCatching {
            json.decodeFromString(ListSerializer(String.serializer()), membersJson)
        }.getOrDefault(emptyList())
        return Group(id, name, members)
    }

    fun observeGroupMessages(groupId: String): Flow<List<ChatMessage>> =
        messageDao.observeAll().map { list ->
            list.map { decryptEntity(it) }.filter { it.payload?.type == "group_chat" && it.payload.groupId == groupId }
        }

    // ------------------------------------------------------------ profile & settings

    suspend fun updateProfile(
        displayName: String?,
        bio: String?,
        shareProfile: Boolean?,
        readReceiptsEnabled: Boolean?,
        avatarUrl: String? = null,
    ): Profile = withContext(Dispatchers.IO) {
        // avatar_url is intentionally never sent: avatars are uploaded via POST /api/avatar only.
        val fields = buildMap<String, JsonElement> {
            displayName?.let { put("display_name", JsonPrimitive(it)) }
            bio?.let { put("bio", JsonPrimitive(it)) }
            shareProfile?.let { put("share_profile", JsonPrimitive(it)) }
            readReceiptsEnabled?.let { put("read_receipts_enabled", JsonPrimitive(it)) }
        }
        val updated = api.updateProfile(fields)
        val current = session
        val safeAvatar = AvatarUrls.normalize(updated.avatarUrl) ?: current?.profile?.avatarUrl
        if (current != null) {
            session = current.copy(profile = current.profile.copy(
                displayName = updated.displayName ?: current.profile.displayName,
                bio = updated.bio ?: current.profile.bio,
                avatarUrl = safeAvatar,
                shareProfile = updated.shareProfile,
                readReceiptsEnabled = updated.readReceiptsEnabled,
            ))
        }
        readReceiptsEnabled?.let { settings.setReadReceipts(it) }
        updated.copy(avatarUrl = safeAvatar)
    }

    /** Uploads a raw image (max 512 KB) to POST /api/avatar and stores the internal avatar path. */
    suspend fun uploadAvatar(bytes: ByteArray, mimeType: String): String = withContext(Dispatchers.IO) {
        val avatarUrl = api.uploadAvatar(bytes, mimeType)
        val safe = AvatarUrls.normalize(avatarUrl) ?: throw ApiException("Ungültige Avatar-URL.")
        val current = session
        if (current != null) {
            session = current.copy(profile = current.profile.copy(avatarUrl = safe))
        }
        safe
    }

    suspend fun registerPushToken(token: String): Boolean? = withContext(Dispatchers.IO) {
        if (!settings.pushEnabled.value) return@withContext null
        val result = runCatching { api.registerPushToken(token) }
        val configured = result.getOrNull()
        if (configured != null) settings.pushServerConfigured = configured
        configured
    }

    suspend fun unregisterPushToken() = withContext(Dispatchers.IO) {
        settings.fcmToken?.takeIf { it.isNotBlank() }?.let { token ->
            runCatching { api.deletePushToken(token) }
        }
    }

    suspend fun deactivateAccount() = withContext(Dispatchers.IO) {
        api.deactivateAccount(session?.user?.id.orEmpty())
    }

    suspend fun deleteAccount() = withContext(Dispatchers.IO) {
        api.deleteAccount(session?.user?.id.orEmpty())
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonElement?.asPeerString(): String {
        val el = this ?: return ""
        if (el is JsonPrimitive) return el.contentOrNull ?: ""
        if (el is JsonObject) {
            for (key in listOf("main_number", "number", "username", "id", "name")) {
                (el[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { return it }
            }
        }
        return ""
    }
}
