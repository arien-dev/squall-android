package com.aegischat.app.ui.chats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aegischat.app.AppContainer
import com.aegischat.app.data.api.ErrorMapper
import com.aegischat.app.data.local.BurnerEntity
import com.aegischat.app.domain.ChatItem
import com.aegischat.app.domain.Group
import com.aegischat.app.domain.LocalContact
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ChatsViewModel(private val container: AppContainer) : ViewModel() {
    private val repository = container.repository

    val chats: StateFlow<List<ChatItem>> = repository.observeChatItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val contacts: StateFlow<List<LocalContact>> = repository.observeContacts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val groups: StateFlow<List<Group>> = repository.observeGroups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val burners: StateFlow<List<BurnerEntity>> = repository.observeBurners()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val connected: StateFlow<Boolean> = container.realtime.connected

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery

    private val _actionError = MutableStateFlow<String?>(null)
    val actionError: StateFlow<String?> = _actionError

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.syncChats() }
            runCatching { repository.syncContacts() }
            runCatching { repository.syncBurners() }
            runCatching { repository.syncPending() }
        }
    }

    fun onSearchChange(value: String) {
        _searchQuery.value = value
    }

    fun clearError() {
        _actionError.value = null
    }

    fun addContact(query: String, nickname: String?, onDone: (Boolean) -> Unit) {
        if (query.isBlank()) {
            _actionError.value = "Bitte Nummer oder Nutzername eingeben."
            onDone(false)
            return
        }
        _busy.value = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { repository.addContactByQuery(query.trim(), nickname?.trim()?.takeIf { it.isNotBlank() }) }
            }
            _busy.value = false
            if (result.isSuccess) {
                _actionError.value = null
                onDone(true)
            } else {
                _actionError.value = ErrorMapper.networkMessage(result.exceptionOrNull() ?: Exception())
                onDone(false)
            }
        }
    }

    fun deleteContact(number: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.deleteContact(number) }
        }
    }

    fun renameContact(number: String, nickname: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.renameContact(number, nickname) }
        }
    }

    fun createGroup(name: String, members: List<String>, onDone: (Group?) -> Unit) {
        if (name.isBlank() || members.isEmpty()) {
            _actionError.value = "Bitte Gruppennamen und mindestens ein Mitglied wählen."
            onDone(null)
            return
        }
        viewModelScope.launch {
            val group = withContext(Dispatchers.IO) {
                runCatching { repository.createGroup(name.trim(), members) }.getOrNull()
            }
            onDone(group)
        }
    }

    fun renameGroup(id: String, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) { runCatching { repository.renameGroup(id, name.trim()) } }
    }

    fun deleteGroup(id: String) {
        viewModelScope.launch(Dispatchers.IO) { runCatching { repository.deleteGroup(id) } }
    }

    fun deleteChat(roomId: String) {
        if (roomId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.deleteChat(roomId) }
                .onFailure { _actionError.value = ErrorMapper.networkMessage(it) }
        }
    }

    fun deleteAllChats() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.deleteAllChats() }
                .onFailure { _actionError.value = ErrorMapper.networkMessage(it) }
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = ChatsViewModel(container) as T
        }
    }
}
