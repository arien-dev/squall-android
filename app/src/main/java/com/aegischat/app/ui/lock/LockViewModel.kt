package com.aegischat.app.ui.lock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aegischat.app.AppViewModel
import com.aegischat.app.PasscodeUnlockResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class LockUiState(
    val passcode: String = "",
    val error: String? = null,
    val lockoutRemainingMs: Long = 0,
    val setupStep: Int = 0,
    val setupFirst: String = "",
    val setupPasscode: String = "",
    val setupError: String? = null,
    val submitting: Boolean = false,
)

class LockViewModel(private val appViewModel: AppViewModel) : ViewModel() {
    private val _state = MutableStateFlow(LockUiState(lockoutRemainingMs = appViewModel.remainingLockoutMs()))
    val state: StateFlow<LockUiState> = _state
    private var ticker: Job? = null

    init {
        startTicker()
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (isActive) {
                val remaining = appViewModel.remainingLockoutMs()
                if (remaining != _state.value.lockoutRemainingMs) {
                    _state.value = _state.value.copy(lockoutRemainingMs = remaining)
                }
                delay(500)
            }
        }
    }

    // ------------------------------------------------------------ unlock

    fun appendDigit(digit: Char) {
        val s = _state.value
        if (s.submitting || s.lockoutRemainingMs > 0) return
        if (s.passcode.length >= 6) return
        val next = s.passcode + digit
        _state.value = s.copy(passcode = next, error = null)
        if (next.length == 6) submitUnlock(next)
    }

    fun backspace() {
        val s = _state.value
        if (s.submitting) return
        _state.value = s.copy(passcode = s.passcode.dropLast(1), error = null)
    }

    private fun submitUnlock(passcode: String) {
        _state.value = _state.value.copy(submitting = true)
        appViewModel.submitPasscode(passcode) { result ->
            _state.value = when (result) {
                is PasscodeUnlockResult.Success -> _state.value.copy(passcode = "", error = null, submitting = false)
                is PasscodeUnlockResult.Wrong -> _state.value.copy(
                    passcode = "",
                    submitting = false,
                    error = if (result.remainingLockoutMs > 0) "Zu viele Fehlversuche." else "Falscher Passcode.",
                    lockoutRemainingMs = result.remainingLockoutMs,
                )
                is PasscodeUnlockResult.LockedOut -> _state.value.copy(
                    passcode = "",
                    submitting = false,
                    error = "Zu viele Fehlversuche.",
                    lockoutRemainingMs = result.remainingLockoutMs,
                )
                is PasscodeUnlockResult.Error -> _state.value.copy(
                    passcode = "",
                    submitting = false,
                    error = result.message,
                )
            }
        }
    }

    fun showBiometricError(message: String) {
        _state.value = _state.value.copy(error = message)
    }

    fun resetUnlock() {
        _state.value = _state.value.copy(
            passcode = "",
            error = null,
            submitting = false,
            lockoutRemainingMs = appViewModel.remainingLockoutMs(),
        )
    }

    fun resetSetup() {
        _state.value = _state.value.copy(
            setupStep = 0,
            setupFirst = "",
            setupPasscode = "",
            setupError = null,
            submitting = false,
        )
    }

    // ------------------------------------------------------------ setup

    fun setupAppendDigit(digit: Char) {
        val s = _state.value
        if (s.setupPasscode.length >= 6) return
        val next = s.setupPasscode + digit
        _state.value = s.copy(setupPasscode = next, setupError = null)
        if (next.length == 6) {
            if (s.setupStep == 0) {
                _state.value = _state.value.copy(setupStep = 1, setupFirst = next, setupPasscode = "", setupError = null)
            } else {
                if (next == s.setupFirst) {
                    _state.value = _state.value.copy(setupPasscode = "", submitting = true)
                    appViewModel.completePasscodeSetup(next) { ok ->
                        if (!ok) {
                            _state.value = _state.value.copy(
                                submitting = false,
                                setupStep = 0,
                                setupFirst = "",
                                setupPasscode = "",
                                setupError = "Sperre konnte nicht eingerichtet werden.",
                            )
                        }
                    }
                } else {
                    _state.value = _state.value.copy(
                        setupStep = 0,
                        setupFirst = "",
                        setupPasscode = "",
                        setupError = "Passcodes stimmen nicht überein. Bitte erneut eingeben.",
                    )
                }
            }
        }
    }

    fun setupBackspace() {
        _state.value = _state.value.copy(setupPasscode = _state.value.setupPasscode.dropLast(1), setupError = null)
    }
}
