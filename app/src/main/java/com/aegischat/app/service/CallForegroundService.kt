package com.aegischat.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.aegischat.app.SquallApp
import com.aegischat.app.notifications.NotificationHelper

class CallForegroundService : Service() {
    companion object {
        const val ACTION_START = "com.aegischat.app.CALL_START"
        const val ACTION_STOP = "com.aegischat.app.CALL_STOP"
        const val EXTRA_CALL_TYPE = "call_type"

        fun start(context: Context, callType: String) {
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_CALL_TYPE, callType)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, CallForegroundService::class.java).apply { action = ACTION_STOP }
            context.stopService(intent)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val callType = intent?.getStringExtra(EXTRA_CALL_TYPE) ?: "audio"
                val app = application as? SquallApp
                val notification = app?.container?.notifications?.showForegroundCallNotification(callType)
                    ?: return START_NOT_STICKY
                val type = if (callType == "video") {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                    } else ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
                }
                try {
                    ServiceCompat.startForeground(
                        this,
                        NotificationHelper.CALL_FOREGROUND_ID,
                        notification,
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) type else 0,
                    )
                } catch (e: SecurityException) {
                    // Missing camera/microphone permission: fall back to microphone-only if possible.
                    try {
                        val fallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
                        ServiceCompat.startForeground(this, NotificationHelper.CALL_FOREGROUND_ID, notification, fallback)
                    } catch (e2: Exception) {
                        stopSelf()
                    }
                }
            }
        }
        return START_STICKY
    }
}
