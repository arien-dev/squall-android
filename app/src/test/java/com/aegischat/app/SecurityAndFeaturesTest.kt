package com.aegischat.app

import com.aegischat.app.data.api.ApiException
import com.aegischat.app.data.api.AvatarUrls
import com.aegischat.app.data.api.ErrorMapper
import com.aegischat.app.data.crypto.CryptoEngine
import com.aegischat.app.data.session.VaultCrypto
import com.aegischat.app.domain.BackupExporter
import com.aegischat.app.domain.DeadManOption
import com.aegischat.app.domain.DeadManPolicy
import com.aegischat.app.domain.FcmParser
import com.aegischat.app.domain.LinkDetection
import com.aegischat.app.domain.MessagePayload
import com.aegischat.app.domain.PanicVerifier
import com.aegischat.app.domain.PayloadParser
import com.aegischat.app.domain.SecurityNumber
import com.aegischat.app.domain.SecurityPolicy
import com.aegischat.app.domain.StegoCodec
import com.aegischat.app.domain.VoiceMaskProcessor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityAndFeaturesTest {
    private val payload = """{"accessToken":"token-123"}"""

    @Test
    fun vaultThirdWrapWithAccountPassword() {
        val created = VaultCrypto.create(payload, "654321", accountPassword = "KontoPasswort!1")
        assertTrue(VaultCrypto.hasAccountWrap(created.record))
        assertArrayEquals(created.dek, VaultCrypto.unwrapWithAccountPassword(created.record, "KontoPasswort!1"))
        assertNull(VaultCrypto.unwrapWithAccountPassword(created.record, "falsch"))
        val rewrapped = VaultCrypto.rewrapPasscode(created.record, created.dek, "111111")
        assertArrayEquals(created.dek, VaultCrypto.unwrapWithAccountPassword(rewrapped, "KontoPasswort!1"))
        assertArrayEquals(created.dek, VaultCrypto.unwrapWithPasscode(rewrapped, "111111"))
    }

    @Test
    fun panicVerifierIsSaltedAndConstantTimeComparable() {
        val verifier = SecurityPolicy.createPanicVerifier("Panik123!")
        assertTrue(verifier.matches("Panik123!"))
        assertFalse(verifier.matches("panik123!"))
        assertTrue(verifier.iterations >= 210_000)
        // Same password twice produces different salts/hashes.
        val other = SecurityPolicy.createPanicVerifier("Panik123!")
        assertFalse(verifier.saltB64 == other.saltB64)
        assertFalse(verifier.hashB64 == other.hashB64)
        // Serialized verifier contains no plaintext password.
        assertFalse(verifier.toString().contains("Panik123!"))
    }

    @Test
    fun deadManPolicyExpiryAndThrottle() {
        val hour = 60L * 60L * 1000L
        assertFalse(DeadManPolicy.isExpired(DeadManOption.OFF, 0L, 999_999_999L))
        assertFalse(DeadManPolicy.isExpired(DeadManOption.H24, 1_000L, 1_000L + 23 * hour))
        assertTrue(DeadManPolicy.isExpired(DeadManOption.H24, 1_000L, 1_000L + 25 * hour))
        assertTrue(DeadManPolicy.isExpired(DeadManOption.H7D, 1_000L, 1_000L + 8 * 24 * hour))
        assertFalse(DeadManPolicy.shouldUpdateActivity(10_000L, 15_000L))
        assertTrue(DeadManPolicy.shouldUpdateActivity(10_000L, 25_000L))
    }

    @Test
    fun backupContainsNoPlaintextPrivateKeyAndDecryptsWithAccountPassword() {
        val pair = CryptoEngine.generateKeyPair()
        val encrypted = CryptoEngine.encryptPrivateKey(pair.privateJwkJson, "KontoPasswort!1")
        val backup = BackupExporter.build(
            userId = "u1",
            username = "alice",
            mainNumber = "12345678",
            publicKey = pair.publicKeyB64,
            encryptedPrivateKey = encrypted,
            timestampIso = "2026-12-22T10:00:00Z",
        )
        assertFalse(backup.contains("\"d\""))
        assertFalse(backup.contains(CryptoEngine.parsePrivateKey(pair.privateJwkJson).let { "PRIVATE" }))
        assertTrue(backup.contains("encrypted_private_key"))
        assertTrue(backup.contains("squall") || backup.contains("SQUALL"))
        val decrypted = CryptoEngine.decryptPrivateKey(encrypted, "KontoPasswort!1")
        assertEquals(pair.privateJwkJson, decrypted)
        assertNull(CryptoEngine.decryptPrivateKey(encrypted, "falsch"))
        assertEquals("squall-keys-backup-12345678.json", BackupExporter.fileName("12345678"))
    }

    @Test
    fun securityNumberMatchesCanonicalAlgorithm() {
        val keyA = "AAAA"
        val keyB = "BBBB"
        val groups = SecurityNumber.groups(keyA, keyB)
        val reversed = SecurityNumber.groups(keyB, keyA)
        assertEquals(12, groups.size)
        assertTrue(groups.all { it.length == 5 && it.all(Char::isDigit) })
        assertEquals(groups, reversed)
        var expectedHash = java.security.MessageDigest.getInstance("SHA-256")
            .digest("SQUALL-SN-v2|AAAA|BBBB".toByteArray(Charsets.UTF_8))
        for (i in 0 until 5199) {
            val round = ByteArray(expectedHash.size + 4)
            System.arraycopy(expectedHash, 0, round, 0, expectedHash.size)
            round[expectedHash.size] = ((i ushr 24) and 0xff).toByte()
            round[expectedHash.size + 1] = ((i ushr 16) and 0xff).toByte()
            round[expectedHash.size + 2] = ((i ushr 8) and 0xff).toByte()
            round[expectedHash.size + 3] = (i and 0xff).toByte()
            expectedHash = java.security.MessageDigest.getInstance("SHA-256").digest(round)
        }
        val expectedFirst = (((expectedHash[0].toInt() and 0xFF) shl 8) or (expectedHash[1].toInt() and 0xFF)) % 100000
        assertEquals(expectedFirst.toString().padStart(5, '0'), groups[0])
        val fp = SecurityNumber.fingerprint("x")
        assertEquals(4, fp.split(" ").size)
        assertTrue(fp.split(" ").all { it.length == 4 })
        val fpRaw = fp.replace(" ", "")
        val expectedHex = java.security.MessageDigest.getInstance("SHA-256")
            .digest("x".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it) }
            .take(16)
        assertEquals(expectedHex, fpRaw)
    }

    @Test
    fun payloadSerializationForNewTypes() {
        val group = MessagePayload.GroupChat("grp-12345678", "Team", "Hallo", "12345678", listOf("12345678", "87654321"))
        val parsedGroup = PayloadParser.parse(group.encode())
        assertEquals("group_chat", parsedGroup.type)
        assertEquals(listOf("12345678", "87654321"), parsedGroup.members)
        assertEquals("Hallo", parsedGroup.text)

        val event = MessagePayload.Event("Meeting", "2026-12-24", "18:00", "Berlin", "Weihnachten")
        val parsedEvent = PayloadParser.parse(event.encode())
        assertEquals("event", parsedEvent.type)
        assertEquals("Meeting", parsedEvent.title)
        assertEquals("2026-12-24", parsedEvent.date)

        val call = MessagePayload.CallSignal(
            event = "call-offer",
            sender = "12345678",
            recipient = "87654321",
            callId = "c1",
            callType = "video",
            sdp = "v=0",
            groupId = "grp-1",
            groupName = "Team",
            members = listOf("12345678", "87654321"),
        )
        val parsedCall = PayloadParser.parse(call.encode())
        assertEquals("call-signal", parsedCall.type)
        assertEquals(listOf("12345678", "87654321"), parsedCall.data?.members)
        assertEquals("grp-1", parsedCall.data?.groupId)
        assertEquals("call_event", PayloadParser.parse(MessagePayload.CallEvent("audio", "ended", 12).encode()).type)
        assertFalse(PayloadParser.previewText(parsedCall).contains("v=0"))
    }

    @Test
    fun steganographyRoundtripAndCapacity() {
        val pixels = IntArray(200 * 200) { i -> (0xFF shl 24) or ((i * 31) and 0xFFFFFF) }
        val secretEnvelope = """{"ivB64":"abc","ciphertextB64":"def"}"""
        val encoded = StegoCodec.encode(pixels, secretEnvelope)
        assertNotNull(encoded)
        assertEquals(secretEnvelope, StegoCodec.decode(encoded!!))
        // Unmodified image must not yield a stego payload.
        assertNull(StegoCodec.decode(pixels))
        // Too small image returns null.
        val tiny = IntArray(4) { 0xFFFFFFFF.toInt() }
        assertNull(StegoCodec.encode(tiny, secretEnvelope))
        assertTrue(StegoCodec.maxCapacityBytes(pixels) >= secretEnvelope.length)
    }

    @Test
    fun linkDetectionAndMapLinks() {
        assertEquals("https://example.com/a?b=1", LinkDetection.firstUrl("Schau mal https://example.com/a?b=1)."))
        assertEquals("https://www.example.org/x", LinkDetection.firstUrl("www.example.org/x"))
        assertNull(LinkDetection.firstUrl("kein link hier"))
        assertEquals(listOf("https://a.de", "https://b.de"), LinkDetection.allUrls("https://a.de und https://b.de https://a.de"))

        val osm = LinkDetection.mapCoordinates("https://www.openstreetmap.org/#map=15/52.52/13.405")
        assertNotNull(osm)
        assertEquals(52.52, osm!!.lat, 1e-6)
        assertEquals(13.405, osm.lon, 1e-6)
        val google = LinkDetection.mapCoordinates("https://www.google.com/maps/@48.1351,11.5820,15z")
        assertEquals(48.1351, google!!.lat, 1e-6)
        val apple = LinkDetection.mapCoordinates("https://maps.apple.com/?ll=40.7128,-74.0060&q=NYC")
        assertEquals(-74.0060, apple!!.lon, 1e-6)
        val bing = LinkDetection.mapCoordinates("https://www.bing.com/maps?cp=51.5~-0.12&lvl=12")
        assertEquals(51.5, bing!!.lat, 1e-6)
        assertNull(LinkDetection.mapCoordinates("https://example.com/#map=1/2/3"))

        assertNotNull(LinkDetection.geoCandidate("52.52, 13.405"))
        assertNotNull(LinkDetection.geoCandidate("10115 Berlin"))
        assertNotNull(LinkDetection.geoCandidate("Hauptstraße 5, Berlin"))
        assertNull(LinkDetection.geoCandidate("Hallo, wie geht es dir?"))
        assertNull(LinkDetection.geoCandidate("1234 zu kurz"))
    }

    @Test
    fun fcmPayloadIsGenericAndPiiFree() {
        val call = FcmParser.parse(
            data = mapOf(
                "type" to "call",
                "chat_number" to "12345678",
                "room_id" to "r1",
                "message_id" to "m1",
                "sender_name" to "Alice",
                "title" to "Alice",
                "body" to "geheimer Text",
            ),
            notificationTitle = "Alice",
            notificationBody = "geheimer Text",
        )
        assertTrue(call.isCall)
        assertFalse(call.isSupport)
        assertEquals("r1", call.roomId)
        assertEquals("m1", call.messageId)
        assertEquals("Eingehender Anruf", call.title)
        assertEquals("Eingehender Anruf", call.body)
        assertEquals("Eingehender Anruf", FcmParser.callTitle("Alice"))
        assertEquals("Eingehender Anruf", FcmParser.callTitle(null))
        assertEquals("Gruppenanruf", FcmParser.callTitle("", groupIdPresent = true))

        val support = FcmParser.parse(
            data = mapOf("type" to "support", "title" to "SQUALL Support", "body" to "Neue Support-Antwort erhalten"),
            fallbackMessageId = "fallback",
        )
        assertTrue(support.isSupport)
        assertEquals("SQUALL", support.title)
        assertEquals("Neue Nachricht", support.body)
        assertEquals("fallback", support.messageId)

        val msg = FcmParser.parse(mapOf("type" to "message", "chat_number" to "87654321", "sender_name" to "Bob", "body" to "Hallo   \n Welt"))
        assertFalse(msg.isCall)
        assertFalse(msg.isSupport)
        assertNull(msg.roomId)
        assertEquals("SQUALL", msg.title)
        assertEquals("Neue Nachricht", msg.body)

        assertEquals("Neue Nachricht", FcmParser.previewBody("Geheim", previewEnabled = false))
        assertEquals("Neue Nachricht", FcmParser.previewBody("Geheim", previewEnabled = true))
    }

    @Test
    fun externalAvatarsAreRejectedAndLoginErrorsAreGeneric() {
        assertEquals("/api/avatars/u1", AvatarUrls.normalize("/api/avatars/u1"))
        assertNull(AvatarUrls.normalize("https://evil.example/avatar.png"))
        assertNull(AvatarUrls.normalize("//evil.example/avatar.png"))
        assertNull(AvatarUrls.normalize("/api/avatars/../../secret"))
        assertNull(AvatarUrls.normalize("/api/avatars/"))
        assertFalse(AvatarUrls.isSafe("http://squall.arien-dev.de/api/avatars/u1"))
        assertEquals(
            ErrorMapper.GENERIC_LOGIN_ERROR,
            ErrorMapper.loginMessage(ApiException("Konto gesperrt", 403, "account disabled")),
        )
        assertEquals(
            ErrorMapper.GENERIC_LOGIN_ERROR,
            ErrorMapper.loginMessage(ApiException("Nicht gefunden", 404, "user not found")),
        )
        assertEquals(
            ErrorMapper.GENERIC_LOGIN_ERROR,
            ErrorMapper.loginMessage(ApiException("Falsch", 401, null)),
        )
    }

    @Test
    fun voiceMaskFilterChangesSignalAndBypasses() {
        val mask = VoiceMaskProcessor()
        mask.initialize(48_000, 1)
        val silence = FloatArray(64)
        mask.setEnabled(false)
        mask.processSamples(silence, 64, 1)
        assertTrue(silence.all { it == 0f })

        mask.setEnabled(true)
        val tone = FloatArray(1024) { i -> kotlin.math.sin(2.0 * Math.PI * 800.0 * i / 48_000.0).toFloat() * 0.05f }
        val original = tone.copyOf()
        mask.processSamples(tone, tone.size, 1)
        var diff = 0f
        for (i in tone.indices) diff += kotlin.math.abs(tone[i] - original[i])
        assertTrue("Filter should alter the test tone", diff > 0.001f)
        assertTrue(tone.all { it in -1f..1f })
        mask.reset(48_000)
    }
}
