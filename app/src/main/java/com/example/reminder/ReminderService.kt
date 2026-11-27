package com.example.reminder

import android.app.*
import android.content.ContentResolver
import android.content.Intent
import android.content.SharedPreferences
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
        
        // Initialiser les timestamps au moment du démarrage
        // Ainsi, seuls les SMS/Appels reçus APRÈS ce moment déclencheront une alerte
        initializeTimestamps()
        
        if (!notificationCreated) {
            startForeground(1, buildNotification("Démarrage..."))
            notificationCreated = true
        }
        
        Log.d("ReminderService", "🚀 Service créé et démarré")
    }

    private fun initializeTimestamps() {
        val currentSmsTime = getLatestUnreadSmsTime()
        val currentCallTime = getLatestMissedCallTime()
        
        // Sauvegarder les timestamps actuels comme "déjà vus"
        prefs.edit()
            .putLong("last_seen_sms", currentSmsTime)
            .putLong("last_seen_call", currentCallTime)
            .apply()
        
        Log.d("ReminderService", "📊 Timestamps initialisés: SMS=$currentSmsTime | Call=$currentCallTime")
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
        Log.d("ReminderService", "🛑 Service arrêté")
    }

    private fun checkAndAlert() {
        val currentTime = dateFormat.format(Date())
        updateNotificationSilently(currentTime)
        
        val lastSeenSms = prefs.getLong("last_seen_sms", 0)
        val lastSeenCall = prefs.getLong("last_seen_call", 0)
        
        val currentSmsTime = getLatestUnreadSmsTime()
        val currentCallTime = getLatestMissedCallTime()
        
        Log.d("ReminderService", "🔍 Check: SMS last=$lastSeenSms current=$currentSmsTime | Call last=$lastSeenCall current=$currentCallTime")
        
        val hasNewSms = currentSmsTime > lastSeenSms && currentSmsTime > 0
        val hasNewCall = currentCallTime > lastSeenCall && currentCallTime > 0
        
        if (hasNewSms || hasNewCall) {
            val alertType = when {
                hasNewSms && hasNewCall -> "SMS & Appel"
                hasNewSms -> "Nouveau SMS"
                else -> "Appel Manqué"
            }
            
            val editor = prefs.edit()
            if (hasNewSms) editor.putLong("last_seen_sms", currentSmsTime)
            if (hasNewCall) editor.putLong("last_seen_call", currentCallTime)
            editor.apply()
            
            Log.d("ReminderService", "🔔 ALERTE DÉCLENCHEE: $alertType")
            playAlertSound(alertType)
        } else {
            Log.d("ReminderService", "✅ Rien de nouveau (silence)")
            if (currentRingtone?.isPlaying == true) {
                currentRingtone?.stop()
            }
        }
    }

    private fun getLatestUnreadSmsTime(): Long {
        return try {
            val cursor = contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.DATE, Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
                "${Telephony.Sms.READ} = 0",
                null,
                "${Telephony.Sms.DATE} DESC"
            )
            var latestTime = 0L
            if (cursor != null && cursor.moveToFirst()) {
                latestTime = cursor.getLong(0)
                val address = cursor.getString(1) ?: "Inconnu"
                val body = cursor.getString(2) ?: ""
                Log.d("ReminderService", "📱 SMS TROUVÉ: De='$address' | Message='${body.take(40)}...' | Date=$latestTime")
            } else {
                Log.d("ReminderService", "❌ Aucun SMS non lu trouvé")
            }
            cursor?.close()
            latestTime
        } catch (e: Exception) { 
            Log.e("ReminderService", "❌ Erreur requête SMS: ${e.message}", e)
            0L
        }
    }

    private fun getLatestMissedCallTime(): Long {
        return try {
            val cursor = contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.DATE, CallLog.Calls.NUMBER),
                "${CallLog.Calls.TYPE} = ${CallLog.Calls.MISSED_TYPE} AND ${CallLog.Calls.NEW} = 1",
                null,
                "${CallLog.Calls.DATE} DESC"
            )
            var latestTime = 0L
            if (cursor != null && cursor.moveToFirst()) {
                latestTime = cursor.getLong(0)
                val number = cursor.getString(1) ?: "Inconnu"
                Log.d("ReminderService", "📞 APPEL TROUVÉ: Numéro='$number' | Date=$latestTime")
            } else {
                Log.d("ReminderService", "❌ Aucun appel manqué trouvé")
            }
            cursor?.close()
            latestTime
        } catch (e: Exception) { 
            Log.e("ReminderService", "❌ Erreur requête Appels: ${e.message}", e)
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
