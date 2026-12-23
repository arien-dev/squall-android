package com.aegischat.app.ui.settings

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.aegischat.app.AppViewModel
import com.aegischat.app.BuildConfig
import com.aegischat.app.domain.BackupExporter
import com.aegischat.app.domain.DeadManOption
import com.aegischat.app.notifications.IncomingCallRinger
import com.aegischat.app.ui.lock.BiometricHelper
import com.aegischat.app.ui.theme.PrimaryButton
import com.aegischat.app.ui.theme.SettingsRow
import com.aegischat.app.ui.theme.SquallAvatar
import com.aegischat.app.ui.theme.SquallCard
import com.aegischat.app.ui.theme.SquallSettingsGroup
import com.aegischat.app.ui.theme.SquallTextField
import com.aegischat.app.ui.theme.SquallThemeTokens
import com.aegischat.app.ui.theme.ThinDivider

@Composable
fun SettingsScreen(
    appViewModel: AppViewModel,
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onOpenBurners: () -> Unit,
    onOpenQr: () -> Unit,
    onOpenSupport: () -> Unit,
    onOpenAdmin: () -> Unit,
) {
    val colors = SquallThemeTokens.colors
    val context = LocalContext.current
    val activity = LocalActivity.current as? FragmentActivity
    val state by viewModel.state.collectAsState()
    val appState by appViewModel.state.collectAsState()
    val settings = appViewModel.container.settings
    val theme by settings.theme.collectAsState()
    val pushEnabled by settings.pushEnabled.collectAsState()
    val biometricEnabled by settings.biometricEnabled.collectAsState()
    val readReceipts by settings.readReceipts.collectAsState()
    val paddingEnabled by settings.paddingEnabled.collectAsState()
    val watermarkEnabled by settings.watermarkEnabled.collectAsState()
    val notificationPreview by settings.notificationPreview.collectAsState()
    val stealthMode by settings.stealthMode.collectAsState()
    val chatTheme by settings.chatTheme.collectAsState()
    val chatFont by settings.chatFontSize.collectAsState()
    val bubbleWidth by settings.bubbleWidthPercent.collectAsState()
    val bubbleColor by settings.bubbleColor.collectAsState()
    val vault = appViewModel.container.vault

    var showPanicDialog by remember { mutableStateOf(false) }
    var showDeadManDialog by remember { mutableStateOf(false) }
    var showStealthDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showEmergency by remember { mutableStateOf(false) }
    var deadMan by remember { mutableStateOf(appViewModel.deadManOption()) }
    var panicConfigured by remember { mutableStateOf(appViewModel.isPanicConfigured()) }
    var fullScreenAllowed by remember { mutableStateOf(appViewModel.container.notifications.canUseFullScreenIntent()) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var pushServerConfigured by remember { mutableStateOf(settings.pushServerConfigured) }

    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val s = appServiceSession(appViewModel)
            if (s == null) {
                feedback = "Nicht angemeldet."
            } else {
                val enc = s.profile.encryptedPrivateKey.orEmpty()
                val content = runCatching {
                    BackupExporter.build(
                        userId = s.user.id,
                        username = s.username,
                        mainNumber = s.mainNumber,
                        publicKey = s.publicKey,
                        encryptedPrivateKey = enc,
                    )
                }.getOrNull()
                if (content == null) {
                    feedback = "Schlüssel-Backup konnte nicht erstellt werden."
                } else {
                    val ok = runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                    }.isSuccess
                    feedback = if (ok) "Backup gespeichert. Mit Kontopasswort geschützt; die Web-App hat keinen Import." else "Backup konnte nicht gespeichert werden."
                }
            }
        }
    }

    LaunchedEffect(Unit) { viewModel.loadPasskeys() }

    var showPasscodeDialog by remember { mutableStateOf(false) }
    var showDeactivate by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showLogout by remember { mutableStateOf(false) }

    var notificationPermissionGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationPermissionGranted = granted
        if (granted) appViewModel.setPushEnabled(true)
    }

    val session = appState.session
    val mainNumber = session?.mainNumber ?: ""

    Box(Modifier.fillMaxSize().background(colors.page).safeDrawingPadding()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = "Zurück", tint = colors.text) }
                Text("Einstellungen", color = colors.text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Profile summary
                SquallCard(Modifier.fillMaxWidth(), corner = 14.dp) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        SquallAvatar(name = session?.displayName ?: "S", size = 54.dp, avatarUrl = session?.profile?.avatarUrl)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(session?.displayName ?: "", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            Text("@${session?.username ?: ""}", color = colors.secondary, fontSize = 13.sp)
                            Text("ID: $mainNumber", color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.sp)
                        }
                    }
                }

                if (!state.profileMessage.isNullOrBlank()) {
                    Text(state.profileMessage ?: "", color = colors.accent, fontSize = 13.sp)
                }
                if (!state.profileError.isNullOrBlank()) {
                    Text(state.profileError ?: "", color = colors.danger, fontSize = 13.sp)
                }
                if (!state.accountError.isNullOrBlank()) {
                    Text(state.accountError ?: "", color = colors.danger, fontSize = 13.sp)
                }
                if (!feedback.isNullOrBlank()) {
                    Text(feedback ?: "", color = colors.secondary, fontSize = 13.sp)
                }
                if (!state.passkeyMessage.isNullOrBlank()) {
                    Text(state.passkeyMessage ?: "", color = colors.accent, fontSize = 13.sp)
                }
                if (!state.passkeyError.isNullOrBlank()) {
                    Text(state.passkeyError ?: "", color = colors.danger, fontSize = 13.sp)
                }

                SquallSettingsGroup(title = "Profil") {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SquallTextField(value = state.displayName, onValueChange = viewModel::onDisplayNameChange, label = "Anzeigename")
                        SquallTextField(value = state.bio, onValueChange = viewModel::onBioChange, label = "Bio")
                        SquallTextField(value = state.avatarUrl, onValueChange = viewModel::onAvatarUrlChange, label = "Avatar-URL")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Profil teilen", color = colors.text, fontSize = 16.sp)
                                Text("Andere können dein Profil über deine ID finden", color = colors.secondary, fontSize = 12.sp)
                            }
                            Switch(checked = state.shareProfile, onCheckedChange = viewModel::onShareProfileChange)
                        }
                        PrimaryButton(
                            text = "Profil speichern",
                            onClick = {
                                viewModel.saveProfile {
                                    appViewModel.saveCurrentSessionToVault()
                                }
                            },
                            loading = state.savingProfile,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                SquallSettingsGroup(title = "Privatsphäre") {
                    SettingsRow(
                        title = "Lesebestätigungen",
                        subtitle = "Nur senden und anzeigen, wenn beide Seiten es erlauben",
                        trailing = {
                            Switch(checked = readReceipts, onCheckedChange = { appViewModel.setReadReceipts(it) })
                        },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Nachrichten-Padding",
                        subtitle = "Füllt Nachrichten auf 2048/1024 Byte auf (optional)",
                        trailing = {
                            Switch(checked = paddingEnabled, onCheckedChange = { appViewModel.setPaddingEnabled(it) })
                        },
                    )
                }

                SquallSettingsGroup(title = "Sicherheit") {
                    SettingsRow(
                        title = "Passkey hinzufügen",
                        subtitle = when {
                            state.passkeyBusy -> "Passkey wird erstellt …"
                            else -> "Anmeldung per Gerätespeicher/Fingerabdruck; Passwort bleibt für den Chat-Schlüssel nötig"
                        },
                        icon = Icons.Filled.Fingerprint,
                        trailing = {
                            if (state.passkeyBusy) {
                                androidx.compose.material3.CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                            }
                        },
                        onClick = { if (!state.passkeyBusy) viewModel.addPasskey(context, BuildConfig.API_BASE_URL) },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "App-Passcode ändern",
                        icon = Icons.Filled.Person,
                        onClick = { showPasscodeDialog = true },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Biometrie",
                        subtitle = when {
                            !appState.biometricAvailable -> "Auf diesem Gerät nicht verfügbar oder nicht eingerichtet"
                            biometricEnabled -> "Mit Fingerabdruck entsperren"
                            else -> "Biometrisches Entsperren aktivieren"
                        },
                        icon = Icons.Filled.Fingerprint,
                        trailing = {
                            Switch(
                                checked = biometricEnabled,
                                enabled = appState.biometricAvailable && activity != null,
                                onCheckedChange = { enable ->
                                    if (enable && activity != null) {
                                        val cipher = vault.createBiometricEncryptionCipher()
                                        if (cipher == null) {
                                            feedback = "Biometrie konnte nicht vorbereitet werden."
                                        } else {
                                            appViewModel.setSuppressLock(true)
                                            BiometricHelper.authenticate(
                                                activity = activity,
                                                title = "Biometrie aktivieren",
                                                subtitle = "Zum Aktivieren bestätigen",
                                                cipher = cipher,
                                                onSuccess = { resultCipher ->
                                                    appViewModel.setSuppressLock(false)
                                                    if (resultCipher != null) {
                                                        appViewModel.enableBiometricWithCipher(resultCipher) { ok, err ->
                                                            feedback = if (ok) "Biometrie aktiviert." else err
                                                        }
                                                    }
                                                },
                                                onError = { msg ->
                                                    appViewModel.setSuppressLock(false)
                                                    feedback = msg
                                                },
                                                onNegative = { appViewModel.setSuppressLock(false) },
                                            )
                                        }
                                    } else if (!enable) {
                                        appViewModel.disableBiometric()
                                        feedback = "Biometrie deaktiviert."
                                    }
                                },
                            )
                        },
                    )
                }

                SquallSettingsGroup(title = "Darstellung") {
                    ThemeOption("System", "system", theme) { appViewModel.setTheme(it) }
                    ThinDivider()
                    ThemeOption("Hell", "light", theme) { appViewModel.setTheme(it) }
                    ThinDivider()
                    ThemeOption("Dunkel", "dark", theme) { appViewModel.setTheme(it) }
                    ThinDivider()
                    SettingsRow(
                        title = "Push-Benachrichtigungen",
                        subtitle = when {
                            !BuildConfig.HAS_FIREBASE -> "Firebase fehlt (google-services.json)"
                            !pushEnabled -> "Deaktiviert"
                            !notificationPermissionGranted -> "Berechtigung fehlt"
                            pushServerConfigured == false -> "Push-Server nicht eingerichtet (FIREBASE_SERVICE_ACCOUNT fehlt)"
                            else -> "Aktiv"
                        },
                        icon = Icons.Filled.Notifications,
                        trailing = {
                            Switch(
                                checked = pushEnabled && notificationPermissionGranted && BuildConfig.HAS_FIREBASE,
                                enabled = BuildConfig.HAS_FIREBASE,
                                onCheckedChange = { enabled ->
                                    if (enabled) {
                                        if (!notificationPermissionGranted) {
                                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            appViewModel.setPushEnabled(true)
                                        }
                                    } else {
                                        appViewModel.setPushEnabled(false)
                                    }
                                },
                            )
                        },
                    )
                }

                SquallSettingsGroup(title = "Sicherheit & Funktionen") {
                    SettingsRow(
                        title = "Wasserzeichen im Chat",
                        subtitle = if (watermarkEnabled) "Aktiv" else "Aus",
                        trailing = { Switch(checked = watermarkEnabled, onCheckedChange = { settings.setWatermarkEnabled(it) }) },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Nachrichtenvorschau",
                        subtitle = "Nur bei entsperrtem Vault; max. 140 Zeichen",
                        trailing = { Switch(checked = notificationPreview, onCheckedChange = { settings.setNotificationPreview(it) }) },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Stealth-Modus",
                        subtitle = when (stealthMode) { "calculator" -> "Taschenrechner" ; "notes" -> "Meine Notizen" ; else -> "Aus (SQUALL)" },
                        onClick = { showStealthDialog = true },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Dead-Man's-Switch",
                        subtitle = if (deadMan == DeadManOption.OFF) "Aus" else "Löscht lokal nach ${deadMan.label} Inaktivität",
                        onClick = { showDeadManDialog = true },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Panik-Passwort",
                        subtitle = if (panicConfigured) "Gesetzt (löscht lokal bei Eingabe)" else "Nicht gesetzt",
                        onClick = { if (panicConfigured) { appViewModel.removePanicPassword { panicConfigured = false; feedback = "Panik-Passwort entfernt." } } else showPanicDialog = true },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Schlüssel-Backup",
                        subtitle = "Verschlüsselt als JSON exportieren (SAF)",
                        onClick = {
                            val s = appServiceSession(appViewModel)
                            backupLauncher.launch(BackupExporter.fileName(s?.mainNumber ?: "unknown"))
                        },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Einführungstour erneut starten",
                        onClick = { appViewModel.restartOnboarding() },
                    )
                }

                SquallSettingsGroup(title = "Chat-Design") {
                    SettingsRow(
                        title = "Chat-Theme",
                        subtitle = chatTheme.replaceFirstChar { it.uppercase() },
                        onClick = { showThemeDialog = true },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Chat-Schriftgröße",
                        subtitle = String.format(java.util.Locale.GERMAN, "%.1f", chatFont),
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { settings.setChatFontSize((chatFont - 0.5f).coerceAtLeast(12f)) }) { Text("−", fontSize = 20.sp) }
                                TextButton(onClick = { settings.setChatFontSize((chatFont + 0.5f).coerceAtMost(22f)) }) { Text("+", fontSize = 20.sp) }
                            }
                        },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Blasengröße",
                        subtitle = "$bubbleWidth %",
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { settings.setBubbleWidthPercent((bubbleWidth - 2).coerceAtLeast(50)) }) { Text("−", fontSize = 20.sp) }
                                TextButton(onClick = { settings.setBubbleWidthPercent((bubbleWidth + 2).coerceAtMost(88)) }) { Text("+", fontSize = 20.sp) }
                            }
                        },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Eigene Blasenfarbe",
                        subtitle = bubbleColor ?: "Standard",
                        trailing = { if (bubbleColor != null) TextButton(onClick = { settings.setBubbleColor(null) }) { Text("Zurücksetzen") } },
                        onClick = { settings.setBubbleColor(listOf("#34C759", "#007AFF", "#FF9500", "#AF52DE", "#FF2D55", "#5856D6").random()) },
                    )
                }

                SquallSettingsGroup(title = "Benachrichtigungen") {
                    SettingsRow(
                        title = "Test-Benachrichtigung",
                        subtitle = "Prüft den Kanal aegis_messages unabhängig von Firebase",
                        icon = Icons.Filled.Notifications,
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                appViewModel.container.notifications.showTestNotification()
                                feedback = "Test-Benachrichtigung gesendet."
                            }
                        },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Vollbild-Anrufe",
                        subtitle = if (fullScreenAllowed) "Berechtigung erteilt" else "Berechtigung fehlt – nur Heads-up",
                        trailing = {
                            if (!fullScreenAllowed) {
                                TextButton(onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                        runCatching {
                                            context.startActivity(
                                                Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}")),
                                            )
                                        }
                                    }
                                }) { Text("Erlauben") }
                            }
                        },
                        onClick = {
                            fullScreenAllowed = appViewModel.container.notifications.canUseFullScreenIntent()
                        },
                    )
                }

                SquallSettingsGroup(title = "Passkeys") {
                    SettingsRow(
                        title = "Passkey hinzufügen",
                        subtitle = if (state.passkeysLoading) "Lade …" else "${state.passkeys.size} Passkey(s) auf dem Server",
                        icon = Icons.Filled.Fingerprint,
                        onClick = { if (!state.passkeyBusy) viewModel.addPasskey(context, BuildConfig.API_BASE_URL) },
                    )
                    state.passkeys.forEach { pk ->
                        ThinDivider()
                        SettingsRow(
                            title = pk.name ?: "Passkey",
                            subtitle = "Entfernen",
                            destructive = true,
                            onClick = { viewModel.deletePasskey(pk.id) },
                        )
                    }
                }

                if (appState.session?.profile?.isAdmin == true) {
                    SquallSettingsGroup(title = "Administration") {
                        SettingsRow(
                            title = "Admin-Dashboard",
                            subtitle = "Statistiken, Einladungen, System, Nutzer, Tickets",
                            onClick = onOpenAdmin,
                        )
                    }
                }

                SquallSettingsGroup(title = "Hilfe") {
                    SettingsRow(
                        title = "Support",
                        subtitle = "Ticket erstellen und Antworten verfolgen",
                        icon = Icons.Filled.Email,
                        onClick = onOpenSupport,
                    )
                }

                SquallSettingsGroup(title = "Weitere Funktionen") {
                    SettingsRow(
                        title = "Panik-Passwort testen",
                        subtitle = "Setzt das lokale Wipe-Passwort (nicht das Web-Panik-Passwort)",
                        onClick = { if (panicConfigured) { appViewModel.removePanicPassword { panicConfigured = false } } else showPanicDialog = true },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Notfall-Sperre",
                        subtitle = "Sofort Token, Schlüssel und lokale Daten löschen",
                        destructive = true,
                        onClick = { showEmergency = true },
                    )
                }

                SquallSettingsGroup(title = "Konto") {
                    SettingsRow(
                        title = "Meine ID & QR-Code",
                        subtitle = mainNumber,
                        icon = Icons.Filled.QrCode2,
                        onClick = onOpenQr,
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Burner-IDs",
                        subtitle = "Temporäre Absender-IDs verwalten",
                        icon = Icons.Filled.Tag,
                        onClick = onOpenBurners,
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Abmelden",
                        subtitle = "Entfernt Vault, Token, lokale Daten und Medien-Cache",
                        icon = Icons.Filled.Logout,
                        onClick = { showLogout = true },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Konto deaktivieren",
                        subtitle = "Konto wird vorübergehend gesperrt",
                        onClick = { showDeactivate = true },
                    )
                    ThinDivider()
                    SettingsRow(
                        title = "Konto löschen",
                        subtitle = "Endgültig und unwiderruflich",
                        icon = Icons.Filled.DeleteForever,
                        destructive = true,
                        onClick = { showDelete = true },
                    )
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    "SQUALL ${BuildConfig.VERSION_NAME} · Secure messaging",
                    color = colors.secondary,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                )
            }
        }
    }

    if (showPasscodeDialog) {
        ChangePasscodeDialog(
            onDismiss = { showPasscodeDialog = false },
            onSubmit = { old, new ->
                appViewModel.changePasscode(old, new) { ok ->
                    feedback = if (ok) "Passcode geändert." else "Alter Passcode ist falsch."
                }
                showPasscodeDialog = false
            },
        )
    }

    if (showLogout) {
        AlertDialog(
            onDismissRequest = { showLogout = false },
            title = { Text("Abmelden?") },
            text = { Text("Vault, Token, lokale Daten und Medien-Cache werden gelöscht.") },
            confirmButton = {
                TextButton(onClick = {
                    showLogout = false
                    appViewModel.logout()
                }) { Text("Abmelden", color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { showLogout = false }) { Text("Abbrechen") } },
        )
    }

    if (showDeactivate) {
        AlertDialog(
            onDismissRequest = { showDeactivate = false },
            title = { Text("Konto deaktivieren?") },
            text = { Text("Dein Konto wird deaktiviert und du wirst abgemeldet.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeactivate = false
                    viewModel.deactivateAccount { appViewModel.logoutLocalOnly() }
                }) { Text("Deaktivieren", color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { showDeactivate = false }) { Text("Abbrechen") } },
        )
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Konto endgültig löschen?") },
            text = { Text("Alle Daten, Chats und Schlüssel werden unwiderruflich gelöscht. R2-Dateien werden vom Server nicht gelöscht.") },
            confirmButton = {
                TextButton(onClick = {
                    showDelete = false
                    viewModel.deleteAccount { appViewModel.logoutLocalOnly() }
                }) { Text("Löschen", color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Abbrechen") } },
        )
    }

    if (showEmergency) {
        AlertDialog(
            onDismissRequest = { showEmergency = false },
            title = { Text("Notfall-Sperre aktiv?") },
            text = { Text("Token, Schlüssel, Vault, Room, Caches und Benachrichtigungen werden sofort gelöscht. Das Serverkonto bleibt bestehen.") },
            confirmButton = {
                TextButton(onClick = {
                    showEmergency = false
                    appViewModel.emergencyLock()
                }) { Text("Jetzt sperren", color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { showEmergency = false }) { Text("Abbrechen") } },
        )
    }

    if (showStealthDialog) {
        val options = listOf("off" to "Aus (SQUALL)", "calculator" to "Taschenrechner", "notes" to "Meine Notizen")
        AlertDialog(
            onDismissRequest = { showStealthDialog = false },
            title = { Text("Stealth-Modus") },
            text = {
                Column {
                    options.forEach { (value, label) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                appViewModel.applyStealthMode(value)
                                showStealthDialog = false
                                feedback = "Launcher-Symbol wird aktualisiert (Tarnung, kein Schutz)."
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = stealthMode == value, onClick = {
                                appViewModel.applyStealthMode(value)
                                showStealthDialog = false
                            })
                            Text(label, color = colors.text, fontSize = 16.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showStealthDialog = false }) { Text("Schließen") } },
        )
    }

    if (showDeadManDialog) {
        AlertDialog(
            onDismissRequest = { showDeadManDialog = false },
            title = { Text("Dead-Man's-Switch") },
            text = {
                Column {
                    DeadManOption.entries.forEach { option ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                deadMan = option
                                appViewModel.setDeadManOption(option)
                                showDeadManDialog = false
                                feedback = if (option == DeadManOption.OFF) "Dead-Man's-Switch aus." else "Dead-Man's-Switch: ${option.label}."
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = deadMan == option, onClick = {
                                deadMan = option
                                appViewModel.setDeadManOption(option)
                                showDeadManDialog = false
                            })
                            Text(option.label, color = colors.text, fontSize = 16.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDeadManDialog = false }) { Text("Schließen") } },
        )
    }

    if (showThemeDialog) {
        val themes = listOf("default" to "Standard", "ocean" to "Ocean", "violet" to "Violet", "rose" to "Rose", "sunset" to "Sunset", "midnight" to "Midnight")
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("Chat-Theme") },
            text = {
                Column {
                    themes.forEach { (value, label) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                settings.setChatTheme(value)
                                settings.setBubbleColor(null)
                                showThemeDialog = false
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = chatTheme == value, onClick = {
                                settings.setChatTheme(value)
                                settings.setBubbleColor(null)
                                showThemeDialog = false
                            })
                            Text(label, color = colors.text, fontSize = 16.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showThemeDialog = false }) { Text("Schließen") } },
        )
    }

    if (showPanicDialog) {
        PanicPasswordDialog(
            onDismiss = { showPanicDialog = false },
            onSubmit = { accountPassword, newPanic ->
                appViewModel.setPanicPassword(accountPassword, newPanic) { ok, err ->
                    if (ok) {
                        panicConfigured = true
                        feedback = "Panik-Passwort gesetzt. Bei Eingabe am Login/Lock-Screen wird lokal gewiped."
                    } else {
                        feedback = err ?: "Panik-Passwort konnte nicht gesetzt werden."
                    }
                }
                showPanicDialog = false
            },
        )
    }
}

private fun appServiceSession(appViewModel: AppViewModel): com.aegischat.app.data.session.SessionData? = appViewModel.state.value.session

@Composable
private fun PanicPasswordDialog(onDismiss: () -> Unit, onSubmit: (String, String) -> Unit) {
    var accountPassword by remember { mutableStateOf("") }
    var panic by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Panik-Passwort setzen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Bei Eingabe dieses Passworts werden lokale Daten still gelöscht. Es wird nur ein gesalzener Verifier außerhalb des Vaults gespeichert.", color = SquallThemeTokens.colors.secondary, fontSize = 12.sp)
                SquallTextField(value = accountPassword, onValueChange = { accountPassword = it }, label = "Aktuelles Kontopasswort", visualTransformation = PasswordVisualTransformation())
                SquallTextField(value = panic, onValueChange = { panic = it }, label = "Neues Panik-Passwort", visualTransformation = PasswordVisualTransformation())
                SquallTextField(value = repeat, onValueChange = { repeat = it }, label = "Panik-Passwort wiederholen", visualTransformation = PasswordVisualTransformation())
                if (!localError.isNullOrBlank()) Text(localError ?: "", color = SquallThemeTokens.colors.danger, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    accountPassword.isBlank() || panic.length < 6 -> localError = "Bitte Passwörter mit mindestens 6 Zeichen eingeben."
                    panic != repeat -> localError = "Die Passwörter stimmen nicht überein."
                    else -> onSubmit(accountPassword, panic)
                }
            }) { Text("Setzen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun ThemeOption(label: String, value: String, current: String, onSelect: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onSelect(value) }.padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = current == value, onClick = { onSelect(value) })
        Text(label, color = SquallThemeTokens.colors.text, fontSize = 16.sp)
    }
}

@Composable
private fun ChangePasscodeDialog(onDismiss: () -> Unit, onSubmit: (String, String) -> Unit) {
    var oldCode by remember { mutableStateOf("") }
    var newCode by remember { mutableStateOf("") }
    var repeatCode by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("App-Passcode ändern") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SquallTextField(
                    value = oldCode,
                    onValueChange = { oldCode = it.filter(Char::isDigit).take(6) },
                    label = "Aktueller Passcode",
                    visualTransformation = PasswordVisualTransformation(),
                )
                SquallTextField(
                    value = newCode,
                    onValueChange = { newCode = it.filter(Char::isDigit).take(6) },
                    label = "Neuer Passcode (6 Ziffern)",
                    visualTransformation = PasswordVisualTransformation(),
                )
                SquallTextField(
                    value = repeatCode,
                    onValueChange = { repeatCode = it.filter(Char::isDigit).take(6) },
                    label = "Neuen Passcode wiederholen",
                    visualTransformation = PasswordVisualTransformation(),
                )
                if (!localError.isNullOrBlank()) {
                    Text(localError ?: "", color = SquallThemeTokens.colors.danger, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    oldCode.length != 6 || newCode.length != 6 -> localError = "Bitte alle Felder mit 6 Ziffern ausfüllen."
                    newCode != repeatCode -> localError = "Die neuen Passcodes stimmen nicht überein."
                    else -> onSubmit(oldCode, newCode)
                }
            }) { Text("Ändern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
