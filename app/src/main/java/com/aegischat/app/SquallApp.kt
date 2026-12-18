package com.aegischat.app

import android.app.Application
import com.aegischat.app.data.api.ApiClient
import com.aegischat.app.data.local.AppDatabase
import com.aegischat.app.data.local.CacheStore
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

class AppContainer(app: Application) {
    val settings = SettingsStore(app)
    val db = AppDatabase.get(app)
    val cache = CacheStore(app)
    val httpClient = ApiClient.defaultHttpClient()
    val api = ApiClient(BuildConfig.API_BASE_URL, httpClient)
    val vault = SessionVault(app)
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val notifications = NotificationHelper(app)
    private var repoRef: ChatRepository? = null
    val realtime = RealtimeClient(httpClient, api.wsUrl, { repoRef?.session?.accessToken }, appScope)
    val repository = ChatRepository(api, db, settings, cache, realtime).also { repoRef = it }
    val callManager = CallManager(app, repository, settings)
    val groupCallManager = GroupCallManager(app, repository, settings) {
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
        if (BuildConfig.HAS_FIREBASE) {
            runCatching {
                if (FirebaseApp.getApps(this).isEmpty()) {
                    FirebaseApp.initializeApp(this)
                }
            }
        }
    }
}
