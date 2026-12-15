package com.example.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity

/**
 * Keeps Shina's already-running SpeechRecognizer session eligible to continue while the
 * Activity is in the background. The actual SpeechRecognizer remains owned by
 * PersianVoiceEngine/ViewModel; this service only supplies the required visible FGS lifetime.
 * Start it only from a visible activity after RECORD_AUDIO has been granted.
 */
class ShinaWakeWordForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return try {
            val notification = buildNotification()
            val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
            acquireWakeLock()
            START_NOT_STICKY
        } catch (security: SecurityException) {
            Log.e(TAG, "Microphone foreground service was not permitted", security)
            stopSelf(startId)
            START_NOT_STICKY
        } catch (error: Exception) {
            Log.e(TAG, "Could not start Shina wake foreground service", error)
            stopSelf(startId)
            START_NOT_STICKY
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:ShinaWakeWord").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun buildNotification(): Notification {
        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            1001,
            openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("شینا آمادهٔ شنیدن است")
            .setContentText("بیدارباش صوتی فعال است؛ برای توقف، وارد تنظیمات فرمان شینا شوید.")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "بیدارباش صوتی شینا",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "اعلان دائمی هنگام فعال بودن شنود فرمان بیدارباش شینا"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (error: Exception) {
            Log.w(TAG, "Could not release Shina wake lock", error)
        }
        wakeLock = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "ShinaWakeService"
        private const val CHANNEL_ID = "shina_wake_word"
        private const val NOTIFICATION_ID = 2401

        fun start(context: Context) {
            val intent = Intent(context, ShinaWakeWordForegroundService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ShinaWakeWordForegroundService::class.java))
        }
    }
}
