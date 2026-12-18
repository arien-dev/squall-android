package com.aegischat.app.domain

enum class RetentionMode(val wire: String) {
    FOREVER("forever"),
    VIEW_ONCE("view_once"),
    DURATION("duration");

    companion object {
        fun fromWire(value: String?): RetentionMode =
            entries.firstOrNull { it.wire == value } ?: FOREVER
    }
}

object Retention {
    val allowedDurations: List<Long> = listOf(3600L, 86_400L, 604_800L, 2_592_000L)

    fun isValidDuration(seconds: Long): Boolean = seconds in allowedDurations

    fun expiresAt(createdAtMillis: Long, mode: RetentionMode, retentionSeconds: Long?): Long? {
        if (mode != RetentionMode.DURATION) return null
        val seconds = retentionSeconds ?: return null
        if (seconds <= 0) return null
        return createdAtMillis + seconds * 1000
    }

    fun isExpired(expiresAtMillis: Long?, nowMillis: Long): Boolean =
        expiresAtMillis != null && expiresAtMillis <= nowMillis

    fun isMessageExpired(message: MessageDto, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val explicit = message.expiresAtMillis
        if (explicit != null) return explicit <= nowMillis
        return false
    }

    fun durationLabel(seconds: Long): String = when (seconds) {
        3600L -> "1 Stunde"
        86_400L -> "24 Stunden"
        604_800L -> "7 Tage"
        2_592_000L -> "30 Tage"
        else -> "$seconds s"
    }

    fun modeLabel(mode: RetentionMode, seconds: Long?): String = when (mode) {
        RetentionMode.FOREVER -> "Dauerhaft"
        RetentionMode.VIEW_ONCE -> "Einmal ansehen"
        RetentionMode.DURATION -> seconds?.let { durationLabel(it) } ?: "Dauer"
    }
}
