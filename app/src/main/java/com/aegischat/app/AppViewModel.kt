package com.aegischat.app

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aegischat.app.data.local.PreUnlockData
import com.aegischat.app.data.session.SessionData
import com.aegischat.app.data.session.UnlockResult
import com.aegischat.app.domain.DeadManOption
import com.aegischat.app.domain.DeadManPolicy
import com.aegischat.app.domain.LockState
import com.aegischat.app.domain.LockStateMachine
import com.aegischat.app.domain.LockoutPolicy
import com.aegischat.app.domain.PublicSettings
import com.aegischat.app.domain.SecurityPolicy
import com.aegischat.app.notifications.DeadManWorker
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
    val showOnboarding: Boolean = false,
    val suppressLock: Boolean = false,
    val globalMessage: String? = null,
    val deepLink: DeepLink? = null,
    val pendingShareText: String? = null,
    val fullScreenAllowed: Boolean = true,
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
    private val preUnlock = container.preUnlock

    private val _state = MutableStateFlow(
        AppUiState(
            savedIdentifier = settings.savedIdentifier,
            biometricAvailable = isBiometricAvailable(),
            fullScreenAllowed = container.notifications.canUseFullScreenIntent(),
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
        val storedNotice = settings.globalNotice
        if (!storedNotice.isNullOrBlank()) settings.globalNotice = null
        _state.value = _state.value.copy(
            lockState = initial,
            globalMessage = storedNotice,
            fullScreenAllowed = container.notifications.canUseFullScreenIntent(),
        )
        viewModelScope.launch(Dispatchers.IO) {
            val public = runCatching { api.publicSettings() }.getOrDefault(PublicSettings())
            _state.value = _state.value.copy(publicSettings = public)
            // Dead-Man's switch check on cold start (works even if vault is locked).
            val pre = runCatching { preUnlock.load() }.getOrDefault(PreUnlockData())
            val option = DeadManOption.fromHours(pre.deadManHours)
            if (DeadManPolicy.isExpired(option, pre.lastActivityMs, System.currentTimeMillis())) {
                wipeLocalAndLogout("Sitzung aus Sicherheitsgründen beendet.")
                return@launch
            }
            if (option != DeadManOption.OFF) DeadManWorker.schedule(app, true)
            // Sync pre-unlock FCM token if needed.
            if (pre.fcmToken != null && settings.fcmToken == null) settings.fcmToken = pre.fcmToken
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
            val accountPassword = session.accountPassword
            val created = withContext(Dispatchers.IO) {
                vault.createVault(passcode, session.copy(accountPassword = null), accountPassword)
            }
            if (!created) {
                _state.value = _state.value.copy(globalMessage = "Sperre konnte nicht eingerichtet werden.")
                onDone(false)
                return@launch
            }
            pendingSession = null
            settings.failedAttempts = 0
            settings.lastFailureAt = 0L
            settings.setBiometricEnabled(false)
            withContext(Dispatchers.IO) {
                preUnlock.update {
                    it.copy(
                        hasVault = true,
                        fcmToken = settings.fcmToken ?: it.fcmToken,
                        lastActivityMs = System.currentTimeMillis(),
                    )
                }
            }
            val cleanSession = session.copy(accountPassword = null)
            repository.applySession(cleanSession)
            val available = isBiometricAvailable()
            val showOnboarding = !settings.onboardedV1.value
            _state.value = _state.value.copy(
                lockState = LockState.Unlocked,
                session = cleanSession,
                biometricAvailable = available,
                showBiometricOffer = available && !showOnboarding,
                showOnboarding = showOnboarding,
                fullScreenAllowed = container.notifications.canUseFullScreenIntent(),
            )
            startSessionWork(cleanSession)
            onDone(true)
        }
    }

    fun completeOnboarding() {
        settings.setOnboardedV1(true)
        _state.value = _state.value.copy(
            showOnboarding = false,
            showBiometricOffer = _state.value.biometricAvailable,
        )
    }

    fun restartOnboarding() {
        _state.value = _state.value.copy(showOnboarding = true)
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
                is UnlockResult.WrongPasscode -> failUnlock(onResult)
                is UnlockResult.NoVault -> {
                    _state.value = _state.value.copy(lockState = LockState.LoggedOut, session = null)
                    onResult(PasscodeUnlockResult.Error("Keine gespeicherte Anmeldung gefunden."))
                }
                is UnlockResult.Error -> onResult(PasscodeUnlockResult.Error(result.message))
                is UnlockResult.BiometricUnavailable -> onResult(PasscodeUnlockResult.Error(result.reason))
            }
        }
    }

    private fun failUnlock(onResult: (PasscodeUnlockResult) -> Unit) {
        settings.failedAttempts = settings.failedAttempts + 1
        settings.lastFailureAt = System.currentTimeMillis()
        onResult(PasscodeUnlockResult.Wrong(remainingLockoutMs()))
    }

    /** Lock screen "Mit Passwort entsperren": panic verifier first, then account-password wrap. */
    fun submitAccountPassword(password: String, onResult: (PasscodeUnlockResult) -> Unit = {}) {
        val remaining = remainingLockoutMs()
        if (remaining > 0) {
            onResult(PasscodeUnlockResult.LockedOut(remaining))
            return
        }
        viewModelScope.launch {
            val pre = runCatching { withContext(Dispatchers.IO) { preUnlock.load() } }.getOrDefault(PreUnlockData())
            if (pre.panicVerifier?.matches(password) == true) {
                wipeLocalAndLogout("Anmeldung fehlgeschlagen. Bitte Zugangsdaten prüfen.")
                onResult(PasscodeUnlockResult.Error("Anmeldung fehlgeschlagen. Bitte Zugangsdaten prüfen."))
                return@launch
            }
            when (val result = vault.unlockWithAccountPassword(password)) {
                is UnlockResult.Success -> {
                    settings.failedAttempts = 0
                    settings.lastFailureAt = 0L
                    onUnlocked(result.session)
                    onResult(PasscodeUnlockResult.Success)
                }
                is UnlockResult.WrongPasscode -> failUnlock(onResult)
                else -> failUnlock(onResult)
            }
        }
    }

    fun onUnlocked(session: SessionData) {
        if (session.isExpired()) {
            viewModelScope.launch { onUnauthorized() }
            return
        }
        settings.failedAttempts = 0
        settings.lastFailureAt = 0L
        val clean = session.copy(accountPassword = null)
        repository.applySession(clean)
        viewModelScope.launch(Dispatchers.IO) {
            preUnlock.update {
                it.copy(hasVault = true, lastActivityMs = System.currentTimeMillis())
            }
        }
        _state.value = _state.value.copy(
            lockState = LockState.Unlocked,
            session = clean,
            savedIdentifier = clean.username.ifBlank { clean.mainNumber },
            showBiometricOffer = false,
            globalMessage = null,
            showOnboarding = false,
            fullScreenAllowed = container.notifications.canUseFullScreenIntent(),
        )
        markActivity()
        startSessionWork(clean)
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
                val fresh = runCatching { com.aegischat.app.notifications.PushTokenManager.fetchToken(container.appContext) }.getOrNull()
                val token = fresh ?: settings.fcmToken ?: preUnlock.load().fcmToken
                token?.takeIf { it.isNotBlank() }?.let { t ->
                    settings.fcmToken = t
                    preUnlock.update { it.copy(fcmToken = t) }
                    runCatching { repository.registerPushToken(t) }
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

    // ------------------------------------------------------------ panic / dead man / emergency

    fun setPanicPassword(currentAccountPassword: String, newPanic: String, onResult: (Boolean, String?) -> Unit) {
        if (newPanic.length < SecurityPolicy.MIN_PASSWORD_LENGTH) {
            onResult(false, "Das Panik-Passwort muss mindestens 6 Zeichen lang sein.")
            return
        }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                val verified = vault.unlockWithAccountPassword(currentAccountPassword) is UnlockResult.Success
                if (!verified) return@withContext false to "Aktuelles Kontopasswort ist falsch."
                if (newPanic == currentAccountPassword) return@withContext false to "Panik-Passwort muss sich vom Kontopasswort unterscheiden."
                if (vault.exists() && vault.unlockWithPasscode(newPanic) != null) {
                    return@withContext false to "Panik-Passwort darf nicht dem App-Passcode entsprechen."
                }
                val verifier = SecurityPolicy.createPanicVerifier(newPanic)
                preUnlock.update { it.copy(panicVerifier = verifier) }
                true to null
            }
            onResult(ok.first, ok.second)
        }
    }

    fun removePanicPassword(onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { preUnlock.update { it.copy(panicVerifier = null) } }
            onResult(true)
        }
    }

    fun isPanicConfigured(): Boolean = runCatching { preUnlock.load().panicVerifier != null }.getOrDefault(false)

    fun setDeadManOption(option: DeadManOption) {
        viewModelScope.launch(Dispatchers.IO) {
            preUnlock.update {
                it.copy(
                    deadManHours = if (option == DeadManOption.OFF) 0 else option.hours,
                    lastActivityMs = if (option == DeadManOption.OFF) it.lastActivityMs else System.currentTimeMillis(),
                )
            }
            DeadManWorker.schedule(app, option != DeadManOption.OFF)
        }
    }

    fun deadManOption(): DeadManOption =
        DeadManOption.fromHours(runCatching { preUnlock.load().deadManHours }.getOrDefault(0))

    fun markActivity() {
        if (_state.value.lockState != LockState.Unlocked) return
        viewModelScope.launch(Dispatchers.IO) {
            val pre = runCatching { preUnlock.load() }.getOrDefault(PreUnlockData())
            if (pre.deadManHours <= 0) return@launch
            val now = System.currentTimeMillis()
            if (DeadManPolicy.shouldUpdateActivity(pre.lastActivityMs, now)) {
                preUnlock.update { it.copy(lastActivityMs = now) }
            }
        }
    }

    fun emergencyLock(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            wipeLocalAndLogout("Notfall-Sperre: Alle lokalen Daten wurden gelöscht.")
            onDone()
        }
    }

    private suspend fun wipeLocalAndLogout(notice: String?) {
        val identifier = _state.value.session?.username?.takeIf { it.isNotBlank() }
            ?: _state.value.session?.mainNumber
            ?: settings.savedIdentifier
        if (!identifier.isNullOrBlank()) settings.savedIdentifier = identifier
        withContext(Dispatchers.IO) {
            SquallApp.wipeLocalState(app, notice, deletePushToken = true)
            // wipeLocalState stores the notice in preferences; we also show it in the current state.
            settings.globalNotice = null
            repository.applySession(null)
            if (!identifier.isNullOrBlank()) settings.savedIdentifier = identifier
        }
        _state.value = _state.value.copy(
            lockState = LockState.LoggedOut,
            session = null,
            savedIdentifier = identifier,
            showBiometricOffer = false,
            showOnboarding = false,
            deepLink = null,
            globalMessage = notice,
        )
    }

    // ------------------------------------------------------------ stealth

    fun applyStealthMode(mode: String) {
        settings.setStealthMode(mode)
        val pm = app.packageManager
        val aliases = listOf(
            "off" to "com.aegischat.app.LauncherSquall",
            "calculator" to "com.aegischat.app.LauncherCalculator",
            "notes" to "com.aegischat.app.LauncherNotes",
        )
        for ((key, name) in aliases) {
            val state = if (key == mode) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            runCatching {
                app.packageManager.setComponentEnabledSetting(
                    ComponentName(app.packageName, name),
                    state,
                    PackageManager.DONT_KILL_APP,
                )
            }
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
                runCatching { preUnlock.clear() }
                runCatching { container.notifications.cancelAll() }
                runCatching { DeadManWorker.schedule(app, false) }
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
                showOnboarding = false,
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
                runCatching { preUnlock.clear() }
                runCatching { container.notifications.cancelAll() }
                runCatching { DeadManWorker.schedule(app, false) }
                repository.applySession(null)
                settings.setBiometricEnabled(false)
            }
            _state.value = _state.value.copy(
                lockState = LockState.LoggedOut,
                session = null,
                savedIdentifier = identifier,
                showBiometricOffer = false,
                showOnboarding = false,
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
                runCatching { preUnlock.clear() }
                runCatching { container.notifications.cancelAll() }
                runCatching { container.notifications.clearLegacyPii() }
                runCatching { com.aegischat.app.security.WebViewSecurity.clearStorage(app) }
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
                val fresh = runCatching { com.aegischat.app.notifications.PushTokenManager.fetchToken(container.appContext) }.getOrNull()
                val token = fresh ?: settings.fcmToken ?: preUnlock.load().fcmToken
                if (!token.isNullOrBlank()) {
                    settings.fcmToken = token
                    preUnlock.update { it.copy(fcmToken = token) }
                    repository.registerPushToken(token)
                }
            } else {
                runCatching { repository.unregisterPushToken() }
                preUnlock.update { it.copy(fcmToken = null) }
                container.notifications.cancelAll()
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

    fun onAppLink(link: DeepLink) {
        if (_state.value.lockState == LockState.Unlocked) {
            _state.value = _state.value.copy(deepLink = link)
        } else {
            pendingDeepLink = link
        }
    }

    fun onShareText(text: String?) {
        if (text.isNullOrBlank()) return
        _state.value = _state.value.copy(pendingShareText = text)
    }

    fun consumeSharedText() {
        _state.value = _state.value.copy(pendingShareText = null)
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
