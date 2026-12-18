package com.aegischat.app.ui.calls

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.aegischat.app.AppViewModel
import com.aegischat.app.ui.theme.SquallAvatar
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

@Composable
fun CallOverlay(appViewModel: AppViewModel) {
    val callManager = appViewModel.container.callManager
    val state by callManager.state.collectAsState()
    if (state is CallState.Idle) return

    val flags by callManager.flags.collectAsState()
    val elapsed by callManager.elapsedSeconds.collectAsState()
    val remoteTrack by callManager.remoteVideoTrack.collectAsState()
    val localTrack by callManager.localVideoTrack.collectAsState()
    val eglContext by callManager.eglContext.collectAsState()
    val context = LocalContext.current

    var pendingAccept by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        appViewModel.setSuppressLock(false)
        if (result.values.all { it } && pendingAccept) {
            pendingAccept = false
            callManager.acceptIncoming()
        }
    }

    // Keep screen on / proximity handling for audio calls
    DisposableEffect(state) {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val current = state
        val wakeLock = if (current is CallState.Active && current.callType == "audio") {
            powerManager?.newWakeLock(
                PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK or PowerManager.ON_AFTER_RELEASE,
                "squall:call",
            )?.also { runCatching { it.acquire(60 * 60 * 1000L) } }
        } else null
        onDispose { runCatching { wakeLock?.release() } }
    }

    val isVideo = when (val s = state) {
        is CallState.Incoming -> s.callType == "video"
        is CallState.Outgoing -> s.callType == "video"
        is CallState.Active -> s.callType == "video"
        else -> false
    }

    Box(Modifier.fillMaxSize().background(if (isVideo) Color.Black else Color(0xF0101014))) {
        if (isVideo && remoteTrack != null && eglContext != null) {
            VideoView(track = remoteTrack, eglContext = eglContext, mirror = false, modifier = Modifier.fillMaxSize())
        }

        Column(
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(24.dp))
            when (val s = state) {
                is CallState.Incoming -> {
                    Text("Eingehender ${if (isVideo) "Videoanruf" else "Anruf"}", color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp)
                    Spacer(Modifier.height(16.dp))
                    SquallAvatar(name = s.peer, size = 96.dp)
                    Spacer(Modifier.height(14.dp))
                    Text(s.peer, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                        CallCircleButton(
                            icon = Icons.Filled.CallEnd,
                            background = Color(0xFFFF3B30),
                            contentDescription = "Ablehnen",
                            onClick = { callManager.rejectIncoming() },
                        )
                        CallCircleButton(
                            icon = Icons.Filled.Call,
                            background = Color(0xFF34C759),
                            contentDescription = "Annehmen",
                            onClick = {
                                val needed = buildList {
                                    add(Manifest.permission.RECORD_AUDIO)
                                    if (isVideo) add(Manifest.permission.CAMERA)
                                }.filter {
                                    ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                                }
                                if (needed.isEmpty()) {
                                    callManager.acceptIncoming()
                                } else {
                                    pendingAccept = true
                                    appViewModel.setSuppressLock(true)
                                    permissionLauncher.launch(needed.toTypedArray())
                                }
                            },
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                }
                is CallState.Outgoing, is CallState.Active -> {
                    val peer = if (s is CallState.Outgoing) s.peer else (s as CallState.Active).peer
                    val active = s is CallState.Active
                    if (!isVideo || remoteTrack == null) {
                        SquallAvatar(name = peer, size = 96.dp)
                        Spacer(Modifier.height(14.dp))
                    }
                    Text(peer, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (active) formatCallDuration(elapsed)
                        else if (!flags.statusText.isNullOrBlank()) flags.statusText ?: ""
                        else "Wird angerufen …",
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 15.sp,
                    )
                    if (isVideo && localTrack != null && eglContext != null) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                            VideoView(
                                track = localTrack,
                                eglContext = eglContext,
                                mirror = true,
                                modifier = Modifier
                                    .padding(top = 12.dp)
                                    .size(width = 110.dp, height = 160.dp)
                                    .background(Color.DarkGray, RoundedCornerShape(12.dp)),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        CallToggleButton(
                            active = flags.muted,
                            icon = if (flags.muted) Icons.Filled.MicOff else Icons.Filled.Mic,
                            contentDescription = "Stummschalten",
                            onClick = { callManager.toggleMute() },
                        )
                        CallToggleButton(
                            active = flags.speakerOn,
                            icon = Icons.Filled.VolumeUp,
                            contentDescription = "Lautsprecher",
                            onClick = { callManager.toggleSpeaker() },
                        )
                        if (isVideo) {
                            CallToggleButton(
                                active = !flags.videoEnabled,
                                icon = if (flags.videoEnabled) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                                contentDescription = "Kamera",
                                onClick = { callManager.toggleVideo() },
                            )
                            CallToggleButton(
                                active = false,
                                icon = Icons.Filled.Cameraswitch,
                                contentDescription = "Kamera wechseln",
                                onClick = { callManager.switchCamera() },
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    CallCircleButton(
                        icon = Icons.Filled.CallEnd,
                        background = Color(0xFFFF3B30),
                        contentDescription = "Auflegen",
                        onClick = { callManager.endCall() },
                    )
                    Spacer(Modifier.height(20.dp))
                }
                else -> Unit
            }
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
private fun CallToggleButton(
    active: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = if (active) Color.White else Color.White.copy(alpha = 0.18f),
        modifier = Modifier.size(56.dp),
    ) {
        IconButton(onClick = onClick, modifier = Modifier.size(56.dp)) {
            Icon(
                icon,
                contentDescription = contentDescription,
                tint = if (active) Color.Black else Color.White,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun VideoView(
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
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                init(eglContext, null)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setEnableHardwareScaler(true)
                setMirror(mirror)
                track.addSink(this)
            }
        },
        update = { view ->
            view.setMirror(mirror)
        },
        onRelease = { view ->
            runCatching { track.removeSink(view) }
            runCatching { view.release() }
        },
    )
}

private fun formatCallDuration(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return String.format(java.util.Locale.GERMAN, "%02d:%02d", m, s)
}
