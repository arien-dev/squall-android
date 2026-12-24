package com.aegischat.app.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.aegischat.app.MainActivity
import com.aegischat.app.R
import com.aegischat.app.ui.calls.CallActivity
import kotlin.random.Random

class NotificationHelper(private val context: Context) {
    companion object {
        const val CHANNEL_MESSAGES = "aegis_messages"
        const val CHANNEL_CALLS = "aegis_calls"
        const val CHANNEL_CALL_UI = "aegis_call_ui"
        const val CHANNEL_CALL_SERVICE = "aegis_call_service"
        const val CALL_FOREGROUND_ID = 9001
        const val SUMMARY_ID = 9002
        const val CALL_TIMEOUT_MS = 45_000L
    }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MESSAGES,
                context.getString(R.string.channel_messages_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = context.getString(R.string.channel_messages_desc) },
        )

        // Initial call alarm: high importance but silent (tone/vibration handled by IncomingCallRinger).
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CALLS,
                context.getString(R.string.channel_calls_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.channel_calls_desc)
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )

        // CallStyle notification while CallActivity is open.
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CALL_UI,
                context.getString(R.string.channel_call_ui_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.channel_call_ui_desc)
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )

        // Ongoing foreground service notification.
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CALL_SERVICE,
                context.getString(R.string.channel_call_service_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
    }

    fun canPostNotifications(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun canUseFullScreenIntent(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() ?: false

    @SuppressLint("MissingPermission")
    fun showMessageNotification(
        title: String = "SQUALL",
        body: String = "Neue Nachricht",
        chatNumber: String? = null,
        roomId: String? = null,
        messageId: String? = null,
        support: Boolean = false,
    ) {
        if (!canPostNotifications()) return
        ensureChannels()
        // Notification content and extras are always generic/privacy-preserving.
        val safeTitle = "SQUALL"
        val safeBody = "Neue Nachricht"
        val intent = MainActivity.intentForNotification(
            context = context,
            type = if (support) "support" else "message",
            roomId = if (support) null else roomId,
            messageId = messageId,
        )
        val pending = PendingIntent.getActivity(
            context,
            Random.nextInt(100000),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_aegis)
            .setContentTitle(safeTitle)
            .setContentText(safeBody)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val id = messageId?.hashCode()?.let { if (it == 0) Random.nextInt(100000) else it } ?: Random.nextInt(100000)
        NotificationManagerCompat.from(context).notify(messageId ?: id.toString(), id, notification)
    }

    private fun callPendingIntent(
        requestCode: Int,
        action: String,
        messageId: String?,
        chatNumber: String?,
        roomId: String?,
        senderName: String?,
    ): PendingIntent {
        // Never put sender names, chat numbers or room ids from callers into notification extras.
        val intent = CallActivity.intent(context, action, messageId, null, null, null)
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildIncomingCallNotification(
        messageId: String?,
        chatNumber: String?,
        roomId: String?,
        senderName: String?,
    ): Notification {
        val displayName = "Eingehender Anruf"
        val decline = callPendingIntent(1, CallActivity.ACTION_DECLINE, messageId, null, roomId, null)
        val answer = callPendingIntent(2, CallActivity.ACTION_ANSWER, messageId, null, roomId, null)
        val open = callPendingIntent(3, CallActivity.ACTION_OPEN, messageId, null, roomId, null)
        val builder = NotificationCompat.Builder(context, CHANNEL_CALLS)
            .setSmallIcon(R.drawable.ic_stat_aegis)
            .setContentTitle(displayName)
            .setContentText("Eingehender Anruf")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setTimeoutAfter(CALL_TIMEOUT_MS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(open, true)
            .setContentIntent(open)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val person = Person.Builder()
                .setName(displayName)
                .setImportant(true)
                .build()
            builder.setStyle(
                NotificationCompat.CallStyle.forIncomingCall(person, decline, answer)
                    .setAnswerButtonColorHint(0xFF34C759.toInt())
                    .setDeclineButtonColorHint(0xFFFF3B30.toInt()),
            )
        } else {
            builder.addAction(R.drawable.ic_stat_aegis, "Ablehnen", decline)
            builder.addAction(R.drawable.ic_stat_aegis, "Annehmen", answer)
        }
        return builder.build()
    }

    @SuppressLint("MissingPermission")
    fun showIncomingCallNotification(
        messageId: String?,
        roomId: String?,
        chatNumber: String? = null,
        senderName: String? = null,
    ): Boolean {
        if (!canPostNotifications()) return false
        ensureChannels()
        val notification = buildIncomingCallNotification(messageId, null, roomId, null)
        val tag = messageId ?: "call-${roomId ?: "unknown"}"
        val id = tag.hashCode()
        NotificationManagerCompat.from(context).notify(tag, id, notification)
        return true
    }

    /** Ongoing CallStyle notification posted on aegis_call_ui while CallActivity is visible. */
    @SuppressLint("MissingPermission")
    fun showCallUiNotification(displayName: String, callType: String) {
        if (!canPostNotifications()) return
        ensureChannels()
        val hangup = callPendingIntent(4, CallActivity.ACTION_HANGUP, null, null, null, null)
        val open = callPendingIntent(5, CallActivity.ACTION_OPEN, null, null, null, null)
        val builder = NotificationCompat.Builder(context, CHANNEL_CALL_UI)
            .setSmallIcon(R.drawable.ic_stat_aegis)
            .setContentTitle("Eingehender Anruf")
            .setContentText(if (callType == "video") "Videoanruf" else "Sprachanruf")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setTimeoutAfter(CALL_TIMEOUT_MS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val person = Person.Builder().setName("Anruf").setImportant(true).build()
            builder.setStyle(NotificationCompat.CallStyle.forOngoingCall(person, hangup))
        } else {
            builder.addAction(R.drawable.ic_stat_aegis, "Auflegen", hangup)
        }
        NotificationManagerCompat.from(context).notify(TAG_CALL_UI, ID_CALL_UI, builder.build())
    }

    @SuppressLint("MissingPermission")
    fun showForegroundCallNotification(callType: String): Notification {
        ensureChannels()
        val hangup = callPendingIntent(6, CallActivity.ACTION_HANGUP, null, null, null, null)
        val open = callPendingIntent(7, CallActivity.ACTION_OPEN, null, null, null, null)
        val title = context.getString(R.string.call_running)
        val text = if (callType == "video") "Videoanruf" else "Sprachanruf"
        val builder = NotificationCompat.Builder(context, CHANNEL_CALL_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_aegis)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setAutoCancel(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val person = Person.Builder().setName(text).setImportant(false).build()
            builder.setStyle(NotificationCompat.CallStyle.forOngoingCall(person, hangup))
        } else {
            builder.addAction(R.drawable.ic_stat_aegis, "Auflegen", hangup)
        }
        val notification = builder.build()
        if (canPostNotifications()) {
            NotificationManagerCompat.from(context).notify(CALL_FOREGROUND_ID, notification)
        }
        return notification
    }

    fun cancelCallNotification(messageId: String?) {
        val manager = NotificationManagerCompat.from(context)
        if (!messageId.isNullOrBlank()) {
            manager.cancel(messageId, messageId.hashCode())
        } else {
            manager.cancel(1)
        }
    }

    fun cancelCallUiNotification() {
        NotificationManagerCompat.from(context).cancel(TAG_CALL_UI, ID_CALL_UI)
    }

    @SuppressLint("MissingPermission")
    fun showTestNotification() {
        if (!canPostNotifications()) return
        ensureChannels()
        val intent = MainActivity.intentForNotification(context, type = "message", roomId = null, messageId = null)
        val pending = PendingIntent.getActivity(
            context,
            Random.nextInt(100000),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_aegis)
            .setContentTitle("SQUALL Test-Benachrichtigung")
            .setContentText("Benachrichtigungen funktionieren auf diesem Gerät.")
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        NotificationManagerCompat.from(context).notify(Random.nextInt(100000), n)
    }

    /** Sets the unread badge on a silent summary notification. */
    @SuppressLint("MissingPermission")
    fun updateBadge(unread: Int) {
        if (!canPostNotifications()) return
        ensureChannels()
        val manager = NotificationManagerCompat.from(context)
        if (unread <= 0) {
            manager.cancel(TAG_BADGE, ID_BADGE)
            return
        }
        val intent = MainActivity.intentForNotification(context, type = "message", roomId = null, messageId = null)
        val pending = PendingIntent.getActivity(
            context,
            ID_BADGE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_aegis)
            .setContentTitle("SQUALL")
            .setContentText("$unread ungelesene Nachrichten")
            .setNumber(unread)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        manager.notify(TAG_BADGE, ID_BADGE, n)
    }

    fun cancelAll() {
        if (canPostNotifications()) {
            NotificationManagerCompat.from(context).cancelAll()
            IncomingCallRinger.stop()
        }
    }

    /**
     * One-time cleanup for older versions that stored PII in notification extras and registered
     * push tokens that might be linked to old PII payloads. Cancels notifications and drops the
     * stored FCM token so it is re-registered cleanly; removes legacy PII push keys from prefs.
     */
    fun clearLegacyPii() {
        runCatching { cancelAll() }
        runCatching {
            val migrated = context.getSharedPreferences("squall_pii_migration", Context.MODE_PRIVATE)
            if (!migrated.getBoolean("v1", false)) {
                val prefsDir = java.io.File(context.applicationInfo.dataDir, "shared_prefs")
                prefsDir.listFiles()?.forEach { file ->
                    val prefs = context.getSharedPreferences(file.nameWithoutExtension, Context.MODE_PRIVATE)
                    val editor = prefs.edit()
                    var changed = false
                    prefs.all.keys.filter { key ->
                        key.contains("sender_name", true) || key.contains("chat_number", true) ||
                            key.contains("fcm_token", true) || key.contains("fcmToken", false) ||
                            key.equals("last_sender_name", true)
                    }.forEach { key -> editor.remove(key); changed = true }
                    if (changed) editor.apply()
                }
                migrated.edit().putBoolean("v1", true).apply()
            }
        }
    }
}

private const val TAG_CALL_UI = "squall_call_ui"
private const val ID_CALL_UI = 9003
private const val TAG_BADGE = "squall_badge"
private const val ID_BADGE = 9002
