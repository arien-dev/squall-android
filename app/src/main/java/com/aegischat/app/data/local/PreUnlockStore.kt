package com.aegischat.app.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.aegischat.app.domain.PanicVerifier
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class PreUnlockData(
    val hasVault: Boolean = false,
    val panicVerifier: PanicVerifier? = null,
    val deadManHours: Int = 0,
    val lastActivityMs: Long = 0L,
    val fcmToken: String? = null,
    val wipeNotice: String? = null,
)

/**
 * Small store readable before the vault is unlocked (lock screen, WorkManager).
 * It never holds E2EE keys, access tokens, contacts or messages.
 * Protected with AES-GCM using a non-biometric Android Keystore key.
 */
class PreUnlockStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("squall_preunlock", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
    private val alias = "squall_preunlock_key"

    @Volatile private var cache: PreUnlockData? = null

    fun load(): PreUnlockData {
        cache?.let { return it }
        val data = try {
            val blob = prefs.getString(KEY_BLOB, null) ?: return PreUnlockData()
            val raw = decrypt(blob)
            json.decodeFromString(PreUnlockData.serializer(), raw)
        } catch (e: Exception) {
            // If the keystore key was invalidated/unavailable, fall back to an empty store.
            PreUnlockData()
        }
        cache = data
        return data
    }

    fun save(data: PreUnlockData) {
        cache = data
        try {
            val raw = json.encodeToString(PreUnlockData.serializer(), data)
            prefs.edit().putString(KEY_BLOB, encrypt(raw)).commit()
        } catch (e: Exception) {
            // best effort; never crash the lock screen
        }
    }

    fun update(transform: (PreUnlockData) -> PreUnlockData): PreUnlockData {
        val updated = transform(load())
        save(updated)
        return updated
    }

    fun clear() {
        cache = PreUnlockData()
        prefs.edit().remove(KEY_BLOB).commit()
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun decrypt(blob: String): String {
        val parts = blob.split(":")
        if (parts.size != 2) throw IllegalArgumentException("invalid blob")
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ct = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    companion object {
        private const val KEY_BLOB = "blob"
    }
}
