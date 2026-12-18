package com.aegischat.app.domain

/** Persistent lockout policy: after 5 failures lock for 30s, then double per further failure. */
object LockoutPolicy {
    const val FREE_ATTEMPTS = 5
    const val BASE_LOCKOUT_MS = 30_000L

    fun lockoutDurationMs(failedAttempts: Int): Long {
        if (failedAttempts < FREE_ATTEMPTS) return 0L
        val over = failedAttempts - FREE_ATTEMPTS
        var duration = BASE_LOCKOUT_MS
        repeat(over.coerceAtMost(10)) { duration *= 2 }
        return duration
    }

    fun remainingLockoutMs(failedAttempts: Int, lastFailureAt: Long, now: Long): Long {
        val duration = lockoutDurationMs(failedAttempts)
        if (duration == 0L) return 0L
        val elapsed = now - lastFailureAt
        return (duration - elapsed).coerceAtLeast(0L)
    }
}

sealed class LockState {
    data object Loading : LockState()
    data object LoggedOut : LockState()
    data object NeedsPasscodeSetup : LockState()
    data object Locked : LockState()
    data object Unlocked : LockState()
    data object NeedsBiometricOffer : LockState()
}

/** Pure state machine for the app lock, extracted for JVM unit tests. */
class LockStateMachine(private val hasSession: () -> Boolean, private val hasPasscode: () -> Boolean) {
    fun initial(): LockState = when {
        !hasSession() -> LockState.LoggedOut
        !hasPasscode() -> LockState.NeedsPasscodeSetup
        else -> LockState.Locked
    }

    fun onBackground(): LockState = if (hasSession() && hasPasscode()) LockState.Locked else initial()

    fun onUnlocked(): LockState = if (hasSession()) LockState.Unlocked else LockState.LoggedOut

    fun onLoggedOut(): LockState = LockState.LoggedOut

    fun onPasscodeSet(): LockState = LockState.Unlocked
}
