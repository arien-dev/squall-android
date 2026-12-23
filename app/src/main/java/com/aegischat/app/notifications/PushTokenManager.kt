package com.aegischat.app.notifications

import android.content.Context
import com.aegischat.app.BuildConfig
import com.google.android.gms.tasks.Tasks
import com.google.firebase.messaging.FirebaseMessaging
import java.util.concurrent.TimeUnit

/** Fetches the current FCM registration token without crashing when Firebase is missing. */
object PushTokenManager {
    fun fetchToken(context: Context): String? {
        if (!BuildConfig.HAS_FIREBASE) return null
        return runCatching {
            val app = FirebaseMessaging.getInstance()
            Tasks.await(app.token, 10, TimeUnit.SECONDS).takeIf { it.isNotBlank() }
        }.getOrNull()
    }
}
