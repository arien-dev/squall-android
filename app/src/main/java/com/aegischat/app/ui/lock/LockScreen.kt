package com.aegischat.app.ui.lock

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.aegischat.app.PasscodeUnlockResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.aegischat.app.AppViewModel
import com.aegischat.app.R
import com.aegischat.app.ui.theme.SquallThemeTokens
import java.util.Locale

@Composable
fun LockScreen(appViewModel: AppViewModel, lockViewModel: LockViewModel) {
    val state by lockViewModel.state.collectAsState()
    val colors = SquallThemeTokens.colors
    val activity = LocalActivity.current as? FragmentActivity
    val settings = appViewModel.container.settings
    val biometricEnabled by settings.biometricEnabled.collectAsState()
    val appState by appViewModel.state.collectAsState()
    var promptStarted by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var passwordInput by remember { mutableStateOf("") }
    var passwordError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (!promptStarted && biometricEnabled && appState.biometricAvailable && activity != null) {
            promptStarted = true
            val cipher = appViewModel.createBiometricDecryptCipher()
            if (cipher != null) {
                appViewModel.setSuppressLock(true)
                BiometricHelper.authenticate(
                    activity = activity,
                    title = "App entsperren",
                    subtitle = "Biometrie bestätigen",
                    cipher = cipher,
                    onSuccess = { unlockedCipher ->
                        appViewModel.setSuppressLock(false)
                        if (unlockedCipher != null) appViewModel.onBiometricCipher(unlockedCipher)
                    },
                    onError = { message ->
                        appViewModel.setSuppressLock(false)
                        lockViewModel.showBiometricError(message)
                    },
                    onNegative = {
                        appViewModel.setSuppressLock(false)
                    },
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.page)
            .safeDrawingPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_squall_logo),
                contentDescription = "SQUALL Logo",
                modifier = Modifier.size(80.dp),
                contentScale = ContentScale.Fit,
            )
            Spacer(Modifier.height(10.dp))
            Text("SQUALL", color = colors.text, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.height(6.dp))
            Text("App entsperren", color = colors.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                appState.savedIdentifier?.let { "Angemeldet als $it" } ?: "Zum Fortfahren entsperren",
                color = colors.secondary,
                fontSize = 14.sp,
            )
            Spacer(Modifier.height(20.dp))

            PasscodeDots(
                filled = state.passcode.length,
                error = !state.error.isNullOrBlank(),
            )

            Spacer(Modifier.height(12.dp))
            if (state.lockoutRemainingMs > 0) {
                val seconds = (state.lockoutRemainingMs + 999) / 1000
                Text(
                    "Zu viele Fehlversuche. Bitte warte ${seconds} s.",
                    color = colors.danger,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
            } else if (!state.error.isNullOrBlank()) {
                Text(state.error!!, color = colors.danger, fontSize = 14.sp, textAlign = TextAlign.Center)
            } else {
                Spacer(Modifier.height(18.dp))
            }

            Spacer(Modifier.height(16.dp))
            if (biometricEnabled && appState.biometricAvailable && activity != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.accentFill,
                    modifier = Modifier
                        .fillMaxWidth(0.72f)
                        .clickable(enabled = state.lockoutRemainingMs == 0L) {
                            val cipher = appViewModel.createBiometricDecryptCipher()
                            if (cipher != null) {
                                appViewModel.setSuppressLock(true)
                                BiometricHelper.authenticate(
                                    activity = activity,
                                    title = "App entsperren",
                                    subtitle = "Biometrie bestätigen",
                                    cipher = cipher,
                                    onSuccess = { unlocked ->
                                        appViewModel.setSuppressLock(false)
                                        if (unlocked != null) appViewModel.onBiometricCipher(unlocked)
                                    },
                                    onError = { msg ->
                                        appViewModel.setSuppressLock(false)
                                        lockViewModel.showBiometricError(msg)
                                    },
                                    onNegative = { appViewModel.setSuppressLock(false) },
                                )
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 13.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Fingerprint, contentDescription = null, tint = androidx.compose.ui.graphics.Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text("Mit Biometrie entsperren", color = androidx.compose.ui.graphics.Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            Keypad(
                enabled = state.lockoutRemainingMs == 0L && !state.submitting,
                onDigit = lockViewModel::appendDigit,
                onBackspace = lockViewModel::backspace,
                centerIcon = if (biometricEnabled && appState.biometricAvailable) Icons.Filled.Fingerprint else Icons.Filled.Lock,
                onCenter = {
                    if (biometricEnabled && appState.biometricAvailable && activity != null) {
                        val cipher = appViewModel.createBiometricDecryptCipher()
                        if (cipher != null) {
                            appViewModel.setSuppressLock(true)
                            BiometricHelper.authenticate(
                                activity = activity,
                                title = "App entsperren",
                                subtitle = "Biometrie bestätigen",
                                cipher = cipher,
                                onSuccess = { unlocked ->
                                    appViewModel.setSuppressLock(false)
                                    if (unlocked != null) appViewModel.onBiometricCipher(unlocked)
                                },
                                onError = { msg ->
                                    appViewModel.setSuppressLock(false)
                                    lockViewModel.showBiometricError(msg)
                                },
                                onNegative = { appViewModel.setSuppressLock(false) },
                            )
                        }
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "Mit Passwort entsperren",
                color = colors.accent,
                fontSize = 14.sp,
                modifier = Modifier.clickable(enabled = state.lockoutRemainingMs == 0L) {
                    passwordInput = ""
                    passwordError = null
                    showPasswordDialog = true
                }.padding(8.dp),
            )
        }
    }

    if (showPasswordDialog) {
        AlertDialog(
            onDismissRequest = { showPasswordDialog = false },
            title = { Text("Mit Passwort entsperren") },
            text = {
                Column {
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it; passwordError = null },
                        label = { Text("Kontopasswort") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                    if (!passwordError.isNullOrBlank()) {
                        Text(passwordError ?: "", color = colors.danger, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (passwordInput.isBlank()) {
                        passwordError = "Bitte Passwort eingeben."
                    } else {
                        appViewModel.submitAccountPassword(passwordInput) { result ->
                            when (result) {
                                is PasscodeUnlockResult.Success -> showPasswordDialog = false
                                is PasscodeUnlockResult.Wrong -> passwordError = "Passwort ist falsch."
                                is PasscodeUnlockResult.LockedOut -> passwordError = "Zu viele Fehlversuche."
                                is PasscodeUnlockResult.Error -> passwordError = result.message
                            }
                        }
                    }
                }) { Text("Entsperren") }
            },
            dismissButton = { TextButton(onClick = { showPasswordDialog = false }) { Text("Abbrechen") } },
        )
    }
}

@Composable
fun PasscodeDots(filled: Int, error: Boolean = false, total: Int = 6) {
    val colors = SquallThemeTokens.colors
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(total) { index ->
            val active = index < filled
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .background(
                        when {
                            error -> colors.danger
                            active -> colors.accent
                            else -> colors.fill
                        },
                        CircleShape,
                    ),
            )
        }
    }
}

@Composable
fun Keypad(
    enabled: Boolean,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    centerIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onCenter: (() -> Unit)? = null,
) {
    val colors = SquallThemeTokens.colors
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                row.forEach { digit ->
                    KeypadButton(label = digit, enabled = enabled) { onDigit(digit[0]) }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
            if (centerIcon != null && onCenter != null) {
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clickable(enabled = enabled) { onCenter() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(centerIcon, contentDescription = "Biometrie", tint = colors.accent, modifier = Modifier.size(30.dp))
                }
            } else {
                Spacer(Modifier.size(68.dp))
            }
            KeypadButton(label = "0", enabled = enabled) { onDigit('0') }
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clickable(enabled = enabled) { onBackspace() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Backspace, contentDescription = "Löschen", tint = colors.text, modifier = Modifier.size(26.dp))
            }
        }
    }
}

@Composable
private fun KeypadButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = SquallThemeTokens.colors
    Box(
        modifier = Modifier
            .size(68.dp)
            .background(colors.fill, CircleShape)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (enabled) colors.text else colors.secondary,
            fontSize = 28.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
fun PasscodeSetupScreen(lockViewModel: LockViewModel) {
    val state by lockViewModel.state.collectAsState()
    val colors = SquallThemeTokens.colors
    val entering = state.setupStep == 0 && state.setupFirst.isBlank()
    val title = if (state.setupStep == 0) "App-Passcode festlegen" else "Passcode bestätigen"
    val subtitle = if (state.setupStep == 0) {
        "Wähle einen 6-stelligen Passcode. Er schützt deine Chats und Schlüssel auf diesem Gerät."
    } else {
        "Gib deinen Passcode zur Bestätigung erneut ein."
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.page)
            .safeDrawingPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_squall_logo),
                contentDescription = "SQUALL Logo",
                modifier = Modifier.size(72.dp),
                contentScale = ContentScale.Fit,
            )
            Spacer(Modifier.height(12.dp))
            Text(title, color = colors.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(subtitle, color = colors.secondary, fontSize = 14.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(
                "Die Einrichtung ist erforderlich, bevor du SQUALL nutzen kannst.",
                color = colors.secondary,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            PasscodeDots(
                filled = state.setupPasscode.length,
                error = !state.setupError.isNullOrBlank(),
            )
            Spacer(Modifier.height(10.dp))
            if (!state.setupError.isNullOrBlank()) {
                Text(state.setupError!!, color = colors.danger, fontSize = 14.sp, textAlign = TextAlign.Center)
            } else {
                Spacer(Modifier.height(18.dp))
            }
            Spacer(Modifier.height(14.dp))
            Keypad(
                enabled = !state.submitting,
                onDigit = lockViewModel::setupAppendDigit,
                onBackspace = lockViewModel::setupBackspace,
            )
        }
    }
}
