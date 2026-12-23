package com.aegischat.app.data.session

import com.aegischat.app.data.crypto.CryptoEngine
import kotlinx.serialization.Serializable

@Serializable
data class VaultRecord(
    val version: Int = 1,
    val verifierSaltB64: String,
    val verifierHashB64: String,
    val passSaltB64: String,
    val passIvB64: String,
    val passCtB64: String,
    val bioIvB64: String? = null,
    val bioCtB64: String? = null,
    val payloadIvB64: String,
    val payloadCtB64: String,
    // Third wrap: DEK additionally wrapped with a key derived from the account password.
    // The password itself is never stored.
    val acctSaltB64: String? = null,
    val acctIvB64: String? = null,
    val acctCtB64: String? = null,
)

/**
 * Pure JVM-testable vault cryptography:
 * DEK (32 random bytes) wraps the session payload; the DEK itself is wrapped twice:
 * with a passcode-derived key (PBKDF2-HMAC-SHA256, 210k iterations) and optionally with
 * a non-exportable Android Keystore key (handled in BiometricKeyStore/SessionVault).
 */
object VaultCrypto {
    const val PASSCODE_ITERATIONS = 210_000
    const val PASSCODE_LENGTH = 6

    data class CreatedVault(val record: VaultRecord, val dek: ByteArray)

    fun isValidPasscode(passcode: String): Boolean =
        passcode.length == PASSCODE_LENGTH && passcode.all { it.isDigit() }

    fun create(
        payload: String,
        passcode: String,
        dek: ByteArray = CryptoEngine.randomBytes(32),
        accountPassword: String? = null,
    ): CreatedVault {
        require(isValidPasscode(passcode)) { "Passcode muss aus 6 Ziffern bestehen" }
        val verifierSalt = CryptoEngine.randomBytes(16)
        val verifierHash = CryptoEngine.pbkdf2Sha256(
            passcode.toByteArray(Charsets.UTF_8), verifierSalt, PASSCODE_ITERATIONS, 32,
        )
        val passSalt = CryptoEngine.randomBytes(16)
        val passKey = CryptoEngine.derivePasscodeKey(passcode, passSalt)
        val passWrap = CryptoEngine.wrapKey(dek, passKey)
        val payloadData = CryptoEngine.encryptVaultData(payload.toByteArray(Charsets.UTF_8), dek)
        var record = VaultRecord(
            verifierSaltB64 = CryptoEngine.b64(verifierSalt),
            verifierHashB64 = CryptoEngine.b64(verifierHash),
            passSaltB64 = CryptoEngine.b64(passSalt),
            passIvB64 = passWrap.ivB64,
            passCtB64 = passWrap.ciphertextB64,
            payloadIvB64 = payloadData.ivB64,
            payloadCtB64 = payloadData.ciphertextB64,
        )
        if (!accountPassword.isNullOrEmpty()) {
            record = withAccountWrap(record, dek, accountPassword)
        }
        return CreatedVault(record, dek)
    }

    fun hasAccountWrap(record: VaultRecord): Boolean =
        !record.acctSaltB64.isNullOrBlank() && !record.acctIvB64.isNullOrBlank() && !record.acctCtB64.isNullOrBlank()

    fun withAccountWrap(record: VaultRecord, dek: ByteArray, accountPassword: String): VaultRecord {
        val salt = CryptoEngine.randomBytes(16)
        val key = CryptoEngine.derivePasscodeKey(accountPassword, salt)
        val wrap = CryptoEngine.wrapKey(dek, key)
        return record.copy(
            acctSaltB64 = CryptoEngine.b64(salt),
            acctIvB64 = wrap.ivB64,
            acctCtB64 = wrap.ciphertextB64,
        )
    }

    /** Returns the DEK if the account password matches wrap 3, otherwise null. */
    fun unwrapWithAccountPassword(record: VaultRecord, accountPassword: String): ByteArray? {
        if (!hasAccountWrap(record)) return null
        return try {
            val salt = CryptoEngine.unb64(record.acctSaltB64!!)
            val key = CryptoEngine.derivePasscodeKey(accountPassword, salt)
            CryptoEngine.unwrapKey(
                CryptoEngine.VaultCipherData(record.acctIvB64!!, record.acctCtB64!!),
                key,
            )
        } catch (e: Exception) {
            null
        }
    }

    /** Returns the DEK if the passcode is correct, otherwise null. Constant-time verifier comparison. */
    fun unwrapWithPasscode(record: VaultRecord, passcode: String): ByteArray? {
        val salt = CryptoEngine.unb64(record.verifierSaltB64)
        val expected = CryptoEngine.unb64(record.verifierHashB64)
        val actual = CryptoEngine.pbkdf2Sha256(passcode.toByteArray(Charsets.UTF_8), salt, PASSCODE_ITERATIONS, 32)
        if (!CryptoEngine.constantTimeEquals(expected, actual)) return null
        return try {
            val passSalt = CryptoEngine.unb64(record.passSaltB64)
            val passKey = CryptoEngine.derivePasscodeKey(passcode, passSalt)
            CryptoEngine.unwrapKey(CryptoEngine.VaultCipherData(record.passIvB64, record.passCtB64), passKey)
        } catch (e: Exception) {
            null
        }
    }

    fun decryptPayload(record: VaultRecord, dek: ByteArray): String {
        val plain = CryptoEngine.decryptVaultData(
            CryptoEngine.VaultCipherData(record.payloadIvB64, record.payloadCtB64), dek,
        )
        return String(plain, Charsets.UTF_8)
    }

    fun encryptPayload(payload: String, dek: ByteArray): CryptoEngine.VaultCipherData =
        CryptoEngine.encryptVaultData(payload.toByteArray(Charsets.UTF_8), dek)

    /** Re-wraps the already unwrapped DEK with a new passcode. */
    fun rewrapPasscode(record: VaultRecord, dek: ByteArray, newPasscode: String): VaultRecord {
        require(isValidPasscode(newPasscode))
        val verifierSalt = CryptoEngine.randomBytes(16)
        val verifierHash = CryptoEngine.pbkdf2Sha256(
            newPasscode.toByteArray(Charsets.UTF_8), verifierSalt, PASSCODE_ITERATIONS, 32,
        )
        val passSalt = CryptoEngine.randomBytes(16)
        val passKey = CryptoEngine.derivePasscodeKey(newPasscode, passSalt)
        val passWrap = CryptoEngine.wrapKey(dek, passKey)
        return record.copy(
            verifierSaltB64 = CryptoEngine.b64(verifierSalt),
            verifierHashB64 = CryptoEngine.b64(verifierHash),
            passSaltB64 = CryptoEngine.b64(passSalt),
            passIvB64 = passWrap.ivB64,
            passCtB64 = passWrap.ciphertextB64,
        )
    }

    fun withPayload(record: VaultRecord, dek: ByteArray, payload: String): VaultRecord {
        val data = encryptPayload(payload, dek)
        return record.copy(payloadIvB64 = data.ivB64, payloadCtB64 = data.ciphertextB64)
    }

    fun withBiometricWrap(record: VaultRecord, ivB64: String, ctB64: String): VaultRecord =
        record.copy(bioIvB64 = ivB64, bioCtB64 = ctB64)

    fun withoutBiometricWrap(record: VaultRecord): VaultRecord =
        record.copy(bioIvB64 = null, bioCtB64 = null)

    fun hasBiometricWrap(record: VaultRecord): Boolean =
        !record.bioIvB64.isNullOrBlank() && !record.bioCtB64.isNullOrBlank()
}
