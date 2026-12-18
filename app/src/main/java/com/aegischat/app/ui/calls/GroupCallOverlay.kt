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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
fun GroupCallOverlay(appViewModel: AppViewModel) {
    val manager = appViewModel.container.groupCallManager
    val state by manager.state.collectAsState()
    if (state is GroupCallState.Idle) return

    val flags by manager.flags.collectAsState()
    val elapsed by manager.elapsedSeconds.collectAsState()
    val remoteTracks by manager.remoteVideoTracks.collectAsState()
    val localTrack = manager.localVideoTrack.collectAsState().value
    val eglContext = manager.eglContext.collectAsState().value
    val context = LocalContext.current

    var pendingAccept by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        appViewModel.setSuppressLock(false)
        if (result.values.all { it } && pendingAccept) {
            pendingAccept = false
            manager.acceptIncoming()
        }
    }

    DisposableEffect(state) {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val current = state
        val wakeLock = if (current is GroupCallState.Active && current.callType == "audio") {
            powerManager?.newWakeLock(
                PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK or PowerManager.ON_AFTER_RELEASE,
                "squall:group-call",
            )?.also { runCatching { it.acquire(60 * 60 * 1000L) } }
        } else null
        onDispose { runCatching { wakeLock?.release() } }
    }

    val isVideo = when (val s = state) {
        is GroupCallState.Incoming -> s.callType == "video"
        is GroupCallState.Outgoing -> s.callType == "video"
        is GroupCallState.Active -> s.callType == "video"
        else -> false
    }

    Box(Modifier.fillMaxSize().background(if (isVideo) Color.Black else Color(0xF0101014))) {
        when (val s = state) {
            is GroupCallState.Incoming -> {
                Column(
                    modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(24.dp))
                    Text("Eingehender Gruppen${if (isVideo) "videoanruf" else "anruf"}", color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp)
                    Spacer(Modifier.height(16.dp))
                    SquallAvatar(name = s.groupName, size = 96.dp)
                    Spacer(Modifier.height(14.dp))
                    Text(s.groupName, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "von ${s.sender} · ${s.participants.size} Teilnehmer",
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                        GroupCircleButton(
                            icon = Icons.Filled.CallEnd,
                            background = Color(0xFFFF3B30),
                            contentDescription = "Ablehnen",
                            onClick = { manager.rejectIncoming() },
                        )
                        GroupCircleButton(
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
                                    manager.acceptIncoming()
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
            }
            is GroupCallState.Outgoing, is GroupCallState.Active -> {
                val active = s is GroupCallState.Active
                val groupName = if (s is GroupCallState.Outgoing) s.groupName else (s as GroupCallState.Active).groupName
                val participants = if (s is GroupCallState.Outgoing) s.participants else (s as GroupCallState.Active).participants

                if (isVideo && remoteTracks.isNotEmpty() && eglContext != null) {
                    Column(
                        modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 8.dp, bottom = 150.dp, start = 4.dp, end = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        remoteTracks.entries.toList().chunked(2).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                row.forEach { (peer, track) ->
                                    Box(
                                        modifier = Modifier.weight(1f).fillMaxHeight().background(Color(0xFF1C1C1E), RoundedCornerShape(10.dp)),
                                    ) {
                                        GroupVideoView(
                                            peer = peer,
                                            track = track,
                                            eglContext = eglContext,
                                            mirror = false,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        Text(
                                            peer,
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 64.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        SquallAvatar(name = groupName, size = 96.dp)
                        Spacer(Modifier.height(14.dp))
                        Text(groupName, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            participants.joinToString(" · "),
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                    }
                }

                if (isVideo && localTrack != null && eglContext != null) {
                    Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 12.dp, end = 12.dp), contentAlignment = Alignment.TopEnd) {
                        GroupVideoView(
                            peer = "local",
                            track = localTrack,
                            eglContext = eglContext,
                            mirror = true,
                            modifier = Modifier
                                .size(width = 104.dp, height = 150.dp)
                                .background(Color.DarkGray, RoundedCornerShape(12.dp)),
                        )
                    }
                }

                Column(
                    modifier = Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Text(groupName, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (active) "Verbunden · ${participants.size} Teilnehmer · ${formatGroupDuration(elapsed)}"
                        else flags.statusText ?: "Wird angerufen …",
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        GroupToggleButton(
                            active = flags.muted,
                            icon = if (flags.muted) Icons.Filled.MicOff else Icons.Filled.Mic,
                            contentDescription = "Stummschalten",
                            onClick = { manager.toggleMute() },
                        )
                        GroupToggleButton(
                            active = flags.speakerOn,
                            icon = Icons.Filled.VolumeUp,
                            contentDescription = "Lautsprecher",
                            onClick = { manager.toggleSpeaker() },
                        )
                        if (isVideo) {
                            GroupToggleButton(
                                active = !flags.videoEnabled,
                                icon = if (flags.videoEnabled) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                                contentDescription = "Kamera",
                                onClick = { manager.toggleVideo() },
                            )
                            GroupToggleButton(
                                active = false,
                                icon = Icons.Filled.Cameraswitch,
                                contentDescription = "Kamera wechseln",
                                onClick = { manager.switchCamera() },
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    GroupCircleButton(
                        icon = Icons.Filled.CallEnd,
                        background = Color(0xFFFF3B30),
                        contentDescription = "Auflegen",
                        onClick = { manager.endCall() },
                    )
                }
            }
            else -> Unit
        }
    }
}

@Composable
private fun GroupCircleButton(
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
private fun GroupToggleButton(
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
private fun GroupVideoView(
    peer: String,
    track: VideoTrack,
    eglContext: EglBase.Context,
    mirror: Boolean,
    modifier: Modifier = Modifier,
) {
    key(peer, track) {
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
            update = { view -> view.setMirror(mirror) },
            onRelease = { view ->
                runCatching { track.removeSink(view) }
                runCatching { view.release() }
            },
        )
    }
}

private fun formatGroupDuration(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return String.format(java.util.Locale.GERMAN, "%02d:%02d", m, s)
}
