package com.aegischat.app

import com.aegischat.app.data.crypto.Argon2
import com.aegischat.app.data.crypto.CryptoEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class CryptoEngineTest {
    private val vectors: JsonObject = run {
        val text = javaClass.classLoader!!.getResource("crypto-vectors.json")!!.readText()
        Json.parseToJsonElement(text).jsonObject
    }

    private fun JsonObject.str(key: String): String = this[key]!!.jsonPrimitive.content
    private fun JsonObject.obj(key: String): JsonObject = this[key]!!.jsonObject

    private val password = vectors.str("password")
    private val alice = vectors.obj("alice")
    private val bob = vectors.obj("bob")
    private val sharedKey: ByteArray by lazy {
        CryptoEngine.unb64(vectors.str("sharedSecretB64"))
    }

    @Test
    fun webToAndroid_publicKeyFormatMatches() {
        val publicKeyB64 = alice.str("publicKeyB64")
        val decoded = String(CryptoEngine.unb64(publicKeyB64), Charsets.UTF_8)
        val jwk = Json.parseToJsonElement(decoded).jsonObject
        val expected = alice.obj("publicJwk")
        assertEquals(expected.str("kty"), jwk.str("kty"))
        assertEquals(expected.str("crv"), jwk.str("crv"))
        assertEquals(expected.str("x"), jwk.str("x"))
        assertEquals(expected.str("y"), jwk.str("y"))
        assertNull(jwk["d"])
        // Standard Base64 with padding
        assertEquals(publicKeyB64, CryptoEngine.b64(decoded.toByteArray(Charsets.UTF_8)))
        assertTrue(publicKeyB64.endsWith("=") || publicKeyB64.length % 4 == 0)
    }

    @Test
    fun webToAndroid_decryptPrivateKey() {
        val encrypted = alice.str("encryptedPrivateKey")
        val decrypted = CryptoEngine.decryptPrivateKey(encrypted, password)
        assertNotNull(decrypted)
        val expected = alice.obj("privateJwk")
        val actual = Json.parseToJsonElement(decrypted!!).jsonObject
        assertEquals(expected.str("kty"), actual.str("kty"))
        assertEquals(expected.str("crv"), actual.str("crv"))
        assertEquals(expected.str("x"), actual.str("x"))
        assertEquals(expected.str("y"), actual.str("y"))
        assertEquals(expected.str("d"), actual.str("d"))
    }

    @Test
    fun wrongPasswordReturnsNull() {
        assertNull(CryptoEngine.decryptPrivateKey(alice.str("encryptedPrivateKey"), "falsch"))
    }

    @Test
    fun webToAndroid_sharedSecretMatches() {
        val privateJwk = alice.obj("privateJwk").toString()
        val derived = CryptoEngine.deriveSharedKey(privateJwk, bob.str("publicKeyB64"))
        assertArrayEquals(sharedKey, derived)
    }

    @Test
    fun webToAndroid_decryptMessagePayload() {
        val message = vectors.obj("message")
        val plain = CryptoEngine.decryptPayload(message.str("encryptedPayload"), sharedKey)
        assertEquals(message.str("plaintext"), plain)
    }

    @Test
    fun webToAndroid_decryptFile() {
        val file = vectors.obj("file")
        val encrypted = CryptoEngine.unb64(file.str("encryptedB64"))
        val plain = CryptoEngine.decryptFile(encrypted, sharedKey)
        assertEquals(file.str("plaintextB64"), CryptoEngine.b64(plain))
    }

    @Test
    fun paddingRoundTripAndDetection() {
        val text = "Kurze Nachricht"
        val padded = CryptoEngine.padPlaintext(text)
        assertTrue(padded.toByteArray(Charsets.UTF_8).size % 512 == 0)
        assertTrue(padded.toByteArray(Charsets.UTF_8).size >= 512)
        assertTrue(padded.startsWith("{\"type\":\"padded_msg\""))
        assertEquals(text, CryptoEngine.unpadIfNeeded(padded))
        assertEquals("normaler Text", CryptoEngine.unpadIfNeeded("normaler Text"))
    }

    @Test
    fun argon2idMatchesReferenceVectors() {
        val vectors = listOf(
            Triple(8, 1, 1) to "9a7a22946b919621d805aa7c5dc8fb981fc9a42a3b1d0daca97f314165484e4f",
            Triple(32, 1, 1) to "62f303885267c0619c99857d494f16db7b9f56d314f56e42eb38c40b74931d5c",
            Triple(32, 3, 1) to "9bb18118cc04fb73b4eec39d3d18ba614ca733bbef50a8af91ee06136023b32a",
            Triple(64, 1, 2) to "7d4c652b3fe5b090d43ff91cc1b0faab3ae6d8a7cd498f5e34936518d69f0743",
        )
        for ((params, expected) in vectors) {
            val (m, t, p) = params
            val h = Argon2.argon2id("Testpasswort!123".toByteArray(), ByteArray(16) { it.toByte() }, t, m, p, 32)
            assertEquals("m=$m t=$t p=$p", expected, h.joinToString("") { "%02x".format(it) })
        }
    }

    @Test
    fun argon2idMatchesRfcReferenceVector() {
        val hash = Argon2.argon2id(
            password = "Testpasswort!123".toByteArray(Charsets.UTF_8),
            salt = ByteArray(16) { it.toByte() },
            iterations = 3,
            memoryKiB = 32768,
            parallelism = 1,
            hashLength = 32,
        )
        assertEquals("a09174104c47621f9299cc0bbd86d97eec333117b21c74bcc62d92a7206c61f5", hash.joinToString("") { "%02x".format(it) })
    }

    @Test
    fun vaultEncryptsWithArgon2idAndReadsLegacyPbkdf2() {
        val pair = CryptoEngine.generateKeyPair()
        val modern = CryptoEngine.encryptPrivateKey(pair.privateJwkJson, password)
        assertTrue(modern.contains("\"kdf\":\"argon2id\""))
        assertTrue(modern.contains("\"m\":32768"))
        assertTrue(modern.contains("\"t\":3"))
        assertFalse(CryptoEngine.isLegacyPrivateKeyVault(modern))
        assertEquals(pair.privateJwkJson, CryptoEngine.decryptPrivateKey(modern, password))
        assertNull(CryptoEngine.decryptPrivateKey(modern, "falsch"))

        val legacy = CryptoEngine.encryptPrivateKeyLegacy(pair.privateJwkJson, password)
        assertTrue(CryptoEngine.isLegacyPrivateKeyVault(legacy))
        assertEquals(pair.privateJwkJson, CryptoEngine.decryptPrivateKey(legacy, password))
    }

    @Test
    fun v2EnvelopeRoundTripAndV1Compatibility() {
        val alice = CryptoEngine.generateKeyPair()
        val bob = CryptoEngine.generateKeyPair()
        val shared = CryptoEngine.deriveSharedKey(alice.privateJwkJson, bob.publicKeyB64)
        val v2 = CryptoEngine.encryptPayloadV2("Hallo Bob v2", shared, alice.publicKeyB64, bob.publicKeyB64)
        val obj = Json.parseToJsonElement(v2).jsonObject
        assertEquals("2", obj["v"]!!.jsonPrimitive.content)
        assertNotNull(obj["ephemeral_key"])
        assertNotNull(obj["sender_key_id"])
        assertEquals(16, obj["sender_key_id"]!!.jsonPrimitive.content.length)
        assertEquals("0", obj["epoch"]!!.jsonPrimitive.content)
        assertEquals("Hallo Bob v2", CryptoEngine.decryptPayload(v2, shared, bob.privateJwkJson, alice.publicKeyB64))
        assertNotNull(CryptoEngine.decryptPayloadOrNull(v2, shared, bob.privateJwkJson, alice.publicKeyB64))

        val v1 = CryptoEngine.encryptPayload("Hallo Bob v1", shared)
        assertFalse(Json.parseToJsonElement(v1).jsonObject.containsKey("v"))
        assertEquals("Hallo Bob v1", CryptoEngine.decryptPayload(v1, shared))
    }

    @Test
    fun sqf1FileEncryptionUses4KiBBuckets() {
        val pair = CryptoEngine.generateKeyPair()
        val key = CryptoEngine.deriveSharedKey(pair.privateJwkJson, pair.publicKeyB64)
        val plain = "SQUALL Datei äöü".toByteArray(Charsets.UTF_8)
        val encrypted = CryptoEngine.encryptFile(plain, key)
        assertEquals(0, (encrypted.size - 12 - 16) % 4096)
        assertArrayEquals(plain, CryptoEngine.decryptFile(encrypted, key))
        val large = ByteArray(5000) { (it % 251).toByte() }
        val encLarge = CryptoEngine.encryptFile(large, key)
        assertEquals(0, (encLarge.size - 12 - 16) % 4096)
        assertTrue(encLarge.size >= 8192 + 28)
        assertArrayEquals(large, CryptoEngine.decryptFile(encLarge, key))
        // Legacy file format without SQF1 header still decrypts.
        val oldPlain = "alte Datei".toByteArray(Charsets.UTF_8)
        val iv = ByteArray(12) { 7 }
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"), javax.crypto.spec.GCMParameterSpec(128, iv))
        val legacy = iv + cipher.doFinal(oldPlain)
        assertArrayEquals(oldPlain, CryptoEngine.decryptFile(legacy, key))
    }

    @Test
    fun paddedPayloadEncryptsAndDecrypts() {
        val pair = CryptoEngine.generateKeyPair()
        val key = CryptoEngine.deriveSharedKey(pair.privateJwkJson, pair.publicKeyB64)
        val encrypted = CryptoEngine.encryptPayload("Hallo", key, pad = true)
        assertEquals("Hallo", CryptoEngine.decryptPayload(encrypted, key))
    }

    @Test
    fun androidToWeb_nodeDecryptsKotlinOutputs() {
        val node = findNode()
        assumeTrue("node not available", node != null)
        val script = findScript("tools/verify-kotlin-vectors.mjs")
        assumeTrue("verify script not available", script != null)

        val pair = CryptoEngine.generateKeyPair()
        val encryptedPrivate = CryptoEngine.encryptPrivateKey(pair.privateJwkJson, password)
        val key = CryptoEngine.deriveSharedKey(pair.privateJwkJson, bob.str("publicKeyB64"))
        val plaintext = "Hallo von Android 👋"
        val encryptedPayload = CryptoEngine.encryptPayload(plaintext, key)
        val filePlain = "SQUALL Android Datei äöü".toByteArray(Charsets.UTF_8)
        val fileEncrypted = CryptoEngine.encryptFile(filePlain, key)

        val out = buildString {
            append("{")
            append("\"publicKeyB64\":\"${pair.publicKeyB64}\",")
            append("\"privateJwkJson\":${kotlinx.serialization.json.JsonPrimitive(pair.privateJwkJson)},")
            append("\"encryptedPrivateKey\":${kotlinx.serialization.json.JsonPrimitive(encryptedPrivate)},")
            append("\"sharedSecretB64\":\"${CryptoEngine.b64(key)}\",")
            append("\"messagePlaintext\":${kotlinx.serialization.json.JsonPrimitive(plaintext)},")
            append("\"encryptedPayload\":${kotlinx.serialization.json.JsonPrimitive(encryptedPayload)},")
            append("\"filePlaintext\":${kotlinx.serialization.json.JsonPrimitive(String(filePlain, Charsets.UTF_8))},")
            append("\"fileEncryptedB64\":\"${CryptoEngine.b64(fileEncrypted)}\"")
            append("}")
        }
        val temp = File.createTempFile("kotlin-vectors", ".json")
        temp.writeText(out)
        try {
            val process = ProcessBuilder(node, script, temp.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            val exit = process.waitFor()
            assertEquals("Node verification failed: $output", 0, exit)
            assertTrue(output.contains("OK"))
        } finally {
            temp.delete()
        }
    }

    @Test
    fun mainNumberIsEightDigits() {
        repeat(20) {
            val number = CryptoEngine.generateMainNumber()
            assertEquals(8, number.length)
            assertTrue(number.all { it.isDigit() })
            assertFalse(number.startsWith("0"))
        }
    }

    private fun findNode(): String? {
        val candidates = listOf("node", "/usr/bin/node", "/usr/local/bin/node")
        return candidates.firstOrNull { candidate ->
            runCatching {
                val p = ProcessBuilder(candidate, "--version").redirectErrorStream(true).start()
                p.waitFor() == 0
            }.getOrDefault(false)
        }
    }

    private fun findScript(relative: String): String? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.absolutePath
            dir = dir?.parentFile
        }
        return null
    }
}
