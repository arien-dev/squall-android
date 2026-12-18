package com.aegischat.app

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
        assertTrue(padded.length >= 2048)
        assertTrue(padded.startsWith("{\"type\":\"padded_msg\""))
        assertEquals(text, CryptoEngine.unpadIfNeeded(padded))
        assertEquals("normaler Text", CryptoEngine.unpadIfNeeded("normaler Text"))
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
