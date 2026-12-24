package com.aegischat.app.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aegischat.app.AppContainer
import com.aegischat.app.data.api.ErrorMapper
import com.aegischat.app.domain.AdminInvite
import com.aegischat.app.domain.AdminSetting
import com.aegischat.app.domain.AdminStats
import com.aegischat.app.domain.AdminSupportTicket
import com.aegischat.app.domain.AdminUser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AdminUiState(
    val loading: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val stats: AdminStats = AdminStats(),
    val settings: List<AdminSetting> = emptyList(),
    val users: List<AdminUser> = emptyList(),
    val invites: List<AdminInvite> = emptyList(),
    val tickets: List<AdminSupportTicket> = emptyList(),
    val userSearch: String = "",
)

class AdminViewModel(private val container: AppContainer) : ViewModel() {
    val ownNumber: String get() = container.repository.session?.mainNumber ?: ""
    private val api = container.api
    private val _state = MutableStateFlow(AdminUiState())
    val state: StateFlow<AdminUiState> = _state

    init { refreshAll() }

    fun clearMessages() { _state.value = _state.value.copy(error = null, message = null) }

    fun onUserSearchChange(value: String) { _state.value = _state.value.copy(userSearch = value) }

    fun refreshAll() {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val stats = api.adminStats()
                    val settings = runCatching { api.adminSettings() }.getOrDefault(emptyList())
                    val users = runCatching { api.adminUsers() }.getOrDefault(emptyList())
                    val invites = runCatching { api.adminInvites() }.getOrDefault(emptyList())
                    val tickets = runCatching { api.adminSupportTickets() }.getOrDefault(emptyList())
                    Quint(stats, settings, users, invites, tickets)
                }
            }
            result.onSuccess { q ->
                _state.value = _state.value.copy(
                    loading = false,
                    stats = q.stats,
                    settings = q.settings,
                    users = q.users,
                    invites = q.invites,
                    tickets = q.tickets,
                )
            }.onFailure { e ->
                _state.value = _state.value.copy(loading = false, error = adminError(e))
            }
        }
    }

    private data class Quint(
        val stats: AdminStats,
        val settings: List<AdminSetting>,
        val users: List<AdminUser>,
        val invites: List<AdminInvite>,
        val tickets: List<AdminSupportTicket>,
    )

    fun saveSetting(key: String, value: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { api.updateAdminSetting(key, value) } }
            result.onSuccess {
                _state.value = _state.value.copy(message = "Einstellung gespeichert.", error = null)
                refreshAll()
            }.onFailure { e -> _state.value = _state.value.copy(error = adminError(e)) }
        }
    }

    fun createInvite(maxUses: Int, code: String?) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { api.createAdminInvite(maxUses, code) } }
            result.onSuccess {
                _state.value = _state.value.copy(message = "Einladungscode erstellt.", error = null)
                refreshAll()
            }.onFailure { e -> _state.value = _state.value.copy(error = adminError(e)) }
        }
    }

    fun deleteInvite(code: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { api.deleteAdminInvite(code) } }
            result.onSuccess { refreshAll() }.onFailure { e -> _state.value = _state.value.copy(error = adminError(e)) }
        }
    }

    fun toggleFreeze(userId: String, disabled: Boolean) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { api.toggleFreezeUser(userId, disabled) } }
            result.onSuccess { refreshAll() }.onFailure { e -> _state.value = _state.value.copy(error = adminError(e)) }
        }
    }

    fun updateTicket(ticketId: String, ticketRef: String?, status: String?, reply: String?) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { api.updateAdminSupportTicket(ticketId, ticketRef, status, reply) }
            }
            result.onSuccess {
                _state.value = _state.value.copy(message = "Ticket aktualisiert.", error = null)
                refreshAll()
            }.onFailure { e -> _state.value = _state.value.copy(error = adminError(e)) }
        }
    }

    private fun adminError(e: Throwable): String {
        val base = ErrorMapper.networkMessage(e)
        return if (base.contains("403") || base.contains("Berechtigung")) "Kein Admin-Zugriff." else base
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = AdminViewModel(container) as T
        }
    }
}
