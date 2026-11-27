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
    
    // Variables de suivi
    private var lastSeenSmsTime: Long = 0
    private var lastSeenCallTime: Long = 0
    private var lastAlertTime: Long = 0
    
    // Configuration stricte
    private val GRACE_PERIOD_MS = 5 * 60 * 1000L // Ignorer les événements de plus de 5 min au démarrage
    private val MIN_ALERT_INTERVAL_MS = 45 * 1000L // Cooldown entre deux rappels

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
        
        // 1. Respecter le cooldown minimum
        if (now - lastAlertTime < MIN_ALERT_INTERVAL_MS) return
        
        // 2. Récupérer les derniers événements
        val newSmsTime = getLatestUnreadSmsTime()
        val newCallTime = getLatestMissedCallTime()
        
        // 3. Déterminer si c'est VRAIMENT nouveau
        val hasNewSms = newSmsTime > lastSeenSmsTime && newSmsTime > (now - GRACE_PERIOD_MS)
        val hasNewCall = newCallTime > lastSeenCallTime && newCallTime > (now - GRACE_PERIOD_MS)
        
        if (hasNewSms || hasNewCall) {
            val alertType = when {
                hasNewSms && hasNewCall -> "SMS & Appel"
                hasNewSms -> "Nouveau SMS"
                else -> "Appel Manqué"
            }
            
            // Mise à jour des marqueurs
            if (hasNewSms) lastSeenSmsTime = newSmsTime
            if (hasNewCall) lastSeenCallTime = newCallTime
            lastAlertTime = now
            
            playAlertSound(alertType)
        } else {
            // Si rien de nouveau, on s'assure que le son est coupé
            if (currentRingtone?.isPlaying == true) {
                currentRingtone?.stop()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("ReminderPrefs", MODE_PRIVATE)
        
        // Initialisation propre : ignorer tout ce qui est ancien
        val now = System.currentTimeMillis()
        lastSeenSmsTime = now 
        lastSeenCallTime = now
        
        createNotificationChannel()
        updateNotification("Initialisation...")
        startForeground(1, buildNotification("Initialisation..."))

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
        } catch (e: Exception) { 
            Log.e("ReminderService", "Erreur requête SMS", e)
            0L
        }
    }

    private fun getLatestMissedCallTime(): Long {
        return try {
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
                if (isNew == 1) {
                    latestTime = cursor.getLong(0)
                }
            }
            cursor?.close()
            latestTime
        } catch (e: Exception) { 
            Log.e("ReminderService", "Erreur requête Appels", e)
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
                vibrator?.vibrate(VibrationEffect.createOneShot(800, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(800)
            }
            
            handler.post {
                Toast.makeText(this, "🔔 $alertType !", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) { 
            Log.e("ReminderService", "Erreur lecture son", e)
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
            .setContentTitle("Surveillance Active")
            .setContentText("Dernière vérif : $time")
            .setSmallIcon(R.drawable.ic_bell)
            .setOngoing(true)
            .build()
    }
}
