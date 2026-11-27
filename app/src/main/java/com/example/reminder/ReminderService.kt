package com.example.reminder

import android.app.*
import android.content.ContentResolver
import android.content.Intent
import android.content.SharedPreferences
import android.database.ContentObserver
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.CallLog
import android.provider.Telephony
import android.util.Log
import com.example.reminder.R
import java.text.SimpleDateFormat
import java.util.*

class ReminderService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var intervalMillis: Long = 60 * 1000L // Défaut 1 minute pour les tests
    private val channelId = "reminder_channel"
    private lateinit var prefs: SharedPreferences
    private var currentRingtone: Ringtone? = null
    private val dateFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    private val contentObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            super.onChange(selfChange)
            val shouldAlert = hasUnreadSms() || hasRecentMissedCall()
            if (!shouldAlert) {
                currentRingtone?.stop()
            } else if (currentRingtone?.isPlaying == false) {
                playAlertSound()
            }
        }
    }

    private val checkRunnable = object : Runnable {
        override fun run() {
            val shouldAlert = hasUnreadSms() || hasRecentMissedCall()
            val currentTime = dateFormat.format(Date())
            
            // Mise à jour de la notification pour prouver que le service est vivant
            updateNotification(currentTime)

            if (shouldAlert && currentRingtone?.isPlaying == false) {
                playAlertSound()
            } else if (!shouldAlert) {
                currentRingtone?.stop()
            }
            handler.postDelayed(this, intervalMillis)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("ReminderPrefs", MODE_PRIVATE)
        createNotificationChannel()
        updateNotification("Démarrage...")
        startForeground(1, buildNotification("Démarrage..."))

        contentResolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, contentObserver)
        contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, contentObserver)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intervalMillis = prefs.getInt("interval", 1) * 60 * 1000L
        handler.post(checkRunnable)
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(checkRunnable)
        currentRingtone?.stop()
        contentResolver.unregisterContentObserver(contentObserver)
    }

    private fun hasUnreadSms(): Boolean {
        return try {
            // Requête plus robuste : type 1 = boîte de réception, read 0 = non lu
            val cursor = contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms._ID),
                "type = 1 AND read = 0",
                null,
                null
            )
            val count = cursor?.count ?: 0
            cursor?.close()
            count > 0
        } catch (e: SecurityException) { 
            Log.e("ReminderService", "Erreur permission SMS", e)
            false 
        }
    }

    private fun hasRecentMissedCall(): Boolean {
        return try {
            val cursor = contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.TYPE, CallLog.Calls.NEW),
                "type = 3 AND new = 1", // 3 = MISSED_TYPE
                null,
                "date DESC LIMIT 1"
            )
            val found = cursor != null && cursor.moveToFirst()
            cursor?.close()
            found
        } catch (e: SecurityException) { 
            Log.e("ReminderService", "Erreur permission appels", e)
            false 
        }
    }

    private fun playAlertSound() {
        try {
            currentRingtone?.stop()
            val uriString = prefs.getString("ringtone_uri", null)
            val uri = if (uriString != null) Uri.parse(uriString) else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            currentRingtone = RingtoneManager.getRingtone(applicationContext, uri)
            currentRingtone?.play()
            
            // Ajout d'une vibration de 1 seconde pour garantir la notification
            val vibrator = getSystemService(Vibrator::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(1000, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(1000)
            }
        } catch (e: Exception) { 
            Log.e("ReminderService", "Erreur son/vibration", e) 
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Rappels SMS/Appels", NotificationManager.IMPORTANCE_HIGH)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun updateNotification(time: String) {
        val notification = buildNotification(time)
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(1, notification)
    }

    private fun buildNotification(time: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else { Notification.Builder(this) }
        
        return builder
            .setContentTitle("Rappel Actif")
            .setContentText("Dernière vérification : $time")
            .setSmallIcon(R.drawable.ic_bell)
            .setOngoing(true)
            .build()
    }
}
