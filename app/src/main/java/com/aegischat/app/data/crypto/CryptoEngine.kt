package com.aegischat.app.data.crypto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Byte-compatible E2EE implementation matching the WebCrypto based SQUALL web app.
 *
 * - Curve: ECDH P-256
 * - Public key: Base64(JSON.stringify(jwk)) with standard Base64 (with padding)
 * - JWK: {"kty":"EC","crv":"P-256","x":...,"y":...,"d":...}; x/y/d base64url without padding
 * - encrypted_private_key: {"encryptedJwkB64","saltB64","ivB64"} (standard Base64 with padding)
 *   PBKDF2-HMAC-SHA256(password UTF-8, 16 byte salt, 100000 iterations, 256 bit)
 *   AES-256-GCM, 12 byte IV, no AAD, plaintext = private JWK JSON
 * - Shared chat key: raw 32-byte ECDH output used directly as AES-256-GCM key
 * - Message: {"ivB64","ciphertextB64"} standard Base64 with padding
 */
object CryptoEngine {
    private const val PBKDF2_PRIVATE_KEY_ITERATIONS = 100_000
    private const val PBKDF2_PASSPHRASE_ITERATIONS = 210_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val SHARED_KEY_BYTES = 32

    @Serializable
    data class Jwk(
        val kty: String = "EC",
        val crv: String = "P-256",
        val x: String,
        val y: String,
        val d: String? = null,
    )

    data class KeyPairData(
        val publicKeyB64: String,
        val privateJwkJson: String,
        val publicJwkJson: String,
    )

    @Serializable
    data class EncryptedPrivateKey(
        val encryptedJwkB64: String,
        val saltB64: String,
        val ivB64: String,
    )

    @Serializable
    data class EncryptedPayload(
        val ivB64: String,
        val ciphertextB64: String,
    )

    class CryptoException(message: String, cause: Throwable? = null) : Exception(message, cause)

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    private val secureRandom = SecureRandom()

    // ---------------------------------------------------------------- keys

    fun generateKeyPair(): KeyPairData {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        val pair = generator.generateKeyPair()
        val pub = pair.public as java.security.interfaces.ECPublicKey
        val priv = pair.private as java.security.interfaces.ECPrivateKey
        val x = b64Url(pub.w.affineX.toFixed32())
        val y = b64Url(pub.w.affineY.toFixed32())
        val d = b64Url(priv.s.toFixed32())
        val publicJwk = Jwk(x = x, y = y, d = null)
        val privateJwk = Jwk(x = x, y = y, d = d)
        // Use an explicit ordered JSON so key order matches kty,crv,x,y(,d)
        val publicJson = json.encodeToString(Jwk.serializer(), publicJwk)
        val privateJson = json.encodeToString(Jwk.serializer(), privateJwk)
        val publicKeyB64 = b64(publicJson.toByteArray(Charsets.UTF_8))
        return KeyPairData(publicKeyB64, privateJson, publicJson)
    }

    fun generateMainNumber(random: SecureRandom = secureRandom): String {
        val sb = StringBuilder(8)
        sb.append(random.nextInt(9) + 1)
        repeat(7) { sb.append(random.nextInt(10)) }
        return sb.toString()
    }

    /** Encrypts the private JWK JSON with a password-derived key. */
    fun encryptPrivateKey(privateJwkJson: String, password: String): String {
        val salt = ByteArray(SALT_BYTES).also(secureRandom::nextBytes)
        val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        val key = pbkdf2Sha256(password.toByteArray(Charsets.UTF_8), salt, PBKDF2_PRIVATE_KEY_ITERATIONS, 32)
        val encrypted = aesGcmEncrypt(privateJwkJson.toByteArray(Charsets.UTF_8), key, iv)
        val out = EncryptedPrivateKey(b64(encrypted), b64(salt), b64(iv))
        return json.encodeToString(EncryptedPrivateKey.serializer(), out)
    }

    /** Decrypts encrypted_private_key. Returns private JWK JSON or null on wrong password/corrupt data. */
    fun decryptPrivateKey(encryptedPrivateKeyJson: String, password: String): String? {
        return try {
            val parsed = json.decodeFromString(EncryptedPrivateKey.serializer(), encryptedPrivateKeyJson)
            val salt = unb64(parsed.saltB64)
            val iv = unb64(parsed.ivB64)
            val encrypted = unb64(parsed.encryptedJwkB64)
            val key = pbkdf2Sha256(password.toByteArray(Charsets.UTF_8), salt, PBKDF2_PRIVATE_KEY_ITERATIONS, 32)
            val plain = aesGcmDecrypt(encrypted, key, iv)
            String(plain, Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    /** Parses public_key (Base64(JSON) or raw JSON) into a public key. */
    fun parsePublicKey(publicKey: String): PublicKey {
        val raw = publicKey.trim()
        val jwkJson = if (raw.startsWith("{")) raw else String(unb64(raw), Charsets.UTF_8)
        val jwk = json.decodeFromString(Jwk.serializer(), jwkJson)
        val x = BigInteger(1, unb64Url(jwk.x))
        val y = BigInteger(1, unb64Url(jwk.y))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), ecParams()))
    }

    fun parsePrivateKey(privateJwkJson: String): PrivateKey {
        val jwk = json.decodeFromString(Jwk.serializer(), privateJwkJson)
        val d = jwk.d ?: throw CryptoException("Privater Schlüssel enthält kein d")
        val s = BigInteger(1, unb64Url(d))
        return KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(s, ecParams()))
    }

    /** Generic key parser for either public or private JWK encoded/plain. */
    private fun ecParams(): ECParameterSpec {
        val params = java.security.AlgorithmParameters.getInstance("EC")
        params.init(ECGenParameterSpec("secp256r1"))
        return params.getParameterSpec(ECParameterSpec::class.java)
    }

    /** Parses a public JWK into x/y components (used by tests and key validation). */
    fun publicKeyCoordinates(publicKeyB64: String): Pair<String, String> {
        val raw = publicKeyB64.trim()
        val jwkJson = if (raw.startsWith("{")) raw else String(unb64(raw), Charsets.UTF_8)
        val jwk = json.decodeFromString(Jwk.serializer(), jwkJson)
        return jwk.x to jwk.y
    }

    /** ECDH with the own private JWK and the peer's public_key; raw 32-byte AES key. */
    fun deriveSharedKey(privateJwkJson: String, peerPublicKey: String): ByteArray {
        val privateKey = parsePrivateKey(privateJwkJson)
        val publicKey = parsePublicKey(peerPublicKey)
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(publicKey, true)
        val secret = agreement.generateSecret()
        return normalizeSharedSecret(secret)
    }

    private fun normalizeSharedSecret(secret: ByteArray): ByteArray {
        // P-256 shared secret is 32 bytes; pad/trim defensively (leading zeros can be stripped by some providers).
        if (secret.size == SHARED_KEY_BYTES) return secret
        if (secret.size > SHARED_KEY_BYTES) return secret.copyOfRange(secret.size - SHARED_KEY_BYTES, secret.size)
        val padded = ByteArray(SHARED_KEY_BYTES)
        System.arraycopy(secret, 0, padded, SHARED_KEY_BYTES - secret.size, secret.size)
        return padded
    }

    // ---------------------------------------------------------------- messages

    fun encryptPayload(plaintext: String, sharedKey: ByteArray, pad: Boolean = false): String {
        val actual = if (pad) padPlaintext(plaintext) else plaintext
        val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        val ciphertext = aesGcmEncrypt(actual.toByteArray(Charsets.UTF_8), sharedKey, iv)
        val payload = EncryptedPayload(b64(iv), b64(ciphertext))
        return json.encodeToString(EncryptedPayload.serializer(), payload)
    }

    fun decryptPayload(encryptedPayloadJson: String, sharedKey: ByteArray): String {
        try {
            val parsed = json.decodeFromString(EncryptedPayload.serializer(), encryptedPayloadJson)
            val iv = unb64(parsed.ivB64)
            val ciphertext = unb64(parsed.ciphertextB64)
            val plain = String(aesGcmDecrypt(ciphertext, sharedKey, iv), Charsets.UTF_8)
            return unpadIfNeeded(plain)
        } catch (e: CryptoException) {
            throw e
        } catch (e: Exception) {
            throw CryptoException("Nachricht konnte nicht entschlüsselt werden", e)
        }
    }

    fun decryptPayloadOrNull(encryptedPayloadJson: String, sharedKey: ByteArray): String? {
        return try {
            decryptPayload(encryptedPayloadJson, sharedKey)
        } catch (e: Exception) {
            null
        }
    }

    fun padPlaintext(plaintext: String): String {
        val wrapped = buildJsonObject {
            put("type", "padded_msg")
            put("payload", plaintext)
        }.toString()
        val target = if (wrapped.length < 2048) 2048 else ((wrapped.length + 1023) / 1024) * 1024
        if (wrapped.length >= target) return wrapped
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val sb = StringBuilder(target)
        sb.append(wrapped)
        while (sb.length < target) {
            sb.append(alphabet[secureRandom.nextInt(alphabet.length)])
        }
        return sb.toString()
    }

    fun unpadIfNeeded(plaintext: String): String {
        val trimmed = plaintext.trim()
        if (!trimmed.startsWith("{")) return plaintext
        return try {
            // The web app pads the JSON wrapper to 2048/1024-byte steps by appending alphanumeric filler.
            val end = trimmed.lastIndexOf('}')
            val jsonPart = if (end >= 0) trimmed.substring(0, end + 1) else trimmed
            val element = json.parseToJsonElement(jsonPart)
            val obj = element.jsonObject
            if (obj["type"]?.jsonPrimitive?.content == "padded_msg") {
                val payload = obj["payload"]?.jsonPrimitive?.content
                if (payload != null) payload else plaintext
            } else {
                plaintext
            }
        } catch (e: Exception) {
            plaintext
        }
    }

    // ---------------------------------------------------------------- files

    fun encryptFile(plain: ByteArray, sharedKey: ByteArray): ByteArray {
        val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        val ciphertext = aesGcmEncrypt(plain, sharedKey, iv)
        return iv + ciphertext
    }

    fun decryptFile(data: ByteArray, sharedKey: ByteArray): ByteArray {
        if (data.size < IV_BYTES + 16) throw CryptoException("Datei konnte nicht entschlüsselt werden")
        val iv = data.copyOfRange(0, IV_BYTES)
        val ciphertext = data.copyOfRange(IV_BYTES, data.size)
        return aesGcmDecrypt(ciphertext, sharedKey, iv)
    }

    // ---------------------------------------------------------------- session vault primitives

    /** Derives the passcode wrapping key from the 6-digit app passcode. */
    fun derivePasscodeKey(passcode: String, salt: ByteArray): ByteArray =
        pbkdf2Sha256(passcode.toByteArray(Charsets.UTF_8), salt, PBKDF2_PASSPHRASE_ITERATIONS, 32)

    fun deriveVerifier(passcode: String, salt: ByteArray): ByteArray =
        pbkdf2Sha256(passcode.toByteArray(Charsets.UTF_8), salt, PBKDF2_PASSPHRASE_ITERATIONS, 32)

    fun encryptVaultData(plain: ByteArray, dek: ByteArray): VaultCipherData {
        val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        val ct = aesGcmEncrypt(plain, dek, iv)
        return VaultCipherData(b64(iv), b64(ct))
    }

    fun decryptVaultData(data: VaultCipherData, dek: ByteArray): ByteArray {
        return aesGcmDecrypt(unb64(data.ciphertextB64), dek, unb64(data.ivB64))
    }

    fun wrapKey(dek: ByteArray, wrappingKey: ByteArray): VaultCipherData {
        val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        val ct = aesGcmEncrypt(dek, wrappingKey, iv)
        return VaultCipherData(b64(iv), b64(ct))
    }

    fun unwrapKey(data: VaultCipherData, wrappingKey: ByteArray): ByteArray {
        return aesGcmDecrypt(unb64(data.ciphertextB64), wrappingKey, unb64(data.ivB64))
    }

    data class VaultCipherData(val ivB64: String, val ciphertextB64: String)

    fun randomBytes(size: Int): ByteArray = ByteArray(size).also(secureRandom::nextBytes)

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        return MessageDigest.isEqual(a, b)
    }

    // ---------------------------------------------------------------- primitives

    private fun aesGcmEncrypt(plain: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(plain)
    }

    private fun aesGcmDecrypt(ciphertext: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    /** PBKDF2-HMAC-SHA256 over explicit UTF-8 bytes (matches WebCrypto/Node exactly). */
    fun pbkdf2Sha256(password: ByteArray, salt: ByteArray, iterations: Int, dkLenBytes: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password, "HmacSHA256"))
        val hLen = 32
        val blocks = (dkLenBytes + hLen - 1) / hLen
        val out = ByteArray(blocks * hLen)
        for (block in 1..blocks) {
            mac.update(salt)
            mac.update(byteArrayOf((block ushr 24).toByte(), (block ushr 16).toByte(), (block ushr 8).toByte(), block.toByte()))
            var u = mac.doFinal()
            var t = u.copyOf()
            for (i in 2..iterations) {
                u = mac.doFinal(u)
                for (j in 0 until hLen) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            System.arraycopy(t, 0, out, (block - 1) * hLen, hLen)
        }
        return out.copyOf(dkLenBytes)
    }

    private fun BigInteger.toFixed32(): ByteArray {
        val bytes = this.toByteArray()
        return when {
            bytes.size == 32 -> bytes
            bytes.size > 32 -> bytes.copyOfRange(bytes.size - 32, bytes.size)
            else -> ByteArray(32 - bytes.size) + bytes
        }
    }

    fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    fun unb64(value: String): ByteArray = Base64.getDecoder().decode(value)
    fun b64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    fun unb64Url(value: String): ByteArray = Base64.getUrlDecoder().decode(value)
}
