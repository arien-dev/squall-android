package com.aegischat.app

import com.aegischat.app.data.api.ErrorMapper
import com.aegischat.app.domain.LockState
import com.aegischat.app.domain.LockStateMachine
import com.aegischat.app.domain.LockoutPolicy
import com.aegischat.app.domain.MessagePayload
import com.aegischat.app.domain.PayloadParser
import com.aegischat.app.domain.Retention
import com.aegischat.app.domain.RetentionMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainLogicTest {
    @Test
    fun payloadSerializationMatchesWebFormat() {
        val file = MessagePayload.File(
            fileUrl = "/api/files/files/abc.bin",
            fileId = "files/abc.bin",
            fileName = "bild.jpg",
            fileSize = 1234,
            mimeType = "image/jpeg",
            caption = "Hallo",
            viewOnce = true,
        )
        val obj = Json.parseToJsonElement(file.encode()).jsonObject
        assertEquals("file", obj["type"]!!.jsonPrimitive.content)
        assertEquals("/api/files/files/abc.bin", obj["file_url"]!!.jsonPrimitive.content)
        assertEquals("files/abc.bin", obj["file_id"]!!.jsonPrimitive.content)
        assertEquals("bild.jpg", obj["file_name"]!!.jsonPrimitive.content)
        assertEquals("1234", obj["file_size"]!!.jsonPrimitive.content)
        assertEquals("image/jpeg", obj["mime_type"]!!.jsonPrimitive.content)
        assertEquals("Hallo", obj["caption"]!!.jsonPrimitive.content)
        assertEquals("true", obj["view_once"]!!.jsonPrimitive.content)

        val voice = Json.parseToJsonElement(MessagePayload.Voice("/api/files/audios/a.bin", "audios/a.bin", 4200).encode()).jsonObject
        assertEquals("voice", voice["type"]!!.jsonPrimitive.content)
        assertEquals("4200", voice["duration"]!!.jsonPrimitive.content)

        val location = Json.parseToJsonElement(MessagePayload.Location(52.5, 13.4, "Berlin", "Alexanderplatz").encode()).jsonObject
        assertEquals("location", location["type"]!!.jsonPrimitive.content)
        assertEquals("52.5", location["lat"]!!.jsonPrimitive.content)

        val group = Json.parseToJsonElement(MessagePayload.GroupChat("g1", "Familie", "Hi", "12345678").encode()).jsonObject
        assertEquals("group_chat", group["type"]!!.jsonPrimitive.content)
        assertEquals("g1", group["groupId"]!!.jsonPrimitive.content)

        val call = Json.parseToJsonElement(
            MessagePayload.CallSignal("call-offer", "12345678", "87654321", "call-1", callType = "video", sdp = "v=0").encode(),
        ).jsonObject
        assertEquals("call-signal", call["type"]!!.jsonPrimitive.content)
        assertEquals("call-offer", call["event"]!!.jsonPrimitive.content)
        val data = call["data"]!!.jsonObject
        assertEquals("call-1", data["callId"]!!.jsonPrimitive.content)
        assertEquals("video", data["callType"]!!.jsonPrimitive.content)
        assertEquals("v=0", data["sdp"]!!.jsonPrimitive.content)
    }

    @Test
    fun payloadParsing() {
        assertEquals("text", PayloadParser.parse("Hallo Welt").type)
        assertEquals("Hallo Welt", PayloadParser.parse("Hallo Welt").text)
        val parsed = PayloadParser.parse("""{"type":"location","lat":1.5,"lon":2.5,"label":"Ort","address":"Adresse"}""")
        assertEquals("location", parsed.type)
        assertEquals(1.5, parsed.lat!!, 0.0001)
        assertEquals("Ort", parsed.label)
        assertEquals("[Standort]", PayloadParser.previewText(PayloadParser.parse("""{"type":"location","lat":1,"lon":2}""")))
        assertEquals("[Sprachnachricht]", PayloadParser.previewText(PayloadParser.parse("""{"type":"voice"}""")))
    }

    @Test
    fun retentionLogic() {
        assertEquals(RetentionMode.FOREVER, RetentionMode.fromWire("forever"))
        assertEquals(RetentionMode.VIEW_ONCE, RetentionMode.fromWire("view_once"))
        assertEquals(RetentionMode.DURATION, RetentionMode.fromWire("duration"))
        assertEquals(RetentionMode.FOREVER, RetentionMode.fromWire("unknown"))
        assertTrue(Retention.isValidDuration(3600))
        assertTrue(Retention.isValidDuration(2_592_000))
        assertFalse(Retention.isValidDuration(1234))
        assertEquals(1_000_000L + 3600_000L, Retention.expiresAt(1_000_000L, RetentionMode.DURATION, 3600))
        assertNull(Retention.expiresAt(1_000_000L, RetentionMode.FOREVER, 3600))
        assertTrue(Retention.isExpired(1000L, 1000L))
        assertFalse(Retention.isExpired(1001L, 1000L))
        assertFalse(Retention.isExpired(null, 1000L))
    }

    @Test
    fun lockoutPolicy() {
        assertEquals(0L, LockoutPolicy.lockoutDurationMs(4))
        assertEquals(30_000L, LockoutPolicy.lockoutDurationMs(5))
        assertEquals(60_000L, LockoutPolicy.lockoutDurationMs(6))
        assertEquals(120_000L, LockoutPolicy.lockoutDurationMs(7))
        assertEquals(30_000L, LockoutPolicy.remainingLockoutMs(5, 1000L, 1000L))
        assertEquals(10_000L, LockoutPolicy.remainingLockoutMs(5, 1000L, 21_000L))
        assertEquals(0L, LockoutPolicy.remainingLockoutMs(5, 1000L, 40_000L))
    }

    @Test
    fun lockStateMachine() {
        val loggedOut = LockStateMachine({ false }, { false })
        assertEquals(LockState.LoggedOut, loggedOut.initial())
        val needsPasscode = LockStateMachine({ true }, { false })
        assertEquals(LockState.NeedsPasscodeSetup, needsPasscode.initial())
        val locked = LockStateMachine({ true }, { true })
        assertEquals(LockState.Locked, locked.initial())
        assertEquals(LockState.Locked, locked.onBackground())
        assertEquals(LockState.Unlocked, locked.onUnlocked())
        assertEquals(LockState.LoggedOut, locked.onLoggedOut())
        assertEquals(LockState.Unlocked, locked.onPasscodeSet())
    }

    @Test
    fun errorMapping() {
        assertEquals("Nutzername, ID oder Passwort ist falsch.", ErrorMapper.httpMessage(401, "Invalid credentials"))
        assertEquals("Sitzung abgelaufen. Bitte erneut anmelden.", ErrorMapper.httpMessage(401, null))
        assertEquals("Die Datei ist zu groß (maximal 25 MB).", ErrorMapper.httpMessage(413, null))
        assertEquals("Keine Verbindung zum Server. Bitte prüfe deine Internetverbindung.", ErrorMapper.networkMessage(java.io.IOException("boom")))
        assertEquals("Eigene Meldung", ErrorMapper.httpMessage(400, "Eigene Meldung"))
    }
}
