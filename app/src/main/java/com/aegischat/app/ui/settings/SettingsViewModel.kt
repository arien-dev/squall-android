package com.aegischat.app.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aegischat.app.AppContainer
import com.aegischat.app.data.api.ApiException
import com.aegischat.app.data.api.ErrorMapper
import com.aegischat.app.data.passkey.PasskeyException
import com.aegischat.app.data.passkey.PasskeyManager
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class SettingsUiState(
    val displayName: String = "",
    val bio: String = "",
    val avatarUrl: String = "",
    val shareProfile: Boolean = false,
    val savingProfile: Boolean = false,
    val profileMessage: String? = null,
    val profileError: String? = null,
    val accountBusy: Boolean = false,
    val accountError: String? = null,
    val passkeyBusy: Boolean = false,
    val passkeyMessage: String? = null,
    val passkeyError: String? = null,
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    private val repository = container.repository
    private val session get() = repository.session

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state

    init {
        val profile = session?.profile
        _state.value = SettingsUiState(
            displayName = profile?.displayName.orEmpty(),
            bio = profile?.bio.orEmpty(),
            avatarUrl = profile?.avatarUrl.orEmpty(),
            shareProfile = profile?.shareProfile ?: false,
        )
    }

    fun onDisplayNameChange(value: String) { _state.value = _state.value.copy(displayName = value, profileError = null, profileMessage = null) }
    fun onBioChange(value: String) { _state.value = _state.value.copy(bio = value, profileError = null, profileMessage = null) }
    fun onAvatarUrlChange(value: String) { _state.value = _state.value.copy(avatarUrl = value, profileError = null, profileMessage = null) }
    fun onShareProfileChange(value: Boolean) { _state.value = _state.value.copy(shareProfile = value) }

    fun saveProfile(onSuccess: () -> Unit) {
        val s = _state.value
        if (s.savingProfile) return
        _state.value = s.copy(savingProfile = true, profileError = null, profileMessage = null)
        viewModelScope.launch {
            val result = runCatching {
                repository.updateProfile(
                    displayName = s.displayName.trim(),
                    bio = s.bio.trim(),
                    shareProfile = s.shareProfile,
                    readReceiptsEnabled = null,
                    avatarUrl = s.avatarUrl.trim(),
                )
            }
            if (result.isSuccess) {
                _state.value = _state.value.copy(savingProfile = false, profileMessage = "Profil gespeichert.")
                onSuccess()
            } else {
                _state.value = _state.value.copy(
                    savingProfile = false,
                    profileError = ErrorMapper.networkMessage(result.exceptionOrNull() ?: Exception()),
                )
            }
        }
    }

    fun addPasskey(context: Context, baseUrl: String) {
        if (_state.value.passkeyBusy) return
        _state.value = _state.value.copy(passkeyBusy = true, passkeyMessage = null, passkeyError = null)
        viewModelScope.launch {
            try {
                val options = container.api.passkeyRegisterOptions()
                val registrationJson = PasskeyManager.createCredential(context, options.toString(), baseUrl)
                val credential = container.api.json.parseToJsonElement(registrationJson).jsonObject
                container.api.passkeyRegisterVerify(credential)
                _state.value = _state.value.copy(
                    passkeyBusy = false,
                    passkeyMessage = "Passkey wurde für dieses Konto hinzugefügt.",
                )
            } catch (e: Exception) {
                val message = when {
                    e is PasskeyException -> e.message ?: "Passkey konnte nicht erstellt werden."
                    e is ApiException && (e.statusCode == 404 || e.statusCode == 405 || e.statusCode == 501) ->
                        "Passkey-Registrierung ist auf dem Server noch nicht eingerichtet."
                    else -> ErrorMapper.networkMessage(e)
                }
                _state.value = _state.value.copy(passkeyBusy = false, passkeyError = message)
            }
        }
    }

    fun deactivateAccount(onDone: () -> Unit) {
        runAccountAction({ repository.deactivateAccount() }, onDone)
    }

    fun deleteAccount(onDone: () -> Unit) {
        runAccountAction({ repository.deleteAccount() }, onDone)
    }

    private fun runAccountAction(action: suspend () -> Unit, onDone: () -> Unit) {
        if (_state.value.accountBusy) return
        _state.value = _state.value.copy(accountBusy = true, accountError = null)
        viewModelScope.launch {
            val result = runCatching { kotlinx.coroutines.withContext(Dispatchers.IO) { action() } }
            if (result.isSuccess) {
                _state.value = _state.value.copy(accountBusy = false)
                onDone()
            } else {
                _state.value = _state.value.copy(
                    accountBusy = false,
                    accountError = ErrorMapper.networkMessage(result.exceptionOrNull() ?: Exception()),
                )
            }
        }
    }

    fun clearMessages() {
        _state.value = _state.value.copy(profileMessage = null, profileError = null, accountError = null)
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(container) as T
        }
    }
}
