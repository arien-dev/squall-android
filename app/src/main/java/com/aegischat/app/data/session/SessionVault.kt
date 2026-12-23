package com.aegischat.app.data.session

import android.content.Context
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import com.aegischat.app.data.crypto.CryptoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

sealed class UnlockResult {
    data class Success(val session: SessionData) : UnlockResult()
    data class WrongPasscode(val remainingLockoutMs: Long = 0) : UnlockResult()
    data class BiometricUnavailable(val reason: String) : UnlockResult()
    data object NoVault : UnlockResult()
    data class Error(val message: String) : UnlockResult()
}

/**
 * Persistent encrypted session vault. Holds access token, user, profile, private JWK and settings.
 * The DEK is wrapped with the passcode (PBKDF2) and optionally with a Keystore biometric key.
 */
class SessionVault(context: Context, private val keyStore: BiometricKeyStore = BiometricKeyStore()) {
    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "session_vault.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    @Volatile private var dek: ByteArray? = null
    @Volatile private var record: VaultRecord? = null
    @Volatile private var currentSession: SessionData? = null

    fun exists(): Boolean = file.exists()

    fun hasBiometricWrap(): Boolean = readRecord()?.let { VaultCrypto.hasBiometricWrap(it) } ?: false

    fun hasAccountWrap(): Boolean = readRecord()?.let { VaultCrypto.hasAccountWrap(it) } ?: false

    suspend fun createVault(passcode: String, session: SessionData, accountPassword: String? = null): Boolean = withContext(Dispatchers.IO) {
        try {
            val payload = json.encodeToString(SessionData.serializer(), session)
            val created = VaultCrypto.create(payload, passcode, accountPassword = accountPassword)
            writeRecord(created.record)
            dek = created.dek
            record = created.record
            currentSession = session
            true
        } catch (e: Exception) {
            false
        }
    }

    suspend fun unlockWithPasscode(passcode: String): UnlockResult = withContext(Dispatchers.IO) {
        val rec = readRecord() ?: return@withContext UnlockResult.NoVault
        val unwrapped = VaultCrypto.unwrapWithPasscode(rec, passcode)
        if (unwrapped == null) {
            return@withContext UnlockResult.WrongPasscode()
        }
        try {
            val payload = VaultCrypto.decryptPayload(rec, unwrapped)
            val session = json.decodeFromString(SessionData.serializer(), payload)
            dek = unwrapped
            record = rec
            currentSession = session
            UnlockResult.Success(session)
        } catch (e: Exception) {
            UnlockResult.Error("Sitzung konnte nicht geladen werden.")
        }
    }

    /** Unlocks the vault with the account password wrap (third DEK wrap). */
    suspend fun unlockWithAccountPassword(password: String): UnlockResult = withContext(Dispatchers.IO) {
        val rec = readRecord() ?: return@withContext UnlockResult.NoVault
        val unwrapped = VaultCrypto.unwrapWithAccountPassword(rec, password)
            ?: return@withContext UnlockResult.WrongPasscode()
        try {
            val payload = VaultCrypto.decryptPayload(rec, unwrapped)
            val session = json.decodeFromString(SessionData.serializer(), payload)
            dek = unwrapped
            record = rec
            currentSession = session
            UnlockResult.Success(session)
        } catch (e: Exception) {
            UnlockResult.Error("Sitzung konnte nicht geladen werden.")
        }
    }

    /** Adds wrap 3 to an existing vault once the account password is known (e.g. password login). */
    suspend fun ensureAccountWrap(password: String): Boolean = withContext(Dispatchers.IO) {
        val rec = readRecord() ?: return@withContext false
        if (VaultCrypto.hasAccountWrap(rec)) return@withContext true
        val key = dek ?: return@withContext false
        if (password.isBlank()) return@withContext false
        val updated = VaultCrypto.withAccountWrap(rec, key, password)
        writeRecord(updated)
        record = updated
        true
    }

    suspend fun changePasscode(oldPasscode: String, newPasscode: String): Boolean = withContext(Dispatchers.IO) {
        val rec = readRecord() ?: return@withContext false
        val unwrapped = VaultCrypto.unwrapWithPasscode(rec, oldPasscode) ?: return@withContext false
        if (!VaultCrypto.isValidPasscode(newPasscode)) return@withContext false
        val updated = VaultCrypto.rewrapPasscode(rec, unwrapped, newPasscode)
        writeRecord(updated)
        record = updated
        dek = unwrapped
        true
    }

    suspend fun updateSession(session: SessionData): Boolean = withContext(Dispatchers.IO) {
        val rec = record ?: readRecord()
        val key = dek ?: return@withContext false
        if (rec == null) return@withContext false
        try {
            val payload = json.encodeToString(SessionData.serializer(), session)
            val updated = VaultCrypto.withPayload(rec, key, payload)
            writeRecord(updated)
            record = updated
            currentSession = session
            true
        } catch (e: Exception) {
            false
        }
    }

    fun current(): SessionData? = currentSession

    fun getDek(): ByteArray? = dek?.copyOf()

    /** Stores the biometric-wrapped DEK. The ciphertext must have been produced with [Cipher] from encryptionCipher(). */
    suspend fun saveBiometricWrap(iv: ByteArray, ciphertext: ByteArray): Boolean = withContext(Dispatchers.IO) {
        val rec = record ?: readRecord() ?: return@withContext false
        val updated = VaultCrypto.withBiometricWrap(
            rec,
            CryptoEngine.b64(iv),
            CryptoEngine.b64(ciphertext),
        )
        writeRecord(updated)
        record = updated
        true
    }

    suspend fun disableBiometric() = withContext(Dispatchers.IO) {
        val rec = record ?: readRecord()
        if (rec != null) {
            val updated = VaultCrypto.withoutBiometricWrap(rec)
            writeRecord(updated)
            record = updated
        }
        keyStore.deleteKey()
    }

    /** Clears an invalidated biometric wrap (fingerprint change) while keeping passcode fallback. */
    suspend fun clearBiometricWrapOnly() = withContext(Dispatchers.IO) {
        val rec = record ?: readRecord()
        if (rec != null) {
            val updated = VaultCrypto.withoutBiometricWrap(rec)
            writeRecord(updated)
            record = updated
        }
    }

    fun createBiometricEncryptionCipher(): Cipher? {
        return try {
            keyStore.encryptionCipher()
        } catch (e: Exception) {
            null
        }
    }

    fun createBiometricDecryptionCipher(): Cipher? {
        val rec = readRecord() ?: return null
        val iv = rec.bioIvB64 ?: return null
        return try {
            keyStore.decryptionCipher(CryptoEngine.unb64(iv))
        } catch (e: Exception) {
            null
        }
    }

    /** Must be called after BiometricPrompt authenticated the decrypt cipher. */
    suspend fun unlockWithBiometricCipher(cipher: Cipher): UnlockResult = withContext(Dispatchers.IO) {
        val rec = readRecord() ?: return@withContext UnlockResult.NoVault
        val ct = rec.bioCtB64 ?: return@withContext UnlockResult.BiometricUnavailable("Biometrie ist nicht eingerichtet.")
        try {
            val wrapped = cipher.doFinal(CryptoEngine.unb64(ct))
            val payload = VaultCrypto.decryptPayload(rec, wrapped)
            val session = json.decodeFromString(SessionData.serializer(), payload)
            dek = wrapped
            record = rec
            currentSession = session
            UnlockResult.Success(session)
        } catch (e: Exception) {
            UnlockResult.BiometricUnavailable("Biometrie konnte nicht entsperrt werden.")
        }
    }

    fun onLocked() {
        currentSession = null
        // Keep DEK only while unlocked; drop it from memory when locked.
        dek?.fill(0)
        dek = null
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        currentSession = null
        dek?.fill(0)
        dek = null
        record = null
        keyStore.deleteKey()
        if (file.exists()) file.delete()
        Unit
    }

    fun readRecord(): VaultRecord? {
        if (!file.exists()) return null
        return try {
            json.decodeFromString(VaultRecord.serializer(), file.readText())
        } catch (e: Exception) {
            null
        }
    }

    private fun writeRecord(rec: VaultRecord) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(VaultRecord.serializer(), rec))
    }
}
