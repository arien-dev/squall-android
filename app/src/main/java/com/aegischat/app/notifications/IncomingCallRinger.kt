package com.aegischat.app.notifications

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Thread-safe singleton ringtone/vibration player for incoming calls.
 * Independent of the notification channel sound so no double ringtone occurs.
 * Automatically stops after maxDurationMs (45 s).
 */
object IncomingCallRinger {
    const val MAX_DURATION_MS = 45_000L

    private val handler = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var active = false
    private var stopRunnable: Runnable? = null
    private var repeatRunnable: Runnable? = null

    @Synchronized
    fun isRinging(): Boolean = active

    @Synchronized
    fun start(context: Context, maxDurationMs: Long = MAX_DURATION_MS) {
        if (active) return
        val appContext = context.applicationContext
        active = true
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val rt = RingtoneManager.getRingtone(appContext, uri)
            ringtone = rt
            if (rt != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    rt.audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    rt.isLooping = true
                    rt.play()
                } else {
                    rt.play()
                    repeatRunnable = object : Runnable {
                        override fun run() {
                            if (!active) return
                            if (rt.isPlaying) {
                                handler.postDelayed(this, 500)
                            } else {
                                runCatching { rt.play() }
                                handler.postDelayed(this, 1000)
                            }
                        }
                    }
                    handler.postDelayed(repeatRunnable!!, 1000)
                }
            }
        } catch (e: Exception) {
            // ignore ringtone failures
        }
        try {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator = vib
            val pattern = longArrayOf(0, 800, 400, 800, 400)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vib?.vibrate(pattern, 0)
            }
        } catch (e: Exception) {
            // ignore vibration failures
        }
        stopRunnable = Runnable { stop() }
        handler.postDelayed(stopRunnable!!, maxDurationMs)
    }

    @Synchronized
    fun stop() {
        if (!active) return
        active = false
        stopRunnable?.let { handler.removeCallbacks(it) }
        repeatRunnable?.let { handler.removeCallbacks(it) }
        stopRunnable = null
        repeatRunnable = null
        runCatching { ringtone?.stop() }
        ringtone = null
        runCatching { vibrator?.cancel() }
        vibrator = null
    }
}
