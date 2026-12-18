package com.aegischat.app

import android.app.Application
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aegischat.app.data.session.SessionData
import com.aegischat.app.data.session.UnlockResult
import com.aegischat.app.domain.LockState
import com.aegischat.app.domain.LockStateMachine
import com.aegischat.app.domain.LockoutPolicy
import com.aegischat.app.domain.PublicSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.crypto.Cipher

data class DeepLink(
    val type: String,
    val chatNumber: String?,
    val roomId: String?,
    val messageId: String?,
)

data class AppUiState(
    val lockState: LockState = LockState.Loading,
    val session: SessionData? = null,
    val savedIdentifier: String? = null,
    val publicSettings: PublicSettings = PublicSettings(),
    val biometricAvailable: Boolean = false,
    val showBiometricOffer: Boolean = false,
    val suppressLock: Boolean = false,
    val globalMessage: String? = null,
    val deepLink: DeepLink? = null,
)

sealed class PasscodeUnlockResult {
    data object Success : PasscodeUnlockResult()
    data class Wrong(val remainingLockoutMs: Long) : PasscodeUnlockResult()
    data class LockedOut(val remainingLockoutMs: Long) : PasscodeUnlockResult()
    data class Error(val message: String) : PasscodeUnlockResult()
}

class AppViewModel(
    private val app: Application,
    val container: AppContainer,
) : ViewModel() {
    private val settings = container.settings
    private val vault = container.vault
    private val repository = container.repository
    private val api = container.api

    private val _state = MutableStateFlow(
        AppUiState(
            savedIdentifier = settings.savedIdentifier,
            biometricAvailable = isBiometricAvailable(),
        ),
    )
    val state: StateFlow<AppUiState> = _state

    private var pendingSession: SessionData? = null
    private var pendingDeepLink: DeepLink? = null
    private var handlingUnauthorized = false

    private val stateMachine = LockStateMachine(
        hasSession = { vault.exists() },
        hasPasscode = { vault.exists() && vault.readRecord() != null },
    )

    init {
        api.onUnauthorized = { onUnauthorized() }
        repository.onUnauthorized = { onUnauthorized() }
        val initial = stateMachine.initial()
        _state.value = _state.value.copy(lockState = initial)
        viewModelScope.launch(Dispatchers.IO) {
            val public = runCatching { api.publicSettings() }.getOrDefault(PublicSettings())
            _state.value = _state.value.copy(publicSettings = public)
        }
    }

    private fun isBiometricAvailable(): Boolean {
        return runCatching {
            BiometricManager.from(app).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
        }.getOrDefault(false)
    }

    // ------------------------------------------------------------ auth handoff

    fun refreshPublicSettings() {
        viewModelScope.launch(Dispatchers.IO) {
            val public = runCatching { api.publicSettings() }.getOrDefault(PublicSettings())
            _state.value = _state.value.copy(publicSettings = public)
        }
    }

    fun onAuthenticated(session: SessionData) {
        pendingSession = session
        repository.applySession(session)
        settings.savedIdentifier = session.username.ifBlank { session.mainNumber }
        settings.displayName = session.displayName
        _state.value = _state.value.copy(
            lockState = LockState.NeedsPasscodeSetup,
            session = session,
            savedIdentifier = session.username.ifBlank { session.mainNumber },
            showBiometricOffer = false,
            globalMessage = null,
        )
    }

    fun completePasscodeSetup(passcode: String, onDone: (Boolean) -> Unit = {}) {
        val session = pendingSession ?: _state.value.session
        if (session == null) {
            onDone(false)
            return
        }
        viewModelScope.launch {
            val created = vault.createVault(passcode, session)
            if (!created) {
                _state.value = _state.value.copy(globalMessage = "Sperre konnte nicht eingerichtet werden.")
                onDone(false)
                return@launch
            }
            pendingSession = null
            settings.failedAttempts = 0
            settings.lastFailureAt = 0L
            settings.setBiometricEnabled(false)
            repository.applySession(session)
            val available = isBiometricAvailable()
            _state.value = _state.value.copy(
                lockState = LockState.Unlocked,
                session = session,
                biometricAvailable = available,
                showBiometricOffer = available,
            )
            startSessionWork(session)
            onDone(true)
        }
    }

    fun dismissBiometricOffer() {
        _state.value = _state.value.copy(showBiometricOffer = false)
    }

    // ------------------------------------------------------------ unlock

    fun remainingLockoutMs(): Long = LockoutPolicy.remainingLockoutMs(
        settings.failedAttempts,
        settings.lastFailureAt,
        System.currentTimeMillis(),
    )

    fun submitPasscode(passcode: String, onResult: (PasscodeUnlockResult) -> Unit = {}) {
        val remaining = remainingLockoutMs()
        if (remaining > 0) {
            onResult(PasscodeUnlockResult.LockedOut(remaining))
            return
        }
        viewModelScope.launch {
            when (val result = vault.unlockWithPasscode(passcode)) {
                is UnlockResult.Success -> {
                    settings.failedAttempts = 0
                    settings.lastFailureAt = 0L
                    onUnlocked(result.session)
                    onResult(PasscodeUnlockResult.Success)
                }
                is UnlockResult.WrongPasscode -> {
                    settings.failedAttempts = settings.failedAttempts + 1
                    settings.lastFailureAt = System.currentTimeMillis()
                    val lock = remainingLockoutMs()
                    onResult(PasscodeUnlockResult.Wrong(lock))
                }
                is UnlockResult.NoVault -> {
                    _state.value = _state.value.copy(
                        lockState = LockState.LoggedOut,
                        session = null,
                    )
                    onResult(PasscodeUnlockResult.Error("Keine gespeicherte Anmeldung gefunden."))
                }
                is UnlockResult.Error -> onResult(PasscodeUnlockResult.Error(result.message))
                is UnlockResult.BiometricUnavailable -> onResult(PasscodeUnlockResult.Error(result.reason))
            }
        }
    }

    fun onUnlocked(session: SessionData) {
        settings.failedAttempts = 0
        settings.lastFailureAt = 0L
        repository.applySession(session)
        _state.value = _state.value.copy(
            lockState = LockState.Unlocked,
            session = session,
            savedIdentifier = session.username.ifBlank { session.mainNumber },
            showBiometricOffer = false,
            globalMessage = null,
        )
        startSessionWork(session)
        pendingDeepLink?.let { link ->
            pendingDeepLink = null
            _state.value = _state.value.copy(deepLink = link)
        }
    }

    private fun startSessionWork(session: SessionData) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.refreshOwnNumbers()
            runCatching { repository.syncChats() }
            runCatching { repository.syncContacts() }
            runCatching { repository.syncBurners() }
            runCatching { repository.syncPending() }
            runCatching { repository.startRealtime(container.appScope) }
            if (settings.pushEnabled.value) {
                settings.fcmToken?.takeIf { it.isNotBlank() }?.let { token ->
                    runCatching { repository.registerPushToken(token) }
                }
            }
            runCatching { container.callManager.onResume() }
        }
    }

    // ------------------------------------------------------------ biometrics

    fun createBiometricDecryptCipher(): Cipher? {
        val cipher = vault.createBiometricDecryptionCipher()
        if (cipher == null) {
            viewModelScope.launch(Dispatchers.IO) {
                vault.clearBiometricWrapOnly()
                settings.setBiometricEnabled(false)
            }
        }
        return cipher
    }

    fun onBiometricCipher(cipher: Cipher) {
        viewModelScope.launch {
            when (val result = vault.unlockWithBiometricCipher(cipher)) {
                is UnlockResult.Success -> onUnlocked(result.session)
                is UnlockResult.BiometricUnavailable -> {
                    viewModelScope.launch(Dispatchers.IO) {
                        vault.clearBiometricWrapOnly()
                        settings.setBiometricEnabled(false)
                    }
                    _state.value = _state.value.copy(globalMessage = result.reason)
                }
                else -> _state.value = _state.value.copy(globalMessage = "Entsperren fehlgeschlagen.")
            }
        }
    }

    fun enableBiometricWithCipher(cipher: Cipher, onResult: (Boolean, String?) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            val success = withContext(Dispatchers.IO) {
                try {
                    val dek = vault.getDek() ?: return@withContext false
                    val ciphertext = cipher.doFinal(dek)
                    val iv = cipher.iv
                    if (iv == null || ciphertext == null) return@withContext false
                    val saved = vault.saveBiometricWrap(iv, ciphertext)
                    if (saved) settings.setBiometricEnabled(true)
                    saved
                } catch (e: Exception) {
                    false
                }
            }
            onResult(success, if (success) null else "Biometrie konnte nicht aktiviert werden.")
        }
    }

    fun disableBiometric() {
        viewModelScope.launch(Dispatchers.IO) {
            vault.disableBiometric()
            settings.setBiometricEnabled(false)
        }
    }

    fun changePasscode(oldPasscode: String, newPasscode: String, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { vault.changePasscode(oldPasscode, newPasscode) }
            onResult(ok)
        }
    }

    // ------------------------------------------------------------ lock / lifecycle

    fun setSuppressLock(suppress: Boolean) {
        _state.value = _state.value.copy(suppressLock = suppress)
    }

    fun onAppBackground() {
        val current = _state.value
        if (current.lockState == LockState.Unlocked && !current.suppressLock) {
            lockNow()
        }
    }

    fun lockNow() {
        val current = _state.value
        if (current.lockState != LockState.Unlocked) return
        container.repository.stopRealtime()
        container.repository.activeRoomId = null
        container.repository.appInForeground = false
        vault.onLocked()
        repository.applySession(null)
        _state.value = current.copy(
            lockState = LockState.Locked,
            session = null,
            showBiometricOffer = false,
            deepLink = null,
        )
    }

    fun clearGlobalMessage() {
        _state.value = _state.value.copy(globalMessage = null)
    }

    // ------------------------------------------------------------ logout / 401

    fun logout() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { repository.logout(deletePush = true) }
                runCatching { vault.clearAll() }
                repository.applySession(null)
                settings.setBiometricEnabled(false)
            }
            val identifier = _state.value.session?.username?.takeIf { it.isNotBlank() }
                ?: _state.value.session?.mainNumber
                ?: settings.savedIdentifier
            if (!identifier.isNullOrBlank()) settings.savedIdentifier = identifier
            _state.value = _state.value.copy(
                lockState = LockState.LoggedOut,
                session = null,
                savedIdentifier = identifier,
                showBiometricOffer = false,
                deepLink = null,
            )
        }
    }

    fun logoutLocalOnly() {
        val identifier = _state.value.session?.username?.takeIf { it.isNotBlank() }
            ?: _state.value.session?.mainNumber
            ?: settings.savedIdentifier
        if (!identifier.isNullOrBlank()) settings.savedIdentifier = identifier
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { repository.stopRealtime() }
                runCatching { repository.clearLocalData() }
                runCatching { vault.clearAll() }
                repository.applySession(null)
                settings.setBiometricEnabled(false)
            }
            _state.value = _state.value.copy(
                lockState = LockState.LoggedOut,
                session = null,
                savedIdentifier = identifier,
                showBiometricOffer = false,
                deepLink = null,
                globalMessage = null,
            )
        }
    }

    fun onUnauthorized() {
        if (handlingUnauthorized) return
        handlingUnauthorized = true
        val current = _state.value
        if (current.lockState == LockState.LoggedOut) {
            handlingUnauthorized = false
            return
        }
        val identifier = current.session?.username?.takeIf { it.isNotBlank() }
            ?: current.session?.mainNumber
            ?: settings.savedIdentifier
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { repository.stopRealtime() }
                runCatching { repository.clearLocalData() }
                runCatching { vault.clearAll() }
                repository.applySession(null)
                settings.setBiometricEnabled(false)
                if (!identifier.isNullOrBlank()) settings.savedIdentifier = identifier
            }
            _state.value = _state.value.copy(
                lockState = LockState.LoggedOut,
                session = null,
                savedIdentifier = identifier,
                showBiometricOffer = false,
                deepLink = null,
                globalMessage = "Sitzung abgelaufen. Bitte erneut anmelden.",
            )
            handlingUnauthorized = false
        }
    }

    // ------------------------------------------------------------ session updates & settings

    fun updateSession(transform: (SessionData) -> SessionData) {
        val current = _state.value.session ?: return
        val updated = transform(current)
        repository.applySession(updated)
        _state.value = _state.value.copy(session = updated)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { vault.updateSession(updated) }
        }
    }

    fun saveCurrentSessionToVault() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.session?.let { runCatching { vault.updateSession(it) } }
            repository.session?.let { s -> _state.value = _state.value.copy(session = s) }
        }
    }

    fun setTheme(theme: String) {
        settings.setTheme(theme)
        updateSession { it.copy(theme = theme) }
    }

    fun setPushEnabled(enabled: Boolean) {
        settings.setPushEnabled(enabled)
        updateSession { it.copy(pushEnabled = enabled) }
        viewModelScope.launch(Dispatchers.IO) {
            if (enabled) {
                settings.fcmToken?.takeIf { it.isNotBlank() }?.let { repository.registerPushToken(it) }
            } else {
                runCatching { repository.unregisterPushToken() }
            }
        }
    }

    fun setPaddingEnabled(enabled: Boolean) {
        settings.setPaddingEnabled(enabled)
        updateSession { it.copy(paddingEnabled = enabled) }
    }

    fun setReadReceipts(enabled: Boolean) {
        settings.setReadReceipts(enabled)
        updateSession { it.copy(readReceiptsEnabled = enabled) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repository.updateProfile(null, null, null, enabled, null) }
            runCatching { repository.session?.let { vault.updateSession(it) } }
        }
    }

    // ------------------------------------------------------------ notification deep links

    fun onNotificationTap(link: DeepLink) {
        if (_state.value.lockState == LockState.Unlocked) {
            _state.value = _state.value.copy(deepLink = link)
        } else {
            pendingDeepLink = link
        }
    }

    fun consumeDeepLink() {
        val link = _state.value.deepLink ?: return
        _state.value = _state.value.copy(deepLink = null)
        if (link.type == "call") {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { repository.syncPending() }
                container.callManager.onResume()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        container.realtime.disconnect()
    }

    companion object {
        fun factory(app: Application): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val container = (app as SquallApp).container
                return AppViewModel(app, container) as T
            }
        }
    }
}
