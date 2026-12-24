package com.aegischat.app

import com.aegischat.app.data.api.ApiClient
import com.aegischat.app.data.api.ApiException
import com.aegischat.app.data.api.SessionRevokedException
import com.aegischat.app.data.api.UnauthorizedException
import com.aegischat.app.data.crypto.CryptoEngine
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

/** Tests ApiClient + E2EE pipeline against a local fake HTTP server (no production calls). */
class ApiClientFakeTest {
    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val lastAuth = AtomicReference<String?>(null)
    private val lastBody = AtomicReference<String>("")
    private val lastPath = AtomicReference<String>("")
    private val lastMethod = AtomicReference<String>("")
    private var unauthorizedCalls = 0

    private lateinit var api: ApiClient

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            lastPath.set(exchange.requestURI.toString())
            lastMethod.set(exchange.requestMethod)
            lastAuth.set(exchange.requestHeaders.getFirst("Authorization"))
            lastBody.set(exchange.requestBody.readBytes().toString(Charsets.UTF_8))
            val path = exchange.requestURI.path
            val (status, response) = when {
                path == "/api/auth/login" -> 200 to """{"user":{"id":"u1","username":"alice","main_number":"12345678"},"profile":{"id":"u1","username":"alice","main_number":"12345678","display_name":"Alice","read_receipts_enabled":true,"public_key":"pk"},"access_token":"token-abc"}"""
                path == "/api/profiles/update" -> 200 to """[{"id":"u1","username":"alice","main_number":"12345678","display_name":"Alice Neu","read_receipts_enabled":false}]"""
                path == "/api/chats" && lastAuth.get() == "Bearer expired" -> 401 to """{"error":"unauthorized"}"""
                path == "/api/chats" -> 200 to """{"chats":[{"room_id":"r1","peer":"87654321","last_message_at":"2026-01-01T10:00:00Z","message_count":2,"retention_mode":"forever","retention_seconds":null}]}"""
                path == "/api/profiles/resolve" -> 404 to "{}"
                path == "/api/messages" && exchange.requestMethod == "POST" -> {
                    val body = lastBody.get()
                    val obj = Json.parseToJsonElement(body).jsonObject
                    val payload = obj["encrypted_payload"]?.jsonPrimitive?.contentOrNull ?: ""
                    // echo back as message
                    200 to """{"id":"m1","room_id":"r1","sender_id":"u1","recipient_id":"u2","sender_number":"12345678","recipient_number":"87654321","encrypted_payload":${JsonPrimitive(payload)},"created_at":"2026-01-01T10:00:00Z","view_once":false}"""
                }
                path == "/api/upload" -> 200 to """{"file_url":"/api/files/files/u1.bin","file_id":"files/u1.bin"}"""
                path == "/api/messages/pending" -> 200 to """{"messages":[]}"""
                path == "/api/error" -> 400 to """{"error":"Ungültige Anfrage"}"""
                path == "/api/unauthorized" -> 401 to """{"error":"unauthorized"}"""
                path == "/api/forbidden" -> 403 to """{"error":"forbidden"}"""
                path == "/api/revoked" -> 400 to """{"error":"session_revoked"}"""
                path == "/api/ws-ticket" -> 200 to """{"ticket":"ticket-123"}"""
                path == "/api/turn-credentials" -> 200 to """{"iceServers":[{"urls":["turn:turn.squall.test:3478"],"username":"u","credential":"c"}],"relayRecommended":true}"""
                path == "/api/avatar" -> 200 to """{"avatar_url":"/api/avatars/u1"}"""
                path == "/api/avatars/u1" -> 200 to """avatar-bytes"""
                else -> 404 to """{"error":"not found"}"""
            }
            val bytes = response.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
        api = ApiClient(baseUrl, ApiClient.defaultHttpClient(), onUnauthorized = { unauthorizedCalls++ })
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun loginParsesResponseAndSendsFields() {
        val result = api.login("alice", "secret")
        assertEquals("token-abc", result.accessToken)
        assertEquals("12345678", result.user.mainNumber)
        assertEquals("Alice", result.profile.displayName)
        assertTrue(lastBody.get().contains("\"identifier\":\"alice\""))
        assertTrue(lastBody.get().contains("\"password\":\"secret\""))
    }

    @Test
    fun bearerTokenIsSent() {
        api.tokenProvider = { "token-abc" }
        api.getChats()
        assertEquals("Bearer token-abc", lastAuth.get())
        assertEquals("/api/chats", lastPath.get())
    }

    @Test
    fun unauthorizedCallsCallbackAndThrows() {
        api.tokenProvider = { "expired" }
        try {
            api.getChats()
            fail("expected UnauthorizedException")
        } catch (e: UnauthorizedException) {
            assertEquals(1, unauthorizedCalls)
        }
    }

    @Test
    fun serverErrorIsMappedToGermanMessage() {
        try {
            api.resolveProfile(number = "x")
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.message!!.contains("Nicht gefunden"))
        }
    }

    @Test
    fun profileUpdateAcceptsArrayResponse() {
        api.tokenProvider = { "token" }
        val profile = api.updateProfile(mapOf("display_name" to JsonPrimitive("Alice Neu")))
        assertEquals("Alice Neu", profile.displayName)
        assertEquals(false, profile.readReceiptsEnabled)
        assertEquals("PATCH", lastMethod.get())
    }

    @Test
    fun chatsParsing() {
        val chats = api.getChats()
        assertEquals(1, chats.size)
        assertEquals("r1", chats[0].roomId)
        assertEquals("87654321", chats[0].peerString)
        assertNotNull(chats[0].lastMessageAtMillis)
    }

    @Test
    fun encryptedSendRoundTripThroughFakeApi() = runBlocking {
        // Simulates the repository's E2EE send path without Room.
        val alice = CryptoEngine.generateKeyPair()
        val bob = CryptoEngine.generateKeyPair()
        val shared = CryptoEngine.deriveSharedKey(alice.privateJwkJson, bob.publicKeyB64)
        val payload = CryptoEngine.encryptPayload("Hallo Bob", shared)
        val response = api.sendMessage("12345678", "87654321", payload)
        assertNotNull(response)
        val encryptedBack = response!!.payloadString
        assertEquals("Hallo Bob", CryptoEngine.decryptPayload(encryptedBack, shared))
        // Bob can derive the same key from his private key and Alice's public key
        val bobShared = CryptoEngine.deriveSharedKey(bob.privateJwkJson, alice.publicKeyB64)
        assertEquals("Hallo Bob", CryptoEngine.decryptPayload(encryptedBack, bobShared))
    }

    @Test
    fun sessionRevokedOnForbiddenOrEventLogsOut() {
        api.tokenProvider = { "expired" }
        try {
            api.requestForTest("/api/revoked")
            fail("expected SessionRevokedException")
        } catch (e: SessionRevokedException) {
            assertEquals("session_revoked", e.serverError)
        }
        val before = unauthorizedCalls
        try {
            api.requestForTest("/api/forbidden")
            fail("expected UnauthorizedException")
        } catch (e: UnauthorizedException) {
            assertEquals(403, e.statusCode)
            assertEquals(before + 1, unauthorizedCalls)
        }
    }

    @Test
    fun wsTicketAndTurnCredentialsUseAuthenticatedEndpoints() {
        api.tokenProvider = { "token-abc" }
        assertEquals("ticket-123", api.createWsTicket())
        assertEquals("/api/ws-ticket", lastPath.get())
        assertEquals("Bearer token-abc", lastAuth.get())
        val turn = api.turnCredentials()
        assertEquals(1, turn.iceServers.size)
        assertEquals(listOf("turn:turn.squall.test:3478"), turn.iceServers[0].urls)
        assertEquals("u", turn.iceServers[0].username)
        assertEquals("c", turn.iceServers[0].credential)
        assertTrue(turn.relayRecommended)
        assertEquals("Bearer token-abc", lastAuth.get())
    }

    @Test
    fun avatarUploadAndAuthenticatedDownload() {
        api.tokenProvider = { "token-abc" }
        val url = api.uploadAvatar(ByteArray(100) { 1 }, "image/png")
        assertEquals("/api/avatars/u1", url)
        assertEquals("POST", lastMethod.get())
        assertEquals("Bearer token-abc", lastAuth.get())
        try {
            api.uploadAvatar(ByteArray(512 * 1024 + 1), "image/png")
            fail("expected ApiException for oversized avatar")
        } catch (e: ApiException) {
            assertTrue(e.message.contains("512"))
        }
        try {
            api.uploadAvatar(ByteArray(10), "application/octet-stream")
            fail("expected ApiException for non-image")
        } catch (e: ApiException) {
            assertTrue(e.message.contains("Bild"))
        }
        val bytes = api.downloadAvatarPath("/api/avatars/u1")
        assertEquals("avatar-bytes", bytes.toString(Charsets.UTF_8))
        assertEquals("Bearer token-abc", lastAuth.get())
        try {
            api.downloadAvatarPath("https://evil.example/a.png")
            fail("expected ApiException for external avatar")
        } catch (e: ApiException) {
            assertTrue(e.message.contains("Avatar"))
        }
    }

    @Test
    fun uploadReturnsFileUrl() {
        val response = api.uploadFile(ByteArray(100) { 1 }, "files") { progress ->
            assertTrue(progress >= 0f && progress <= 1f)
        }
        assertEquals("/api/files/files/u1.bin", response.fileUrl)
        assertEquals("files/u1.bin", response.fileId)
        assertTrue(lastPath.get().contains("folder=files"))
    }
}
