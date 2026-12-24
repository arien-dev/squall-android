package com.aegischat.app

import com.aegischat.app.domain.MessagePayload
import com.aegischat.app.domain.PayloadParser
import com.aegischat.app.domain.SupportParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtendedFeaturesTest {
    @Test
    fun groupCallSignalRoundTrip() {
        val signal = MessagePayload.CallSignal(
            event = "call-offer",
            sender = "11111111",
            recipient = "22222222",
            callId = "group-g1-123",
            callType = "video",
            sdp = "v=0",
            groupId = "g1",
            groupName = "Team",
            groupCall = true,
            participants = listOf("11111111", "22222222", "33333333"),
        )
        val parsed = PayloadParser.parse(signal.encode())
        assertEquals("call-signal", parsed.type)
        assertEquals("call-offer", parsed.event)
        val data = parsed.data
        assertNotNull(data)
        assertEquals("group-g1-123", data!!.callId)
        assertEquals("g1", data.groupId)
        assertEquals("Team", data.groupName)
        assertEquals(true, data.groupCall)
        assertEquals(listOf("11111111", "22222222", "33333333"), data.participants)
        assertEquals("video", data.callType)
    }

    @Test
    fun regularCallSignalStaysBackwardCompatible() {
        val signal = MessagePayload.CallSignal(
            event = "call-answer",
            sender = "11111111",
            recipient = "22222222",
            callId = "c1",
            sdp = "v=0",
        )
        val encoded = Json.parseToJsonElement(signal.encode()).jsonObject
        val data = encoded["data"]!!.jsonObject
        assertFalse(data.containsKey("groupCall"))
        assertFalse(data.containsKey("participants"))
        val parsed = PayloadParser.parse(signal.encode())
        assertEquals("c1", parsed.data?.callId)
        assertEquals(null, parsed.data?.groupCall)
    }

    @Test
    fun supportParserParsesTicketAndMessageAliases() {
        val json = Json { ignoreUnknownKeys = true; isLenient = true }
        val ticketObj = json.parseToJsonElement(
            """{"ticket_id":"t-1","title":"Login-Problem","state":"pending","category":"account","updated_at":"2026-01-02T03:04:05Z"}""",
        ).jsonObject
        val ticket = SupportParser.parseTicket(ticketObj)
        assertNotNull(ticket)
        assertEquals("t-1", ticket!!.id)
        assertEquals("Login-Problem", ticket.subject)
        assertEquals("pending", ticket.status)
        assertEquals("account", ticket.category)
        assertTrue((ticket.updatedAt ?: 0L) > 0L)

        val supportMsg = SupportParser.parseMessage(
            json.parseToJsonElement(
                """{"id":"m1","ticket_id":"t-1","body":"Wir kümmern uns darum.","sender_type":"support","created_at":"2026-01-02T03:05:00Z"}""",
            ),
            "t-1",
        )
        assertNotNull(supportMsg)
        assertEquals("Wir kümmern uns darum.", supportMsg!!.message)
        assertTrue(supportMsg.fromSupport)

        val userMsg = SupportParser.parseMessage(
            json.parseToJsonElement(
                """{"id":"m2","text":"Danke!","from_support":false,"created_at":"2026-01-02T03:06:00Z"}""",
            ),
            "t-1",
        )
        assertNotNull(userMsg)
        assertFalse(userMsg!!.fromSupport)
        assertEquals("t-1", userMsg.ticketId)
    }

    @Test
    fun adminSupportTicketUsesTicketRefInsteadOfUserNumber() {
        val json = Json { ignoreUnknownKeys = true; isLenient = true }
        val obj = json.parseToJsonElement(
            """{"ticket_id":"id-1","ticket_ref":"SQ-2026-0042","ticket_status":"in_progress","ciphertext":"abc","subject":"Hilfe"}""",
        ).jsonObject
        val ticket = json.decodeFromString(com.aegischat.app.domain.AdminSupportTicket.serializer(), obj.toString())
        assertEquals("SQ-2026-0042", ticket.displayRef)
        assertEquals("in_progress", ticket.effectiveStatus)
        assertEquals("id-1", ticket.effectiveId)
        assertEquals(null, ticket.userNumber)
    }

    @Test
    fun supportParserIgnoresGarbage() {
        val json = Json
        assertEquals(null, SupportParser.parseTicket(json.parseToJsonElement("\"nope\"")))
        assertEquals(null, SupportParser.parseTicket(json.parseToJsonElement("{}")))
        assertEquals(null, SupportParser.parseMessage(json.parseToJsonElement("{}"), "t"))
    }
}
