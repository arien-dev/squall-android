package com.aegischat.app.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
    val vault = appViewModel.container.vault

    var showPasscodeDialog by remember { mutableStateOf(false) }
    var showDeactivate by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showLogout by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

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
                            !BuildConfig.HAS_FIREBASE -> "Push noch nicht eingerichtet"
                            !pushEnabled -> "Deaktiviert"
                            !notificationPermissionGranted -> "Berechtigung fehlt"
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

                SquallSettingsGroup(title = "Hilfe") {
                    SettingsRow(
                        title = "Support",
                        subtitle = "Ticket erstellen und Antworten verfolgen",
                        icon = Icons.Filled.Email,
                        onClick = onOpenSupport,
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
            text = { Text("Alle Daten, Chats und Schlüssel werden unwiderruflich gelöscht.") },
            confirmButton = {
                TextButton(onClick = {
                    showDelete = false
                    viewModel.deleteAccount { appViewModel.logoutLocalOnly() }
                }) { Text("Löschen", color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Abbrechen") } },
        )
    }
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
