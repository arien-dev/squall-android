package com.aegischat.app.data.session

import com.aegischat.app.domain.Profile
import com.aegischat.app.domain.User
import kotlinx.serialization.Serializable

@Serializable
data class SessionData(
    val accessToken: String,
    val user: User,
    val profile: Profile,
    val privateJwkJson: String,
    val publicKey: String,
    val theme: String = "system",
    val pushEnabled: Boolean = true,
    val readReceiptsEnabled: Boolean = true,
    val paddingEnabled: Boolean = false,
    val lastSenderNumber: String? = null,
    val verifiedContacts: Map<String, com.aegischat.app.domain.VerifiedContact> = emptyMap(),
    val issuedAtMs: Long = 0L,
    val expiresAtMs: Long = 0L,
    // Transient only: used to create the third (account-password) DEK wrap. Never serialized to disk.
    @kotlinx.serialization.Transient val accountPassword: String? = null,
) {
    val mainNumber: String get() = user.mainNumber.ifBlank { profile.mainNumber ?: "" }
    val username: String get() = user.username.ifBlank { profile.username ?: "" }
    val displayName: String
        get() = profile.displayName?.takeIf { it.isNotBlank() } ?: username.ifBlank { mainNumber }

    /** Access tokens are valid for at most 24 hours. */
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs > 0L && nowMs >= expiresAtMs

    companion object {
        const val TOKEN_TTL_MS = 24L * 60L * 60L * 1000L
    }
}
