package com.aegischat.app.data.crypto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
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
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey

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
    const val PBKDF2_PRIVATE_KEY_ITERATIONS = 100_000
    const val PBKDF2_600K_ITERATIONS = 600_000
    const val ARGON2_MEMORY_KIB = 32_768
    const val ARGON2_ITERATIONS = 3
    const val ARGON2_PARALLELISM = 1
    const val ARGON2_HASH_BYTES = 32
    private const val PBKDF2_PASSPHRASE_ITERATIONS = 210_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val SHARED_KEY_BYTES = 32
    const val PADDING_BUCKET_BYTES = 512
    const val FILE_PADDING_BUCKET_BYTES = 4096
    private const val FILE_MAGIC = "SQF1"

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
        val kdf: String? = null,
        val iterations: Int? = null,
        val m: Int? = null,
        val t: Int? = null,
        val p: Int? = null,
    )

    @Serializable
    data class EncryptedPayload(
        val ivB64: String,
        val ciphertextB64: String,
    )

    @Serializable
    data class EncryptedPayloadV2(
        @SerialName("v") val v: Int = 2,
        val ivB64: String,
        val ciphertextB64: String,
        @SerialName("ephemeral_key") val ephemeralKey: String,
        @SerialName("sender_key_id") val senderKeyId: String,
        val epoch: Int = 0,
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

    /** Encrypts the private JWK JSON with Argon2id (m=32768 KiB, t=3, p=1) + AES-256-GCM. */
    fun encryptPrivateKey(privateJwkJson: String, password: String): String {
        val salt = ByteArray(SALT_BYTES).also(secureRandom::nextBytes)
        val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        val key = argon2idKey(password, salt, ARGON2_MEMORY_KIB, ARGON2_ITERATIONS, ARGON2_PARALLELISM)
        val encrypted = aesGcmEncrypt(privateJwkJson.toByteArray(Charsets.UTF_8), key, iv)
        val out = EncryptedPrivateKey(
            encryptedJwkB64 = b64(encrypted),
            saltB64 = b64(salt),
            ivB64 = b64(iv),
            kdf = "argon2id",
            m = ARGON2_MEMORY_KIB,
            t = ARGON2_ITERATIONS,
            p = ARGON2_PARALLELISM,
        )
        return json.encodeToString(EncryptedPrivateKey.serializer(), out)
    }

    /** Legacy PBKDF2 (100k) encryption kept for backwards-compatible test vectors. */
    fun encryptPrivateKeyLegacy(privateJwkJson: String, password: String): String {
        val salt = ByteArray(SALT_BYTES).also(secureRandom::nextBytes)
        val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        val key = pbkdf2Sha256(password.toByteArray(Charsets.UTF_8), salt, PBKDF2_PRIVATE_KEY_ITERATIONS, 32)
        val encrypted = aesGcmEncrypt(privateJwkJson.toByteArray(Charsets.UTF_8), key, iv)
        val out = EncryptedPrivateKey(b64(encrypted), b64(salt), b64(iv))
        return json.encodeToString(EncryptedPrivateKey.serializer(), out)
    }

    /** True when an encrypted_private_key blob still uses a legacy PBKDF2 KDF. */
    fun isLegacyPrivateKeyVault(encryptedPrivateKeyJson: String): Boolean {
        return try {
            val parsed = json.decodeFromString(EncryptedPrivateKey.serializer(), encryptedPrivateKeyJson)
            parsed.kdf != "argon2id"
        } catch (e: Exception) {
            false
        }
    }

    /** Decrypts encrypted_private_key (Argon2id, PBKDF2-600k or legacy PBKDF2-100k). */
    fun decryptPrivateKey(encryptedPrivateKeyJson: String, password: String): String? {
        val parsed = try {
            json.decodeFromString(EncryptedPrivateKey.serializer(), encryptedPrivateKeyJson)
        } catch (e: Exception) {
            return null
        }
        val salt = runCatching { unb64(parsed.saltB64) }.getOrNull() ?: return null
        val iv = runCatching { unb64(parsed.ivB64) }.getOrNull() ?: return null
        val encrypted = runCatching { unb64(parsed.encryptedJwkB64) }.getOrNull() ?: return null
        val passwordBytes = password.toByteArray(Charsets.UTF_8)
        val kdf = parsed.kdf
        val keys: List<ByteArray> = when (kdf) {
            "argon2id" -> listOf(
                runCatching {
                    argon2idKey(
                        password,
                        salt,
                        parsed.m ?: ARGON2_MEMORY_KIB,
                        parsed.t ?: ARGON2_ITERATIONS,
                        parsed.p ?: ARGON2_PARALLELISM,
                    )
                }.getOrNull() ?: return null,
            )
            "pbkdf2-600k" -> listOf(
                pbkdf2Sha256(passwordBytes, salt, parsed.iterations ?: PBKDF2_600K_ITERATIONS, 32),
            )
            null -> listOf(
                pbkdf2Sha256(passwordBytes, salt, PBKDF2_PRIVATE_KEY_ITERATIONS, 32),
                pbkdf2Sha256(passwordBytes, salt, PBKDF2_600K_ITERATIONS, 32),
            )
            else -> listOf(
                runCatching {
                    argon2idKey(
                        password,
                        salt,
                        parsed.m ?: ARGON2_MEMORY_KIB,
                        parsed.t ?: ARGON2_ITERATIONS,
                        parsed.p ?: ARGON2_PARALLELISM,
                    )
                }.getOrNull(),
                runCatching { pbkdf2Sha256(passwordBytes, salt, parsed.iterations ?: PBKDF2_PRIVATE_KEY_ITERATIONS, 32) }.getOrNull(),
            ).filterNotNull()
        }
        for (key in keys) {
            try {
                val plain = aesGcmDecrypt(encrypted, key, iv)
                return String(plain, Charsets.UTF_8)
            } catch (e: Exception) {
                // try next candidate
            }
        }
        return null
    }

    private fun argon2idKey(password: String, salt: ByteArray, m: Int, t: Int, p: Int): ByteArray {
        return Argon2.argon2id(
            password = password.toByteArray(Charsets.UTF_8),
            salt = salt,
            iterations = t,
            memoryKiB = m,
            parallelism = p,
            hashLength = ARGON2_HASH_BYTES,
        )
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

    /** v1 payload encryption (legacy format, still accepted by the server and web client). */
    fun encryptPayload(plaintext: String, sharedKey: ByteArray, pad: Boolean = false): String {
        val actual = if (pad) padPlaintext(plaintext) else plaintext
        val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        val ciphertext = aesGcmEncrypt(actual.toByteArray(Charsets.UTF_8), sharedKey, iv)
        val payload = EncryptedPayload(b64(iv), b64(ciphertext))
        return json.encodeToString(EncryptedPayload.serializer(), payload)
    }

    /** v2 envelope: ephemeral ECDH P-256 + HKDF-SHA256 + AES-256-GCM + AAD. */
    fun encryptPayloadV2(
        plaintext: String,
        sharedKey: ByteArray,
        localPublicKeyB64: String,
        peerPublicKey: String,
        pad: Boolean = true,
        epoch: Int = 0,
    ): String {
        val actual = if (pad) padPlaintext(plaintext) else plaintext
        val peerPub = parsePublicKey(peerPublicKey)
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        val ephemeral = generator.generateKeyPair()
        val ephBits = ecdhRaw(ephemeral.private as ECPrivateKey, peerPub)
        val authBits = normalizeSharedSecret(sharedKey)
        val ikm = ByteArray(ephBits.size + authBits.size)
        System.arraycopy(ephBits, 0, ikm, 0, ephBits.size)
        System.arraycopy(authBits, 0, ikm, ephBits.size, authBits.size)
        val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        val ivB64 = b64(iv)
        val senderKeyId = sha256Hex(localPublicKeyB64).take(16)
        val msgKey = hkdfSha256(ikm, iv, "squall-v2|$senderKeyId|v2", 32)
        val aad = "squall-v2|$senderKeyId|$ivB64".toByteArray(Charsets.UTF_8)
        val ciphertext = aesGcmEncrypt(actual.toByteArray(Charsets.UTF_8), msgKey, iv, aad)
        val ephPublic = ephemeral.public as ECPublicKey
        val rawPoint = ByteArray(65)
        rawPoint[0] = 0x04
        System.arraycopy(ephPublic.w.affineX.toFixed32(), 0, rawPoint, 1, 32)
        System.arraycopy(ephPublic.w.affineY.toFixed32(), 0, rawPoint, 33, 32)
        val payload = EncryptedPayloadV2(
            v = 2,
            ivB64 = ivB64,
            ciphertextB64 = b64(ciphertext),
            ephemeralKey = b64Url(rawPoint),
            senderKeyId = senderKeyId,
            epoch = epoch,
        )
        return json.encodeToString(EncryptedPayloadV2.serializer(), payload)
    }

    /**
     * Decrypts v1 or v2 payloads. v2 requires the local private JWK and the sender/peer public key.
     */
    fun decryptPayload(
        encryptedPayloadJson: String,
        sharedKey: ByteArray,
        localPrivateJwk: String? = null,
        peerPublicKey: String? = null,
    ): String {
        try {
            val root = json.parseToJsonElement(encryptedPayloadJson).jsonObject
            val ivB64 = root["ivB64"]?.jsonPrimitive?.contentOrNull
                ?: throw CryptoException("Verschlüsselte Nutzlast ist unvollständig")
            val ciphertextB64 = root["ciphertextB64"]?.jsonPrimitive?.contentOrNull
                ?: throw CryptoException("Verschlüsselte Nutzlast ist unvollständig")
            val iv = unb64(ivB64)
            val ciphertext = unb64(ciphertextB64)
            val version = root["v"]?.jsonPrimitive?.intOrNull
            val ephemeralKey = root["ephemeral_key"]?.jsonPrimitive?.contentOrNull
            val senderKeyId = root["sender_key_id"]?.jsonPrimitive?.contentOrNull
            val plain: ByteArray = if (version == 2 && ephemeralKey != null && senderKeyId != null) {
                if (localPrivateJwk.isNullOrBlank() || peerPublicKey.isNullOrBlank()) {
                    throw CryptoException("v2-Nachricht kann ohne Peer-Schlüssel nicht entschlüsselt werden")
                }
                val rawPoint = unb64Url(ephemeralKey)
                if (rawPoint.size != 65 || rawPoint[0].toInt() != 0x04) {
                    throw CryptoException("Ungültiger ephemerer Schlüssel")
                }
                val x = BigInteger(1, rawPoint.copyOfRange(1, 33))
                val y = BigInteger(1, rawPoint.copyOfRange(33, 65))
                val ephPub = KeyFactory.getInstance("EC")
                    .generatePublic(ECPublicKeySpec(ECPoint(x, y), ecParams()))
                val localPriv = parsePrivateKey(localPrivateJwk) as ECPrivateKey
                val ephBits = ecdhRaw(localPriv, ephPub)
                val authBits = deriveSharedKey(localPrivateJwk, peerPublicKey)
                val ikm = ByteArray(ephBits.size + authBits.size)
                System.arraycopy(ephBits, 0, ikm, 0, ephBits.size)
                System.arraycopy(authBits, 0, ikm, ephBits.size, authBits.size)
                val msgKey = hkdfSha256(ikm, iv, "squall-v2|$senderKeyId|v2", 32)
                val aad = "squall-v2|$senderKeyId|$ivB64".toByteArray(Charsets.UTF_8)
                aesGcmDecrypt(ciphertext, msgKey, iv, aad)
            } else {
                aesGcmDecrypt(ciphertext, sharedKey, iv)
            }
            return unpadIfNeeded(String(plain, Charsets.UTF_8))
        } catch (e: CryptoException) {
            throw e
        } catch (e: Exception) {
            throw CryptoException("Nachricht konnte nicht entschlüsselt werden", e)
        }
    }

    fun decryptPayloadOrNull(
        encryptedPayloadJson: String,
        sharedKey: ByteArray,
        localPrivateJwk: String? = null,
        peerPublicKey: String? = null,
    ): String? {
        return try {
            decryptPayload(encryptedPayloadJson, sharedKey, localPrivateJwk, peerPublicKey)
        } catch (e: Exception) {
            null
        }
    }

    /** Pads to 512-byte buckets using the canonical padded_msg wrapper. */
    fun padPlaintext(plaintext: String): String {
        val initialBytes = plaintext.toByteArray(Charsets.UTF_8).size
        var target = PADDING_BUCKET_BYTES
        while (target <= initialBytes + 64) target += PADDING_BUCKET_BYTES
        val base = buildJsonObject {
            put("type", "padded_msg")
            put("payload", plaintext)
            put("pad", "")
        }.toString()
        val baseBytes = base.toByteArray(Charsets.UTF_8).size
        val padNeeded = (target - baseBytes).coerceAtLeast(0)
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val sb = StringBuilder(padNeeded)
        repeat(padNeeded) { sb.append(alphabet[secureRandom.nextInt(alphabet.length)]) }
        return buildJsonObject {
            put("type", "padded_msg")
            put("payload", plaintext)
            put("pad", sb.toString())
        }.toString()
    }

    fun unpadIfNeeded(plaintext: String): String {
        val trimmed = plaintext.trim()
        if (!trimmed.startsWith("{")) return plaintext
        return try {
            val obj = json.parseToJsonElement(trimmed).jsonObject
            if (obj["type"]?.jsonPrimitive?.contentOrNull == "padded_msg") {
                obj["payload"]?.jsonPrimitive?.contentOrNull ?: plaintext
            } else {
                plaintext
            }
        } catch (e: Exception) {
            plaintext
        }
    }

    // ---------------------------------------------------------------- files

    /** Encrypts with SQF1 header (magic + big-endian length) padded to 4 KiB buckets, prefixed by IV. */
    fun encryptFile(plain: ByteArray, sharedKey: ByteArray): ByteArray {
        var target = FILE_PADDING_BUCKET_BYTES
        while (target < plain.size + 8) target += FILE_PADDING_BUCKET_BYTES
        val padded = ByteArray(target)
        padded[0] = 'S'.code.toByte()
        padded[1] = 'Q'.code.toByte()
        padded[2] = 'F'.code.toByte()
        padded[3] = '1'.code.toByte()
        padded[4] = ((plain.size ushr 24) and 0xff).toByte()
        padded[5] = ((plain.size ushr 16) and 0xff).toByte()
        padded[6] = ((plain.size ushr 8) and 0xff).toByte()
        padded[7] = (plain.size and 0xff).toByte()
        System.arraycopy(plain, 0, padded, 8, plain.size)
        val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        val ciphertext = aesGcmEncrypt(padded, sharedKey, iv)
        return iv + ciphertext
    }

    /** Decrypts files; strips SQF1 padding when present and keeps legacy raw files readable. */
    fun decryptFile(data: ByteArray, sharedKey: ByteArray): ByteArray {
        if (data.size < IV_BYTES + 16) throw CryptoException("Datei konnte nicht entschlüsselt werden")
        val iv = data.copyOfRange(0, IV_BYTES)
        val ciphertext = data.copyOfRange(IV_BYTES, data.size)
        val plain = aesGcmDecrypt(ciphertext, sharedKey, iv)
        if (plain.size >= 8 &&
            plain[0] == 'S'.code.toByte() &&
            plain[1] == 'Q'.code.toByte() &&
            plain[2] == 'F'.code.toByte() &&
            plain[3] == '1'.code.toByte()
        ) {
            val length = ((plain[4].toLong() and 0xff) shl 24) or
                ((plain[5].toLong() and 0xff) shl 16) or
                ((plain[6].toLong() and 0xff) shl 8) or
                (plain[7].toLong() and 0xff)
            if (length >= 0 && length <= (plain.size - 8).toLong()) {
                return plain.copyOfRange(8, 8 + length.toInt())
            }
        }
        return plain
    }

    private fun ecdhRaw(privateKey: ECPrivateKey, publicKey: PublicKey): ByteArray {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(publicKey, true)
        return normalizeSharedSecret(agreement.generateSecret())
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: String, length: Int): ByteArray {
        val hmac = Mac.getInstance("HmacSHA256")
        hmac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = hmac.doFinal(ikm)
        val infoBytes = info.toByteArray(Charsets.UTF_8)
        val out = ByteArray(length)
        var previous = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(previous)
            mac.update(infoBytes)
            mac.update(counter.toByte())
            previous = mac.doFinal()
            val take = minOf(previous.size, length - offset)
            System.arraycopy(previous, 0, out, offset, take)
            offset += take
            counter++
        }
        return out
    }

    fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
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

    private fun aesGcmEncrypt(plain: ByteArray, key: ByteArray, iv: ByteArray, aad: ByteArray? = null): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad != null) cipher.updateAAD(aad)
        return cipher.doFinal(plain)
    }

    private fun aesGcmDecrypt(ciphertext: ByteArray, key: ByteArray, iv: ByteArray, aad: ByteArray? = null): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad != null) cipher.updateAAD(aad)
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
