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
import android.widget.Toast
import com.example.reminder.R
import java.text.SimpleDateFormat
import java.util.*

class ReminderService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var intervalMillis: Long = 60 * 1000L
    private val channelId = "reminder_channel"
    private lateinit var prefs: SharedPreferences
    private var currentRingtone: Ringtone? = null
    private val dateFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    
    // Mémorisation des derniers événements vus
    private var lastSeenSmsTime: Long = 0
    private var lastSeenCallTime: Long = 0
    private var lastAlertTime: Long = 0
    private val MIN_ALERT_INTERVAL = 30 * 1000L

    private val contentObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            super.onChange(selfChange)
            checkAndAlert()
        }
    }

    private val checkRunnable = object : Runnable {
        override fun run() {
            val currentTime = dateFormat.format(Date())
            updateNotification(currentTime)
            checkAndAlert()
            handler.postDelayed(this, intervalMillis)
        }
    }

    private fun checkAndAlert() {
        val now = System.currentTimeMillis()
        
        if (now - lastAlertTime < MIN_ALERT_INTERVAL) return
        
        val newSmsTime = getLatestUnreadSmsTime()
        val newCallTime = getLatestMissedCallTime()
        
        val hasNewSms = newSmsTime > lastSeenSmsTime && newSmsTime > 0
        val hasNewCall = newCallTime > lastSeenCallTime && newCallTime > 0
        
        if (hasNewSms || hasNewCall) {
            // Déterminer ce qui a déclenché le rappel
            val alertType = when {
                hasNewSms && hasNewCall -> "SMS et Appel"
                hasNewSms -> "SMS"
                else -> "Appel"
            }
            
            lastSeenSmsTime = maxOf(lastSeenSmsTime, newSmsTime)
            lastSeenCallTime = maxOf(lastSeenCallTime, newCallTime)
            lastAlertTime = now
            
            playAlertSound(alertType)
        } else if (newSmsTime == 0L && newCallTime == 0L) {
            currentRingtone?.stop()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("ReminderPrefs", MODE_PRIVATE)
        
        lastSeenSmsTime = prefs.getLong("last_seen_sms", 0)
        lastSeenCallTime = prefs.getLong("last_seen_call", 0)
        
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
        
        prefs.edit()
            .putLong("last_seen_sms", lastSeenSmsTime)
            .putLong("last_seen_call", lastSeenCallTime)
            .apply()
    }

    private fun getLatestUnreadSmsTime(): Long {
        return try {
            val cursor = contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.DATE),
                "type = 1 AND read = 0",
                null,
                "date DESC"
            )
            var latestTime = 0L
            if (cursor != null && cursor.moveToFirst()) {
                latestTime = cursor.getLong(0)
            }
            cursor?.close()
            latestTime
        } catch (e: SecurityException) { 
            Log.e("ReminderService", "Erreur permission SMS", e)
            0L
        }
    }

    private fun getLatestMissedCallTime(): Long {
        return try {
            // Requête pour les appels manqués NON VUS (new = 1)
            val cursor = contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.DATE, CallLog.Calls.NEW),
                "type = ${CallLog.Calls.MISSED_TYPE}",
                null,
                "date DESC"
            )
            var latestTime = 0L
            if (cursor != null && cursor.moveToFirst()) {
                val isNew = cursor.getInt(1)
                if (isNew == 1) { // new = 1 signifie "non vu"
                    latestTime = cursor.getLong(0)
                }
            }
            cursor?.close()
            latestTime
        } catch (e: SecurityException) { 
            Log.e("ReminderService", "Erreur permission appels", e)
            0L
        }
    }

    private fun playAlertSound(alertType: String) {
        try {
            currentRingtone?.stop()
            
            val uriString = prefs.getString("ringtone_uri", null)
            val uri = if (uriString != null && uriString.isNotEmpty()) {
                Uri.parse(uriString)
            } else {
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            }
            
            currentRingtone = RingtoneManager.getRingtone(applicationContext, uri)
            currentRingtone?.play()
            
            val vibrator = getSystemService(Vibrator::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(1000, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(1000)
            }
            
            handler.post {
                Toast.makeText(this, "🔔 Rappel : $alertType manqué !", Toast.LENGTH_LONG).show()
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
