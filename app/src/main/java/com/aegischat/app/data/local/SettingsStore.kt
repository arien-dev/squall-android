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

    private val _watermarkEnabled = MutableStateFlow(prefs.getBoolean(KEY_WATERMARK, false))
    val watermarkEnabled: StateFlow<Boolean> = _watermarkEnabled

    private val _notificationPreview = MutableStateFlow(prefs.getBoolean(KEY_NOTIF_PREVIEW, false))
    val notificationPreview: StateFlow<Boolean> = _notificationPreview

    private val _stealthMode = MutableStateFlow(prefs.getString(KEY_STEALTH, "off") ?: "off")
    val stealthMode: StateFlow<String> = _stealthMode

    private val _onboardedV1 = MutableStateFlow(prefs.getBoolean(KEY_ONBOARDED, false))
    val onboardedV1: StateFlow<Boolean> = _onboardedV1

    private val _chatTheme = MutableStateFlow(prefs.getString(KEY_CHAT_THEME, "default") ?: "default")
    val chatTheme: StateFlow<String> = _chatTheme

    private val _chatFontSize = MutableStateFlow(prefs.getFloat(KEY_CHAT_FONT, 14.5f))
    val chatFontSize: StateFlow<Float> = _chatFontSize

    private val _bubbleWidthPercent = MutableStateFlow(prefs.getInt(KEY_BUBBLE_WIDTH, 65))
    val bubbleWidthPercent: StateFlow<Int> = _bubbleWidthPercent

    private val _bubbleColor = MutableStateFlow(prefs.getString(KEY_BUBBLE_COLOR, null))
    val bubbleColor: StateFlow<String?> = _bubbleColor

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

    /** null = unknown, true/false = last response from POST /api/push/fcm. */
    var pushServerConfigured: Boolean?
        get() = when (prefs.getInt(KEY_PUSH_CONFIGURED, -1)) {
            0 -> false
            1 -> true
            else -> null
        }
        set(value) = prefs.edit().putInt(KEY_PUSH_CONFIGURED, if (value == null) -1 else if (value) 1 else 0).apply()

    var pushPromptShown: Boolean
        get() = prefs.getBoolean(KEY_PUSH_PROMPT, false)
        set(value) = prefs.edit().putBoolean(KEY_PUSH_PROMPT, value).apply()

    var notificationTapPending: String?
        get() = prefs.getString(KEY_TAP_PENDING, null)
        set(value) = prefs.edit().putString(KEY_TAP_PENDING, value).apply()

    /** One-shot notice shown on the login screen after a local wipe (panic/dead-man). */
    var globalNotice: String?
        get() = prefs.getString(KEY_GLOBAL_NOTICE, null)
        set(value) = prefs.edit().putString(KEY_GLOBAL_NOTICE, value).apply()

    fun setTheme(value: String) { prefs.edit().putString(KEY_THEME, value).apply(); _theme.value = value }
    fun setPushEnabled(value: Boolean) { prefs.edit().putBoolean(KEY_PUSH, value).apply(); _pushEnabled.value = value }
    fun setBiometricEnabled(value: Boolean) { prefs.edit().putBoolean(KEY_BIOMETRIC, value).apply(); _biometricEnabled.value = value }
    fun setPaddingEnabled(value: Boolean) { prefs.edit().putBoolean(KEY_PADDING, value).apply(); _paddingEnabled.value = value }
    fun setReadReceipts(value: Boolean) { prefs.edit().putBoolean(KEY_READ_RECEIPTS, value).apply(); _readReceipts.value = value }
    fun setLastSenderNumber(value: String?) { prefs.edit().putString(KEY_SENDER, value).apply(); _lastSenderNumber.value = value }
    fun setWatermarkEnabled(value: Boolean) { prefs.edit().putBoolean(KEY_WATERMARK, value).apply(); _watermarkEnabled.value = value }
    fun setNotificationPreview(value: Boolean) { prefs.edit().putBoolean(KEY_NOTIF_PREVIEW, value).apply(); _notificationPreview.value = value }
    fun setStealthMode(value: String) { prefs.edit().putString(KEY_STEALTH, value).apply(); _stealthMode.value = value }
    fun setOnboardedV1(value: Boolean) { prefs.edit().putBoolean(KEY_ONBOARDED, value).apply(); _onboardedV1.value = value }
    fun setChatTheme(value: String) { prefs.edit().putString(KEY_CHAT_THEME, value).apply(); _chatTheme.value = value }
    fun setChatFontSize(value: Float) { prefs.edit().putFloat(KEY_CHAT_FONT, value).apply(); _chatFontSize.value = value }
    fun setBubbleWidthPercent(value: Int) { prefs.edit().putInt(KEY_BUBBLE_WIDTH, value).apply(); _bubbleWidthPercent.value = value }
    fun setBubbleColor(value: String?) { prefs.edit().putString(KEY_BUBBLE_COLOR, value).apply(); _bubbleColor.value = value }

    fun clearSessionScoped() {
        prefs.edit()
            .remove(KEY_FAILED)
            .remove(KEY_LAST_FAILURE)
            .remove(KEY_LAST_PENDING)
            .remove(KEY_PUSH_PROMPT)
            .remove(KEY_TAP_PENDING)
            .remove(KEY_FCM)
            .remove(KEY_PUSH_CONFIGURED)
            .remove(KEY_SENDER)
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
        private const val KEY_PUSH_CONFIGURED = "push_server_configured"
        private const val KEY_PUSH_PROMPT = "push_prompt_shown"
        private const val KEY_TAP_PENDING = "notification_tap_pending"
        private const val KEY_SENDER = "last_sender_number"
        private const val KEY_WATERMARK = "watermark_enabled"
        private const val KEY_NOTIF_PREVIEW = "notification_preview"
        private const val KEY_STEALTH = "stealth_mode"
        private const val KEY_ONBOARDED = "onboarded_v1"
        private const val KEY_GLOBAL_NOTICE = "global_notice"
        private const val KEY_CHAT_THEME = "chat_theme"
        private const val KEY_CHAT_FONT = "chat_font_size"
        private const val KEY_BUBBLE_WIDTH = "bubble_width_percent"
        private const val KEY_BUBBLE_COLOR = "bubble_color"
    }
}
