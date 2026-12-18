package com.aegischat.app.data.ws

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

data class WsEvent(val type: String, val payload: JsonObject)

class RealtimeClient(
    private val httpClient: OkHttpClient,
    private val wsUrl: String,
    private val tokenProvider: () -> String?,
    private val scope: CoroutineScope,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val _events = MutableSharedFlow<WsEvent>(extraBufferCapacity = 128)
    val events: SharedFlow<WsEvent> = _events

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected

    private var socket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var heartbeatJob: Job? = null
    private var manualClose = false
    private var backoffMs = 1_000L
    private var connecting = false

    fun connect() {
        val token = tokenProvider()?.takeIf { it.isNotBlank() } ?: return
        if (connecting || _connected.value) return
        manualClose = false
        connecting = true
        val request = Request.Builder()
            .url(wsUrl)
            .header("Authorization", "Bearer $token")
            .build()
        socket = httpClient.newWebSocket(request, listener)
    }

    fun reconnectNow() {
        if (manualClose) return
        reconnectJob?.cancel()
        backoffMs = 1_000L
        if (_connected.value) return
        connecting = false
        socket?.cancel()
        socket = null
        connect()
    }

    fun disconnect() {
        manualClose = true
        reconnectJob?.cancel()
        heartbeatJob?.cancel()
        connecting = false
        _connected.value = false
        socket?.close(1000, "logout")
        socket = null
    }

    fun sendTyping(recipientNumber: String) {
        val payload = buildJsonObject {
            put("type", "typing")
            put("recipient_number", recipientNumber)
        }
        socket?.send(payload.toString())
    }

    fun sendPing() {
        socket?.send(buildJsonObject { put("type", "ping") }.toString())
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && _connected.value) {
                delay(25_000)
                if (_connected.value) sendPing()
            }
        }
    }

    private fun scheduleReconnect() {
        if (manualClose) return
        reconnectJob?.cancel()
        val wait = backoffMs
        backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
        reconnectJob = scope.launch {
            delay(wait)
            connecting = false
            connect()
        }
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            connecting = false
            backoffMs = 1_000L
            _connected.value = true
            startHeartbeat()
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            try {
                val obj = json.parseToJsonElement(text).jsonObject
                val type = obj["type"]?.toString()?.trim('"') ?: return
                if (type == "pong") return
                _events.tryEmit(WsEvent(type, obj))
            } catch (e: Exception) {
                // ignore malformed frames
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            connecting = false
            _connected.value = false
            heartbeatJob?.cancel()
            scheduleReconnect()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            connecting = false
            _connected.value = false
            heartbeatJob?.cancel()
            scheduleReconnect()
        }
    }
}
