package com.aegischat.app

import android.app.Application
import com.aegischat.app.data.api.ApiClient
import com.aegischat.app.data.local.AppDatabase
import com.aegischat.app.data.local.CacheStore
import com.aegischat.app.data.local.PreUnlockStore
import com.aegischat.app.data.local.SettingsStore
import com.aegischat.app.data.session.ChatRepository
import com.aegischat.app.data.session.SessionVault
import com.aegischat.app.data.ws.RealtimeClient
import com.aegischat.app.notifications.NotificationHelper
import com.aegischat.app.ui.calls.CallManager
import com.aegischat.app.ui.calls.CallState
import com.aegischat.app.ui.calls.GroupCallManager
import com.aegischat.app.ui.calls.GroupCallState
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(val appContext: Application) {
    val settings = SettingsStore(appContext)
    val preUnlock = PreUnlockStore(appContext)
    val db = AppDatabase.get(appContext)
    val cache = CacheStore(appContext)
    val httpClient = ApiClient.defaultHttpClient()
    val api = ApiClient(BuildConfig.API_BASE_URL, httpClient)
    val vault = SessionVault(appContext)
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val notifications = NotificationHelper(appContext)
    private var repoRef: ChatRepository? = null
    val realtime = RealtimeClient(
        httpClient = httpClient,
        wsUrl = api.wsUrl,
        ticketProvider = { runCatching { api.createWsTicket() }.getOrNull() },
        scope = appScope,
    )
    val repository = ChatRepository(api, db, settings, cache, realtime).also { repoRef = it }
    val callManager = CallManager(appContext, repository, settings)
    val groupCallManager = GroupCallManager(appContext, repository, settings) {
        callManager.state.value != CallState.Idle
    }

    init {
        callManager.isGroupCallBusy = { groupCallManager.state.value !is GroupCallState.Idle }
    }
}

class SquallApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notifications.ensureChannels()
        com.aegischat.app.security.WebViewSecurity.configureDebugging(BuildConfig.DEBUG)
        runCatching { com.aegischat.app.security.WebViewSecurity.clearLegacyPasskeyData(this) }
        runCatching { container.notifications.clearLegacyPii() }
        if (BuildConfig.HAS_FIREBASE) {
            runCatching {
                if (FirebaseApp.getApps(this).isEmpty()) {
                    FirebaseApp.initializeApp(this)
                }
            }
        }
    }

    companion object {
        /**
         * Local-only wipe used by panic password and Dead-Man's switch. Removes vault, Room, caches,
         * pre-unlock store, notifications and (best effort) the FCM token. Never touches the server account.
         */
        suspend fun wipeLocalState(app: Application, notice: String?, deletePushToken: Boolean) {
            val container = (app as? SquallApp)?.container ?: return
            val pre = container.preUnlock
            val preData = runCatching { pre.load() }.getOrDefault(com.aegischat.app.data.local.PreUnlockData())
            val token = preData.fcmToken?.takeIf { it.isNotBlank() } ?: container.settings.fcmToken
            if (deletePushToken && !token.isNullOrBlank()) {
                runCatching { container.api.deletePushToken(token) }
            }
            runCatching { container.repository.logout(deletePush = false) }
            runCatching { container.repository.clearLocalData() }
            runCatching { container.vault.clearAll() }
            runCatching { container.notifications.cancelAll() }
            runCatching { container.notifications.clearLegacyPii() }
            runCatching { com.aegischat.app.security.WebViewSecurity.clearStorage(app) }
            runCatching { com.aegischat.app.security.WebViewSecurity.clearLegacyPasskeyData(app) }
            runCatching { pre.clear() }
            runCatching { container.settings.setBiometricEnabled(false) }
            runCatching { container.settings.setPushEnabled(false) }
            runCatching { com.aegischat.app.notifications.DeadManWorker.schedule(app, false) }
            if (!notice.isNullOrBlank()) runCatching { container.settings.globalNotice = notice }
        }
    }
}
