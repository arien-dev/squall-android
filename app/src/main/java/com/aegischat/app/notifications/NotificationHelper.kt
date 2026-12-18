package com.aegischat.app.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.aegischat.app.MainActivity
import com.aegischat.app.R
import kotlin.random.Random

class NotificationHelper(private val context: Context) {
    companion object {
        const val CHANNEL_MESSAGES = "aegis_messages"
        const val CHANNEL_CALLS = "aegis_calls"
        const val CALL_FOREGROUND_ID = 9001
    }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val messages = NotificationChannel(
            CHANNEL_MESSAGES,
            context.getString(R.string.channel_messages_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.channel_messages_desc)
        }
        manager.createNotificationChannel(messages)

        val ringtone = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val calls = NotificationChannel(
            CHANNEL_CALLS,
            context.getString(R.string.channel_calls_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_calls_desc)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 800, 400, 800, 400, 800)
            setSound(ringtone, audioAttributes)
            lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(calls)
    }

    fun canPostNotifications(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun showMessageNotification(
        title: String,
        body: String,
        chatNumber: String?,
        roomId: String?,
        messageId: String?,
    ) {
        if (!canPostNotifications()) return
        ensureChannels()
        val intent = MainActivity.intentForNotification(
            context,
            type = "message",
            chatNumber = chatNumber,
            roomId = roomId,
            messageId = messageId,
        )
        val pending = PendingIntent.getActivity(
            context,
            Random.nextInt(100000),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_squall_logo)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        NotificationManagerCompat.from(context).notify(Random.nextInt(100000), notification)
    }

    @SuppressLint("MissingPermission")
    fun showCallNotification(peer: String) {
        if (!canPostNotifications()) return
        ensureChannels()
        val intent = MainActivity.intentForNotification(context, type = "call", chatNumber = peer, roomId = null, messageId = null)
        val pending = PendingIntent.getActivity(
            context,
            Random.nextInt(100000),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_CALLS)
            .setSmallIcon(R.drawable.ic_squall_logo)
            .setContentTitle("Eingehender Anruf")
            .setContentText(peer)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setFullScreenIntent(pending, false)
            .build()
        NotificationManagerCompat.from(context).notify(Random.nextInt(100000), notification)
    }

    fun showForegroundCallNotification(callType: String) {
        ensureChannels()
        val intent = MainActivity.intentForNotification(context, type = "call", chatNumber = null, roomId = null, messageId = null)
        val pending = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_CALLS)
            .setSmallIcon(R.drawable.ic_squall_logo)
            .setContentTitle(context.getString(R.string.call_running))
            .setContentText(if (callType == "video") "Videoanruf" else "Sprachanruf")
            .setOngoing(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager?.notify(CALL_FOREGROUND_ID, notification)
    }
}
