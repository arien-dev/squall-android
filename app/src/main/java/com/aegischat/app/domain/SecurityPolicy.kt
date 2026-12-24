package com.aegischat.app.domain

import com.aegischat.app.data.crypto.CryptoEngine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.SecureRandom

/** Salted KDF verifier for the panic (duress) password. Stored only in the pre-unlock store. */
@Serializable
data class PanicVerifier(
    @SerialName("salt_b64") val saltB64: String,
    @SerialName("hash_b64") val hashB64: String,
    val iterations: Int = SecurityPolicy.PANIC_ITERATIONS,
) {
    fun matches(candidate: String): Boolean {
        val actual = SecurityPolicy.verifierHash(candidate, CryptoEngine.unb64(saltB64), iterations)
        return CryptoEngine.constantTimeEquals(CryptoEngine.unb64(hashB64), actual)
    }
}

object SecurityPolicy {
    const val PANIC_ITERATIONS = 210_000
    const val MIN_PASSWORD_LENGTH = 6

    fun createPanicVerifier(password: String, random: SecureRandom = SecureRandom()): PanicVerifier {
        val salt = ByteArray(16).also(random::nextBytes)
        val hash = verifierHash(password, salt, PANIC_ITERATIONS)
        return PanicVerifier(CryptoEngine.b64(salt), CryptoEngine.b64(hash), PANIC_ITERATIONS)
    }

    fun verifierHash(password: String, salt: ByteArray, iterations: Int): ByteArray =
        CryptoEngine.pbkdf2Sha256(password.toByteArray(Charsets.UTF_8), salt, iterations, 32)
}

/** Dead-Man's switch durations (hours) and pure expiry check. */
enum class DeadManOption(val hours: Int, val label: String) {
    OFF(0, "Aus"),
    H24(24, "24 Stunden"),
    H48(48, "48 Stunden"),
    H7D(168, "7 Tage");

    companion object {
        fun fromHours(hours: Int): DeadManOption = entries.firstOrNull { it.hours == hours } ?: OFF
    }
}

object DeadManPolicy {
    const val MIN_WORK_INTERVAL_MS = 15 * 60 * 1000L
    const val ACTIVITY_THROTTLE_MS = 10_000L

    fun isExpired(option: DeadManOption, lastActivityMs: Long, nowMs: Long): Boolean {
        if (option == DeadManOption.OFF || lastActivityMs <= 0L) return false
        return nowMs - lastActivityMs > option.hours * 60L * 60L * 1000L
    }

    fun shouldUpdateActivity(lastActivityMs: Long, nowMs: Long): Boolean =
        nowMs - lastActivityMs >= ACTIVITY_THROTTLE_MS
}

/** Pure key-backup payload builder. Never contains a plaintext private JWK or `d`. */
object BackupExporter {
    private val json = Json { encodeDefaults = true; prettyPrint = true }

    @Serializable
    data class BackupFile(
        val app: String = "SQUALL",
        val version: Int = 3,
        val timestamp: String,
        val user: BackupUser,
        val publicKey: String,
        @SerialName("encrypted_private_key") val encryptedPrivateKey: String,
    )

    @Serializable
    data class BackupUser(
        val id: String,
        val username: String,
        @SerialName("main_number") val mainNumber: String,
    )

    fun build(
        userId: String,
        username: String,
        mainNumber: String,
        publicKey: String,
        encryptedPrivateKey: String,
        timestampIso: String = Timestamp.nowIso(),
    ): String {
        require(encryptedPrivateKey.isNotBlank()) { "Verschlüsselter privater Schlüssel fehlt." }
        require(!encryptedPrivateKey.contains("\"d\"")) { "Backup darf keinen Klartextschlüssel enthalten." }
        return json.encodeToString(
            BackupFile.serializer(),
            BackupFile(
                timestamp = timestampIso,
                user = BackupUser(userId, username, mainNumber),
                publicKey = publicKey,
                encryptedPrivateKey = encryptedPrivateKey,
            ),
        )
    }

    fun fileName(mainNumber: String): String = "squall-keys-backup-$mainNumber.json"
}

/** Canonical safety number SQUALL-SN-v2: 5200 SHA-256 rounds, 12 groups of 5 digits. */
object SecurityNumber {
    const val PREFIX = "SQUALL-SN-v2|"
    const val ROUNDS = 5200

    fun groups(localPublicKeyB64: String, peerPublicKeyB64: String): List<String> {
        val canonical = PREFIX + listOf(localPublicKeyB64, peerPublicKeyB64).sorted().joinToString("|")
        var bytes = sha256(canonical.toByteArray(Charsets.UTF_8))
        for (i in 0 until ROUNDS - 1) {
            val round = ByteArray(bytes.size + 4)
            System.arraycopy(bytes, 0, round, 0, bytes.size)
            round[bytes.size] = ((i ushr 24) and 0xff).toByte()
            round[bytes.size + 1] = ((i ushr 16) and 0xff).toByte()
            round[bytes.size + 2] = ((i ushr 8) and 0xff).toByte()
            round[bytes.size + 3] = (i and 0xff).toByte()
            bytes = sha256(round)
        }
        return (0 until 12).map { i ->
            val value = ((bytes[i * 2].toInt() and 0xFF) shl 8) or (bytes[i * 2 + 1].toInt() and 0xFF)
            (value % 100000).toString().padStart(5, '0')
        }
    }

    fun fingerprint(publicKeyB64: String): String {
        val digest = sha256(publicKeyB64.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }.take(16).uppercase()
        return hex.chunked(4).joinToString(" ")
    }

    private fun sha256(data: ByteArray): ByteArray =
        java.security.MessageDigest.getInstance("SHA-256").digest(data)
}

enum class KeyVerificationState { UNVERIFIED, VERIFIED, CHANGED, UNAVAILABLE }

@Serializable
data class VerifiedContact(
    @SerialName("pub_key") val pubKey: String,
    @SerialName("verified_at") val verifiedAt: Long,
)
