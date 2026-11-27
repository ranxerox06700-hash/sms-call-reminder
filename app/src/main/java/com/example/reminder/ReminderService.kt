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
    private val dateFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private var isChecking = false
    private var notificationCreated = false
    private var lastAlertTime: Long = 0
    
    private val MIN_ALERT_INTERVAL = 30 * 1000L

    // Observateur pour détecter quand l'utilisateur lit les SMS
    private val smsObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            super.onChange(selfChange)
            // Quand un SMS change (lu/supprimé), on vérifie s'il y en a encore des non lus
            checkIfShouldStopAlert()
        }
    }

    private val checkRunnable = object : Runnable {
        override fun run() {
            if (!isChecking) {
                isChecking = true
                checkAndAlert()
                isChecking = false
            }
            handler.postDelayed(this, intervalMillis)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("ReminderPrefs", MODE_PRIVATE)
        createNotificationChannel()
        
        if (!notificationCreated) {
            startForeground(1, buildNotification("Démarrage..."))
            notificationCreated = true
        }
        
        // Observer les changements de SMS pour détecter quand ils sont lus
        contentResolver.registerContentObserver(
            Telephony.Sms.CONTENT_URI, 
            true, 
            smsObserver
        )
        
        Log.d("ReminderService", "🚀 Service créé et démarré")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intervalMillis = prefs.getInt("interval", 1) * 60 * 1000L
        Log.d("ReminderService", "⏱️ Intervalle configuré : ${intervalMillis/1000} secondes")
        handler.post(checkRunnable)
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(checkRunnable)
        currentRingtone?.stop()
        contentResolver.unregisterContentObserver(smsObserver)
        Log.d("ReminderService", "🛑 Service arrêté")
    }

    private fun checkAndAlert() {
        val currentTime = dateFormat.format(Date())
        updateNotificationSilently(currentTime)
        
        val now = System.currentTimeMillis()
        
        // Lire les timestamps des récepteurs
        val lastReceivedSms = prefs.getLong("last_received_sms", 0)
        val lastMissedCall = prefs.getLong("last_missed_call", 0)
        val lastSeenSms = prefs.getLong("last_seen_sms", 0)
        val lastSeenCall = prefs.getLong("last_seen_call", 0)
        
        val hasNewSms = lastReceivedSms > lastSeenSms && lastReceivedSms > 0
        val hasNewCall = lastMissedCall > lastSeenCall && lastMissedCall > 0
        
        Log.d("ReminderService", "🔍 Check: SMS reçu=$lastReceivedSms vu=$lastSeenSms | Appel manqué=$lastMissedCall vu=$lastSeenCall")
        
        if (hasNewSms || hasNewCall) {
            if (now - lastAlertTime >= MIN_ALERT_INTERVAL) {
                val alertType = when {
                    hasNewSms && hasNewCall -> "SMS & Appel"
                    hasNewSms -> "Nouveau SMS"
                    else -> "Appel Manqué"
                }
                
                lastAlertTime = now
                Log.d("ReminderService", "🔔 RAPPEL DÉCLENCHE: $alertType")
                playAlertSound(alertType)
            } else {
                Log.d("ReminderService", "⏳ Cooldown actif")
            }
        } else {
            Log.d("ReminderService", "✅ Rien à rappeler")
            if (currentRingtone?.isPlaying == true) {
                currentRingtone?.stop()
            }
        }
    }

    private fun checkIfShouldStopAlert() {
        // Vérifier s'il reste des SMS non lus
        val hasUnread = hasUnreadSmsNow()
        val hasUnseenCall = hasUnseenMissedCallNow()
        
        Log.d("ReminderService", "👀 Vérif lecture: SMS=$hasUnread | Appel=$hasUnseenCall")
        
        if (!hasUnread && !hasUnseenCall) {
            // Plus rien à rappeler, on met à jour les timestamps "vus"
            val now = System.currentTimeMillis()
            val lastReceivedSms = prefs.getLong("last_received_sms", 0)
            val lastMissedCall = prefs.getLong("last_missed_call", 0)
            
            prefs.edit()
                .putLong("last_seen_sms", lastReceivedSms)
                .putLong("last_seen_call", lastMissedCall)
                .apply()
            
            currentRingtone?.stop()
            Log.d("ReminderService", "🛑 Tout lu, arrêt des rappels")
        }
    }

    private fun hasUnreadSmsNow(): Boolean {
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
        } catch (e: Exception) {
            Log.e("ReminderService", "Erreur vérif SMS lus", e)
            false
        }
    }

    private fun hasUnseenMissedCallNow(): Boolean {
        return try {
            val cursor = contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls._ID),
                "${CallLog.Calls.TYPE} = ${CallLog.Calls.MISSED_TYPE} AND ${CallLog.Calls.NEW} = 1",
                null,
                null
            )
            val count = cursor?.count ?: 0
            cursor?.close()
            count > 0
        } catch (e: Exception) {
            Log.e("ReminderService", "Erreur vérif appels vus", e)
            false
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
            Log.e("ReminderService", "❌ Erreur son: ${e.message}", e)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Rappels SMS/Appels", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun updateNotificationSilently(time: String) {
        val notification = buildNotificationSilent(time)
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(1, notification)
    }

    private fun buildNotificationSilent(time: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else { Notification.Builder(this) }
        
        return builder
            .setContentTitle("Surveillance Active")
            .setContentText("Dernière vérif : $time")
            .setSmallIcon(R.drawable.ic_bell)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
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
