package com.example.reminder
import android.app.*
import android.content.ContentResolver
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.CallLog
import android.provider.Telephony
import android.util.Log

class ReminderService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var intervalMillis: Long = 15 * 60 * 1000L
    private val channelId = "reminder_channel"

    private val checkRunnable = object : Runnable {
        override fun run() {
            try {
                if (hasUnreadSms() || hasRecentMissedCall()) {
                    playAlertSound()
                }
            } catch (e: Exception) {
                Log.e("ReminderService", "Erreur vérification", e)
            }
            handler.postDelayed(this, intervalMillis)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // CRITIQUE: Créer le channel ET démarrer le foreground IMMÉDIATEMENT
        createNotificationChannel()
        val notification = buildNotification()
        startForeground(1, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getIntExtra("INTERVAL_MINUTES", 15)?.let { 
            intervalMillis = it * 60 * 1000L 
        }
        handler.post(checkRunnable)
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(checkRunnable)
    }

    private fun hasUnreadSms(): Boolean {
        return try {
            val cursor = contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms._ID),
                "${Telephony.Sms.READ} = 0",
                null,
                null
            )
            val count = cursor?.count ?: 0
            cursor?.close()
            count > 0
        } catch (e: SecurityException) {
            Log.e("ReminderService", "Permission SMS manquante", e)
            false
        }
    }

    private fun hasRecentMissedCall(): Boolean {
        return try {
            val cursor = contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.TYPE),
                "${CallLog.Calls.TYPE} = ${CallLog.Calls.MISSED_TYPE}",
                null,
                "${CallLog.Calls.DATE} DESC LIMIT 1"
            )
            val found = cursor != null && cursor.moveToFirst()
            cursor?.close()
            found
        } catch (e: SecurityException) {
            Log.e("ReminderService", "Permission appels manquante", e)
            false
        }
    }

    private fun playAlertSound() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val ringtone = RingtoneManager.getRingtone(applicationContext, uri)
            ringtone?.play()
        } catch (e: Exception) {
            Log.e("ReminderService", "Erreur son", e)
        }
    }

    private fun createNotificationChannel() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Rappels SMS/Appels",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            Notification.Builder(this)
        }
        
        return builder
            .setContentTitle("Rappel Actif")
            .setContentText("Vérification périodique en cours...")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
    }
}
