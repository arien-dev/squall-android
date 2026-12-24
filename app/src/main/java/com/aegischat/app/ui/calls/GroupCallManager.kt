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
import com.aegischat.app.domain.Group
import com.aegischat.app.domain.MessagePayload
import com.aegischat.app.domain.ParsedPayload
import com.aegischat.app.service.CallForegroundService
import com.aegischat.app.notifications.IncomingCallRinger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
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
import java.util.concurrent.ConcurrentHashMap

sealed class GroupCallState {
    data object Idle : GroupCallState()
    data class Incoming(
        val groupId: String,
        val groupName: String,
        val callId: String,
        val callType: String,
        val sender: String,
        val sdp: String,
        val participants: List<String>,
        val receivedAt: Long,
    ) : GroupCallState()
    data class Outgoing(
        val groupId: String,
        val groupName: String,
        val callId: String,
        val callType: String,
        val participants: List<String>,
    ) : GroupCallState()
    data class Active(
        val groupId: String,
        val groupName: String,
        val callId: String,
        val callType: String,
        val participants: List<String>,
    ) : GroupCallState()
}

data class GroupCallUiFlags(
    val muted: Boolean = false,
    val speakerOn: Boolean = false,
    val videoEnabled: Boolean = false,
    val frontCamera: Boolean = true,
    val voiceMaskEnabled: Boolean = false,
    val statusText: String? = null,
)

/**
 * Group calls are implemented as a WebRTC mesh directly between the group members. Signaling is
 * carried as encrypted `call-signal` chat messages (extended with groupCall/groupId/participants),
 * so no server-side SFU or protocol change is required beyond optional support for the extra
 * fields. The service worker only has to store/forward the encrypted messages as before.
 */
class GroupCallManager(
    private val context: Context,
    private val repository: ChatRepository,
    private val settings: SettingsStore,
    private val isSingleCallBusy: () -> Boolean,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<GroupCallState>(GroupCallState.Idle)
    val state: StateFlow<GroupCallState> = _state

    private val _flags = MutableStateFlow(GroupCallUiFlags())
    val flags: StateFlow<GroupCallUiFlags> = _flags

    private val _remoteVideoTracks = MutableStateFlow<Map<String, VideoTrack>>(emptyMap())
    val remoteVideoTracks: StateFlow<Map<String, VideoTrack>> = _remoteVideoTracks

    private val _localVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val localVideoTrack: StateFlow<VideoTrack?> = _localVideoTrack

    private val _eglContext = MutableStateFlow<EglBase.Context?>(null)
    val eglContext: StateFlow<EglBase.Context?> = _eglContext

    private val _elapsedSeconds = MutableStateFlow(0)
    val elapsedSeconds: StateFlow<Int> = _elapsedSeconds

    private class PeerSession(
        val peer: String,
        val pc: PeerConnection,
    ) {
        val pendingCandidates = mutableListOf<IceCandidate>()
        var remoteDescriptionSet = false
    }

    private val peers = ConcurrentHashMap<String, PeerSession>()
    private val pendingOffers = LinkedHashMap<String, String>()

    private var factory: PeerConnectionFactory? = null
    private var voiceMaskFactory: VoiceMaskFactory? = null
    private var eglBase: EglBase? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var capturer: CameraVideoCapturer? = null
    private var surfaceHelper: SurfaceTextureHelper? = null

    private var senderNumber: String = ""
    private var callType: String = "audio"
    private var currentCallId: String = ""
    private var groupId: String = ""
    private var groupName: String = ""
    private var participants: List<String> = emptyList()

    private var timeoutJob: Job? = null
    private var elapsedJob: Job? = null
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    init {
        scope.launch {
            repository.updates.collect { update ->
                if (update is RealtimeUpdate.CallSignal) {
                    val data = update.payload.data
                    val isGroup = update.payload.type == "call-signal" && (data?.groupCall == true || !data?.groupId.isNullOrBlank())
                    if (isGroup) {
                        handleSignal(update.payload)
                    }
                }
            }
        }
    }

    fun onResume() {
        if (_state.value != GroupCallState.Idle) {
            runCatching { CallForegroundService.start(context, callType) }
        }
    }

    // ------------------------------------------------------------ outgoing

    fun startGroupCall(group: Group, type: String) {
        if (_state.value != GroupCallState.Idle || isSingleCallBusy()) return
        val session = repository.session ?: return
        val own = settings.lastSenderNumber.value?.takeIf { repository.isOwnNumber(it) } ?: session.mainNumber
        val others = group.members
            .map { it.trim() }
            .filter { it.isNotBlank() && it != own && !repository.isOwnNumber(it) }
            .distinct()
        if (others.isEmpty()) {
            _flags.value = _flags.value.copy(statusText = "Keine weiteren Mitglieder")
            return
        }
        senderNumber = own
        callType = type
        groupId = group.id
        groupName = group.name
        participants = (group.members + own).map { it.trim() }.filter { it.isNotBlank() }.distinct()
        currentCallId = "group-${group.id}-${System.currentTimeMillis()}"
        ensureFactory()
        ensureLocalTracks(type)
        requestAudioFocus()
        startForeground(type)
        _state.value = GroupCallState.Outgoing(groupId, groupName, currentCallId, callType, participants)
        _flags.value = GroupCallUiFlags(videoEnabled = type == "video")

        timeoutJob?.cancel()
        val startedCallId = currentCallId
        timeoutJob = scope.launch {
            delay(45_000)
            val s = _state.value
            if (s is GroupCallState.Outgoing && s.callId == startedCallId) {
                peers.keys.toList().forEach { peer -> sendSignal(peer, "call-end", startedCallId, reason = "timeout") }
                cleanup()
            }
        }

        for (peer in others) {
            sendOfferTo(peer, startedCallId, groupId, groupName, participants, type)
        }
    }

    private fun sendOfferTo(peer: String, callId: String, gId: String, gName: String, parts: List<String>, type: String) {
        val ps = ensurePeerSession(peer)
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (type == "video") "true" else "false"))
        }
        ps.pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription) {
                ps.pc.setLocalDescription(SimpleSdpObserver(), desc)
                scope.launch {
                    repository.sendCallSignal(
                        peer = peer,
                        senderNumber = senderNumber.ifBlank { repository.session?.mainNumber.orEmpty() },
                        signal = MessagePayload.CallSignal(
                            event = "call-offer",
                            sender = senderNumber.ifBlank { repository.session?.mainNumber.orEmpty() },
                            recipient = peer,
                            callId = callId,
                            callType = type,
                            sdp = desc.description,
                            groupId = gId,
                            groupName = gName,
                            groupCall = true,
                            participants = parts,
                            members = parts,
                        ),
                    )
                }
            }

            override fun onCreateFailure(error: String?) {
                removePeer(peer)
                if (_state.value is GroupCallState.Outgoing && peers.isEmpty()) cleanup()
            }
        }, constraints)
    }

    // ------------------------------------------------------------ incoming signaling

    private fun handleSignal(payload: ParsedPayload) {
        val data = payload.data ?: return
        if (data.groupCall != true) return
        val session = repository.session ?: return
        val sender = payload.sender ?: return
        if (sender == session.mainNumber || repository.isOwnNumber(sender)) return
        val callId = data.callId.ifBlank { return }
        val gId = data.groupId ?: callId
        val gName = data.groupName?.takeIf { it.isNotBlank() } ?: "Gruppe"
        val type = data.callType ?: "audio"
        val parts = (data.members ?: data.participants)?.map { it.trim() }?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }
            ?: listOf(sender, session.mainNumber)

        when (payload.event) {
            "call-offer" -> {
                val sdp = data.sdp ?: return
                when (val current = _state.value) {
                    GroupCallState.Idle -> {
                        if (isSingleCallBusy()) {
                            sendRawSignal(sender, "call-end", callId, gId, gName, parts, type, reason = "busy")
                            return
                        }
                        senderNumber = session.mainNumber
                        callType = type
                        groupId = gId
                        groupName = gName
                        participants = parts
                        currentCallId = callId
                        pendingOffers[sender] = sdp
                        _state.value = GroupCallState.Incoming(
                            groupId = gId,
                            groupName = gName,
                            callId = callId,
                            callType = type,
                            sender = sender,
                            sdp = sdp,
                            participants = parts,
                            receivedAt = System.currentTimeMillis(),
                        )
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
                            val s = _state.value
                            if (s is GroupCallState.Incoming && s.callId == callId) {
                                sendSignal(s.sender, "call-end", callId, reason = "timeout")
                                cleanup()
                            }
                        }
                    }
                    is GroupCallState.Incoming -> {
                        if (current.callId == callId) {
                            pendingOffers[sender] = sdp
                        } else if (current.sender != sender) {
                            sendRawSignal(sender, "call-end", callId, gId, gName, parts, type, reason = "busy")
                        }
                    }
                    is GroupCallState.Outgoing -> {
                        if (current.callId != callId) {
                            sendRawSignal(sender, "call-end", callId, gId, gName, parts, type, reason = "busy")
                        }
                    }
                    is GroupCallState.Active -> {
                        if (current.callId == callId) {
                            answerOffer(sender, sdp, callId, gId, gName, parts, type)
                        } else {
                            sendRawSignal(sender, "call-end", callId, gId, gName, parts, type, reason = "busy")
                        }
                    }
                }
            }
            "call-answer" -> {
                val current = _state.value
                val matches = (current is GroupCallState.Outgoing && current.callId == callId) ||
                    (current is GroupCallState.Active && current.callId == callId)
                if (!matches) return
                val sdp = data.sdp ?: return
                val ps = peers[sender] ?: return
                ps.pc.setRemoteDescription(
                    SimpleSdpObserver(onSetSuccess = {
                        ps.remoteDescriptionSet = true
                        drainCandidates(ps)
                    }),
                    SessionDescription(SessionDescription.Type.ANSWER, sdp),
                )
                if (current is GroupCallState.Outgoing) {
                    timeoutJob?.cancel()
                    _state.value = GroupCallState.Active(
                        groupId = current.groupId,
                        groupName = current.groupName,
                        callId = current.callId,
                        callType = current.callType,
                        participants = current.participants,
                    )
                    startElapsedTimer()
                }
            }
            "call-ice-candidate" -> {
                val current = _state.value
                val matches = (current is GroupCallState.Outgoing && current.callId == callId) ||
                    (current is GroupCallState.Active && current.callId == callId)
                if (!matches) return
                val candidate = parseCandidate(data.candidate) ?: return
                val ps = peers[sender] ?: return
                if (ps.remoteDescriptionSet) ps.pc.addIceCandidate(candidate) else ps.pendingCandidates.add(candidate)
            }
            "call-end" -> {
                when (val current = _state.value) {
                    is GroupCallState.Incoming -> {
                        if (current.callId == callId) {
                            pendingOffers.remove(sender)
                            if (pendingOffers.isEmpty()) cleanup()
                        }
                    }
                    is GroupCallState.Outgoing -> {
                        if (current.callId == callId) {
                            removePeer(sender)
                            if (peers.isEmpty()) cleanup()
                        }
                    }
                    is GroupCallState.Active -> {
                        if (current.callId == callId) {
                            removePeer(sender)
                            if (peers.isEmpty()) cleanup()
                        }
                    }
                    GroupCallState.Idle -> Unit
                }
            }
        }
    }

    private fun answerOffer(
        peer: String,
        sdp: String,
        callId: String,
        gId: String,
        gName: String,
        parts: List<String>,
        type: String,
    ) {
        val existing = peers[peer]
        if (existing?.remoteDescriptionSet == true) return
        if (_state.value is GroupCallState.Idle) {
            senderNumber = repository.session?.mainNumber.orEmpty()
            callType = type
            groupId = gId
            groupName = gName
            participants = parts
            currentCallId = callId
        }
        val ps = existing ?: ensurePeerSession(peer)
        ps.pc.setRemoteDescription(
            SimpleSdpObserver(onSetSuccess = {
                ps.remoteDescriptionSet = true
                drainCandidates(ps)
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (type == "video") "true" else "false"))
                }
                ps.pc.createAnswer(object : SimpleSdpObserver() {
                    override fun onCreateSuccess(desc: SessionDescription) {
                        ps.pc.setLocalDescription(SimpleSdpObserver(), desc)
                        val sender = senderNumber.ifBlank { repository.session?.mainNumber.orEmpty() }
                        scope.launch {
                            repository.sendCallSignal(
                                peer = peer,
                                senderNumber = sender,
                                signal = MessagePayload.CallSignal(
                                    event = "call-answer",
                                    sender = sender,
                                    recipient = peer,
                                    callId = callId,
                                    callType = type,
                                    sdp = desc.description,
                                    groupId = gId,
                                    groupName = gName,
                                    groupCall = true,
                                    participants = parts,
                                    members = parts,
                                ),
                            )
                        }
                    }
                }, constraints)
            }),
            SessionDescription(SessionDescription.Type.OFFER, sdp),
        )
    }

    // ------------------------------------------------------------ call control

    fun acceptIncoming() {
        val incoming = _state.value as? GroupCallState.Incoming ?: return
        stopRinging()
        IncomingCallRinger.stop()
        repository.lastCallOfferMessageId?.let { id -> scope.launch(Dispatchers.IO) { runCatching { repository.deleteCallSignalMessage(id) } } }
        timeoutJob?.cancel()
        timeoutJob = null
        val session = repository.session ?: return
        senderNumber = session.mainNumber
        callType = incoming.callType
        groupId = incoming.groupId
        groupName = incoming.groupName
        participants = incoming.participants
        currentCallId = incoming.callId
        ensureFactory()
        ensureLocalTracks(incoming.callType)
        requestAudioFocus()
        startForeground(incoming.callType)
        _state.value = GroupCallState.Active(
            groupId = incoming.groupId,
            groupName = incoming.groupName,
            callId = incoming.callId,
            callType = incoming.callType,
            participants = incoming.participants,
        )
        _flags.value = GroupCallUiFlags(videoEnabled = incoming.callType == "video")
        startElapsedTimer()

        val queued = pendingOffers.toMap()
        pendingOffers.clear()
        for ((peer, sdp) in queued) {
            answerOffer(peer, sdp, incoming.callId, incoming.groupId, incoming.groupName, incoming.participants, incoming.callType)
        }
        // Mesh rule: for every pair of non-initiator participants, the one with the smaller
        // identifier sends the offer, avoiding glare while still connecting late joiners.
        val own = senderNumber
        for (peer in participants) {
            if (peer == own || queued.containsKey(peer)) continue
            if (own < peer) {
                sendOfferTo(peer, incoming.callId, incoming.groupId, incoming.groupName, incoming.participants, incoming.callType)
            }
        }
    }

    fun rejectIncoming() {
        val incoming = _state.value as? GroupCallState.Incoming ?: return
        sendRawSignal(
            incoming.sender,
            "call-end",
            incoming.callId,
            incoming.groupId,
            incoming.groupName,
            incoming.participants,
            incoming.callType,
            reason = "declined",
        )
        cleanup()
    }

    fun endCall() {
        val current = _state.value
        when (current) {
            is GroupCallState.Incoming -> {
                sendRawSignal(
                    current.sender,
                    "call-end",
                    current.callId,
                    current.groupId,
                    current.groupName,
                    current.participants,
                    current.callType,
                    reason = "declined",
                )
                IncomingCallRinger.stop()
            }
            is GroupCallState.Outgoing -> {
                peers.keys.toList().forEach { sendSignal(it, "call-end", current.callId, reason = "hangup") }
            }
            is GroupCallState.Active -> {
                peers.keys.toList().forEach { sendSignal(it, "call-end", current.callId, reason = "hangup") }
            }
            GroupCallState.Idle -> Unit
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

    fun switchCamera() {
        val cam = capturer ?: return
        cam.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                _flags.value = _flags.value.copy(frontCamera = isFrontCamera)
            }

            override fun onCameraSwitchError(errorDescription: String?) {}
        })
    }

    // ------------------------------------------------------------ peer connections

    private fun ensurePeerSession(peer: String): PeerSession {
        peers[peer]?.let { return it }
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
        val pc = pcFactory.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate == null) return
                sendIceCandidate(peer, candidate)
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {
                stream?.videoTracks?.firstOrNull()?.let { track ->
                    _remoteVideoTracks.value = _remoteVideoTracks.value + (peer to track)
                }
            }
            override fun onRemoveStream(stream: MediaStream?) {
                _remoteVideoTracks.value = _remoteVideoTracks.value - peer
            }
            override fun onDataChannel(channel: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                (receiver?.track() as? VideoTrack)?.let { track ->
                    _remoteVideoTracks.value = _remoteVideoTracks.value + (peer to track)
                }
            }
            override fun onRemoveTrack(receiver: RtpReceiver?) {
                _remoteVideoTracks.value = _remoteVideoTracks.value - peer
            }
            override fun onTrack(transceiver: RtpTransceiver?) {
                (transceiver?.receiver?.track() as? VideoTrack)?.let { track ->
                    _remoteVideoTracks.value = _remoteVideoTracks.value + (peer to track)
                }
            }
        }) ?: throw IllegalStateException("PeerConnection konnte nicht erstellt werden")
        val session = PeerSession(peer, pc)
        peers[peer] = session
        audioTrack?.let { pc.addTrack(it, listOf("stream0")) }
        videoTrack?.let { pc.addTrack(it, listOf("stream0")) }
        return session
    }

    private fun drainCandidates(ps: PeerSession) {
        ps.pendingCandidates.forEach { ps.pc.addIceCandidate(it) }
        ps.pendingCandidates.clear()
    }

    private fun removePeer(peer: String) {
        val ps = peers.remove(peer) ?: return
        runCatching { ps.pc.close() }
        runCatching { ps.pc.dispose() }
        _remoteVideoTracks.value = _remoteVideoTracks.value - peer
    }

    private fun parseCandidate(element: JsonElement?): IceCandidate? {
        val obj = element as? JsonObject ?: return null
        val sdp = obj["candidate"]?.jsonPrimitive?.contentOrNull ?: return null
        val mid = obj["sdpMid"]?.jsonPrimitive?.contentOrNull ?: ""
        val line = obj["sdpMLineIndex"]?.jsonPrimitive?.intOrNull ?: 0
        return IceCandidate(mid, line, sdp)
    }

    private fun sendIceCandidate(peer: String, candidate: IceCandidate) {
        if (currentCallId.isBlank()) return
        val candidateJson = buildJsonObject {
            put("candidate", candidate.sdp)
            put("sdpMid", candidate.sdpMid ?: "")
            put("sdpMLineIndex", candidate.sdpMLineIndex)
        }
        sendSignal(peer, "call-ice-candidate", currentCallId, candidate = candidateJson)
    }

    // ------------------------------------------------------------ signaling helpers

    private fun sendSignal(
        peer: String,
        event: String,
        callId: String = currentCallId,
        reason: String? = null,
        sdp: String? = null,
        candidate: JsonElement? = null,
    ) {
        sendRawSignal(peer, event, callId, groupId, groupName, participants, callType, reason, sdp, candidate)
    }

    private fun sendRawSignal(
        peer: String,
        event: String,
        callId: String,
        gId: String,
        gName: String,
        parts: List<String>,
        type: String,
        reason: String? = null,
        sdp: String? = null,
        candidate: JsonElement? = null,
    ) {
        val session = repository.session ?: return
        val sender = senderNumber.ifBlank { session.mainNumber }
        if (peer.isBlank() || peer == sender) return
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
                        callType = type,
                        sdp = sdp,
                        candidate = candidate,
                        reason = reason,
                        groupId = gId,
                        groupName = gName,
                        groupCall = true,
                        participants = parts,
                        members = parts,
                    ),
                )
            }
        }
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

    private fun ensureLocalTracks(type: String) {
        val pcFactory = ensureFactory()
        if (audioTrack == null) {
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("DtlsSrtpKeyAgreement", "true"))
            }
            val source = pcFactory.createAudioSource(constraints)
            audioSource = source
            audioTrack = pcFactory.createAudioTrack("audio0", source)
        }
        if (type == "video" && videoTrack == null) {
            val vSource = pcFactory.createVideoSource(false)
            videoSource = vSource
            val vTrack = pcFactory.createVideoTrack("video0", vSource)
            videoTrack = vTrack
            _localVideoTrack.value = vTrack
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
            val helper = SurfaceTextureHelper.create("SquallGroupCaptureThread", eglContext)
            surfaceHelper = helper
            cameraCapturer.initialize(helper, context, vSource.capturerObserver)
            cameraCapturer.startCapture(1280, 720, 30)
        } catch (e: Exception) {
            _flags.value = _flags.value.copy(statusText = "Kamera nicht verfügbar")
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
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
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
        peers.keys.toList().forEach { removePeer(it) }
        pendingOffers.clear()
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
        _remoteVideoTracks.value = emptyMap()
        _elapsedSeconds.value = 0
        _flags.value = GroupCallUiFlags()
        _state.value = GroupCallState.Idle
        senderNumber = ""
        callType = "audio"
        currentCallId = ""
        groupId = ""
        groupName = ""
        participants = emptyList()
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

    private open class SimpleSdpObserver(
        private val onSetSuccess: (() -> Unit)? = null,
    ) : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription) {}
        override fun onSetSuccess() {
            onSetSuccess?.invoke()
        }
        override fun onCreateFailure(error: String?) {}
        override fun onSetFailure(error: String?) {}
    }
}
