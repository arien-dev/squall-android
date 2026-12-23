package com.aegischat.app.ui.auth

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aegischat.app.AppContainer
import com.aegischat.app.SquallApp
import com.aegischat.app.data.api.ApiException
import com.aegischat.app.data.api.ErrorMapper
import com.aegischat.app.data.passkey.PasskeyException
import com.aegischat.app.data.passkey.PasskeyManager
import com.aegischat.app.data.session.SessionData
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class AuthUiState(
    val tab: Int = 0,
    val identifier: String = "",
    val password: String = "",
    val username: String = "",
    val inviteCode: String = "",
    val inviteVerified: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val status: String? = null,
    val loginSession: SessionData? = null,
    val registeredSession: SessionData? = null,
    val registeredMainId: String? = null,
    val registering: Boolean = false,
)

class AuthViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(AuthUiState(identifier = container.settings.savedIdentifier.orEmpty()))
    val state: StateFlow<AuthUiState> = _state

    fun onTabChange(tab: Int) {
        _state.value = _state.value.copy(tab = tab, error = null, status = null)
    }

    fun onIdentifierChange(value: String) {
        _state.value = _state.value.copy(identifier = value, error = null)
    }

    fun onPasswordChange(value: String) {
        _state.value = _state.value.copy(password = value, error = null)
    }

    fun onUsernameChange(value: String) {
        _state.value = _state.value.copy(username = value, error = null)
    }

    fun onInviteCodeChange(value: String) {
        _state.value = _state.value.copy(inviteCode = value, error = null, inviteVerified = false)
    }

    fun login() {
        val s = _state.value
        if (s.identifier.isBlank() || s.password.isBlank()) {
            _state.value = s.copy(error = "Bitte Nutzername bzw. ID und Passwort eingeben.")
            return
        }
        _state.value = s.copy(loading = true, error = null, status = "Anmeldung läuft …")
        viewModelScope.launch {
            try {
                // Panic password check before any network login.
                val pre = runCatching { container.preUnlock.load() }.getOrNull()
                if (pre?.panicVerifier?.matches(s.password) == true) {
                    SquallApp.wipeLocalState(container.appContext, "Anmeldung fehlgeschlagen. Bitte Zugangsdaten prüfen.", true)
                    _state.value = _state.value.copy(
                        loading = false,
                        status = null,
                        password = "",
                        error = "Anmeldung fehlgeschlagen. Bitte Zugangsdaten prüfen.",
                    )
                    return@launch
                }
                val session = container.repository.login(s.identifier.trim(), s.password)
                _state.value = _state.value.copy(
                    loading = false,
                    status = null,
                    loginSession = session,
                    password = "",
                )
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    loading = false,
                    status = null,
                    error = ErrorMapper.networkMessage(e),
                )
            }
        }
    }

    /**
     * WebAuthn/Passkey login via Credential Manager. The account password is still required to
     * unwrap the E2EE private key, because the server stores it password-encrypted.
     */
    fun loginWithPasskey(context: Context, baseUrl: String) {
        val s = _state.value
        if (s.loading) return
        if (s.password.isBlank()) {
            _state.value = s.copy(
                error = "Für die Entschlüsselung deines privaten Chat-Schlüssels wird dein Passwort benötigt. " +
                    "Bitte Passwort eingeben und dann erneut „Mit Passkey anmelden“ wählen.",
            )
            return
        }
        _state.value = s.copy(loading = true, error = null, status = "Passkey-Anmeldung läuft …")
        viewModelScope.launch {
            try {
                val identifier = s.identifier.trim()
                val flow = container.api.passkeyLoginOptions(identifier)
                val assertionJson = PasskeyManager.getAssertion(context, flow.options.toString(), baseUrl)
                val credential = container.api.json.parseToJsonElement(assertionJson).jsonObject
                val response = container.api.passkeyLoginVerify(flow.flowId, credential)
                val session = container.repository.completePasskeyLogin(response, identifier, s.password)
                _state.value = _state.value.copy(
                    loading = false,
                    status = null,
                    loginSession = session,
                    password = "",
                )
            } catch (e: Exception) {
                val message = when {
                    e is PasskeyException -> e.message ?: "Passkey-Anmeldung fehlgeschlagen."
                    e is ApiException && (e.statusCode == 404 || e.statusCode == 405 || e.statusCode == 501 || e.statusCode == 400 || e.statusCode == 403) ->
                        "Passkeys sind noch nicht freigeschaltet (assetlinks.json/Server-Konfiguration prüfen)."
                    else -> ErrorMapper.networkMessage(e)
                }
                _state.value = _state.value.copy(loading = false, status = null, error = message)
            }
        }
    }

    fun verifyInvite() {
        val code = _state.value.inviteCode.trim()
        if (code.isBlank()) {
            _state.value = _state.value.copy(error = "Bitte Einladungscode eingeben.")
            return
        }
        _state.value = _state.value.copy(loading = true, error = null, status = "Code wird geprüft …")
        viewModelScope.launch {
            try {
                val valid = container.api.verifyInvite(code)
                if (valid) {
                    _state.value = _state.value.copy(
                        loading = false,
                        status = null,
                        inviteVerified = true,
                        error = null,
                    )
                } else {
                    _state.value = _state.value.copy(loading = false, status = null, error = "Einladungscode ist ungültig.")
                }
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    loading = false,
                    status = null,
                    error = ErrorMapper.networkMessage(e),
                )
            }
        }
    }

    fun register(requireInvite: Boolean) {
        val s = _state.value
        if (requireInvite && !s.inviteVerified) {
            verifyInvite()
            return
        }
        if (s.username.isBlank()) {
            _state.value = s.copy(error = "Bitte einen Nutzernamen eingeben.")
            return
        }
        if (s.password.length < 6) {
            _state.value = s.copy(error = "Das Passwort muss mindestens 6 Zeichen lang sein.")
            return
        }
        _state.value = s.copy(loading = true, error = null, status = "Konto wird erstellt …")
        viewModelScope.launch {
            try {
                val session = container.repository.register(
                    username = s.username.trim(),
                    password = s.password,
                    inviteCode = s.inviteCode.trim().takeIf { it.isNotBlank() },
                )
                _state.value = _state.value.copy(
                    loading = false,
                    status = null,
                    registeredSession = session,
                    registeredMainId = session.mainNumber,
                    password = "",
                )
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    loading = false,
                    status = null,
                    error = ErrorMapper.networkMessage(e),
                )
            }
        }
    }

    fun consumeLoginSession() {
        _state.value = _state.value.copy(loginSession = null)
    }

    fun consumeRegisteredSession(): SessionData? {
        val session = _state.value.registeredSession
        _state.value = _state.value.copy(registeredSession = null)
        return session
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = AuthViewModel(container) as T
        }
    }
}
