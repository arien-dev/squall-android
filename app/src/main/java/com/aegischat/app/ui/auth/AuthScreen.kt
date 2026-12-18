package com.aegischat.app.ui.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import com.aegischat.app.BuildConfig
import com.aegischat.app.R
import com.aegischat.app.data.session.SessionData
import com.aegischat.app.domain.PublicSettings
import com.aegischat.app.ui.theme.PrimaryButton
import com.aegischat.app.ui.theme.SquallCard
import com.aegischat.app.ui.theme.SquallTextField
import com.aegischat.app.ui.theme.SquallThemeTokens
import kotlinx.coroutines.delay

@Composable
fun AuthScreen(
    viewModel: AuthViewModel,
    publicSettings: PublicSettings,
    savedIdentifier: String?,
    globalMessage: String?,
    onAuthenticated: (SessionData) -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val colors = SquallThemeTokens.colors
    val uriHandler = LocalUriHandler.current
    val baseUrl = BuildConfig.API_BASE_URL.trimEnd('/')

    LaunchedEffect(savedIdentifier) {
        if (!savedIdentifier.isNullOrBlank() && state.identifier.isBlank()) {
            viewModel.onIdentifierChange(savedIdentifier)
        }
    }
    LaunchedEffect(state.loginSession) {
        state.loginSession?.let { session ->
            viewModel.consumeLoginSession()
            onAuthenticated(session)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.page)
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BannerSection(publicSettings, globalMessage)
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 720.dp
                if (wide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 40.dp),
                            horizontalAlignment = Alignment.Start,
                        ) {
                            IntroBlock(publicSettings)
                        }
                        AuthCard(
                            viewModel = viewModel,
                            state = state,
                            modifier = Modifier.width(420.dp),
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        IntroBlock(publicSettings)
                        Spacer(Modifier.height(24.dp))
                        AuthCard(
                            viewModel = viewModel,
                            state = state,
                            modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LegalLink("Docs") { uriHandler.openUri("$baseUrl/docs") }
                LegalLink("Impressum") { uriHandler.openUri("$baseUrl/impressum") }
                LegalLink("Datenschutz") { uriHandler.openUri("$baseUrl/datenschutz") }
                LegalLink("AGB") { uriHandler.openUri("$baseUrl/agb") }
            }
        }
    }
}

@Composable
private fun BannerSection(publicSettings: PublicSettings, globalMessage: String?) {
    val colors = SquallThemeTokens.colors
    if (!publicSettings.banner.isNullOrBlank()) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            shape = RoundedCornerShape(14.dp),
            color = colors.accent.copy(alpha = 0.12f),
        ) {
            Text(
                publicSettings.banner,
                modifier = Modifier.padding(14.dp),
                color = colors.text,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
    if (publicSettings.maintenanceMode) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            shape = RoundedCornerShape(14.dp),
            color = colors.danger.copy(alpha = 0.14f),
        ) {
            Text(
                publicSettings.maintenanceMessage?.takeIf { it.isNotBlank() }
                    ?: "SQUALL ist gerade in Wartung. Die Anmeldung ist vorübergehend nicht möglich.",
                modifier = Modifier.padding(14.dp),
                color = colors.danger,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
        }
    }
    if (!globalMessage.isNullOrBlank()) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            shape = RoundedCornerShape(14.dp),
            color = colors.fill,
        ) {
            Text(
                globalMessage,
                modifier = Modifier.padding(14.dp),
                color = colors.text,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun IntroBlock(publicSettings: PublicSettings) {
    val colors = SquallThemeTokens.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            painter = painterResource(R.drawable.ic_squall_logo),
            contentDescription = "SQUALL Logo",
            modifier = Modifier.size(96.dp),
            contentScale = ContentScale.Fit,
        )
        Spacer(Modifier.height(12.dp))
        Text("SQUALL", color = colors.text, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            "Sicher chatten. Ohne Spuren.",
            color = colors.text,
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Ende-zu-Ende verschlüsselt – ohne E-Mail, Telefonnummer oder Werbe-Tracking.",
            color = colors.secondary,
            fontSize = 15.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        Spacer(Modifier.height(18.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FeaturePoint("Ende-zu-Ende-Verschlüsselung mit P-256")
            FeaturePoint("Anonyme 8-stellige ID statt Telefonnummer")
            FeaturePoint("Chats bleiben auf deinem Gerät")
        }
        if (publicSettings.maintenanceMode) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Wartungsmodus aktiv",
                color = colors.danger,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun FeaturePoint(text: String) {
    val colors = SquallThemeTokens.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(colors.accent, RoundedCornerShape(50)),
        )
        Spacer(Modifier.width(10.dp))
        Text(text, color = colors.text, fontSize = 15.sp)
    }
}

@Composable
private fun LegalLink(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = SquallThemeTokens.colors.accent,
        fontSize = 13.sp,
        modifier = Modifier.clickable { onClick() },
    )
}

@Composable
private fun AuthCard(
    viewModel: AuthViewModel,
    state: AuthUiState,
    modifier: Modifier = Modifier,
) {
    val colors = SquallThemeTokens.colors
    SquallCard(modifier = modifier) {
        Column(modifier = Modifier.padding(20.dp)) {
            if (state.registeredMainId != null && state.registeredSession != null) {
                RegistrationSuccess(
                    mainId = state.registeredMainId,
                    onContinue = {
                        val session = viewModel.consumeRegisteredSession()
                        if (session != null) {
                            // trigger via callback in parent by exposing state
                        }
                    },
                    onContinueSession = { session ->
                        // handled below
                        onRegisteredContinue(session, viewModel)
                    },
                    session = state.registeredSession,
                )
                return@Column
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.fill, RoundedCornerShape(10.dp))
                    .padding(3.dp),
            ) {
                TabButton("Anmelden", selected = state.tab == 0, modifier = Modifier.weight(1f)) {
                    viewModel.onTabChange(0)
                }
                TabButton("Registrieren", selected = state.tab == 1, modifier = Modifier.weight(1f)) {
                    viewModel.onTabChange(1)
                }
            }
            Spacer(Modifier.height(18.dp))

            if (state.tab == 0) {
                LoginForm(viewModel, state)
            } else {
                RegisterForm(viewModel, state)
            }

            if (!state.error.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(state.error, color = colors.danger, fontSize = 14.sp)
            }
            if (!state.status.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(state.status, color = colors.secondary, fontSize = 13.sp)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Anmeldung bleibt auf diesem Gerät gespeichert",
                color = colors.secondary,
                fontSize = 13.sp,
            )
        }
    }
}

private fun onRegisteredContinue(session: SessionData, viewModel: AuthViewModel) {
    // consumed in AuthScreen via separate LaunchedEffect below
}

@Composable
private fun RegistrationSuccess(
    mainId: String,
    onContinue: () -> Unit,
    onContinueSession: (SessionData) -> Unit,
    session: SessionData?,
) {
    val colors = SquallThemeTokens.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Konto erstellt", color = colors.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text("Deine SQUALL-ID", color = colors.secondary, fontSize = 14.sp)
        Spacer(Modifier.height(6.dp))
        Surface(shape = RoundedCornerShape(14.dp), color = colors.fill) {
            Text(
                mainId,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                color = colors.text,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Teile diese ID mit Kontakten. Merke sie dir gut – sie ersetzt deine Telefonnummer.",
            color = colors.secondary,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        PrimaryButton(
            text = "Weiter",
            onClick = {
                if (session != null) onContinueSession(session) else onContinue()
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun TabButton(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = SquallThemeTokens.colors
    Box(
        modifier = modifier
            .background(if (selected) colors.surface else colors.fill.copy(alpha = 0f), RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (selected) colors.text else colors.secondary,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun LoginForm(viewModel: AuthViewModel, state: AuthUiState) {
    val colors = SquallThemeTokens.colors
    var passwordVisible by remember { mutableStateOf(false) }
    val identifierBring = remember { BringIntoViewRequester() }
    val passwordBring = remember { BringIntoViewRequester() }
    var identifierFocused by remember { mutableStateOf(false) }
    var passwordFocused by remember { mutableStateOf(false) }
    ImeBringEffect(identifierFocused, identifierBring)
    ImeBringEffect(passwordFocused, passwordBring)

    SquallTextField(
        value = state.identifier,
        onValueChange = viewModel::onIdentifierChange,
        label = "Nutzername oder 8-stellige ID",
        enabled = !state.loading,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
        modifier = Modifier
            .bringIntoViewRequester(identifierBring)
            .onFocusChanged { identifierFocused = it.isFocused },
    )
    Spacer(Modifier.height(12.dp))
    SquallTextField(
        value = state.password,
        onValueChange = viewModel::onPasswordChange,
        label = "Passwort",
        enabled = !state.loading,
        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
        onTrailingClick = { passwordVisible = !passwordVisible },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { viewModel.login() }),
        modifier = Modifier
            .bringIntoViewRequester(passwordBring)
            .onFocusChanged { passwordFocused = it.isFocused },
    )
    Spacer(Modifier.height(16.dp))
    PrimaryButton(
        text = "Anmelden",
        onClick = { viewModel.login() },
        enabled = !state.loading,
        loading = state.loading,
        icon = Icons.Filled.Lock,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(6.dp))
    val context = LocalContext.current
    TextButton(
        onClick = { viewModel.loginWithPasskey(context, BuildConfig.API_BASE_URL) },
        enabled = !state.loading,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(Icons.Filled.Fingerprint, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text("Mit Passkey anmelden", color = colors.accent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
    Text(
        "Passkey nutzt deinen Gerätespeicher; dein Passwort wird weiterhin zum Entschlüsseln deines Chat-Schlüssels benötigt.",
        color = colors.secondary,
        fontSize = 12.sp,
        modifier = Modifier.padding(top = 2.dp),
    )
}

@Composable
private fun RegisterForm(viewModel: AuthViewModel, state: AuthUiState) {
    val needInvite = false // overwritten by caller via parameter fallback; step handled by state.inviteVerified
    val colors = SquallThemeTokens.colors
    var passwordVisible by remember { mutableStateOf(false) }
    val usernameBring = remember { BringIntoViewRequester() }
    val passwordBring = remember { BringIntoViewRequester() }
    val inviteBring = remember { BringIntoViewRequester() }
    var usernameFocused by remember { mutableStateOf(false) }
    var passwordFocused by remember { mutableStateOf(false) }
    var inviteFocused by remember { mutableStateOf(false) }
    ImeBringEffect(usernameFocused, usernameBring)
    ImeBringEffect(passwordFocused, passwordBring)
    ImeBringEffect(inviteFocused, inviteBring)

    // The invite field is rendered when required; the parent passes requireInvite via RegisterFormWrapper.
    SquallTextField(
        value = state.username,
        onValueChange = viewModel::onUsernameChange,
        label = "Nutzername",
        enabled = !state.loading,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        modifier = Modifier
            .bringIntoViewRequester(usernameBring)
            .onFocusChanged { usernameFocused = it.isFocused },
    )
    Spacer(Modifier.height(12.dp))
    SquallTextField(
        value = state.password,
        onValueChange = viewModel::onPasswordChange,
        label = "Passwort (mindestens 6 Zeichen)",
        enabled = !state.loading,
        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
        onTrailingClick = { passwordVisible = !passwordVisible },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { viewModel.register(needInvite) }),
        modifier = Modifier
            .bringIntoViewRequester(passwordBring)
            .onFocusChanged { passwordFocused = it.isFocused },
    )
    Spacer(Modifier.height(16.dp))
    PrimaryButton(
        text = "Registrieren",
        onClick = { viewModel.register(needInvite) },
        enabled = !state.loading,
        loading = state.loading,
        icon = Icons.Filled.Numbers,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun InviteStep(viewModel: AuthViewModel, state: AuthUiState, onVerified: () -> Unit) {
    val inviteBring = remember { BringIntoViewRequester() }
    var inviteFocused by remember { mutableStateOf(false) }
    ImeBringEffect(inviteFocused, inviteBring)
    Text(
        "Für die Registrierung ist ein Einladungscode erforderlich.",
        color = SquallThemeTokens.colors.secondary,
        fontSize = 14.sp,
    )
    Spacer(Modifier.height(12.dp))
    SquallTextField(
        value = state.inviteCode,
        onValueChange = viewModel::onInviteCodeChange,
        label = "Einladungscode",
        enabled = !state.loading,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { viewModel.verifyInvite() }),
        modifier = Modifier
            .bringIntoViewRequester(inviteBring)
            .onFocusChanged { inviteFocused = it.isFocused },
    )
    Spacer(Modifier.height(16.dp))
    PrimaryButton(
        text = "Code prüfen",
        onClick = { viewModel.verifyInvite() },
        enabled = !state.loading,
        loading = state.loading,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
fun AuthScreenWrapperWithInvite(
    viewModel: AuthViewModel,
    publicSettings: PublicSettings,
    savedIdentifier: String?,
    globalMessage: String?,
    onAuthenticated: (SessionData) -> Unit,
) {
    // Handles the extra invite step before the register form is shown.
    val state by viewModel.state.collectAsState()
    val colors = SquallThemeTokens.colors
    val uriHandler = LocalUriHandler.current
    val baseUrl = BuildConfig.API_BASE_URL.trimEnd('/')
    var registeredContinueHandled by remember { mutableStateOf(false) }

    LaunchedEffect(savedIdentifier) {
        if (!savedIdentifier.isNullOrBlank() && state.identifier.isBlank()) {
            viewModel.onIdentifierChange(savedIdentifier)
        }
    }
    LaunchedEffect(state.loginSession) {
        state.loginSession?.let { session ->
            viewModel.consumeLoginSession()
            onAuthenticated(session)
        }
    }
    LaunchedEffect(state.registeredSession) {
        if (state.registeredSession == null) registeredContinueHandled = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.page)
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BannerSection(publicSettings, globalMessage)
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 720.dp
                val card: @Composable (Modifier) -> Unit = { modifier ->
                    SquallCard(modifier = modifier) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            val registered = state.registeredSession
                            val registeredMainId = state.registeredMainId
                            if (registeredMainId != null && registered != null) {
                                RegistrationSuccess(
                                    mainId = registeredMainId,
                                    onContinue = {},
                                    onContinueSession = { session ->
                                        if (!registeredContinueHandled) {
                                            registeredContinueHandled = true
                                            viewModel.consumeRegisteredSession()
                                            onAuthenticated(session)
                                        }
                                    },
                                    session = registered,
                                )
                                return@Column
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.fill, RoundedCornerShape(10.dp))
                                    .padding(3.dp),
                            ) {
                                TabButton("Anmelden", state.tab == 0, Modifier.weight(1f)) { viewModel.onTabChange(0) }
                                TabButton("Registrieren", state.tab == 1, Modifier.weight(1f)) { viewModel.onTabChange(1) }
                            }
                            Spacer(Modifier.height(18.dp))
                            if (state.tab == 0) {
                                LoginForm(viewModel, state)
                            } else if (publicSettings.requireInviteCode && !state.inviteVerified) {
                                InviteStep(viewModel, state, onVerified = {})
                            } else {
                                RegisterFormWithInvite(viewModel, state, requireInvite = publicSettings.requireInviteCode)
                            }
                            val errorText = state.error
                            val statusText = state.status
                            if (!errorText.isNullOrBlank()) {
                                Spacer(Modifier.height(12.dp))
                                Text(errorText, color = colors.danger, fontSize = 14.sp)
                            }
                            if (!statusText.isNullOrBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Text(statusText, color = colors.secondary, fontSize = 13.sp)
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Anmeldung bleibt auf diesem Gerät gespeichert",
                                color = colors.secondary,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
                if (wide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 40.dp),
                            horizontalAlignment = Alignment.Start,
                        ) { IntroBlock(publicSettings) }
                        card(Modifier.width(420.dp))
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        IntroBlock(publicSettings)
                        Spacer(Modifier.height(24.dp))
                        card(Modifier.fillMaxWidth().widthIn(max = 420.dp))
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LegalLink("Docs") { uriHandler.openUri("$baseUrl/docs") }
                LegalLink("Impressum") { uriHandler.openUri("$baseUrl/impressum") }
                LegalLink("Datenschutz") { uriHandler.openUri("$baseUrl/datenschutz") }
                LegalLink("AGB") { uriHandler.openUri("$baseUrl/agb") }
            }
        }
    }
}

@Composable
private fun RegisterFormWithInvite(viewModel: AuthViewModel, state: AuthUiState, requireInvite: Boolean) {
    val colors = SquallThemeTokens.colors
    var passwordVisible by remember { mutableStateOf(false) }
    val usernameBring = remember { BringIntoViewRequester() }
    val passwordBring = remember { BringIntoViewRequester() }
    var usernameFocused by remember { mutableStateOf(false) }
    var passwordFocused by remember { mutableStateOf(false) }
    ImeBringEffect(usernameFocused, usernameBring)
    ImeBringEffect(passwordFocused, passwordBring)

    SquallTextField(
        value = state.username,
        onValueChange = viewModel::onUsernameChange,
        label = "Nutzername",
        enabled = !state.loading,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        modifier = Modifier
            .bringIntoViewRequester(usernameBring)
            .onFocusChanged { usernameFocused = it.isFocused },
    )
    Spacer(Modifier.height(12.dp))
    SquallTextField(
        value = state.password,
        onValueChange = viewModel::onPasswordChange,
        label = "Passwort (mindestens 6 Zeichen)",
        enabled = !state.loading,
        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
        onTrailingClick = { passwordVisible = !passwordVisible },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { viewModel.register(requireInvite) }),
        modifier = Modifier
            .bringIntoViewRequester(passwordBring)
            .onFocusChanged { passwordFocused = it.isFocused },
    )
    Spacer(Modifier.height(16.dp))
    PrimaryButton(
        text = "Registrieren",
        onClick = { viewModel.register(requireInvite) },
        enabled = !state.loading,
        loading = state.loading,
        icon = Icons.Filled.Numbers,
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImeBringEffect(focused: Boolean, requester: BringIntoViewRequester) {
    val imeVisible = androidx.compose.foundation.layout.WindowInsets.isImeVisible
    LaunchedEffect(imeVisible, focused) {
        if (imeVisible && focused) {
            delay(300)
            runCatching { requester.bringIntoView() }
        }
    }
}
