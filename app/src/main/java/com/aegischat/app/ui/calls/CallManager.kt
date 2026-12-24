package com.aegischat.app.ui.calls

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.aegischat.app.data.local.SettingsStore
import com.aegischat.app.data.session.ChatRepository
import com.aegischat.app.data.session.RealtimeUpdate
import com.aegischat.app.domain.MessagePayload
import com.aegischat.app.domain.ParsedPayload
import com.aegischat.app.service.CallForegroundService
import com.aegischat.app.notifications.IncomingCallRinger
import com.aegischat.app.notifications.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.util.UUID

sealed class CallState {
    data object Idle : CallState()
    data class Incoming(
        val callId: String,
        val peer: String,
        val callType: String,
        val sdp: String,
        val receivedAt: Long,
    ) : CallState()
    data class Outgoing(
        val callId: String,
        val peer: String,
        val callType: String,
    ) : CallState()
    data class Active(
        val callId: String,
        val peer: String,
        val callType: String,
    ) : CallState()
}

data class CallUiFlags(
    val muted: Boolean = false,
    val speakerOn: Boolean = false,
    val videoEnabled: Boolean = true,
    val frontCamera: Boolean = true,
    val voiceMaskEnabled: Boolean = false,
    val statusText: String? = null,
)

/**
 * 1:1 audio/video calls via WebRTC. Signaling is sent as encrypted call-signal messages
 * through the existing chat message pipeline.
 */
class CallManager(
    private val context: Context,
    private val repository: ChatRepository,
    private val settings: SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val _state = MutableStateFlow<CallState>(CallState.Idle)
    val state: StateFlow<CallState> = _state

    private val _flags = MutableStateFlow(CallUiFlags())
    val flags: StateFlow<CallUiFlags> = _flags

    private val _remoteVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val remoteVideoTrack: StateFlow<VideoTrack?> = _remoteVideoTrack

    private val _localVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val localVideoTrack: StateFlow<VideoTrack?> = _localVideoTrack

    private val _eglContext = MutableStateFlow<EglBase.Context?>(null)
    val eglContext: StateFlow<EglBase.Context?> = _eglContext

    private val _elapsedSeconds = MutableStateFlow(0)
    val elapsedSeconds: StateFlow<Int> = _elapsedSeconds

    private var factory: PeerConnectionFactory? = null
    private var voiceMaskFactory: VoiceMaskFactory? = null
    private var eglBase: EglBase? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var capturer: CameraVideoCapturer? = null
    private var surfaceHelper: SurfaceTextureHelper? = null

    private val pendingCandidates = mutableListOf<IceCandidate>()
    private var remoteDescriptionSet = false
    private var timeoutJob: Job? = null
    private var elapsedJob: Job? = null
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var senderNumber: String = ""
    private var callType: String = "audio"

    /** Set by AppContainer so an incoming 1:1 call can be rejected as busy during a group call. */
    var isGroupCallBusy: () -> Boolean = { false }

    init {
        scope.launch {
            repository.updates.collect { update ->
                if (update is RealtimeUpdate.CallSignal) {
                    handleSignal(update.payload)
                }
            }
        }
    }

    fun onResume() {
        scope.launch { runCatching { repository.syncPending() } }
    }

    // ------------------------------------------------------------ outgoing

    fun startCall(peer: String, type: String) {
        if (_state.value != CallState.Idle) return
        val session = repository.session ?: return
        senderNumber = settings.lastSenderNumber.value?.takeIf { repository.isOwnNumber(it) } ?: session.mainNumber
        callType = type
        val callId = UUID.randomUUID().toString()
        createPeerConnection()
        addLocalTracks(type)
        requestAudioFocus()
        startForeground(type)
        _state.value = CallState.Outgoing(callId, peer, type)
        _flags.value = CallUiFlags(videoEnabled = type == "video")
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(45_000)
            if (_state.value is CallState.Outgoing && (_state.value as CallState.Outgoing).callId == callId) {
                sendSignal(peer, "call-end", callId, reason = "timeout")
                cleanup()
            }
        }
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (type == "video") "true" else "false"))
        }
        peerConnection?.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription) {
                peerConnection?.setLocalDescription(SimpleSdpObserver(), desc)
                scope.launch {
                    val result = repository.sendCallSignal(
                        peer = peer,
                        senderNumber = senderNumber,
                        signal = MessagePayload.CallSignal(
                            event = "call-offer",
                            sender = senderNumber,
                            recipient = peer,
                            callId = callId,
                            callType = type,
                            sdp = desc.description,
                        ),
                    )
                    if (result.isFailure) {
                        _flags.value = _flags.value.copy(statusText = result.exceptionOrNull()?.message)
                        cleanup()
                    }
                }
            }
        }, constraints)
    }

    // ------------------------------------------------------------ incoming

    private fun handleSignal(payload: ParsedPayload) {
        if (payload.type != "call-signal") return
        val data = payload.data ?: return
        if (data.groupCall == true) return
        val callId = data.callId.ifBlank { return }
        val sender = payload.sender ?: return
        val recipient = payload.recipient ?: ""
        val session = repository.session ?: return
        val own = if (sender == session.mainNumber || repository.isOwnNumber(sender)) true else false
        val peer = if (own) recipient else sender
        if (own) {
            // Signals we sent ourselves are only relevant if they were sent from another device/session.
            return
        }
        when (payload.event) {
            "call-offer" -> {
                val current = _state.value
                if (current == CallState.Idle && isGroupCallBusy()) {
                    scope.launch { sendSignal(peer, "call-end", callId, reason = "busy") }
                    return
                }
                if (current == CallState.Idle) {
                    callType = data.callType ?: "audio"
                    senderNumber = session.mainNumber
                    val offerAge = System.currentTimeMillis() - (repository.lastCallOfferCreatedAt ?: System.currentTimeMillis())
                    if (offerAge > 45_000L) {
                        val staleId = repository.lastCallOfferMessageId
                        if (staleId != null) scope.launch(Dispatchers.IO) { runCatching { repository.deleteCallSignalMessage(staleId) } }
                        return
                    }
                    _state.value = CallState.Incoming(callId, peer, callType, data.sdp ?: "", System.currentTimeMillis())
                    startRinging()
                    IncomingCallRinger.start(context)
                    val notif = (context.applicationContext as? com.aegischat.app.SquallApp)?.container?.notifications
                    val msgId = repository.lastCallOfferMessageId
                    notif?.showIncomingCallNotification(msgId, null, null, null)
                    runCatching {
                        context.startActivity(
                            com.aegischat.app.ui.calls.CallActivity.intent(context, CallActivity.ACTION_OPEN, msgId, null, null, null),
                        )
                    }
                    timeoutJob?.cancel()
                    timeoutJob = scope.launch {
                        delay(45_000)
                        val st = _state.value
                        if (st is CallState.Incoming && st.callId == callId) {
                            sendSignal(peer, "call-end", callId, reason = "cancelled")
                            repository.saveCallEvent(peer, callType, "missed", 0)
                            cleanup()
                        }
                    }
                } else if ((current as? CallState.Incoming)?.callId != callId) {
                    val busyPeer = peer
                    scope.launch { sendSignal(busyPeer, "call-end", callId, reason = "busy") }
                }
            }
            "call-answer" -> {
                val current = _state.value
                if (current is CallState.Outgoing && current.callId == callId) {
                    val answer = SessionDescription(SessionDescription.Type.ANSWER, data.sdp ?: return)
                    peerConnection?.setRemoteDescription(SimpleSdpObserver(), answer)
                    remoteDescriptionSet = true
                    drainCandidates()
                    timeoutJob?.cancel()
                    _state.value = CallState.Active(callId, peer, callType)
                    startElapsedTimer()
                }
            }
            "call-ice-candidate" -> {
                val current = _state.value
                if (current is CallState.Outgoing && current.callId == callId ||
                    current is CallState.Active && current.callId == callId
                ) {
                    val candidate = parseCandidate(data.candidate) ?: return
                    if (remoteDescriptionSet) peerConnection?.addIceCandidate(candidate)
                    else pendingCandidates.add(candidate)
                }
            }
            "call-end" -> {
                val current = _state.value
                val matches = when (current) {
                    is CallState.Incoming -> current.callId == callId
                    is CallState.Outgoing -> current.callId == callId
                    is CallState.Active -> current.callId == callId
                    else -> false
                }
                if (matches) {
                    val reason = data.reason
                    if (reason == "busy") _flags.value = _flags.value.copy(statusText = "Besetzt")
                    cleanup()
                }
            }
        }
    }

    fun acceptIncoming() {
        val incoming = _state.value as? CallState.Incoming ?: return
        stopRinging()
        IncomingCallRinger.stop()
        repository.lastCallOfferMessageId?.let { id -> scope.launch(Dispatchers.IO) { runCatching { repository.deleteCallSignalMessage(id) } } }
        timeoutJob?.cancel()
        callType = incoming.callType
        createPeerConnection()
        addLocalTracks(incoming.callType)
        requestAudioFocus()
        val offer = SessionDescription(SessionDescription.Type.OFFER, incoming.sdp)
        peerConnection?.setRemoteDescription(SimpleSdpObserver(), offer)
        remoteDescriptionSet = true
        drainCandidates()
        if (!settings.readReceipts.value) Unit
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (incoming.callType == "video") "true" else "false"))
        }
        peerConnection?.createAnswer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription) {
                peerConnection?.setLocalDescription(SimpleSdpObserver(), desc)
                scope.launch {
                    repository.sendCallSignal(
                        peer = incoming.peer,
                        senderNumber = senderNumber,
                        signal = MessagePayload.CallSignal(
                            event = "call-answer",
                            sender = senderNumber,
                            recipient = incoming.peer,
                            callId = incoming.callId,
                            sdp = desc.description,
                        ),
                    )
                }
            }
        }, constraints)
        startForeground(incoming.callType)
        _state.value = CallState.Active(incoming.callId, incoming.peer, incoming.callType)
        _flags.value = CallUiFlags(videoEnabled = incoming.callType == "video")
        startElapsedTimer()
    }

    fun rejectIncoming() {
        val incoming = _state.value as? CallState.Incoming ?: return
        sendSignal(incoming.peer, "call-end", incoming.callId, reason = "declined")
        IncomingCallRinger.stop()
        cleanup()
    }

    fun endCall() {
        val current = _state.value
        val callId = when (current) {
            is CallState.Incoming -> current.callId
            is CallState.Outgoing -> current.callId
            is CallState.Active -> current.callId
            else -> null
        }
        val peer = when (current) {
            is CallState.Incoming -> current.peer
            is CallState.Outgoing -> current.peer
            is CallState.Active -> current.peer
            else -> null
        }
        if (callId != null && peer != null) {
            sendSignal(peer, "call-end", callId, reason = "hangup")
            if (current is CallState.Active) {
                scope.launch(Dispatchers.IO) { runCatching { repository.saveCallEvent(peer, callType, "ended", _elapsedSeconds.value) } }
            }
        }
        cleanup()
    }

    // ------------------------------------------------------------ controls

    fun toggleMute() {
        val muted = !_flags.value.muted
        audioTrack?.setEnabled(!muted)
        _flags.value = _flags.value.copy(muted = muted)
    }

    fun toggleSpeaker() {
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return
        val on = !_flags.value.speakerOn
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = on
        _flags.value = _flags.value.copy(speakerOn = on)
    }

    fun switchCamera() {
        val cam = capturer ?: return
        cam.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                _flags.value = _flags.value.copy(frontCamera = isFrontCamera)
            }
            override fun onCameraSwitchError(errorDescription: String?) {}
        })
    }

    fun toggleVideo() {
        val enabled = !_flags.value.videoEnabled
        videoTrack?.setEnabled(enabled)
        _flags.value = _flags.value.copy(videoEnabled = enabled)
    }

    fun toggleVoiceMask() {
        val enabled = !_flags.value.voiceMaskEnabled
        voiceMaskFactory?.setEnabled(enabled)
        _flags.value = _flags.value.copy(voiceMaskEnabled = enabled)
    }

    // ------------------------------------------------------------ WebRTC setup

    private fun ensureFactory(): PeerConnectionFactory {
        factory?.let { return it }
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .createInitializationOptions(),
        )
        val egl = EglBase.create()
        eglBase = egl
        _eglContext.value = egl.eglBaseContext
        val encoder = DefaultVideoEncoderFactory(egl.eglBaseContext, true, true)
        val decoder = DefaultVideoDecoderFactory(egl.eglBaseContext)
        val maskFactory = VoiceMaskFactory(context)
        maskFactory.setEnabled(_flags.value.voiceMaskEnabled)
        voiceMaskFactory = maskFactory
        val builder = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoder)
            .setVideoDecoderFactory(decoder)
        val created = maskFactory.applyTo(builder).createPeerConnectionFactory()
        factory = created
        return created
    }

    private fun createPeerConnection() {
        val pcFactory = ensureFactory()
        val turn = repository.currentTurnCredentials()
        val iceServers = turn.iceServers.mapNotNull { server ->
            runCatching {
                val builder = PeerConnection.IceServer.builder(server.urls)
                server.username?.takeIf { it.isNotBlank() }?.let { builder.setUsername(it) }
                server.credential?.takeIf { it.isNotBlank() }?.let { builder.setPassword(it) }
                builder.createIceServer()
            }.getOrNull()
        }
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            iceTransportsType = if (turn.relayRecommended) {
                PeerConnection.IceTransportsType.RELAY
            } else {
                PeerConnection.IceTransportsType.ALL
            }
        }
        remoteDescriptionSet = false
        pendingCandidates.clear()
        peerConnection = pcFactory.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate == null) return
                scope.launch { sendIceCandidate(candidate) }
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {
                stream?.videoTracks?.firstOrNull()?.let { _remoteVideoTrack.value = it }
            }
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(channel: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                receiver?.track()?.let { track ->
                    if (track is VideoTrack) _remoteVideoTrack.value = track
                }
            }
            override fun onRemoveTrack(receiver: RtpReceiver?) {}
            override fun onTrack(transceiver: RtpTransceiver?) {
                (transceiver?.receiver?.track() as? VideoTrack)?.let { _remoteVideoTrack.value = it }
            }
        })
    }

    private fun addLocalTracks(type: String) {
        val pcFactory = ensureFactory()
        val pc = peerConnection ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("DtlsSrtpKeyAgreement", "true"))
        }
        val aSource = pcFactory.createAudioSource(constraints)
        val aTrack = pcFactory.createAudioTrack("audio0", aSource)
        audioSource = aSource
        audioTrack = aTrack
        pc.addTrack(aTrack, listOf("stream0"))
        if (type == "video") {
            val vSource = pcFactory.createVideoSource(false)
            val vTrack = pcFactory.createVideoTrack("video0", vSource)
            videoSource = vSource
            videoTrack = vTrack
            _localVideoTrack.value = vTrack
            pc.addTrack(vTrack, listOf("stream0"))
            startCapture(vSource)
        }
    }

    private fun startCapture(vSource: VideoSource) {
        try {
            val eglContext = eglBase?.eglBaseContext ?: return
            val enumerator = Camera2Enumerator(context)
            val names = enumerator.deviceNames
            val front = names.firstOrNull { enumerator.isFrontFacing(it) } ?: names.firstOrNull() ?: return
            val cameraCapturer = enumerator.createCapturer(front, null) ?: return
            capturer = cameraCapturer
            val helper = SurfaceTextureHelper.create("SquallCaptureThread", eglContext)
            surfaceHelper = helper
            cameraCapturer.initialize(helper, context, vSource.capturerObserver)
            cameraCapturer.startCapture(1280, 720, 30)
        } catch (e: Exception) {
            _flags.value = _flags.value.copy(statusText = "Kamera nicht verfügbar")
        }
    }

    private fun sendIceCandidate(candidate: IceCandidate) {
        val current = _state.value
        val (peer, callId) = when (current) {
            is CallState.Outgoing -> current.peer to current.callId
            is CallState.Active -> current.peer to current.callId
            else -> return
        }
        val candidateJson = buildJsonObject {
            put("candidate", candidate.sdp)
            put("sdpMid", candidate.sdpMid ?: "")
            put("sdpMLineIndex", candidate.sdpMLineIndex)
        }
        scope.launch {
            repository.sendCallSignal(
                peer = peer,
                senderNumber = senderNumber,
                signal = MessagePayload.CallSignal(
                    event = "call-ice-candidate",
                    sender = senderNumber,
                    recipient = peer,
                    callId = callId,
                    candidate = candidateJson,
                ),
            )
        }
    }

    private fun parseCandidate(element: kotlinx.serialization.json.JsonElement?): IceCandidate? {
        val obj = element as? JsonObject ?: return null
        val sdp = obj["candidate"]?.jsonPrimitive?.contentOrNull ?: return null
        val mid = obj["sdpMid"]?.jsonPrimitive?.contentOrNull ?: ""
        val line = obj["sdpMLineIndex"]?.jsonPrimitive?.intOrNull ?: 0
        return IceCandidate(mid, line, sdp)
    }

    private fun drainCandidates() {
        val pc = peerConnection ?: return
        pendingCandidates.forEach { pc.addIceCandidate(it) }
        pendingCandidates.clear()
    }

    private fun sendSignal(peer: String, event: String, callId: String, reason: String? = null, sdp: String? = null) {
        val session = repository.session ?: return
        val sender = senderNumber.ifBlank { session.mainNumber }
        scope.launch {
            runCatching {
                repository.sendCallSignal(
                    peer = peer,
                    senderNumber = sender,
                    signal = MessagePayload.CallSignal(
                        event = event,
                        sender = sender,
                        recipient = peer,
                        callId = callId,
                        reason = reason,
                        sdp = sdp,
                    ),
                )
            }
        }
    }

    // ------------------------------------------------------------ audio / ring / cleanup

    private fun startForeground(type: String) {
        runCatching { CallForegroundService.start(context, type) }
    }

    private fun stopForeground() {
        runCatching { CallForegroundService.stop(context) }
    }

    private fun requestAudioFocus() {
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAcceptsDelayedFocusGain(false)
                .build()
            audioManager.requestAudioFocus(request)
            audioFocusRequest = request
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        }
        @Suppress("DEPRECATION")
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = false
        _flags.value = _flags.value.copy(speakerOn = false)
    }

    private fun releaseAudioFocus() {
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(null)
        }
        audioFocusRequest = null
        @Suppress("DEPRECATION")
        audioManager.mode = AudioManager.MODE_NORMAL
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = false
    }

    private fun startRinging() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(context.applicationContext, uri)?.apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isLooping = true
                play()
            }
        } catch (e: Exception) {
            // ignore ringtone errors
        }
        try {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(VibratorManager::class.java))?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator = vib
            val pattern = longArrayOf(0, 800, 400, 800)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vib?.vibrate(pattern, 0)
            }
        } catch (e: Exception) {
            // ignore vibration errors
        }
    }

    private fun stopRinging() {
        runCatching { ringtone?.stop() }
        ringtone = null
        runCatching { vibrator?.cancel() }
        vibrator = null
    }

    private fun startElapsedTimer() {
        elapsedJob?.cancel()
        _elapsedSeconds.value = 0
        elapsedJob = scope.launch {
            while (true) {
                delay(1000)
                _elapsedSeconds.value = _elapsedSeconds.value + 1
            }
        }
    }

    private fun cleanup() {
        timeoutJob?.cancel()
        timeoutJob = null
        elapsedJob?.cancel()
        elapsedJob = null
        stopRinging()
        IncomingCallRinger.stop()
        stopForeground()
        releaseAudioFocus()
        runCatching { capturer?.stopCapture() }
        runCatching { capturer?.dispose() }
        capturer = null
        runCatching { surfaceHelper?.dispose() }
        surfaceHelper = null
        runCatching { videoTrack?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { audioTrack?.dispose() }
        runCatching { audioSource?.dispose() }
        videoTrack = null
        videoSource = null
        audioTrack = null
        audioSource = null
        _localVideoTrack.value = null
        _remoteVideoTrack.value = null
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
        remoteDescriptionSet = false
        pendingCandidates.clear()
        _elapsedSeconds.value = 0
        _flags.value = CallUiFlags()
        _state.value = CallState.Idle
    }

    fun release() {
        cleanup()
        runCatching { voiceMaskFactory?.release() }
        voiceMaskFactory = null
        runCatching { factory?.dispose() }
        factory = null
        runCatching { eglBase?.release() }
        eglBase = null
        _eglContext.value = null
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) {}
        override fun onSetFailure(error: String?) {}
    }
}
