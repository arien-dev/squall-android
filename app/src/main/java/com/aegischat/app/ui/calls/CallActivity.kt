package com.aegischat.app.ui.calls

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.aegischat.app.BuildConfig
import com.aegischat.app.SquallApp
import com.aegischat.app.data.session.UnlockResult
import com.aegischat.app.notifications.IncomingCallRinger
import com.aegischat.app.notifications.NotificationHelper
import com.aegischat.app.ui.lock.BiometricHelper
import com.aegischat.app.ui.theme.SquallAvatar
import com.aegischat.app.ui.theme.SquallTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

class CallActivity : FragmentActivity() {
    private val container: AppContainerCompat by lazy { AppContainerCompat((application as SquallApp).container) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        enableEdgeToEdge()
        val initialAction = intent?.getStringExtra(EXTRA_ACTION) ?: ACTION_OPEN
        val chatNumber = intent?.getStringExtra(EXTRA_CHAT_NUMBER)
        val senderName = intent?.getStringExtra(EXTRA_SENDER_NAME)
        val messageId = intent?.getStringExtra(EXTRA_MESSAGE_ID)

        if (initialAction == ACTION_DECLINE) {
            handleDecline(container, messageId)
            finish()
            return
        }
        if (initialAction == ACTION_HANGUP) {
            container.callManager.endCall()
            container.groupCallManager.endCall()
            finish()
            return
        }

        setContent {
            SquallTheme(darkTheme = true) {
                CallActivityScreen(
                    container = container,
                    activity = this,
                    initialAction = initialAction,
                    initialPeer = chatNumber,
                    initialSenderName = senderName,
                    initialMessageId = messageId,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val action = intent.getStringExtra(EXTRA_ACTION)
        if (action == ACTION_DECLINE) {
            handleDecline(container, intent.getStringExtra(EXTRA_MESSAGE_ID))
            finish()
        } else if (action == ACTION_HANGUP) {
            container.callManager.endCall()
            container.groupCallManager.endCall()
            finish()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val active = container.callManager.state.value is CallState.Active ||
            container.groupCallManager.state.value is GroupCallState.Active
        if (active && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                enterPictureInPictureMode(
                    PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(9, 16)).build(),
                )
            }
        }
    }

    override fun onDestroy() {
        IncomingCallRinger.stop()
        super.onDestroy()
    }

    private fun handleDecline(container: AppContainerCompat, messageId: String?) {
        val callIncoming = container.callManager.state.value is CallState.Incoming
        val groupIncoming = container.groupCallManager.state.value is GroupCallState.Incoming
        if (container.repository.session != null) {
            if (callIncoming) container.callManager.rejectIncoming()
            if (groupIncoming) container.groupCallManager.rejectIncoming()
        } else if (callIncoming || groupIncoming) {
            // Locked vault: do not require unlock; just stop local ring and clean up.
            container.callManager.endCall()
            container.groupCallManager.endCall()
        }
        IncomingCallRinger.stop()
        container.notifications.cancelCallNotification(messageId)
        container.notifications.cancelCallUiNotification()
    }

    companion object {
        const val ACTION_OPEN = "open"
        const val ACTION_ANSWER = "answer"
        const val ACTION_DECLINE = "decline"
        const val ACTION_HANGUP = "hangup"
        const val EXTRA_ACTION = "action"
        const val EXTRA_MESSAGE_ID = "message_id"
        const val EXTRA_CHAT_NUMBER = "chat_number"
        const val EXTRA_ROOM_ID = "room_id"
        const val EXTRA_SENDER_NAME = "sender_name"

        fun intent(
            context: Context,
            action: String,
            messageId: String?,
            chatNumber: String?,
            roomId: String?,
            senderName: String?,
        ): Intent = Intent(context, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ACTION, action)
            if (!messageId.isNullOrBlank()) putExtra(EXTRA_MESSAGE_ID, messageId)
            if (!chatNumber.isNullOrBlank()) putExtra(EXTRA_CHAT_NUMBER, chatNumber)
            if (!roomId.isNullOrBlank()) putExtra(EXTRA_ROOM_ID, roomId)
            if (!senderName.isNullOrBlank()) putExtra(EXTRA_SENDER_NAME, senderName)
        }
    }
}

/** Small wrapper exposing the app container without depending on generated names in Compose. */
class AppContainerCompat(val container: com.aegischat.app.AppContainer) {
    val callManager get() = container.callManager
    val groupCallManager get() = container.groupCallManager
    val repository get() = container.repository
    val notifications get() = container.notifications
    val settings get() = container.settings
    val vault get() = container.vault
    val preUnlock get() = container.preUnlock
    val api get() = container.api
    val appScope get() = container.appScope
}

@Composable
private fun CallActivityScreen(
    container: AppContainerCompat,
    activity: FragmentActivity,
    initialAction: String,
    initialPeer: String?,
    initialSenderName: String?,
    initialMessageId: String?,
) {
    val c = container.container
    val callManager = c.callManager
    val groupManager = c.groupCallManager
    val callState by callManager.state.collectAsState()
    val groupState by groupManager.state.collectAsState()
    val flags by callManager.flags.collectAsState()
    val groupFlags by groupManager.flags.collectAsState()
    val elapsed by callManager.elapsedSeconds.collectAsState()
    val groupElapsed by groupManager.elapsedSeconds.collectAsState()
    val remoteTrack by callManager.remoteVideoTrack.collectAsState()
    val localTrack by callManager.localVideoTrack.collectAsState()
    val eglContext by callManager.eglContext.collectAsState()
    val groupRemote by groupManager.remoteVideoTracks.collectAsState()
    val groupLocal by groupManager.localVideoTrack.collectAsState()
    val groupEgl by groupManager.eglContext.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var unlocked by remember { mutableStateOf(c.repository.session != null) }
    var pendingAnswer by remember { mutableStateOf(initialAction == CallActivity.ACTION_ANSWER) }
    var passwordInput by remember { mutableStateOf("") }
    var unlockError by remember { mutableStateOf<String?>(null) }
    var unlockBusy by remember { mutableStateOf(false) }
    var permissionPending by remember { mutableStateOf(false) }

    fun tryUnlock() {
        if (unlockBusy) return
        val input = passwordInput
        if (input.isBlank()) {
            unlockError = "Bitte Passcode oder Passwort eingeben."
            return
        }
        unlockBusy = true
        scope.launch {
            val pre = runCatching { c.preUnlock.load() }.getOrNull()
            val panic = pre?.panicVerifier?.matches(input) == true
            if (panic) {
                SquallApp.wipeLocalState(activity.application, "Anmeldung fehlgeschlagen. Bitte Zugangsdaten prüfen.", true)
                unlockBusy = false
                activity.finish()
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                if (input.length == 6 && input.all { it.isDigit() }) {
                    val passResult = c.vault.unlockWithPasscode(input)
                    if (passResult is UnlockResult.Success) passResult
                    else c.vault.unlockWithAccountPassword(input)
                } else {
                    c.vault.unlockWithAccountPassword(input)
                }
            }
            if (result is UnlockResult.Success) {
                c.repository.applySession(result.session)
                c.settings.failedAttempts = 0
                c.repository.startRealtime(c.appScope)
                unlocked = true
                pendingAnswer = true
                unlockBusy = false
                performSyncAndMaybeAccept(c, scope) { true }
            } else {
                unlockBusy = false
                unlockError = "Passcode oder Passwort ist falsch."
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        permissionPending = false
        if (result.values.all { it }) {
            acceptCallNow(callManager, groupManager, callState, groupState)
        } else {
            unlockError = "Mikrofon- bzw. Kameraberechtigung fehlt."
        }
    }

    // Cancel initial alarm notification when the activity opens, keep ringing until answer/decline.
    LaunchedEffect(Unit) {
        c.notifications.cancelCallNotification(initialMessageId)
        IncomingCallRinger.start(context)
        if (unlocked) {
            performSyncAndMaybeAccept(c, scope) { pendingAnswer }
        }
    }

    // Once the call becomes active/incoming, post the ongoing CallStyle UI notification.
    LaunchedEffect(callState, groupState) {
        val active = (callState is CallState.Active) || (groupState is GroupCallState.Active)
        val incoming = (callState is CallState.Incoming) || (groupState is GroupCallState.Incoming)
        if (active || incoming) {
            val name = when (val s = callState) {
                is CallState.Incoming -> initialSenderName?.takeIf { it.isNotBlank() } ?: s.peer
                is CallState.Active -> s.peer
                is CallState.Outgoing -> s.peer
                else -> when (val g = groupState) {
                    is GroupCallState.Incoming -> initialSenderName?.takeIf { it.isNotBlank() } ?: g.groupName.ifBlank { "Gruppenanruf" }
                    is GroupCallState.Active -> g.groupName.ifBlank { "Gruppenanruf" }
                    is GroupCallState.Outgoing -> g.groupName.ifBlank { "Gruppenanruf" }
                    else -> initialSenderName ?: "Anruf"
                }
            }
            val type = when (val s = callState) {
                is CallState.Incoming -> s.callType
                is CallState.Active -> s.callType
                is CallState.Outgoing -> s.callType
                else -> when (val g = groupState) {
                    is GroupCallState.Incoming -> g.callType
                    is GroupCallState.Active -> g.callType
                    is GroupCallState.Outgoing -> g.callType
                    else -> "audio"
                }
            }
            c.notifications.showCallUiNotification(name, type)
            if (active) {
                IncomingCallRinger.stop()
                if (initialMessageId != null) c.notifications.cancelCallNotification(initialMessageId)
            }
        }
        if (callState is CallState.Idle && groupState is GroupCallState.Idle && unlocked) {
            delay(1500)
            if (callState is CallState.Idle && groupState is GroupCallState.Idle) {
                IncomingCallRinger.stop()
                c.notifications.cancelCallUiNotification()
                activity.finish()
            }
        }
    }

    // Auto-accept after unlock when the user tapped "Annehmen" while locked.
    LaunchedEffect(unlocked, callState, groupState) {
        if (unlocked && pendingAnswer) {
            val incomingReady = callState is CallState.Incoming || groupState is GroupCallState.Incoming
            if (incomingReady) {
                pendingAnswer = false
                val type = when {
                    callState is CallState.Incoming -> (callState as CallState.Incoming).callType
                    groupState is GroupCallState.Incoming -> (groupState as GroupCallState.Incoming).callType
                    else -> "audio"
                }
                val needed = buildList {
                    add(Manifest.permission.RECORD_AUDIO)
                    if (type == "video") add(Manifest.permission.CAMERA)
                }.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
                if (needed.isEmpty()) {
                    acceptCallNow(callManager, groupManager, callState, groupState)
                } else {
                    permissionPending = true
                    permissionLauncher.launch(needed.toTypedArray())
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // Notification cleanup when call UI is dismissed via home/back.
        }
    }

    val effectiveIncomingPeer = if (unlocked) {
        when (val s = callState) {
            is CallState.Incoming -> s.peer
            is CallState.Active -> s.peer
            is CallState.Outgoing -> s.peer
            else -> when (val g = groupState) {
                is GroupCallState.Incoming -> g.groupName.ifBlank { "Gruppenanruf" }
                is GroupCallState.Active -> g.groupName.ifBlank { "Gruppenanruf" }
                is GroupCallState.Outgoing -> g.groupName.ifBlank { "Gruppenanruf" }
                else -> initialPeer ?: ""
            }
        }
    } else {
        initialSenderName?.takeIf { it.isNotBlank() } ?: "Eingehender Anruf"
    }

    val isVideo = when (val s = callState) {
        is CallState.Incoming -> s.callType == "video"
        is CallState.Outgoing -> s.callType == "video"
        is CallState.Active -> s.callType == "video"
        else -> when (val g = groupState) {
            is GroupCallState.Incoming -> g.callType == "video"
            is GroupCallState.Outgoing -> g.callType == "video"
            is GroupCallState.Active -> g.callType == "video"
            else -> false
        }
    }

    Box(Modifier.fillMaxSize().background(if (isVideo) Color.Black else Color(0xF0101014))) {
        if (isVideo && unlocked && remoteTrack != null && eglContext != null) {
            CallVideoView(remoteTrack, eglContext, false, Modifier.fillMaxSize())
        } else if (isVideo && unlocked && groupRemote.isNotEmpty() && groupEgl != null) {
            CallVideoView(groupRemote.values.first(), groupEgl, false, Modifier.fillMaxSize())
        }
        Column(
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(16.dp))
            Surface(shape = RoundedCornerShape(12.dp), color = Color.White.copy(alpha = 0.12f)) {
                Text(
                    "Ende-zu-Ende verschlüsselt",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
            Spacer(Modifier.height(18.dp))
            val incoming = callState is CallState.Incoming || groupState is GroupCallState.Incoming
            val outgoing = callState is CallState.Outgoing || groupState is GroupCallState.Outgoing
            val active = callState is CallState.Active || groupState is GroupCallState.Active
            val waiting = callState is CallState.Idle && groupState is GroupCallState.Idle

            if (isVideo && !outgoing) {
                // avatar hidden in video call
            } else {
                SquallAvatar(name = effectiveIncomingPeer, size = 96.dp)
                Spacer(Modifier.height(14.dp))
            }
            Text(
                effectiveIncomingPeer.ifBlank { if (incoming) "Eingehender Anruf" else "Anruf" },
                color = Color.White,
                fontSize = 25.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    !unlocked && incoming -> "Zum Annehmen entsperren"
                    active -> formatDuration(if (callState is CallState.Active) elapsed else groupElapsed)
                    outgoing -> "Wird angerufen …"
                    waiting -> "Anruf wird geladen …"
                    else -> if (isVideo) "Videoanruf" else "Sprachanruf"
                },
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 15.sp,
            )

            Spacer(Modifier.weight(1f))

            if (!unlocked) {
                // Lock gate: only caller info + unlock/accept/decline, no chat content.
                if (incoming || !waiting || pendingAnswer) {
                    if (!unlockError.isNullOrBlank()) {
                        Text(unlockError ?: "", color = Color(0xFFFF6B6B), fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                    }
                    Box(
                        Modifier.fillMaxWidth(0.8f).background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        BasicTextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it; unlockError = null },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 16.sp),
                            cursorBrush = SolidColor(Color.White),
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner ->
                                if (passwordInput.isEmpty()) {
                                    Text("App-Passcode oder Kontopasswort", color = Color.White.copy(alpha = 0.5f), fontSize = 15.sp)
                                }
                                inner()
                            },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CallCircleButton(Icons.Filled.CallEnd, Color(0xFFFF3B30), "Ablehnen") {
                            handleDeclineLocked(c, initialMessageId)
                            activity.finish()
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF34C759),
                            modifier = Modifier.clickable { tryUnlock() },
                        ) {
                            Text(
                                "Entsperren & Annehmen",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White.copy(alpha = 0.18f),
                            modifier = Modifier.clickable { tryUnlock() },
                        ) {
                            Text(
                                "Nur entsperren",
                                color = Color.White,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White.copy(alpha = 0.18f),
                            modifier = Modifier.clickable {
                                handleDeclineLocked(c, initialMessageId)
                                activity.finish()
                            },
                        ) {
                            Text(
                                "Ablehnen",
                                color = Color.White,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            } else {
                when {
                    incoming -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                            CallCircleButton(Icons.Filled.CallEnd, Color(0xFFFF3B30), "Ablehnen") {
                                if (callState is CallState.Incoming) callManager.rejectIncoming()
                                if (groupState is GroupCallState.Incoming) groupManager.rejectIncoming()
                                c.notifications.cancelCallUiNotification()
                                IncomingCallRinger.stop()
                                activity.finish()
                            }
                            CallCircleButton(Icons.Filled.Call, Color(0xFF34C759), "Annehmen") {
                                val type = when {
                                    callState is CallState.Incoming -> (callState as CallState.Incoming).callType
                                    groupState is GroupCallState.Incoming -> (groupState as GroupCallState.Incoming).callType
                                    else -> "audio"
                                }
                                val needed = buildList {
                                    add(Manifest.permission.RECORD_AUDIO)
                                    if (type == "video") add(Manifest.permission.CAMERA)
                                }.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
                                if (needed.isEmpty()) {
                                    acceptCallNow(callManager, groupManager, callState, groupState)
                                } else {
                                    permissionPending = true
                                    permissionLauncher.launch(needed.toTypedArray())
                                }
                            }
                        }
                    }
                    outgoing || active -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            val muted = if (callState is CallState.Idle) groupFlags.muted else flags.muted
                            val speaker = if (callState is CallState.Idle) groupFlags.speakerOn else flags.speakerOn
                            CallToggle(active = muted, icon = if (muted) Icons.Filled.MicOff else Icons.Filled.Mic, label = "Stumm") {
                                if (callState is CallState.Idle) groupManager.toggleMute() else callManager.toggleMute()
                            }
                            CallToggle(active = speaker, icon = Icons.Filled.VolumeUp, label = "Lautsprecher") {
                                if (callState is CallState.Idle) groupManager.toggleSpeaker() else callManager.toggleSpeaker()
                            }
                            val maskOn = if (callState is CallState.Idle) groupFlags.voiceMaskEnabled else flags.voiceMaskEnabled
                            CallToggle(active = maskOn, icon = Icons.Filled.Mic, label = "Stimme") {
                                if (callState is CallState.Idle) groupManager.toggleVoiceMask() else callManager.toggleVoiceMask()
                            }
                            if (isVideo) {
                                val videoOn = if (callState is CallState.Idle) groupFlags.videoEnabled else flags.videoEnabled
                                CallToggle(active = !videoOn, icon = if (videoOn) Icons.Filled.Videocam else Icons.Filled.VideocamOff, label = "Kamera") {
                                    if (callState is CallState.Idle) groupManager.toggleVideo() else callManager.toggleVideo()
                                }
                                CallToggle(active = false, icon = Icons.Filled.Cameraswitch, label = "Kamera wechseln") {
                                    if (callState is CallState.Idle) groupManager.switchCamera() else callManager.switchCamera()
                                }
                            }
                        }
                        if (isVideo && (localTrack != null || groupLocal != null)) {
                            Spacer(Modifier.height(10.dp))
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                CallVideoView(
                                    track = localTrack ?: groupLocal,
                                    eglContext = eglContext ?: groupEgl,
                                    mirror = true,
                                    modifier = Modifier.size(110.dp, 160.dp).background(Color.DarkGray, RoundedCornerShape(12.dp)),
                                )
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        CallCircleButton(Icons.Filled.CallEnd, Color(0xFFFF3B30), "Auflegen") {
                            if (callState is CallState.Idle) groupManager.endCall() else callManager.endCall()
                            c.notifications.cancelCallUiNotification()
                            IncomingCallRinger.stop()
                            activity.finish()
                        }
                    }
                    else -> {
                        Text("Warte auf Anrufdaten …", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
                        Spacer(Modifier.height(16.dp))
                        CallCircleButton(Icons.Filled.CallEnd, Color(0xFFFF3B30), "Schließen") { activity.finish() }
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    if (permissionPending) {
        // permission launcher runs automatically; nothing to draw
    }
}

private fun handleDeclineLocked(c: com.aegischat.app.AppContainer, messageId: String?) {
    val callManager = c.callManager
    val groupManager = c.groupCallManager
    if (callManager.state.value is CallState.Incoming) callManager.endCall()
    if (groupManager.state.value is GroupCallState.Incoming) groupManager.endCall()
    IncomingCallRinger.stop()
    c.notifications.cancelCallNotification(messageId)
    c.notifications.cancelCallUiNotification()
}

private fun acceptCallNow(
    callManager: CallManager,
    groupManager: GroupCallManager,
    callState: CallState,
    groupState: GroupCallState,
) {
    when {
        callState is CallState.Incoming -> callManager.acceptIncoming()
        groupState is GroupCallState.Incoming -> groupManager.acceptIncoming()
    }
}

private suspend fun performSyncAndMaybeAccept(
    c: com.aegischat.app.AppContainer,
    scope: kotlinx.coroutines.CoroutineScope,
    wantsAccept: () -> Boolean,
) {
    scope.launch {
        withContext(Dispatchers.IO) {
            runCatching { c.repository.syncPending() }
        }
        c.callManager.onResume()
        delay(800)
        if (wantsAccept()) {
            val cs = c.callManager.state.value
            val gs = c.groupCallManager.state.value
            if (cs is CallState.Incoming) c.callManager.acceptIncoming()
            else if (gs is GroupCallState.Incoming) c.groupCallManager.acceptIncoming()
        }
    }
}

@Composable
private fun CallCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    background: Color,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Surface(shape = CircleShape, color = background, modifier = Modifier.size(68.dp)) {
        IconButton(onClick = onClick, modifier = Modifier.size(68.dp)) {
            Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(30.dp))
        }
    }
}

@Composable
private fun CallToggle(
    active: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(shape = CircleShape, color = if (active) Color.White else Color.White.copy(alpha = 0.18f), modifier = Modifier.size(54.dp)) {
            IconButton(onClick = onClick, modifier = Modifier.size(54.dp)) {
                Icon(icon, contentDescription = label, tint = if (active) Color.Black else Color.White, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp)
    }
}

@Composable
private fun CallVideoView(
    track: VideoTrack?,
    eglContext: EglBase.Context?,
    mirror: Boolean,
    modifier: Modifier = Modifier,
) {
    if (track == null || eglContext == null) return
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                init(eglContext, null)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setEnableHardwareScaler(true)
                setMirror(mirror)
                track.addSink(this)
            }
        },
        update = { view -> view.setMirror(mirror) },
        onRelease = { view ->
            runCatching { track.removeSink(view) }
            runCatching { view.release() }
        },
    )
}

private fun formatDuration(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return String.format(java.util.Locale.GERMAN, "%02d:%02d", m, s)
}
