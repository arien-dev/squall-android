package com.aegischat.app.data.local

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("squall_settings", Context.MODE_PRIVATE)

    private val _theme = MutableStateFlow(prefs.getString(KEY_THEME, "system") ?: "system")
    val theme: StateFlow<String> = _theme

    private val _pushEnabled = MutableStateFlow(prefs.getBoolean(KEY_PUSH, true))
    val pushEnabled: StateFlow<Boolean> = _pushEnabled

    private val _biometricEnabled = MutableStateFlow(prefs.getBoolean(KEY_BIOMETRIC, false))
    val biometricEnabled: StateFlow<Boolean> = _biometricEnabled

    private val _paddingEnabled = MutableStateFlow(prefs.getBoolean(KEY_PADDING, false))
    val paddingEnabled: StateFlow<Boolean> = _paddingEnabled

    private val _readReceipts = MutableStateFlow(prefs.getBoolean(KEY_READ_RECEIPTS, true))
    val readReceipts: StateFlow<Boolean> = _readReceipts

    private val _lastSenderNumber = MutableStateFlow(prefs.getString(KEY_SENDER, null))
    val lastSenderNumber: StateFlow<String?> = _lastSenderNumber

    var savedIdentifier: String?
        get() = prefs.getString(KEY_IDENTIFIER, null)
        set(value) = prefs.edit().putString(KEY_IDENTIFIER, value).apply()

    var displayName: String?
        get() = prefs.getString(KEY_DISPLAY_NAME, null)
        set(value) = prefs.edit().putString(KEY_DISPLAY_NAME, value).apply()

    var failedAttempts: Int
        get() = prefs.getInt(KEY_FAILED, 0)
        set(value) = prefs.edit().putInt(KEY_FAILED, value).apply()

    var lastFailureAt: Long
        get() = prefs.getLong(KEY_LAST_FAILURE, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_FAILURE, value).apply()

    var lastPendingSyncIso: String
        get() = prefs.getString(KEY_LAST_PENDING, "1970-01-01T00:00:00Z") ?: "1970-01-01T00:00:00Z"
        set(value) = prefs.edit().putString(KEY_LAST_PENDING, value).apply()

    var fcmToken: String?
        get() = prefs.getString(KEY_FCM, null)
        set(value) = prefs.edit().putString(KEY_FCM, value).apply()

    var pushPromptShown: Boolean
        get() = prefs.getBoolean(KEY_PUSH_PROMPT, false)
        set(value) = prefs.edit().putBoolean(KEY_PUSH_PROMPT, value).apply()

    var notificationTapPending: String?
        get() = prefs.getString(KEY_TAP_PENDING, null)
        set(value) = prefs.edit().putString(KEY_TAP_PENDING, value).apply()

    fun setTheme(value: String) {
        prefs.edit().putString(KEY_THEME, value).apply()
        _theme.value = value
    }

    fun setPushEnabled(value: Boolean) {
        prefs.edit().putBoolean(KEY_PUSH, value).apply()
        _pushEnabled.value = value
    }

    fun setBiometricEnabled(value: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC, value).apply()
        _biometricEnabled.value = value
    }

    fun setPaddingEnabled(value: Boolean) {
        prefs.edit().putBoolean(KEY_PADDING, value).apply()
        _paddingEnabled.value = value
    }

    fun setReadReceipts(value: Boolean) {
        prefs.edit().putBoolean(KEY_READ_RECEIPTS, value).apply()
        _readReceipts.value = value
    }

    fun setLastSenderNumber(value: String?) {
        prefs.edit().putString(KEY_SENDER, value).apply()
        _lastSenderNumber.value = value
    }

    fun clearSessionScoped() {
        prefs.edit()
            .remove(KEY_FAILED)
            .remove(KEY_LAST_FAILURE)
            .remove(KEY_LAST_PENDING)
            .remove(KEY_PUSH_PROMPT)
            .remove(KEY_TAP_PENDING)
            .apply()
        failedAttempts = 0
        lastFailureAt = 0L
    }

    companion object {
        private const val KEY_THEME = "theme"
        private const val KEY_PUSH = "push_enabled"
        private const val KEY_BIOMETRIC = "biometric_enabled"
        private const val KEY_PADDING = "padding_enabled"
        private const val KEY_READ_RECEIPTS = "read_receipts"
        private const val KEY_IDENTIFIER = "saved_identifier"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_FAILED = "failed_attempts"
        private const val KEY_LAST_FAILURE = "last_failure_at"
        private const val KEY_LAST_PENDING = "last_pending_iso"
        private const val KEY_FCM = "fcm_token"
        private const val KEY_PUSH_PROMPT = "push_prompt_shown"
        private const val KEY_TAP_PENDING = "notification_tap_pending"
        private const val KEY_SENDER = "last_sender_number"
    }
}
