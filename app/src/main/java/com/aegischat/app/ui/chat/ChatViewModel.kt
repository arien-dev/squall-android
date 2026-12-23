package com.aegischat.app.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aegischat.app.AppContainer
import com.aegischat.app.data.api.ErrorMapper
import com.aegischat.app.data.local.ChatEntity
import com.aegischat.app.data.session.ChatMessage
import com.aegischat.app.data.session.RealtimeUpdate
import com.aegischat.app.domain.GeoResult
import com.aegischat.app.domain.KeyVerificationState
import com.aegischat.app.domain.LinkDetection
import com.aegischat.app.domain.LinkPreview
import com.aegischat.app.domain.LocalContact
import com.aegischat.app.domain.Profile
import com.aegischat.app.domain.RetentionMode
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ChatViewModel(
    private val container: AppContainer,
    val peer: String,
    initialRoomId: String?,
    val groupId: String? = null,
    val groupName: String? = null,
) : ViewModel() {
    private val repository = container.repository
    private val settings = container.settings

    private val _roomId = MutableStateFlow(initialRoomId?.takeIf { it.isNotBlank() } ?: "")
    val roomId: StateFlow<String> = _roomId

    private val _keyReady = MutableStateFlow(false)
    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading

    private val _hasMore = MutableStateFlow(false)
    val hasMore: StateFlow<Boolean> = _hasMore
    private var nextBefore: String? = null

    private val _loadingOlder = MutableStateFlow(false)
    val loadingOlder: StateFlow<Boolean> = _loadingOlder

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val _uploadProgress = MutableStateFlow<Float?>(null)
    val uploadProgress: StateFlow<Float?> = _uploadProgress

    private val _typing = MutableStateFlow(false)
    val typing: StateFlow<Boolean> = _typing
    private var typingJob: Job? = null
    private var lastTypingSent = 0L

    val messages: StateFlow<List<ChatMessage>> = _roomId
        .flatMapLatest { room ->
            if (groupId != null) repository.observeGroupMessages(groupId)
            else if (room.isBlank() || !_keyReady.value) flowOf(emptyList())
            else repository.observeMessages(room)
        }
        .map { list ->
            val now = System.currentTimeMillis()
            list.filter { it.entity.expiresAt == null || it.entity.expiresAt > now }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val contact: StateFlow<LocalContact?> = repository.observeContacts()
        .map { list -> list.firstOrNull { it.number == peer || it.username == peer } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val chat: StateFlow<ChatEntity?> = _roomId
        .flatMapLatest { room -> if (room.isBlank()) flowOf(null) else repository.observeChat(room) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val burners: StateFlow<List<com.aegischat.app.data.local.BurnerEntity>> = repository.observeBurners()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val connected: StateFlow<Boolean> = container.realtime.connected

    private val _verification = MutableStateFlow(KeyVerificationState.UNVERIFIED)
    val verification: StateFlow<KeyVerificationState> = _verification

    private val previewCache = ConcurrentHashMap<String, LinkPreview>()
    private val geoCache = ConcurrentHashMap<String, List<GeoResult>>()

    private val _selectedSender = MutableStateFlow(
        settings.lastSenderNumber.value?.takeIf { repository.isOwnNumber(it) }
            ?: repository.session?.mainNumber
            ?: "",
    )
    val selectedSender: StateFlow<String> = _selectedSender

    init {
        repository.activeRoomId = _roomId.value.takeIf { it.isNotBlank() } ?: peer
        viewModelScope.launch {
            collectUpdates()
        }
        viewModelScope.launch {
            if (groupId == null) {
                val keyOk = withContext(Dispatchers.IO) {
                    runCatching { repository.ensureSharedKey(peer) }.isSuccess
                }
                _keyReady.value = keyOk
                if (!keyOk) _error.value = "Schlüssel des Kontakts konnte nicht geladen werden."
            } else {
                _keyReady.value = true
            }
            loadInitial()
            refreshVerification()
        }
        viewModelScope.launch {
            while (true) {
                delay(30_000)
                withContext(Dispatchers.IO) { runCatching { repository.deleteExpiredMessages() } }
            }
        }
    }

    private suspend fun collectUpdates() {
        repository.updates.collect { update ->
            when (update) {
                is RealtimeUpdate.NewMessage -> {
                    if (update.peer == peer || update.roomId == _roomId.value) {
                        if (!update.fromMe && update.roomId == _roomId.value && settings.readReceipts.value) {
                            withContext(Dispatchers.IO) {
                                runCatching { repository.markRead(_roomId.value, peer) }
                            }
                        }
                    }
                }
                is RealtimeUpdate.Typing -> {
                    if (update.from == peer) {
                        _typing.value = true
                        typingJob?.cancel()
                        typingJob = viewModelScope.launch {
                            delay(3500)
                            _typing.value = false
                        }
                    }
                }
                is RealtimeUpdate.ChatsChanged -> {
                    // room id may be resolved after first send
                    if (_roomId.value.isBlank()) resolveRoomId()
                }
                else -> Unit
            }
        }
    }

    private suspend fun resolveRoomId() {
        if (groupId != null) return
        val chat = withContext(Dispatchers.IO) { repository.syncChats(); repository.getChat(peer) }
        if (chat != null) {
            _roomId.value = chat.roomId
            repository.activeRoomId = chat.roomId
        }
    }

    fun loadInitial() {
        if (groupId != null) {
            _loading.value = false
            return
        }
        viewModelScope.launch {
            _loading.value = true
            val result = withContext(Dispatchers.IO) {
                runCatching { repository.loadConversation(peer, null) }
            }
            if (result.isSuccess) {
                val (more, before) = result.getOrDefault(false to null)
                _hasMore.value = more
                nextBefore = before
                val chat = withContext(Dispatchers.IO) { repository.getChatByPeer(peer) }
                if (chat != null) {
                    _roomId.value = chat.roomId
                    repository.activeRoomId = chat.roomId
                } else if (_roomId.value.isBlank()) {
                    _roomId.value = peer
                    repository.activeRoomId = peer
                }
                _error.value = null
            } else {
                _error.value = ErrorMapper.networkMessage(result.exceptionOrNull() ?: Exception())
            }
            _loading.value = false
            markRead()
        }
    }

    fun loadOlder() {
        if (_loadingOlder.value || !_hasMore.value || groupId != null) return
        val before = nextBefore ?: return
        _loadingOlder.value = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { repository.loadConversation(peer, before) } }
            if (result.isSuccess) {
                val (more, next) = result.getOrDefault(false to null)
                _hasMore.value = more
                nextBefore = next
            } else {
                _error.value = ErrorMapper.networkMessage(result.exceptionOrNull() ?: Exception())
            }
            _loadingOlder.value = false
        }
    }

    fun markRead() {
        val room = _roomId.value
        if (room.isBlank() || groupId != null || !settings.readReceipts.value) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.markRead(room, peer) }
        }
    }

    fun onInputChanged() {
        if (groupId != null) return
        val now = System.currentTimeMillis()
        if (now - lastTypingSent > 2000) {
            lastTypingSent = now
            container.realtime.sendTyping(peer)
        }
    }

    fun selectSender(number: String) {
        _selectedSender.value = number
        settings.setLastSenderNumber(number)
    }

    private fun currentSender(): String = _selectedSender.value.ifBlank { repository.session?.mainNumber ?: "" }

    fun sendText(text: String, viewOnce: Boolean, onSent: () -> Unit = {}) {
        if (text.isBlank()) return
        viewModelScope.launch {
            val result = if (groupId != null) {
                val group = repository.getGroup(groupId)
                if (group == null) Result.failure(Exception("Gruppe nicht gefunden."))
                else withContext(Dispatchers.IO) { repository.sendGroupMessage(group, text, currentSender()) }
            } else {
                withContext(Dispatchers.IO) { repository.sendText(peer, text, currentSender(), viewOnce) }
            }
            result.onSuccess { onSent() }.onFailure { _error.value = ErrorMapper.networkMessage(it) }
            if (result.isSuccess && _roomId.value.isBlank()) resolveRoomId()
        }
    }

    fun sendFile(
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        caption: String?,
        viewOnce: Boolean,
        onSent: () -> Unit = {},
    ) {
        viewModelScope.launch {
            _uploadProgress.value = 0f
            val result = withContext(Dispatchers.IO) {
                repository.sendFile(
                    peer = peer,
                    bytes = bytes,
                    fileName = fileName,
                    mimeType = mimeType,
                    caption = caption,
                    viewOnce = viewOnce,
                    senderNumber = currentSender(),
                    onProgress = { _uploadProgress.value = it },
                )
            }
            _uploadProgress.value = null
            result.onSuccess { onSent() }.onFailure { _error.value = ErrorMapper.networkMessage(it) }
        }
    }

    fun sendVoice(bytes: ByteArray, durationMs: Long, viewOnce: Boolean, onSent: () -> Unit = {}) {
        viewModelScope.launch {
            _uploadProgress.value = 0f
            val result = withContext(Dispatchers.IO) {
                repository.sendVoice(
                    peer = peer,
                    bytes = bytes,
                    durationMs = durationMs,
                    senderNumber = currentSender(),
                    viewOnce = viewOnce,
                    onProgress = { _uploadProgress.value = it },
                )
            }
            _uploadProgress.value = null
            result.onSuccess { onSent() }.onFailure { _error.value = ErrorMapper.networkMessage(it) }
        }
    }

    fun sendLocation(lat: Double, lon: Double, label: String?, address: String?) {
        viewModelScope.launch {
            val result = if (groupId != null) {
                // Groups only support text: send an OSM link summary.
                val text = buildString {
                    append("Standort: ").append(label?.takeIf { it.isNotBlank() } ?: address ?: "Mein Standort")
                    if (!address.isNullOrBlank()) append("\n").append(address)
                    append("\n").append(LinkDetection.osmUrl(lat, lon))
                }
                sendText(text, viewOnce = false)
                Result.success(Unit)
            } else {
                withContext(Dispatchers.IO) {
                    repository.sendLocation(peer, lat, lon, label, address, currentSender())
                }
            }
            result.onFailure { _error.value = ErrorMapper.networkMessage(it) }
        }
    }

    fun sendEvent(title: String, date: String?, time: String?, location: String?, description: String?) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val result = if (groupId != null) {
                val text = buildString {
                    append("Event: ").append(title.trim())
                    val whenPart = listOfNotNull(date?.takeIf { it.isNotBlank() }, time?.takeIf { it.isNotBlank() }).joinToString(" ")
                    if (whenPart.isNotBlank()) append("\n").append(whenPart)
                    if (!location.isNullOrBlank()) append("\n").append(location.trim())
                    if (!description.isNullOrBlank()) append("\n").append(description.trim())
                }
                sendText(text, viewOnce = false)
                Result.success(Unit)
            } else {
                withContext(Dispatchers.IO) {
                    repository.sendEvent(peer, title.trim(), date, time, location, description, currentSender())
                }
            }
            result.onFailure { _error.value = ErrorMapper.networkMessage(it) }
        }
    }

    suspend fun loadLinkPreview(url: String): LinkPreview? {
        previewCache[url]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching { container.api.linkPreview(url) }.getOrNull()?.also { previewCache[url] = it }
        }
    }

    suspend fun geoSearch(query: String): List<GeoResult> {
        val key = query.trim()
        geoCache[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching { container.api.geoSearch(key) }.getOrDefault(emptyList()).also { if (it.isNotEmpty()) geoCache[key] = it }
        }
    }

    suspend fun geoReverse(lat: Double, lon: Double): GeoResult? = withContext(Dispatchers.IO) {
        runCatching { container.api.geoReverse(lat, lon) }.getOrNull()
    }

    suspend fun resolveProfile(): Profile? = withContext(Dispatchers.IO) {
        runCatching { repository.resolveProfile(peer) }.getOrNull()
    }

    fun refreshVerification(publicKeyOverride: String? = null) {
        if (groupId != null) {
            _verification.value = KeyVerificationState.UNAVAILABLE
            return
        }
        val key = publicKeyOverride ?: contact.value?.publicKey
        _verification.value = repository.verificationState(peer, key)
    }

    fun markVerified(publicKey: String, onUpdated: () -> Unit = {}) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) { repository.markContactVerified(peer, publicKey) }
            if (updated != null) {
                withContext(Dispatchers.IO) { runCatching { container.vault.updateSession(updated) } }
                refreshVerification(publicKey)
                onUpdated()
            }
        }
    }

    fun unmarkVerified(onUpdated: () -> Unit = {}) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) { repository.unmarkContactVerified(peer) }
            if (updated != null) {
                withContext(Dispatchers.IO) { runCatching { container.vault.updateSession(updated) } }
                refreshVerification()
                onUpdated()
            }
        }
    }

    fun ownPublicKey(): String = repository.session?.publicKey.orEmpty()

    fun loadAllHistory(onDone: () -> Unit = {}) {
        if (groupId != null) { onDone(); return }
        viewModelScope.launch {
            var pages = 0
            while (pages < 12 && _hasMore.value) {
                val before = nextBefore ?: break
                val result = withContext(Dispatchers.IO) { runCatching { repository.loadConversation(peer, before) } }
                if (result.isFailure) break
                val (more, next) = result.getOrDefault(false to null)
                _hasMore.value = more
                nextBefore = next
                pages++
                if (next == null) break
            }
            onDone()
        }
    }

    suspend fun downloadDecrypted(fileUrl: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching { repository.downloadDecrypted(fileUrl, peer) }.getOrNull()
    }

    suspend fun cacheDecrypted(fileUrl: String, name: String): java.io.File? = withContext(Dispatchers.IO) {
        runCatching { repository.cacheDecrypted(fileUrl, peer, name) }.getOrNull()
    }

    fun consumeViewOnce(message: ChatMessage) {
        val fileId = message.payload?.fileId
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.consumeViewOnce(message.id, fileId) }
        }
    }

    fun markViewed(messageId: String, fileId: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.markViewed(messageId, fileId) }
        }
    }

    fun deleteMessage(id: String) {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.deleteMessage(id) } }
                .onFailure { _error.value = ErrorMapper.networkMessage(it) }
        }
    }

    fun setRetention(mode: RetentionMode, seconds: Long?) {
        val room = _roomId.value
        if (room.isBlank()) return
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.setRetention(room, mode, seconds) } }
                .onFailure { _error.value = ErrorMapper.networkMessage(it) }
        }
    }

    fun deleteChat(onDone: () -> Unit) {
        val room = _roomId.value
        if (room.isBlank()) {
            onDone()
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { repository.deleteChat(room) } }
            result.onSuccess { onDone() }.onFailure { _error.value = ErrorMapper.networkMessage(it) }
        }
    }

    fun renameContact(nickname: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.renameContact(peer, nickname) }
        }
    }

    fun deleteContact(onDone: () -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { repository.deleteContact(peer) } }
            onDone()
        }
    }

    fun clearError() {
        _error.value = null
    }

    override fun onCleared() {
        super.onCleared()
        if (repository.activeRoomId == _roomId.value || repository.activeRoomId == peer) {
            repository.activeRoomId = null
        }
    }

    companion object {
        fun factory(
            container: AppContainer,
            peer: String,
            roomId: String?,
            groupId: String? = null,
            groupName: String? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ChatViewModel(container, peer, roomId, groupId, groupName) as T
        }
    }
}
