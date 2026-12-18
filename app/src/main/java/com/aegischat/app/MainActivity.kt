package com.aegischat.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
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

class MainActivity : FragmentActivity() {
    private val container: AppContainer by lazy { (application as SquallApp).container }
    private val appViewModel: AppViewModel by viewModels { AppViewModel.factory(application) }
    private val authViewModel: AuthViewModel by viewModels { AuthViewModel.factory(container) }
    private val chatsViewModel: ChatsViewModel by viewModels { ChatsViewModel.factory(container) }
    private val settingsViewModel: SettingsViewModel by viewModels { SettingsViewModel.factory(container) }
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
                container.repository.appInForeground = true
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
        enableEdgeToEdge()
        // TODO: Screenshot-/Aufnahmeschutz bei Bedarf wieder aktivieren (Import android.view.WindowManager ergänzen):
        // window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        ProcessLifecycleOwner.get().lifecycle.addObserver(lifecycleObserver)
        handleNotificationIntent(intent)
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
                    lockViewModel = lockViewModel,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val extras = intent?.extras ?: return
        val type = extras.getString("type") ?: return
        val chatNumber = extras.getString("chat_number")
        val roomId = extras.getString("room_id")
        val messageId = extras.getString("message_id")
        if (chatNumber.isNullOrBlank() && roomId.isNullOrBlank() && type != "call") return
        appViewModel.onNotificationTap(DeepLink(type, chatNumber, roomId, messageId))
    }

    override fun onDestroy() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(lifecycleObserver)
        super.onDestroy()
    }

    companion object {
        fun intentForNotification(
            context: Context,
            type: String,
            chatNumber: String?,
            roomId: String?,
            messageId: String?,
        ): Intent {
            return Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("type", type)
                putExtra("chat_number", chatNumber)
                putExtra("room_id", roomId)
                putExtra("message_id", messageId)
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
    lockViewModel: LockViewModel,
) {
    val state by appViewModel.state.collectAsState()
    val colors = SquallThemeTokens.colors
    val context = LocalContext.current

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
            UnlockedContent(
                activity = activity,
                appViewModel = appViewModel,
                chatsViewModel = chatsViewModel,
                settingsViewModel = settingsViewModel,
            )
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
) {
    val state by appViewModel.state.collectAsState()
    val container = appViewModel.container
    val context = LocalContext.current
    val navController = rememberNavController()

    // Ask for notification permission once (only when Firebase is configured)
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && container.settings.pushEnabled.value) {
            container.appScope.launch { container.repository.registerPushToken(container.settings.fcmToken ?: return@launch) }
        }
    }
    LaunchedEffect(Unit) {
        if (BuildConfig.HAS_FIREBASE && container.settings.pushEnabled.value && !container.settings.pushPromptShown) {
            container.settings.pushPromptShown = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (BuildConfig.HAS_FIREBASE) {
            runCatching {
                FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                    if (!token.isNullOrBlank()) {
                        container.settings.fcmToken = token
                        container.appScope.launch {
                            runCatching { container.repository.registerPushToken(token) }
                        }
                    }
                }
            }
        }
        container.repository.appInForeground = true
    }

    LaunchedEffect(state.deepLink) {
        val link = state.deepLink ?: return@LaunchedEffect
        if (link.type == "call") {
            appViewModel.consumeDeepLink()
        } else {
            val peer = link.chatNumber ?: link.roomId
            if (!peer.isNullOrBlank()) {
                val room = Uri.encode(link.roomId.orEmpty())
                navController.navigate("chat/${Uri.encode(peer)}?roomId=$room")
            }
            appViewModel.consumeDeepLink()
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
                )
            }
            composable("support") {
                val supportViewModel: SupportViewModel = viewModel(
                    factory = SupportViewModel.factory(container),
                )
                SupportScreen(
                    viewModel = supportViewModel,
                    onBack = { navController.popBackStack() },
                )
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
                    navArgument("roomId") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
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
                    navArgument("name") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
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
                                    if (resultCipher != null) {
                                        appViewModel.enableBiometricWithCipher(resultCipher)
                                    }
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
                dismissButton = {
                    TextButton(onClick = { appViewModel.dismissBiometricOffer() }) { Text("Später") }
                },
            )
        }
    }
}
