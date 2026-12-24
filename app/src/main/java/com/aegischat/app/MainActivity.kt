package com.aegischat.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.aegischat.app.domain.LockState
import com.aegischat.app.ui.admin.AdminScreen
import com.aegischat.app.ui.admin.AdminViewModel
import com.aegischat.app.ui.auth.AuthScreenWrapperWithInvite
import com.aegischat.app.ui.auth.AuthViewModel
import com.aegischat.app.ui.calls.CallOverlay
import com.aegischat.app.ui.calls.GroupCallOverlay
import com.aegischat.app.ui.chat.ChatScreen
import com.aegischat.app.ui.chat.ChatViewModel
import com.aegischat.app.ui.chats.BurnersScreen
import com.aegischat.app.ui.chats.ChatsScreen
import com.aegischat.app.ui.chats.ChatsViewModel
import com.aegischat.app.ui.chats.QrScreen
import com.aegischat.app.ui.lock.BiometricHelper
import com.aegischat.app.ui.lock.LockScreen
import com.aegischat.app.ui.lock.LockViewModel
import com.aegischat.app.ui.lock.PasscodeSetupScreen
import com.aegischat.app.ui.onboarding.OnboardingScreen
import com.aegischat.app.ui.settings.SettingsScreen
import com.aegischat.app.ui.settings.SettingsViewModel
import com.aegischat.app.ui.support.SupportScreen
import com.aegischat.app.ui.support.SupportViewModel
import com.aegischat.app.ui.theme.SquallTheme
import com.aegischat.app.ui.theme.SquallThemeTokens
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {
    private val container: AppContainer by lazy { (application as SquallApp).container }
    private val appViewModel: AppViewModel by viewModels { AppViewModel.factory(application) }
    private val authViewModel: AuthViewModel by viewModels { AuthViewModel.factory(container) }
    private val chatsViewModel: ChatsViewModel by viewModels { ChatsViewModel.factory(container) }
    private val settingsViewModel: SettingsViewModel by viewModels { SettingsViewModel.factory(container) }
    private val adminViewModel: AdminViewModel by viewModels { AdminViewModel.factory(container) }
    private val lockViewModel: LockViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = LockViewModel(appViewModel) as T
        }
    }

    private val lifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            if (appViewModel.state.value.lockState == LockState.Unlocked) {
                container.repository.appInForeground = true
                container.repository.reconnectRealtime()
                appViewModel.markActivity()
                container.callManager.onResume()
                val scope = CoroutineScope(Dispatchers.IO)
                scope.launch {
                    runCatching { container.repository.syncPending() }
                    runCatching { container.repository.syncChats() }
                }
            }
        }

        override fun onStop(owner: LifecycleOwner) {
            container.repository.appInForeground = false
            appViewModel.onAppBackground()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        applyStealthFromSettings()
        ProcessLifecycleOwner.get().lifecycle.addObserver(lifecycleObserver)
        handleIncomingIntent(intent)
        setContent {
            val theme by container.settings.theme.collectAsState()
            val dark = when (theme) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }
            SquallTheme(darkTheme = dark) {
                AppRoot(
                    activity = this@MainActivity,
                    appViewModel = appViewModel,
                    authViewModel = authViewModel,
                    chatsViewModel = chatsViewModel,
                    settingsViewModel = settingsViewModel,
                    adminViewModel = adminViewModel,
                    lockViewModel = lockViewModel,
                )
            }
        }
    }

    private fun applyStealthFromSettings() {
        val mode = container.settings.stealthMode.value
        appViewModel.applyStealthMode(mode)
        title = when (mode) {
            "calculator" -> "Taschenrechner"
            "notes" -> "Meine Notizen"
            else -> "SQUALL"
        }
    }

    override fun onResume() {
        super.onResume()
        val mode = container.settings.stealthMode.value
        title = when (mode) {
            "calculator" -> "Taschenrechner"
            "notes" -> "Meine Notizen"
            else -> "SQUALL"
        }
        appViewModel.markActivity()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action
        if (action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
            val combined = listOfNotNull(subject?.takeIf { it.isNotBlank() }, text?.takeIf { it.isNotBlank() })
                .joinToString("\n")
            appViewModel.onShareText(combined.takeIf { it.isNotBlank() })
            intent.action = null
            return
        }
        val extras = intent.extras
        if (extras != null) {
            val shortcut = extras.getString("squall_action")
            if (!shortcut.isNullOrBlank()) {
                val link = when (shortcut) {
                    "settings" -> DeepLink("settings", null, null, null)
                    "support" -> DeepLink("support", null, null, null)
                    else -> DeepLink("new-chat", null, null, null)
                }
                appViewModel.onAppLink(link)
                return
            }
            val type = extras.getString("type")
            if (type != null) {
                val roomId = extras.getString("room_id")
                val messageId = extras.getString("message_id")
                // Notification deep links carry only type, room_id and message_id.
                // Legacy PII extras (chat_number, sender_name) are ignored completely.
                if (!roomId.isNullOrBlank() || type == "call" || type == "support" || type == "message") {
                    appViewModel.onNotificationTap(DeepLink(type, null, roomId, messageId))
                    return
                }
            }
        }
        val data: Uri = intent.data ?: return
        parseUri(data, intent)?.let { appViewModel.onAppLink(it) }
    }

    private fun parseUri(uri: Uri, intent: Intent): DeepLink? {
        val isHttps = uri.scheme == "https" && uri.host == "squall.arien-dev.de"
        val isSquall = uri.scheme == "squall"
        if (!isHttps && !isSquall) return null
        val path = uri.path.orEmpty()
        if (isHttps && path.startsWith("/admin")) return DeepLink("admin", null, null, null)
        val chat = uri.getQueryParameter("chat") ?: uri.getQueryParameter("id")
        if (!chat.isNullOrBlank()) return DeepLink("chat", chat, null, null)
        val action = uri.getQueryParameter("action") ?: intent.getStringExtra("squall_action")
        when (action) {
            "settings" -> return DeepLink("settings", null, null, null)
            "support" -> return DeepLink("support", null, null, null)
            "new-chat" -> return DeepLink("new-chat", null, null, null)
            "admin" -> return DeepLink("admin", null, null, null)
        }
        val shareText = uri.getQueryParameter("share_text")
        val shareTitle = uri.getQueryParameter("share_title")
        val shareUrl = uri.getQueryParameter("share_url")
        if (!shareText.isNullOrBlank() || !shareTitle.isNullOrBlank() || !shareUrl.isNullOrBlank()) {
            val combined = listOfNotNull(shareTitle, shareText, shareUrl).filter { it.isNotBlank() }.joinToString("\n")
            if (combined.isNotBlank()) appViewModel.onShareText(combined)
            return null
        }
        return null
    }

    override fun onDestroy() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(lifecycleObserver)
        super.onDestroy()
    }

    companion object {
        fun intentForNotification(
            context: Context,
            type: String,
            roomId: String?,
            messageId: String?,
        ): Intent {
            return Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("type", type)
                if (!roomId.isNullOrBlank()) putExtra("room_id", roomId)
                if (!messageId.isNullOrBlank()) putExtra("message_id", messageId)
            }
        }
    }
}

@Composable
private fun AppRoot(
    activity: FragmentActivity,
    appViewModel: AppViewModel,
    authViewModel: AuthViewModel,
    chatsViewModel: ChatsViewModel,
    settingsViewModel: SettingsViewModel,
    adminViewModel: AdminViewModel,
    lockViewModel: LockViewModel,
) {
    val state by appViewModel.state.collectAsState()
    val colors = SquallThemeTokens.colors

    LaunchedEffect(state.lockState) {
        when (state.lockState) {
            LockState.NeedsPasscodeSetup -> lockViewModel.resetSetup()
            LockState.Locked -> lockViewModel.resetUnlock()
            else -> Unit
        }
    }

    when (state.lockState) {
        LockState.Loading -> {
            Box(Modifier.fillMaxSize().background(colors.page), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        painter = painterResource(R.drawable.ic_squall_logo),
                        contentDescription = "SQUALL",
                        modifier = Modifier.size(88.dp),
                        contentScale = ContentScale.Fit,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("SQUALL", color = colors.text, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                }
            }
        }
        LockState.LoggedOut -> {
            AuthScreenWrapperWithInvite(
                viewModel = authViewModel,
                publicSettings = state.publicSettings,
                savedIdentifier = state.savedIdentifier,
                globalMessage = state.globalMessage,
                onAuthenticated = { session ->
                    appViewModel.clearGlobalMessage()
                    appViewModel.onAuthenticated(session)
                },
            )
        }
        LockState.NeedsPasscodeSetup -> {
            PasscodeSetupScreen(lockViewModel)
        }
        LockState.Locked -> {
            LockScreen(appViewModel, lockViewModel)
        }
        LockState.Unlocked -> {
            if (state.showOnboarding) {
                OnboardingScreen(onDone = { appViewModel.completeOnboarding() })
            } else {
                UnlockedContent(
                    activity = activity,
                    appViewModel = appViewModel,
                    chatsViewModel = chatsViewModel,
                    settingsViewModel = settingsViewModel,
                    adminViewModel = adminViewModel,
                )
            }
        }
        LockState.NeedsBiometricOffer -> {
            LockScreen(appViewModel, lockViewModel)
        }
    }
}

@Composable
private fun UnlockedContent(
    activity: FragmentActivity,
    appViewModel: AppViewModel,
    chatsViewModel: ChatsViewModel,
    settingsViewModel: SettingsViewModel,
    adminViewModel: AdminViewModel,
) {
    val state by appViewModel.state.collectAsState()
    val container = appViewModel.container
    val context = LocalContext.current
    val navController = rememberNavController()

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && container.settings.pushEnabled.value) {
            container.appScope.launch {
                val fresh = runCatching { com.aegischat.app.notifications.PushTokenManager.fetchToken(context) }.getOrNull()
                val token = fresh ?: container.settings.fcmToken ?: container.preUnlock.load().fcmToken ?: return@launch
                container.settings.fcmToken = token
                container.preUnlock.update { it.copy(fcmToken = token) }
                runCatching { container.repository.registerPushToken(token) }
            }
        }
    }
    LaunchedEffect(Unit) {
        if (container.settings.pushEnabled.value && !container.settings.pushPromptShown) {
            container.settings.pushPromptShown = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (BuildConfig.HAS_FIREBASE && container.settings.pushEnabled.value) {
            container.appScope.launch {
                val token = runCatching { com.aegischat.app.notifications.PushTokenManager.fetchToken(context) }.getOrNull() ?: return@launch
                container.settings.fcmToken = token
                container.preUnlock.update { it.copy(fcmToken = token) }
                runCatching { container.repository.registerPushToken(token) }
            }
        }
        container.repository.appInForeground = true
    }

    LaunchedEffect(state.deepLink) {
        val link = state.deepLink ?: return@LaunchedEffect
        when (link.type) {
            "call" -> appViewModel.consumeDeepLink()
            "settings" -> { navController.navigate("settings"); appViewModel.consumeDeepLink() }
            "support" -> { navController.navigate("support"); appViewModel.consumeDeepLink() }
            "admin" -> {
                if (state.session?.profile?.isAdmin == true) navController.navigate("admin")
                appViewModel.consumeDeepLink()
            }
            "new-chat" -> { navController.popBackStack("chats", false); appViewModel.consumeDeepLink() }
            else -> {
                val roomId = link.roomId.orEmpty()
                var peer = link.chatNumber
                if (peer.isNullOrBlank() && roomId.isNotBlank()) {
                    peer = withContext(Dispatchers.IO) {
                        runCatching { container.repository.resolvePeerForRoom(roomId) }.getOrNull()
                    } ?: roomId
                }
                if (!peer.isNullOrBlank()) {
                    navController.navigate("chat/${Uri.encode(peer)}?roomId=${Uri.encode(roomId)}")
                }
                appViewModel.consumeDeepLink()
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        NavHost(navController = navController, startDestination = "chats") {
            composable("chats") {
                ChatsScreen(
                    viewModel = chatsViewModel,
                    appViewModel = appViewModel,
                    onOpenChat = { peer, roomId ->
                        navController.navigate("chat/${Uri.encode(peer)}?roomId=${Uri.encode(roomId.orEmpty())}")
                    },
                    onOpenGroup = { group ->
                        navController.navigate("group/${Uri.encode(group.id)}?name=${Uri.encode(group.name)}")
                    },
                    onOpenSettings = { navController.navigate("settings") },
                    onOpenBurners = { navController.navigate("burners") },
                    onOpenQr = { navController.navigate("qr") },
                    onOpenAdmin = { navController.navigate("admin") },
                    onLogout = { appViewModel.logout() },
                )
            }
            composable("settings") {
                SettingsScreen(
                    appViewModel = appViewModel,
                    viewModel = settingsViewModel,
                    onBack = { navController.popBackStack() },
                    onOpenBurners = { navController.navigate("burners") },
                    onOpenQr = { navController.navigate("qr") },
                    onOpenSupport = { navController.navigate("support") },
                    onOpenAdmin = { navController.navigate("admin") },
                )
            }
            composable("admin") {
                if (state.session?.profile?.isAdmin == true) {
                    AdminScreen(
                        viewModel = adminViewModel,
                        onBack = { navController.popBackStack() },
                    )
                } else {
                    Box(Modifier.fillMaxSize().background(SquallThemeTokens.colors.page), contentAlignment = Alignment.Center) {
                        Text("Kein Admin-Zugriff.", color = SquallThemeTokens.colors.danger)
                    }
                }
            }
            composable("support") {
                val supportViewModel: SupportViewModel = viewModel(factory = SupportViewModel.factory(container))
                SupportScreen(viewModel = supportViewModel, onBack = { navController.popBackStack() })
            }
            composable("burners") {
                val session = state.session
                BurnersScreen(
                    repository = container.repository,
                    mainNumber = session?.mainNumber ?: "",
                    onBack = { navController.popBackStack() },
                )
            }
            composable("qr") {
                val session = state.session
                QrScreen(
                    mainNumber = session?.mainNumber ?: "",
                    onBack = { navController.popBackStack() },
                    onScanned = { scanned ->
                        navController.navigate("chat/${Uri.encode(scanned)}?roomId=")
                    },
                )
            }
            composable(
                route = "chat/{peer}?roomId={roomId}",
                arguments = listOf(
                    navArgument("peer") { type = NavType.StringType },
                    navArgument("roomId") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { entry ->
                val peer = entry.arguments?.getString("peer").orEmpty()
                val roomId = entry.arguments?.getString("roomId").orEmpty()
                val chatViewModel: ChatViewModel = viewModel(
                    key = "chat:$peer:$roomId",
                    factory = ChatViewModel.factory(container, peer, roomId.takeIf { it.isNotBlank() }),
                )
                ChatScreen(
                    viewModel = chatViewModel,
                    appViewModel = appViewModel,
                    onBack = { navController.popBackStack() },
                    onDeleted = { navController.popBackStack() },
                )
            }
            composable(
                route = "group/{groupId}?name={name}",
                arguments = listOf(
                    navArgument("groupId") { type = NavType.StringType },
                    navArgument("name") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { entry ->
                val groupId = entry.arguments?.getString("groupId").orEmpty()
                val name = entry.arguments?.getString("name").orEmpty()
                val chatViewModel: ChatViewModel = viewModel(
                    key = "group:$groupId",
                    factory = ChatViewModel.factory(container, peer = groupId, roomId = null, groupId = groupId, groupName = name),
                )
                ChatScreen(
                    viewModel = chatViewModel,
                    appViewModel = appViewModel,
                    onBack = { navController.popBackStack() },
                    onDeleted = { navController.popBackStack() },
                )
            }
        }

        CallOverlay(appViewModel)
        GroupCallOverlay(appViewModel)

        if (state.showBiometricOffer) {
            AlertDialog(
                onDismissRequest = { appViewModel.dismissBiometricOffer() },
                title = { Text("Biometrie aktivieren?") },
                text = { Text("Du kannst SQUALL künftig mit Fingerabdruck entsperren. Dein Passcode bleibt als Rückfallebene erhalten.") },
                confirmButton = {
                    TextButton(onClick = {
                        val cipher = container.vault.createBiometricEncryptionCipher()
                        if (cipher == null) {
                            appViewModel.dismissBiometricOffer()
                        } else {
                            appViewModel.setSuppressLock(true)
                            BiometricHelper.authenticate(
                                activity = activity,
                                title = "Biometrie aktivieren",
                                subtitle = "Zum Aktivieren bestätigen",
                                cipher = cipher,
                                onSuccess = { resultCipher ->
                                    appViewModel.setSuppressLock(false)
                                    if (resultCipher != null) appViewModel.enableBiometricWithCipher(resultCipher)
                                    appViewModel.dismissBiometricOffer()
                                },
                                onError = {
                                    appViewModel.setSuppressLock(false)
                                    appViewModel.dismissBiometricOffer()
                                },
                                onNegative = {
                                    appViewModel.setSuppressLock(false)
                                    appViewModel.dismissBiometricOffer()
                                },
                            )
                        }
                    }) { Text("Aktivieren") }
                },
                dismissButton = { TextButton(onClick = { appViewModel.dismissBiometricOffer() }) { Text("Später") } },
            )
        }
    }
}
