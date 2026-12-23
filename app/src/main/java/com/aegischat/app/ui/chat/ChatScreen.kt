package com.aegischat.app.ui.chat

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.provider.CalendarContract
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.CheckCircle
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
import com.aegischat.app.data.crypto.CryptoEngine
import com.aegischat.app.data.session.ChatMessage
import com.aegischat.app.domain.GeoResult
import com.aegischat.app.domain.KeyVerificationState
import com.aegischat.app.domain.LinkDetection
import com.aegischat.app.domain.LinkPreview
import com.aegischat.app.domain.LocalContact
import com.aegischat.app.domain.Profile
import com.aegischat.app.domain.SecurityNumber
import com.aegischat.app.domain.StegoCodec
import com.aegischat.app.ui.theme.SquallTextField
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
    val chatTheme by container.settings.chatTheme.collectAsState()
    val chatFontSize by container.settings.chatFontSize.collectAsState()
    val bubbleWidthPercent by container.settings.bubbleWidthPercent.collectAsState()
    val bubbleColorPref by container.settings.bubbleColor.collectAsState()
    val watermarkEnabled by container.settings.watermarkEnabled.collectAsState()
    val ownBubble = com.aegischat.app.ui.theme.ChatVisuals.ownBubbleColor(chatTheme, colors.isDark, bubbleColorPref)
    val ownBubbleText = com.aegischat.app.ui.theme.ChatVisuals.contrastTextColor(ownBubble)
    val otherBubble = com.aegischat.app.ui.theme.ChatVisuals.otherBubbleColor(chatTheme, colors.isDark)
    val bubbleMaxWidth = (290f * (bubbleWidthPercent.coerceIn(50, 88) / 65f)).coerceIn(180f, 420f).dp

    val isGroup = viewModel.groupId != null
    val title = if (isGroup) viewModel.groupName ?: "Gruppe" else contact?.display ?: chat?.peerName ?: viewModel.peer
    val verification by viewModel.verification.collectAsState()
    val subtitle = if (isGroup) "Gruppe" else {
        val number = contact?.number ?: viewModel.peer
        when (verification) {
            KeyVerificationState.VERIFIED -> "Verifiziert · $number"
            KeyVerificationState.CHANGED -> "Schlüssel geändert! · $number"
            else -> number
        }
    }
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
    var stegoEnabled by remember { mutableStateOf(false) }
    var stegoText by remember { mutableStateOf("") }
    var stegoFoundText by remember { mutableStateOf<String?>(null) }
    var watermarkTick by remember { mutableStateOf(System.currentTimeMillis()) }
    var showLocationDialog by remember { mutableStateOf(false) }
    var showEventDialog by remember { mutableStateOf(false) }
    var showContactCard by remember { mutableStateOf(false) }
    var showSecurityNumber by remember { mutableStateOf(false) }
    var contactProfile by remember { mutableStateOf<Profile?>(null) }
    LaunchedEffect(contact?.publicKey) { viewModel.refreshVerification() }
    LaunchedEffect(showContactCard) {
        if (showContactCard) {
            val p = viewModel.resolveProfile()
            contactProfile = p
            if (p?.publicKey != null && p.publicKey != contact?.publicKey) viewModel.refreshVerification(p.publicKey)
        }
    }
    val revealed = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(appState.pendingShareText) {
        val shared = appState.pendingShareText
        if (!shared.isNullOrBlank()) {
            input = shared
            appViewModel.consumeSharedText()
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            watermarkTick = System.currentTimeMillis()
        }
    }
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
                scope.launch {
                    val geo = viewModel.geoReverse(loc.latitude, loc.longitude)
                    viewModel.sendLocation(
                        loc.latitude,
                        loc.longitude,
                        geo?.name?.takeIf { it.isNotBlank() } ?: "Mein Standort",
                        geo?.displayName,
                    )
                }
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
                    if (stegoEnabled && stegoText.isNotBlank() && !isGroup) {
                        val key = withContext(Dispatchers.IO) { runCatching { container.repository.ensureSharedKey(viewModel.peer) }.getOrNull() }
                        val envelope = key?.let { runCatching { CryptoEngine.encryptPayload(stegoText, it) }.getOrNull() }
                        val bitmap = envelope?.let { runCatching { BitmapFactory.decodeByteArray(data.bytes, 0, data.bytes.size) }.getOrNull() }
                        val out = if (bitmap != null && envelope != null) {
                            val pixels = IntArray(bitmap.width * bitmap.height)
                            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                            val encoded = StegoCodec.encode(pixels, envelope)
                            if (encoded == null) {
                                permissionMessage = "Das gewählte Bild ist zu klein für diese Geheimbotschaft."
                                null
                            } else {
                                val outBmp = Bitmap.createBitmap(encoded, bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
                                val baos = java.io.ByteArrayOutputStream()
                                outBmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
                                baos.toByteArray() to "stego-${data.name.substringBeforeLast('.')}.png"
                            }
                        } else {
                            permissionMessage = "Bild konnte für die Geheimbotschaft nicht vorbereitet werden."
                            null
                        }
                        if (out != null) {
                            viewModel.sendFile(out.first, out.second, "image/png", null, viewOnce)
                            stegoEnabled = false
                            stegoText = ""
                        }
                    } else {
                        viewModel.sendFile(data.bytes, data.name, data.mime.ifBlank { "image/*" }, null, viewOnce)
                    }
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
                Row(
                    modifier = Modifier.weight(1f).clickable(enabled = !isGroup) {
                        showContactCard = true
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SquallAvatar(name = title, size = 40.dp, avatarUrl = avatarUrl, online = connected && !isGroup)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (typing) "schreibt …" else subtitle,
                            color = when {
                                typing -> colors.accent
                                verification == KeyVerificationState.CHANGED -> colors.danger
                                verification == KeyVerificationState.VERIFIED -> Color(0xFF34C759)
                                else -> colors.secondary
                            },
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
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
                                text = { Text("Kontaktkarte") },
                                leadingIcon = { Icon(Icons.Filled.Person, null) },
                                onClick = { showMenu = false; showContactCard = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Sicherheitsnummer") },
                                leadingIcon = { Icon(Icons.Filled.CheckCircle, null) },
                                onClick = { showMenu = false; showSecurityNumber = true },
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
                                ownBubble = ownBubble,
                                ownBubbleText = ownBubbleText,
                                otherBubble = otherBubble,
                                textSize = chatFontSize,
                                maxWidth = bubbleMaxWidth,
                                onReveal = { revealed[msg.id] = true },
                                onConsumeViewOnce = { viewModel.consumeViewOnce(msg) },
                                onOpenImage = { bytes, viewOnceMsg ->
                                    // Try LSB steganography decode before showing the image normally.
                                    scope.launch {
                                        val hidden = withContext(Dispatchers.IO) {
                                            runCatching {
                                                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                                val pixels = IntArray(bmp.width * bmp.height)
                                                bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                                                val envelope = StegoCodec.decode(pixels)
                                                if (envelope != null) {
                                                    val key = container.repository.cachedKey(viewModel.peer)
                                                        ?: runCatching { container.repository.ensureSharedKey(viewModel.peer) }.getOrNull()
                                                    key?.let { CryptoEngine.decryptPayloadOrNull(envelope, it) }
                                                } else null
                                            }.getOrNull()
                                        }
                                        if (!hidden.isNullOrBlank()) stegoFoundText = hidden
                                        showFullscreen = bytes
                                        fullscreenViewOnce = viewOnceMsg
                                    }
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
        // Dezentrales Wasserzeichen üüber den Chat-Viewport (nicht interaktiv).
        if (watermarkEnabled) {
            val user = appState.session
            val stamp = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMAN).format(Date(watermarkTick))
            val text = "SQUALL • ${user?.username ?: ""} (ID: ${user?.mainNumber ?: ""}) • $stamp • VERTRAULICH"
            Column(
                modifier = Modifier.fillMaxSize().padding(top = 64.dp, bottom = 70.dp, start = 8.dp, end = 8.dp),
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                repeat(4) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        repeat(3) {
                            Text(text, color = colors.text.copy(alpha = 0.07f), fontSize = 9.sp, maxLines = 1)
                        }
                    }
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
                if (!isGroup) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Versteckte Nachricht im Bild", color = colors.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        androidx.compose.material3.Switch(checked = stegoEnabled, onCheckedChange = { stegoEnabled = it; if (!it) stegoText = "" })
                    }
                    if (stegoEnabled) {
                        SquallTextField(
                            value = stegoText,
                            onValueChange = { stegoText = it },
                            label = "Geheimbotschaft (E2EE im Bild)",
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                }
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
                    showLocationDialog = true
                }
                SheetItem(Icons.Filled.DateRange, "Event") {
                    showAttachment = false
                    showEventDialog = true
                }
            }
        }
    }

    if (showLocationDialog) {
        LocationDialog(
            viewModel = viewModel,
            onDismiss = { showLocationDialog = false },
            onPick = { lat, lon, label, address ->
                viewModel.sendLocation(lat, lon, label, address)
                showLocationDialog = false
            },
            onRequestMyLocation = {
                appViewModel.setSuppressLock(true)
                locationPermissionLauncher.launch(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                )
                showLocationDialog = false
            },
        )
    }

    if (showEventDialog) {
        EventDialog(
            onDismiss = { showEventDialog = false },
            onSend = { title, date, time, loc, desc ->
                viewModel.sendEvent(title, date, time, loc, desc)
                showEventDialog = false
            },
        )
    }

    if (showContactCard) {
        ContactCardDialog(
            contact = contact,
            profile = contactProfile,
            verification = verification,
            messages = messages,
            hasMore = hasMore,
            loadingOlder = loadingOlder,
            viewModel = viewModel,
            onLoadAll = { viewModel.loadAllHistory() },
            onCall = {
                pendingCallType = "audio"
                pendingGroupCall = false
                appViewModel.setSuppressLock(true)
                callPermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            },
            onRename = {
                showContactCard = false
                renameValue = contact?.nickname.orEmpty()
                showRename = true
            },
            onSecurityNumber = {
                showContactCard = false
                showSecurityNumber = true
            },
            onDelete = {
                showContactCard = false
                viewModel.deleteContact(onDone = onDeleted)
            },
            onDismiss = { showContactCard = false },
        )
    }

    if (showSecurityNumber) {
        SecurityNumberDialog(
            peerNumber = contact?.number ?: viewModel.peer,
            localPublicKey = viewModel.ownPublicKey(),
            peerPublicKey = contact?.publicKey.orEmpty(),
            verification = verification,
            onMarkVerified = { viewModel.markVerified(contact?.publicKey.orEmpty()) },
            onUnmark = { viewModel.unmarkVerified() },
            onDismiss = { showSecurityNumber = false },
        )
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

    if (stegoFoundText != null) {
        AlertDialog(
            onDismissRequest = { stegoFoundText = null },
            title = { Text("Versteckte Nachricht gefunden") },
            text = { Text(stegoFoundText ?: "") },
            confirmButton = { TextButton(onClick = { stegoFoundText = null }) { Text("OK") } },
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
    ownBubble: Color,
    ownBubbleText: Color,
    otherBubble: Color,
    textSize: Float,
    maxWidth: androidx.compose.ui.unit.Dp,
    onReveal: () -> Unit,
    onConsumeViewOnce: () -> Unit,
    onOpenImage: (ByteArray, ChatMessage?) -> Unit,
    onDelete: () -> Unit,
) {
    val colors = SquallThemeTokens.colors
    val mapContext = LocalContext.current
    val own = message.fromMe
    var menu by remember { mutableStateOf(false) }
    val bubbleColor = if (own) ownBubble else otherBubble
    val textColor = if (own) ownBubbleText else colors.text
    val secondaryColor = if (own) ownBubbleText.copy(alpha = 0.75f) else colors.secondary

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (own) Arrangement.End else Arrangement.Start,
    ) {
        Box {
            Column(
                modifier = Modifier
                    .widthIn(max = maxWidth)
                    .clip(RoundedCornerShape(18.dp))
                    .background(bubbleColor)
                    .combinedClickable(
                        onClick = { if (message.isCallSignal) Unit },
                        onLongClick = { if (own) menu = true },
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                if (message.failed) {
                    Text("Nachricht konnte nicht entschlüsselt werden", color = textColor, fontSize = textSize.sp)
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
                        PlainTextWithCards(
                            text = message.plaintext.orEmpty(),
                            viewModel = viewModel,
                            textColor = textColor,
                            secondaryColor = secondaryColor,
                            fontSize = textSize,
                        )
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
                            Text(
                                "In Karten öffnen",
                                color = Color(0xFF64D2FF),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .clickable { openMaps(mapContext, payload.lat ?: 0.0, payload.lon ?: 0.0, label) },
                            )
                        }
                        "event" -> {
                            EventBubble(payload, textColor, secondaryColor)
                        }
                        "group_chat" -> {
                            Text(payload.sender ?: "", color = secondaryColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            PlainTextWithCards(
                                text = payload.text.orEmpty(),
                                viewModel = viewModel,
                                textColor = textColor,
                                secondaryColor = secondaryColor,
                                fontSize = 16f,
                            )
                        }
                        else -> {
                            PlainTextWithCards(
                                text = payload.text ?: message.plaintext.orEmpty(),
                                viewModel = viewModel,
                                textColor = textColor,
                                secondaryColor = secondaryColor,
                                fontSize = textSize,
                            )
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

private fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        // no browser available
    }
}

private fun openMaps(context: Context, lat: Double, lon: Double, label: String?) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(LinkDetection.mapsIntentUri(lat, lon, label))))
    } catch (e: Exception) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(LinkDetection.osmUrl(lat, lon)))) }
    }
}

private fun openCalendar(context: Context, title: String, date: String?, time: String?, location: String?, description: String?) {
    runCatching {
        val datePart = date?.takeIf { it.isNotBlank() }
        val timePart = time?.takeIf { it.isNotBlank() } ?: "09:00"
        val start = if (datePart != null) {
            runCatching { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.GERMAN).parse("$datePart $timePart")?.time }.getOrNull()
        } else null
        val startMs = start ?: System.currentTimeMillis()
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startMs + 60 * 60 * 1000L)
            if (!location.isNullOrBlank()) putExtra(CalendarContract.Events.EVENT_LOCATION, location)
            if (!description.isNullOrBlank()) putExtra(CalendarContract.Events.DESCRIPTION, description)
        }
        context.startActivity(intent)
    }
}

@Composable
private fun PlainTextWithCards(
    text: String,
    viewModel: ChatViewModel,
    textColor: Color,
    secondaryColor: Color,
    fontSize: Float,
) {
    val url = remember(text) { LinkDetection.firstUrl(text) }
    val mapCoords = remember(url) { LinkDetection.mapCoordinates(url) }
    val candidate = remember(text, url) { if (url == null) LinkDetection.geoCandidate(text) else null }
    val preview by produceState<LinkPreview?>(initialValue = null, url) {
        if (url != null && mapCoords == null) value = viewModel.loadLinkPreview(url)
    }
    val geo by produceState<GeoResult?>(initialValue = null, candidate) {
        if (candidate != null) value = viewModel.geoSearch(candidate).firstOrNull()
    }
    Column {
        Text(text, color = textColor, fontSize = fontSize.sp)
        if (mapCoords != null) {
            MapCard(lat = mapCoords.lat, lon = mapCoords.lon, label = null, textColor = textColor, secondaryColor = secondaryColor)
        } else {
            preview?.let { p ->
                LinkPreviewCard(preview = p, textColor = textColor, secondaryColor = secondaryColor)
            }
            if (preview == null && mapCoords == null && geo != null) {
                MapCard(
                    lat = geo!!.lat,
                    lon = geo!!.lon,
                    label = geo?.name?.takeIf { it.isNotBlank() } ?: geo?.displayName,
                    textColor = textColor,
                    secondaryColor = secondaryColor,
                )
            }
        }
    }
}

@Composable
private fun LinkPreviewCard(preview: LinkPreview, textColor: Color, secondaryColor: Color) {
    val context = LocalContext.current
    val target = preview.finalUrl?.takeIf { it.isNotBlank() } ?: preview.url
    if (target.isBlank()) return
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = secondaryColor.copy(alpha = 0.12f),
        modifier = Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .clickable { openUrl(context, target) },
    ) {
        Column {
            val image = preview.image
            if (!image.isNullOrBlank()) {
                AsyncImage(
                    model = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)),
                )
            }
            Column(Modifier.padding(8.dp)) {
                Text(
                    preview.siteName?.takeIf { it.isNotBlank() } ?: preview.title?.takeIf { it.isNotBlank() } ?: "Link",
                    color = secondaryColor,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!preview.title.isNullOrBlank()) {
                    Text(preview.title ?: "", color = textColor, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (!preview.description.isNullOrBlank()) {
                    Text(preview.description ?: "", color = secondaryColor, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(target, color = secondaryColor, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun MapCard(lat: Double, lon: Double, label: String?, textColor: Color, secondaryColor: Color) {
    val context = LocalContext.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = secondaryColor.copy(alpha = 0.12f),
        modifier = Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .clickable { openMaps(context, lat, lon, label) },
    ) {
        Column(Modifier.padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.LocationOn, contentDescription = null, tint = textColor, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(label?.takeIf { it.isNotBlank() } ?: "Karte", color = textColor, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(String.format(Locale.GERMAN, "%.5f, %.5f", lat, lon), color = secondaryColor, fontSize = 12.sp)
            Text("In Karten öffnen", color = secondaryColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun EventBubble(payload: com.aegischat.app.domain.ParsedPayload, textColor: Color, secondaryColor: Color) {
    val context = LocalContext.current
    Column {
        Text(payload.title?.takeIf { it.isNotBlank() } ?: "Event", color = textColor, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        val whenLine = listOfNotNull(
            payload.date?.takeIf { it.isNotBlank() },
            payload.time?.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        if (whenLine.isNotBlank()) Text(whenLine, color = secondaryColor, fontSize = 12.sp)
        if (!payload.location.isNullOrBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.LocationOn, contentDescription = null, tint = secondaryColor, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text(payload.location ?: "", color = secondaryColor, fontSize = 12.sp)
            }
        }
        if (!payload.description.isNullOrBlank()) {
            Text(payload.description ?: "", color = textColor, fontSize = 13.sp)
        }
        Text(
            "In Kalender eintragen",
            color = Color(0xFF64D2FF),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 4.dp).clickable {
                openCalendar(context, payload.title ?: "Event", payload.date, payload.time, payload.location, payload.description)
            },
        )
    }
}

@Composable
private fun LocationDialog(
    viewModel: ChatViewModel,
    onDismiss: () -> Unit,
    onPick: (Double, Double, String?, String?) -> Unit,
    onRequestMyLocation: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val colors = SquallThemeTokens.colors
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<GeoResult>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Standort senden") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                SquallTextField(
                    value = query,
                    onValueChange = { query = it; error = null },
                    label = "Adresse oder Ort suchen",
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        enabled = query.isNotBlank() && !loading,
                        onClick = {
                            loading = true
                            error = null
                            scope.launch {
                                val list = viewModel.geoSearch(query)
                                results = list
                                loading = false
                                if (list.isEmpty()) error = "Keine Treffer gefunden."
                            }
                        },
                    ) { Text("Suchen") }
                    TextButton(onClick = onRequestMyLocation) { Text("Mein Standort") }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent)
                if (!error.isNullOrBlank()) Text(error ?: "", color = colors.danger, fontSize = 12.sp)
                results.forEach { result ->
                    Column(
                        Modifier.fillMaxWidth().clickable {
                            onPick(result.lat, result.lon, result.name?.takeIf { it.isNotBlank() } ?: result.displayName, result.displayName)
                        }.padding(vertical = 8.dp),
                    ) {
                        Text(result.name?.takeIf { it.isNotBlank() } ?: result.displayName.orEmpty(), color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        if (!result.displayName.isNullOrBlank() && result.displayName != result.name) {
                            Text(result.displayName ?: "", color = colors.secondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text(String.format(Locale.GERMAN, "%.5f, %.5f", result.lat, result.lon), color = colors.secondary, fontSize = 11.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun EventDialog(onDismiss: () -> Unit, onSend: (String, String?, String?, String?, String?) -> Unit) {
    val colors = SquallThemeTokens.colors
    var title by remember { mutableStateOf("") }
    var date by remember { mutableStateOf("") }
    var time by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Event senden") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SquallTextField(value = title, onValueChange = { if (it.length <= 120) title = it; localError = null }, label = "Titel (Pflicht)")
                SquallTextField(value = date, onValueChange = { date = it.take(10); localError = null }, label = "Datum (YYYY-MM-DD)")
                SquallTextField(value = time, onValueChange = { time = it.take(5); localError = null }, label = "Uhrzeit (HH:MM)")
                SquallTextField(value = location, onValueChange = { if (it.length <= 120) location = it }, label = "Ort")
                SquallTextField(value = description, onValueChange = { if (it.length <= 500) description = it }, label = "Beschreibung")
                if (!localError.isNullOrBlank()) Text(localError ?: "", color = colors.danger, fontSize = 12.sp)
                Text("Datum oder Uhrzeit ist Pflicht.", color = colors.secondary, fontSize = 11.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cleanTitle = title.trim()
                when {
                    cleanTitle.isBlank() -> localError = "Bitte einen Titel eingeben."
                    cleanTitle.length > 120 -> localError = "Titel darf max. 120 Zeichen lang sein."
                    date.isBlank() && time.isBlank() -> localError = "Bitte Datum oder Uhrzeit angeben."
                    date.isNotBlank() && !Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(date) -> localError = "Datum bitte als YYYY-MM-DD eingeben."
                    time.isNotBlank() && !Regex("^\\d{2}:\\d{2}$").matches(time) -> localError = "Uhrzeit bitte als HH:MM eingeben."
                    else -> onSend(
                        cleanTitle,
                        date.takeIf { it.isNotBlank() },
                        time.takeIf { it.isNotBlank() },
                        location.trim().takeIf { it.isNotBlank() },
                        description.trim().takeIf { it.isNotBlank() },
                    )
                }
            }) { Text("Senden") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun ContactCardDialog(
    contact: LocalContact?,
    profile: Profile?,
    verification: KeyVerificationState,
    messages: List<ChatMessage>,
    hasMore: Boolean,
    loadingOlder: Boolean,
    viewModel: ChatViewModel,
    onLoadAll: () -> Unit,
    onCall: () -> Unit,
    onRename: () -> Unit,
    onSecurityNumber: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SquallThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }
    val number = contact?.number ?: profile?.mainNumber ?: viewModel.peer
    val name = contact?.display ?: profile?.displayName ?: profile?.username ?: number
    val bio = profile?.bio?.takeIf { it.isNotBlank() }
    val avatar = contact?.avatarUrl ?: profile?.avatarUrl
    val tabs = listOf("Alle", "Medien", "Dateien", "Links", "Orte")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kontaktkarte") },
        text = {
            Column(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SquallAvatar(name = name, size = 52.dp, avatarUrl = avatar)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(number, color = colors.secondary, fontSize = 13.sp)
                        if (!bio.isNullOrBlank()) Text(bio ?: "", color = colors.secondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            when (verification) {
                                KeyVerificationState.VERIFIED -> "Verifiziert"
                                KeyVerificationState.CHANGED -> "Schlüssel geändert!"
                                KeyVerificationState.UNAVAILABLE -> "Verifizierung nicht verfügbar"
                                else -> "Nicht verifiziert"
                            },
                            color = when (verification) {
                                KeyVerificationState.VERIFIED -> Color(0xFF34C759)
                                KeyVerificationState.CHANGED -> colors.danger
                                else -> colors.secondary
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                if (verification == KeyVerificationState.CHANGED) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = colors.danger, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sicherheitsnummer hat sich geändert. Bitte erneut prüfen.", color = colors.danger, fontSize = 12.sp)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onCall) { Text("Anrufen") }
                    TextButton(onClick = onRename) { Text("Bearbeiten") }
                    TextButton(onClick = onSecurityNumber) { Text("Verifizieren") }
                }
                Row(
                    Modifier.fillMaxWidth().background(colors.fill, RoundedCornerShape(10.dp)).padding(2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    tabs.forEachIndexed { index, label ->
                        TextButton(onClick = { tab = index }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Text(label, color = if (tab == index) colors.accent else colors.secondary, fontSize = 12.sp, fontWeight = if (tab == index) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    when (tab) {
                        0 -> {
                            val mediaCount = messages.count { it.payload?.type == "file" && it.payload.mimeType?.startsWith("image/") == true }
                            val fileCount = messages.count { it.payload?.type == "file" && it.payload.mimeType?.startsWith("image/") != true }
                            val voiceCount = messages.count { it.payload?.type == "voice" }
                            val placeCount = messages.count { it.payload?.type == "location" || it.payload?.type == "event" }
                            Text("${messages.size} Nachrichten im lokalen Verlauf", color = colors.secondary, fontSize = 12.sp)
                            Text("$mediaCount Bilder · $fileCount Dateien · $voiceCount Sprachnachrichten · $placeCount Orte/Events", color = colors.secondary, fontSize = 12.sp)
                            Text(messages.lastOrNull()?.plaintext?.takeIf { it.isNotBlank() } ?: "", color = colors.text, fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        }
                        1 -> {
                            val images = messages.filter { it.payload?.type == "file" && it.payload.mimeType?.startsWith("image/") == true && it.payload.fileUrl != null }
                            if (images.isEmpty()) Text("Keine Medien", color = colors.secondary, fontSize = 13.sp)
                            images.chunked(3).forEach { row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    row.forEach { msg ->
                                        ContactMediaThumb(msg.payload?.fileUrl ?: "", viewModel)
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                            }
                        }
                        2 -> {
                            val files = messages.filter { it.payload?.type == "file" && it.payload.mimeType?.startsWith("image/") != true || it.payload?.type == "voice" }
                            if (files.isEmpty()) Text("Keine Dateien", color = colors.secondary, fontSize = 13.sp)
                            files.forEach { msg ->
                                val p = msg.payload
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        val url = p?.fileUrl ?: return@clickable
                                        scope.launch {
                                            val name = p.fileName ?: "datei-$url.hashCode().m4a"
                                            val f = viewModel.cacheDecrypted(url, name)
                                            if (f != null) openFile(context, f, p.mimeType ?: "*/*")
                                        }
                                    }.padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Filled.Download, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(p?.fileName ?: if (p?.type == "voice") "Sprachnachricht" else "Datei", color = colors.text, fontSize = 14.sp)
                                        Text(if (p?.type == "voice") "${((p.duration ?: 0L) / 1000)} s" else formatFileSize(p?.fileSize ?: 0L), color = colors.secondary, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                        3 -> {
                            val links = messages.flatMap { msg ->
                                val text = when {
                                    msg.payload == null -> msg.plaintext
                                    msg.payload.type == "group_chat" || msg.payload.type == "text" -> msg.payload.text
                                    else -> null
                                }
                                LinkDetection.allUrls(text)
                            }.distinct()
                            if (links.isEmpty()) Text("Keine Links", color = colors.secondary, fontSize = 13.sp)
                            links.forEach { url ->
                                Text(
                                    url,
                                    color = colors.accent,
                                    fontSize = 13.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth().clickable { openUrl(context, url) }.padding(vertical = 6.dp),
                                )
                            }
                        }
                        else -> {
                            val places = messages.filter { it.payload?.type == "location" || it.payload?.type == "event" }
                            if (places.isEmpty()) Text("Keine Orte oder Events", color = colors.secondary, fontSize = 13.sp)
                            places.forEach { msg ->
                                val p = msg.payload ?: return@forEach
                                if (p.type == "location") {
                                    Column(
                                        Modifier.fillMaxWidth().clickable { openMaps(context, p.lat ?: 0.0, p.lon ?: 0.0, p.label) }.padding(vertical = 6.dp),
                                    ) {
                                        Text(p.label?.takeIf { it.isNotBlank() } ?: "Standort", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                        if (!p.address.isNullOrBlank()) Text(p.address ?: "", color = colors.secondary, fontSize = 12.sp)
                                    }
                                } else {
                                    Column(
                                        Modifier.fillMaxWidth().clickable {
                                            openCalendar(context, p.title ?: "Event", p.date, p.time, p.location, p.description)
                                        }.padding(vertical = 6.dp),
                                    ) {
                                        Text(p.title?.takeIf { it.isNotBlank() } ?: "Event", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                        Text(listOfNotNull(p.date?.takeIf { it.isNotBlank() }, p.time?.takeIf { it.isNotBlank() }, p.location?.takeIf { it.isNotBlank() }).joinToString(" · "), color = colors.secondary, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                    if (hasMore) {
                        TextButton(onClick = onLoadAll, enabled = !loadingOlder, modifier = Modifier.fillMaxWidth()) {
                            Text(if (loadingOlder) "Lade …" else "Alle Nachrichten laden", color = colors.accent, fontSize = 12.sp)
                        }
                    }
                }
                if (!confirmDelete) {
                    TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Kontakt entfernen", color = colors.danger, fontSize = 13.sp)
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        Text("Wirklich entfernen?", color = colors.danger, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = onDelete) { Text("Entfernen", color = colors.danger) }
                        TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Schließen") } },
    )
}

@Composable
private fun ContactMediaThumb(fileUrl: String, viewModel: ChatViewModel) {
    val colors = SquallThemeTokens.colors
    val bytes by produceState<ByteArray?>(initialValue = null, fileUrl) {
        if (fileUrl.isNotBlank()) value = viewModel.downloadDecrypted(fileUrl)
    }
    Box(
        Modifier.size(76.dp).clip(RoundedCornerShape(8.dp)).background(colors.fill),
        contentAlignment = Alignment.Center,
    ) {
        val data = bytes
        if (data != null) {
            AsyncImage(
                model = ByteBuffer.wrap(data),
                contentDescription = "Medium",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text("…", color = colors.secondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SecurityNumberDialog(
    peerNumber: String,
    localPublicKey: String,
    peerPublicKey: String,
    verification: KeyVerificationState,
    onMarkVerified: () -> Unit,
    onUnmark: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = SquallThemeTokens.colors
    val available = localPublicKey.isNotBlank() && peerPublicKey.isNotBlank()
    val groups = remember(localPublicKey, peerPublicKey) {
        if (available) SecurityNumber.groups(localPublicKey, peerPublicKey) else emptyList()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sicherheitsnummer") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!available) {
                    Text("Sicherheitsnummer ist für diesen Kontakt nicht verfügbar.", color = colors.secondary, fontSize = 13.sp)
                } else {
                    Text("Vergleiche diese 12 Gruppen mit deinem Gegenüber:", color = colors.secondary, fontSize = 12.sp)
                    groups.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            row.forEach { group ->
                                Text(group, color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.sp, modifier = Modifier.padding(vertical = 2.dp))
                            }
                        }
                    }
                    Text("Dein Fingerprint: ${SecurityNumber.fingerprint(localPublicKey)}", color = colors.secondary, fontSize = 11.sp)
                    Text("Fingerprint $peerNumber: ${SecurityNumber.fingerprint(peerPublicKey)}", color = colors.secondary, fontSize = 11.sp)
                }
                Text(
                    when (verification) {
                        KeyVerificationState.VERIFIED -> "Status: Verifiziert"
                        KeyVerificationState.CHANGED -> "Status: Schlüssel geändert – Sicherheitsnummer hat sich geändert!"
                        KeyVerificationState.UNAVAILABLE -> "Status: Nicht verfügbar"
                        else -> "Status: Nicht verifiziert"
                    },
                    color = when (verification) {
                        KeyVerificationState.VERIFIED -> Color(0xFF34C759)
                        KeyVerificationState.CHANGED -> colors.danger
                        else -> colors.text
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        },
        confirmButton = {
            if (available) {
                if (verification == KeyVerificationState.VERIFIED) {
                    TextButton(onClick = onUnmark) { Text("Verifizierung aufheben") }
                } else {
                    TextButton(onClick = onMarkVerified) { Text("Als verifiziert markieren") }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Schließen") } },
    )
}
