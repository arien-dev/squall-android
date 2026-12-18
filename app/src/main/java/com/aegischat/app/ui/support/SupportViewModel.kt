package com.aegischat.app.ui.support

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aegischat.app.AppContainer
import com.aegischat.app.data.api.ApiException
import com.aegischat.app.data.api.ErrorMapper
import com.aegischat.app.domain.SupportMessage
import com.aegischat.app.domain.SupportTicket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SupportUiState(
    val tickets: List<SupportTicket> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val unavailable: Boolean = false,
    val selected: SupportTicket? = null,
    val messages: List<SupportMessage> = emptyList(),
    val messagesLoading: Boolean = false,
    val sendingReply: Boolean = false,
    val replyText: String = "",
    val showCreate: Boolean = false,
    val createBusy: Boolean = false,
    val createError: String? = null,
)

class SupportViewModel(private val container: AppContainer) : ViewModel() {
    private val api = container.api
    private val _state = MutableStateFlow(SupportUiState())
    val state: StateFlow<SupportUiState> = _state

    private fun mapError(e: Throwable): Pair<String, Boolean> {
        return when {
            e is ApiException && (e.statusCode == 404 || e.statusCode == 405 || e.statusCode == 501) ->
                "Support ist auf dem Server noch nicht eingerichtet." to true
            else -> ErrorMapper.networkMessage(e) to false
        }
    }

    fun loadTickets() {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, error = null, unavailable = false)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { api.getSupportTickets() } }
            result.onSuccess { tickets ->
                _state.value = _state.value.copy(loading = false, tickets = tickets.sortedByDescending { it.updatedAt ?: it.createdAt ?: 0L })
            }.onFailure { e ->
                val (message, unavailable) = mapError(e)
                _state.value = _state.value.copy(loading = false, error = message, unavailable = unavailable)
            }
        }
    }

    fun openTicket(ticket: SupportTicket) {
        _state.value = _state.value.copy(selected = ticket, messages = emptyList(), messagesLoading = true, replyText = "")
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { api.getSupportMessages(ticket.id) } }
            result.onSuccess { messages ->
                _state.value = _state.value.copy(messages = messages, messagesLoading = false)
            }.onFailure { e ->
                val (message, _) = mapError(e)
                _state.value = _state.value.copy(messagesLoading = false, error = message)
            }
        }
    }

    fun closeTicket() {
        _state.value = _state.value.copy(selected = null, messages = emptyList(), error = null, replyText = "", messagesLoading = false)
    }

    fun onReplyChange(value: String) {
        _state.value = _state.value.copy(replyText = value, error = null)
    }

    fun sendReply() {
        val s = _state.value
        val ticket = s.selected ?: return
        val text = s.replyText.trim()
        if (text.isBlank() || s.sendingReply) return
        _state.value = s.copy(sendingReply = true, error = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val sent = api.sendSupportMessage(ticket.id, text)
                    if (sent != null) listOf(sent) else emptyList()
                }
            }
            result.onSuccess { sent ->
                val current = _state.value
                _state.value = current.copy(
                    sendingReply = false,
                    replyText = "",
                    messages = if (sent.isNotEmpty() && sent.none { it.id.isNotBlank() && current.messages.any { m -> m.id == it.id } }) current.messages + sent else current.messages,
                )
                reloadMessages(ticket.id)
            }.onFailure { e ->
                val (message, _) = mapError(e)
                _state.value = _state.value.copy(sendingReply = false, error = message)
            }
        }
    }

    private fun reloadMessages(ticketId: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { api.getSupportMessages(ticketId) } }
            result.onSuccess { list ->
                if (_state.value.selected?.id == ticketId) {
                    _state.value = _state.value.copy(messages = list)
                }
            }
        }
    }

    fun showCreateDialog(show: Boolean) {
        _state.value = _state.value.copy(showCreate = show, createError = null)
    }

    fun createTicket(subject: String, category: String, message: String) {
        val s = _state.value
        if (s.createBusy) return
        val subj = subject.trim()
        val msg = message.trim()
        if (subj.isBlank() || msg.isBlank()) {
            _state.value = s.copy(createError = "Bitte Betreff und Nachricht ausfüllen.")
            return
        }
        _state.value = s.copy(createBusy = true, createError = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { api.createSupportTicket(subj, msg, category.trim().takeIf { it.isNotBlank() }) }
            }
            result.onSuccess { created ->
                _state.value = _state.value.copy(createBusy = false, showCreate = false, createError = null)
                loadTickets()
                val ticket = created?.takeIf { it.id.isNotBlank() }
                    ?: SupportTicket(id = "", subject = subj, status = "open", category = category.trim().takeIf { it.isNotBlank() }, createdAt = System.currentTimeMillis(), updatedAt = null, lastMessage = msg)
                if (ticket.id.isNotBlank()) {
                    openTicket(ticket)
                }
            }.onFailure { e ->
                val (message, _) = mapError(e)
                _state.value = _state.value.copy(createBusy = false, createError = message)
            }
        }
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null, createError = null)
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SupportViewModel(container) as T
        }
    }
}
