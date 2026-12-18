package com.aegischat.app.ui.chat

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.imeNestedScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.aegischat.app.AppViewModel
import com.aegischat.app.data.session.ChatMessage
import com.aegischat.app.domain.Retention
import com.aegischat.app.domain.RetentionMode
import com.aegischat.app.ui.theme.SquallAvatar
import com.aegischat.app.ui.theme.SquallThemeTokens
import com.aegischat.app.ui.theme.formatDateSeparator
import com.aegischat.app.ui.theme.formatFileSize
import com.aegischat.app.ui.theme.formatTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed class ChatDisplayItem {
    data class DateHeader(val timestamp: Long) : ChatDisplayItem()
    data class Msg(val message: ChatMessage) : ChatDisplayItem()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    appViewModel: AppViewModel,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
) {
    val colors = SquallThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val container = appViewModel.container

    val messages by viewModel.messages.collectAsState()
    val contact by viewModel.contact.collectAsState()
    val chat by viewModel.chat.collectAsState()
    val connected by viewModel.connected.collectAsState()
    val loading by viewModel.loading.collectAsState()
    val loadingOlder by viewModel.loadingOlder.collectAsState()
    val hasMore by viewModel.hasMore.collectAsState()
    val typing by viewModel.typing.collectAsState()
    val uploadProgress by viewModel.uploadProgress.collectAsState()
    val error by viewModel.error.collectAsState()
    val burners by viewModel.burners.collectAsState()
    val selectedSender by viewModel.selectedSender.collectAsState()
    val appState by appViewModel.state.collectAsState()

    val isGroup = viewModel.groupId != null
    val title = if (isGroup) viewModel.groupName ?: "Gruppe" else contact?.display ?: chat?.peerName ?: viewModel.peer
    val subtitle = if (isGroup) "Gruppe" else contact?.number ?: viewModel.peer
    val avatarUrl = if (isGroup) null else contact?.avatarUrl

    var input by remember { mutableStateOf("") }
    var viewOnce by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showAttachment by remember { mutableStateOf(false) }
    var showRetention by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var renameValue by remember { mutableStateOf("") }
    var pendingCallType by remember { mutableStateOf<String?>(null) }
    var pendingGroupCall by remember { mutableStateOf(false) }
    var showFullscreen by remember { mutableStateOf<ByteArray?>(null) }
    var fullscreenViewOnce by remember { mutableStateOf<ChatMessage?>(null) }
    var recording by remember { mutableStateOf(false) }
    var recordStart by remember { mutableStateOf(0L) }
    var recordSeconds by remember { mutableStateOf(0) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recordFile by remember { mutableStateOf<File?>(null) }
    var permissionMessage by remember { mutableStateOf<String?>(null) }
    val revealed = remember { mutableStateMapOf<String, Boolean>() }
    val listState = rememberLazyListState()
    val imeVisible = WindowInsets.isImeVisible
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // ---------------- permissions & pickers

    val callPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val granted = result.values.all { it }
        appViewModel.setSuppressLock(false)
        val type = pendingCallType
        val groupCall = pendingGroupCall
        pendingCallType = null
        pendingGroupCall = false
        if (granted && type != null) {
            if (groupCall) {
                val gid = viewModel.groupId
                if (gid == null) {
                    permissionMessage = "Gruppe nicht gefunden."
                } else {
                    scope.launch {
                        val group = withContext(Dispatchers.IO) { container.repository.getGroup(gid) }
                        if (group != null) {
                            container.groupCallManager.startGroupCall(group, type)
                        } else {
                            permissionMessage = "Gruppe nicht gefunden."
                        }
                    }
                }
            } else {
                container.callManager.startCall(viewModel.peer, type)
            }
        } else if (!granted) {
            permissionMessage = "Mikrofon- und Kameraberechtigung werden für Anrufe benötigt."
        }
    }

    val recordPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        appViewModel.setSuppressLock(false)
        if (granted) startRecording(context, onStart = {
            recording = true
            recordStart = SystemClock.elapsedRealtime()
            recordFile = it.first
            recorder = it.second
        })
        else permissionMessage = "Mikrofonberechtigung wird für Sprachnachrichten benötigt."
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        appViewModel.setSuppressLock(false)
        if (result.values.any { it }) {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val loc = try {
                lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                    ?: lm?.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
            } catch (e: SecurityException) { null }
            if (loc != null) {
                viewModel.sendLocation(loc.latitude, loc.longitude, "Mein Standort", null)
            } else {
                permissionMessage = "Standort ist aktuell nicht verfügbar."
            }
        } else {
            permissionMessage = "Standortberechtigung wurde nicht erteilt."
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        appViewModel.setSuppressLock(false)
        if (uri != null) {
            scope.launch {
                val data = readFile(context, uri)
                if (data != null) {
                    viewModel.sendFile(data.bytes, data.name, data.mime.ifBlank { "image/*" }, null, viewOnce)
                } else permissionMessage = "Bild konnte nicht gelesen werden."
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        appViewModel.setSuppressLock(false)
        if (uri != null) {
            scope.launch {
                val data = readFile(context, uri)
                if (data != null) {
                    viewModel.sendFile(data.bytes, data.name, data.mime.ifBlank { "application/octet-stream" }, null, viewOnce)
                } else permissionMessage = "Datei konnte nicht gelesen werden."
            }
        }
    }

    // ---------------- display items

    val displayItems = remember(messages) {
        val items = mutableListOf<ChatDisplayItem>()
        var lastDay = ""
        for (m in messages.sortedBy { it.createdAt }) {
            val day = SimpleDateFormat("yyyy-MM-dd", Locale.GERMAN).format(Date(m.createdAt))
            if (day != lastDay) {
                items.add(ChatDisplayItem.DateHeader(m.createdAt))
                lastDay = day
            }
            items.add(ChatDisplayItem.Msg(m))
        }
        items.asReversed()
    }

    LaunchedEffect(messages.size) {
        if (displayItems.isNotEmpty()) listState.scrollToItem(0)
    }
    LaunchedEffect(imeVisible) {
        if (imeVisible && displayItems.isNotEmpty()) listState.scrollToItem(0)
    }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) viewModel.markRead()
    }

    // Recording timer
    LaunchedEffect(recording) {
        if (recording) {
            recordSeconds = 0
            while (recording) {
                delay(500)
                recordSeconds = ((SystemClock.elapsedRealtime() - recordStart) / 1000).toInt()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { recorder?.release() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.page)
            .imePadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            // ---------------- Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück", tint = colors.text)
                }
                SquallAvatar(name = title, size = 40.dp, avatarUrl = avatarUrl, online = connected && !isGroup)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (typing) "schreibt …" else subtitle,
                        color = if (typing) colors.accent else colors.secondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = {
                    pendingCallType = "audio"
                    pendingGroupCall = isGroup
                    appViewModel.setSuppressLock(true)
                    callPermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                }) {
                    Icon(
                        Icons.Filled.Call,
                        contentDescription = if (isGroup) "Gruppen-Sprachanruf" else "Sprachanruf",
                        tint = colors.accent,
                    )
                }
                IconButton(onClick = {
                    pendingCallType = "video"
                    pendingGroupCall = isGroup
                    appViewModel.setSuppressLock(true)
                    callPermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA))
                }) {
                    Icon(
                        Icons.Filled.Videocam,
                        contentDescription = if (isGroup) "Gruppen-Videoanruf" else "Videoanruf",
                        tint = colors.accent,
                    )
                }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Chat-Menü", tint = colors.text)
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        if (!isGroup) {
                            DropdownMenuItem(
                                text = { Text("Aufbewahrung: ${Retention.modeLabel(RetentionMode.fromWire(chat?.retentionMode), chat?.retentionSeconds)}") },
                                leadingIcon = { Icon(Icons.Filled.Lock, null) },
                                onClick = { showMenu = false; showRetention = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Kontakt umbenennen") },
                                leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                onClick = { showMenu = false; renameValue = contact?.nickname.orEmpty(); showRename = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Senden als", color = colors.secondary) },
                                enabled = false,
                                onClick = {},
                            )
                            val ownNumbers = listOfNotNull(appState.session?.mainNumber) + burners.map { it.burnerNumber }
                            ownNumbers.distinct().forEach { number ->
                                DropdownMenuItem(
                                    text = { Text(if (number == selectedSender) "✓ $number" else number) },
                                    onClick = { viewModel.selectSender(number); showMenu = false },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Chat löschen", color = colors.danger) },
                                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = colors.danger) },
                                onClick = { showMenu = false; showDeleteConfirm = true },
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text("Gruppe verlassen", color = colors.danger) },
                                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = colors.danger) },
                                onClick = {
                                    showMenu = false
                                    viewModel.groupId?.let { gid ->
                                        scope.launch(Dispatchers.IO) {
                                            container.repository.deleteGroup(gid)
                                        }
                                    }
                                    onDeleted()
                                },
                            )
                        }
                    }
                }
            }
            if (!connected) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.fill)
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Verbindung wird hergestellt …", color = colors.secondary, fontSize = 12.sp)
                }
            }

            // ---------------- Messages
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .imeNestedScroll(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(displayItems.size) { index ->
                    when (val item = displayItems[index]) {
                        is ChatDisplayItem.DateHeader -> DateSeparator(item.timestamp)
                        is ChatDisplayItem.Msg -> {
                            val msg = item.message
                            val isRevealed = !msg.viewOnce || revealed[msg.id] == true
                            MessageBubble(
                                message = msg,
                                viewModel = viewModel,
                                revealed = isRevealed,
                                onReveal = { revealed[msg.id] = true },
                                onConsumeViewOnce = { viewModel.consumeViewOnce(msg) },
                                onOpenImage = { bytes, viewOnceMsg ->
                                    showFullscreen = bytes
                                    fullscreenViewOnce = viewOnceMsg
                                },
                                onDelete = { viewModel.deleteMessage(msg.id) },
                            )
                        }
                    }
                }
                if (hasMore) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            TextButton(onClick = { viewModel.loadOlder() }, enabled = !loadingOlder) {
                                Text(if (loadingOlder) "Lade ältere Nachrichten …" else "Ältere Nachrichten laden", color = colors.accent)
                            }
                        }
                    }
                }
                if (loading && displayItems.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text("Nachrichten werden geladen …", color = colors.secondary, fontSize = 13.sp)
                        }
                    }
                }
            }

            if (!error.isNullOrBlank()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(error ?: "", color = colors.danger, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = viewModel::clearError) { Text("OK", color = colors.accent) }
                }
            }
            if (!permissionMessage.isNullOrBlank()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(permissionMessage ?: "", color = colors.danger, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { permissionMessage = null }) { Text("OK", color = colors.accent) }
                }
            }

            if (uploadProgress != null) {
                LinearProgressIndicator(
                    progress = { uploadProgress ?: 0f },
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.accent,
                )
            }

            // ---------------- Composer
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .then(if (imeVisible) Modifier else Modifier.navigationBarsPadding())
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                if (recording) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(colors.danger))
                        Spacer(Modifier.width(8.dp))
                        Text("Aufnahme läuft: ${recordSeconds} s", color = colors.danger, fontSize = 13.sp)
                    }
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    IconButton(onClick = { showAttachment = true }) {
                        Icon(Icons.Filled.AttachFile, contentDescription = "Anhang", tint = colors.secondary)
                    }
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = colors.fill,
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicTextField(
                                value = input,
                                onValueChange = {
                                    input = it
                                    viewModel.onInputChanged()
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 24.dp, max = 120.dp),
                                textStyle = TextStyle(color = colors.text, fontSize = 17.sp),
                                cursorBrush = SolidColor(colors.accent),
                                maxLines = 4,
                                decorationBox = { inner ->
                                    Box {
                                        if (input.isEmpty()) {
                                            Text("Nachricht", color = colors.secondary, fontSize = 17.sp)
                                        }
                                        inner()
                                    }
                                },
                            )
                            IconButton(
                                onClick = { viewOnce = !viewOnce },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.Filled.Visibility,
                                    contentDescription = "Einmal ansehen",
                                    tint = if (viewOnce) colors.accent else colors.secondary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    IconButton(onClick = {
                        if (input.isNotBlank()) {
                            val text = input
                            input = ""
                            viewModel.sendText(text, viewOnce)
                        } else if (recording) {
                            stopRecording(send = true, recorder = recorder, file = recordFile, startElapsed = recordStart, viewModel = viewModel, viewOnce = viewOnce, onDone = {
                                recording = false
                                recorder = null
                                recordFile = null
                            })
                        } else {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                startRecording(context, onStart = {
                                    recording = true
                                    recordStart = SystemClock.elapsedRealtime()
                                    recordFile = it.first
                                    recorder = it.second
                                })
                            } else {
                                appViewModel.setSuppressLock(true)
                                recordPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    }) {
                        Icon(
                            if (input.isNotBlank()) Icons.Filled.Send else if (recording) Icons.Filled.Stop else Icons.Filled.Mic,
                            contentDescription = if (recording) "Aufnahme stoppen" else "Senden",
                            tint = if (recording) colors.danger else colors.accentFill,
                        )
                    }
                }
                if (viewOnce) {
                    Text(
                        "Einmal ansehen ist für die nächste Nachricht aktiv",
                        color = colors.accent,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(start = 52.dp, top = 2.dp),
                    )
                }
            }
        }
    }

    // ---------------- Attachment sheet
    if (showAttachment) {
        ModalBottomSheet(
            onDismissRequest = { showAttachment = false },
            sheetState = sheetState,
            containerColor = colors.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = 18.dp),
            ) {
                Text(
                    "Anhang senden",
                    color = colors.text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
                SheetItem(Icons.Filled.Photo, "Bild") {
                    showAttachment = false
                    appViewModel.setSuppressLock(true)
                    imagePicker.launch("image/*")
                }
                SheetItem(Icons.Filled.AttachFile, "Datei") {
                    showAttachment = false
                    appViewModel.setSuppressLock(true)
                    filePicker.launch("*/*")
                }
                SheetItem(Icons.Filled.LocationOn, "Standort") {
                    showAttachment = false
                    appViewModel.setSuppressLock(true)
                    locationPermissionLauncher.launch(
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    )
                }
            }
        }
    }

    if (showRetention) {
        RetentionDialog(
            currentMode = RetentionMode.fromWire(chat?.retentionMode),
            currentSeconds = chat?.retentionSeconds,
            onDismiss = { showRetention = false },
            onSelect = { mode, seconds ->
                viewModel.setRetention(mode, seconds)
                showRetention = false
            },
        )
    }

    if (showRename) {
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("Kontakt umbenennen") },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = renameValue,
                    onValueChange = { renameValue = it },
                    label = { Text("Spitzname") },
                    shape = RoundedCornerShape(14.dp),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameContact(renameValue)
                    showRename = false
                }) { Text("Speichern") }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("Abbrechen") } },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Chat löschen?") },
            text = { Text("Der Chatverlauf wird für beide Seiten gelöscht.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    viewModel.deleteChat(onDone = onDeleted)
                }) { Text("Löschen", color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Abbrechen") } },
        )
    }

    if (showFullscreen != null) {
        val bytes = showFullscreen!!
        val viewOnceMsg = fullscreenViewOnce
        AlertDialog(
            onDismissRequest = {
                showFullscreen = null
                if (viewOnceMsg != null) viewModel.consumeViewOnce(viewOnceMsg)
                fullscreenViewOnce = null
            },
            confirmButton = {
                TextButton(onClick = {
                    showFullscreen = null
                    if (viewOnceMsg != null) viewModel.consumeViewOnce(viewOnceMsg)
                    fullscreenViewOnce = null
                }) { Text("Schließen") }
            },
            text = {
                AsyncImage(
                    model = ByteBuffer.wrap(bytes),
                    contentDescription = "Bild",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
                )
            },
        )
    }
}

@Composable
private fun SheetItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val colors = SquallThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = colors.accent)
        Spacer(Modifier.width(14.dp))
        Text(label, color = colors.text, fontSize = 17.sp)
    }
}

@Composable
private fun DateSeparator(timestamp: Long) {
    val colors = SquallThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        Surface(shape = RoundedCornerShape(10.dp), color = colors.fill) {
            Text(
                formatDateSeparator(timestamp),
                color = colors.secondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: ChatMessage,
    viewModel: ChatViewModel,
    revealed: Boolean,
    onReveal: () -> Unit,
    onConsumeViewOnce: () -> Unit,
    onOpenImage: (ByteArray, ChatMessage?) -> Unit,
    onDelete: () -> Unit,
) {
    val colors = SquallThemeTokens.colors
    val own = message.fromMe
    var menu by remember { mutableStateOf(false) }
    val bubbleColor = if (own) colors.accentFill else colors.otherBubble
    val textColor = if (own) Color.White else colors.text
    val secondaryColor = if (own) Color.White.copy(alpha = 0.75f) else colors.secondary

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (own) Arrangement.End else Arrangement.Start,
    ) {
        Box {
            Column(
                modifier = Modifier
                    .widthIn(max = 290.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(bubbleColor)
                    .combinedClickable(
                        onClick = { if (message.isCallSignal) Unit },
                        onLongClick = { if (own) menu = true },
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                if (message.failed) {
                    Text("Nachricht konnte nicht entschlüsselt werden", color = textColor, fontSize = 15.sp)
                } else if (message.viewOnce && !revealed) {
                    Row(
                        modifier = Modifier.clickable { onReveal() }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Visibility, contentDescription = null, tint = textColor, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Einmal ansehen", color = textColor, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                } else {
                    val payload = message.payload
                    if (message.isCallSignal) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Call, contentDescription = null, tint = textColor, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("[Anruf]", color = textColor, fontSize = 14.sp)
                        }
                    } else if (payload == null) {
                        Text(message.plaintext.orEmpty(), color = textColor, fontSize = 16.sp)
                    } else when (payload.type) {
                        "file" -> {
                            val isImage = payload.mimeType?.startsWith("image/") == true
                            if (isImage && payload.fileUrl != null) {
                                DecryptedImageBubble(
                                    fileUrl = payload.fileUrl,
                                    viewModel = viewModel,
                                    viewOnceMessage = if (message.viewOnce) message else null,
                                    onOpenImage = onOpenImage,
                                    modifier = Modifier
                                        .widthIn(max = 240.dp)
                                        .heightIn(max = 280.dp)
                                        .clip(RoundedCornerShape(12.dp)),
                                )
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Download, contentDescription = null, tint = textColor, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(payload.fileName ?: "Datei", color = textColor, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                        Text(formatFileSize(payload.fileSize ?: 0L), color = secondaryColor, fontSize = 12.sp)
                                        val url = payload.fileUrl
                                        if (url != null) {
                                            Text(
                                                "Antippen zum Herunterladen",
                                                color = secondaryColor,
                                                fontSize = 11.sp,
                                                modifier = Modifier.clickable {
                                                    // download/open handled in UI scope via callback below
                                                },
                                            )
                                        }
                                    }
                                }
                                FileDownloadButton(
                                    fileUrl = payload.fileUrl,
                                    fileName = payload.fileName,
                                    mimeType = payload.mimeType,
                                    viewModel = viewModel,
                                )
                            }
                            if (!payload.caption.isNullOrBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(payload.caption, color = textColor, fontSize = 15.sp)
                            }
                        }
                        "voice" -> {
                            VoiceBubble(
                                fileUrl = payload.fileUrl ?: "",
                                durationMs = payload.duration ?: 0L,
                                viewModel = viewModel,
                                tint = textColor,
                            )
                        }
                        "location" -> {
                            val label = payload.label?.takeIf { it.isNotBlank() } ?: "Standort"
                            Text(label, color = textColor, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            if (!payload.address.isNullOrBlank()) {
                                Text(payload.address, color = secondaryColor, fontSize = 13.sp)
                            }
                            Text(
                                String.format(Locale.GERMAN, "%.5f, %.5f", payload.lat ?: 0.0, payload.lon ?: 0.0),
                                color = secondaryColor,
                                fontSize = 12.sp,
                            )
                        }
                        "group_chat" -> {
                            Text(payload.sender ?: "", color = secondaryColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            Text(payload.text.orEmpty(), color = textColor, fontSize = 16.sp)
                        }
                        else -> {
                            Text(payload.text ?: message.plaintext.orEmpty(), color = textColor, fontSize = 16.sp)
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(formatTime(message.createdAt), color = secondaryColor, fontSize = 10.sp)
                    if (own) {
                        Spacer(Modifier.width(4.dp))
                        when {
                            message.entity.readAt != null -> Icon(
                                Icons.Filled.DoneAll,
                                contentDescription = "Gelesen",
                                tint = Color(0xFF64D2FF),
                                modifier = Modifier.size(14.dp),
                            )
                            message.entity.deliveredAt != null -> Icon(
                                Icons.Filled.DoneAll,
                                contentDescription = "Zugestellt",
                                tint = secondaryColor,
                                modifier = Modifier.size(14.dp),
                            )
                            else -> Icon(
                                Icons.Filled.Check,
                                contentDescription = "Gesendet",
                                tint = secondaryColor,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
                if (message.viewOnce && revealed) {
                    TextButton(
                        onClick = onConsumeViewOnce,
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        Text("Schließen & löschen", color = textColor, fontSize = 12.sp)
                    }
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Nachricht löschen", color = colors.danger) },
                    leadingIcon = { Icon(Icons.Filled.Delete, null, tint = colors.danger) },
                    onClick = { menu = false; onDelete() },
                )
            }
        }
    }
}

@Composable
private fun DecryptedImageBubble(
    fileUrl: String,
    viewModel: ChatViewModel,
    viewOnceMessage: ChatMessage?,
    onOpenImage: (ByteArray, ChatMessage?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val bytes by produceState<ByteArray?>(initialValue = null, fileUrl) {
        value = viewModel.downloadDecrypted(fileUrl)
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        val data = bytes
        if (data != null) {
            AsyncImage(
                model = ByteBuffer.wrap(data),
                contentDescription = "Bild",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenImage(data, viewOnceMessage) },
            )
        } else {
            Box(
                Modifier.fillMaxWidth().height(140.dp).background(Color.Black.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                Text("Bild wird entschlüsselt …", color = SquallThemeTokens.colors.secondary, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun FileDownloadButton(
    fileUrl: String?,
    fileName: String?,
    mimeType: String?,
    viewModel: ChatViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    if (fileUrl.isNullOrBlank()) return
    TextButton(
        enabled = !busy,
        onClick = {
            busy = true
            scope.launch {
                val file = viewModel.cacheDecrypted(fileUrl, fileName ?: "datei.bin")
                busy = false
                if (file != null) {
                    openFile(context, file, mimeType ?: "*/*")
                }
            }
        },
    ) {
        Text(if (busy) "Lade …" else "Öffnen", color = Color.White, fontSize = 12.sp)
    }
}

@Composable
private fun VoiceBubble(
    fileUrl: String,
    durationMs: Long,
    viewModel: ChatViewModel,
    tint: Color,
) {
    val scope = rememberCoroutineScope()
    var playing by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var loading by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { player?.release() }
            player = null
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = {
            if (playing) {
                runCatching { player?.stop() }
                runCatching { player?.release() }
                player = null
                playing = false
            } else if (!loading) {
                scope.launch {
                    loading = true
                    val f = file ?: viewModel.cacheDecrypted(fileUrl, "voice_${fileUrl.hashCode()}.m4a")
                    loading = false
                    if (f != null) {
                        file = f
                        runCatching {
                            val mp = MediaPlayer()
                            mp.setDataSource(f.absolutePath)
                            mp.prepare()
                            mp.start()
                            mp.setOnCompletionListener {
                                playing = false
                                runCatching { it.release() }
                                player = null
                            }
                            player = mp
                            playing = true
                        }.onFailure { playing = false }
                    }
                }
            }
        }) {
            Icon(
                if (playing) Icons.Filled.Pause else if (loading) Icons.Filled.Download else Icons.Filled.PlayArrow,
                contentDescription = if (playing) "Pause" else "Abspielen",
                tint = tint,
            )
        }
        Text(
            String.format(Locale.GERMAN, "%d:%02d", (durationMs / 1000) / 60, (durationMs / 1000) % 60),
            color = tint,
            fontSize = 14.sp,
        )
    }
}

@Composable
private fun RetentionDialog(
    currentMode: RetentionMode,
    currentSeconds: Long?,
    onDismiss: () -> Unit,
    onSelect: (RetentionMode, Long?) -> Unit,
) {
    var mode by remember { mutableStateOf(currentMode) }
    var seconds by remember { mutableStateOf(currentSeconds ?: 86_400L) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Aufbewahrung") },
        text = {
            Column {
                RetentionOption("Dauerhaft", mode == RetentionMode.FOREVER) { mode = RetentionMode.FOREVER }
                RetentionOption("Einmal ansehen", mode == RetentionMode.VIEW_ONCE) { mode = RetentionMode.VIEW_ONCE }
                RetentionOption("Dauer", mode == RetentionMode.DURATION) { mode = RetentionMode.DURATION }
                if (mode == RetentionMode.DURATION) {
                    Retention.allowedDurations.forEach { option ->
                        RetentionOption(Retention.durationLabel(option), seconds == option, indent = true) { seconds = option }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSelect(mode, if (mode == RetentionMode.DURATION) seconds else null) }) {
                Text("Übernehmen")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun RetentionOption(label: String, selected: Boolean, indent: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(start = if (indent) 18.dp else 0.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, fontSize = 15.sp)
    }
}

private fun startRecording(context: Context, onStart: (Pair<File, MediaRecorder>) -> Unit) {
    try {
        val file = File(context.cacheDir, "rec_${System.currentTimeMillis()}.m4a")
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        recorder.setOutputFile(file.absolutePath)
        recorder.prepare()
        recorder.start()
        onStart(file to recorder)
    } catch (e: Exception) {
        // ignored; user sees no recording started
    }
}

private fun stopRecording(
    send: Boolean,
    recorder: MediaRecorder?,
    file: File?,
    startElapsed: Long,
    viewModel: ChatViewModel,
    viewOnce: Boolean,
    onDone: () -> Unit,
) {
    val duration = SystemClock.elapsedRealtime() - startElapsed
    try {
        recorder?.stop()
    } catch (e: Exception) {
        // too short
    }
    runCatching { recorder?.release() }
    onDone()
    if (send && file != null && file.exists()) {
        if (duration >= 300) {
            runCatching {
                val bytes = file.readBytes()
                viewModel.sendVoice(bytes, durationMs = duration, viewOnce = viewOnce)
            }
        }
        file.delete()
    }
}

private data class ReadFile(val bytes: ByteArray, val name: String, val mime: String)

private suspend fun readFile(context: Context, uri: Uri): ReadFile? = withContext(Dispatchers.IO) {
    try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        var name = "datei"
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) name = cursor.getString(idx) ?: name
            }
        }
        if (name == "datei") name = uri.lastPathSegment?.substringAfterLast('/') ?: "datei"
        ReadFile(bytes, name, mime)
    } catch (e: Exception) {
        null
    }
}

private fun openFile(context: Context, file: File, mime: String) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Öffnen mit"))
    } catch (e: Exception) {
        // no viewer available
    }
}
