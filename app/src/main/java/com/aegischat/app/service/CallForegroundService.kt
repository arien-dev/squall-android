package com.aegischat.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.aegischat.app.SquallApp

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
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val callType = intent?.getStringExtra(EXTRA_CALL_TYPE) ?: "audio"
                val app = application as? SquallApp
                app?.container?.notifications?.showForegroundCallNotification(callType)
                val type = if (callType == "video") {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                    } else ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
                }
                val notification = androidx.core.app.NotificationCompat.Builder(this, com.aegischat.app.notifications.NotificationHelper.CHANNEL_CALLS)
                    .setSmallIcon(com.aegischat.app.R.drawable.ic_squall_logo)
                    .setContentTitle(getString(com.aegischat.app.R.string.call_running))
                    .setContentText(if (callType == "video") "Videoanruf" else "Sprachanruf")
                    .setOngoing(true)
                    .build()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(com.aegischat.app.notifications.NotificationHelper.CALL_FOREGROUND_ID, notification, type)
                } else {
                    startForeground(com.aegischat.app.notifications.NotificationHelper.CALL_FOREGROUND_ID, notification)
                }
            }
        }
        return START_STICKY
    }
}
