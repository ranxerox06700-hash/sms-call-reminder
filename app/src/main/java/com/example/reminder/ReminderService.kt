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
    private var lastAlertTime: Long = 0
    
    private val MIN_ALERT_INTERVAL = 60 * 1000L // 1 minute entre les rappels pour cette méthode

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
        Log.d("ReminderService", "🚀 Service créé (Mode détection par temps)")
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
        Log.d("ReminderService", "🛑 Service arrêté")
    }

    private fun checkAndAlert() {
        val currentTime = dateFormat.format(Date())
        updateNotificationSilently(currentTime)
        
        val now = System.currentTimeMillis()
        val hasRecentSms = hasRecentSms()
        val hasMissedCall = hasMissedCall()
        
        Log.d("ReminderService", "🔍 Vérif: SMS récent=$hasRecentSms | Appel manqué=$hasMissedCall")
        
        if (hasRecentSms || hasMissedCall) {
            if (now - lastAlertTime >= MIN_ALERT_INTERVAL) {
                lastAlertTime = now
                Log.d("ReminderService", "🔔 RAPPEL DÉCLENCHE !")
                playAlertSound()
            } else {
                Log.d("ReminderService", "⏳ Cooldown actif")
            }
        } else {
            Log.d("ReminderService", "✅ Rien de récent (silence)")
            if (currentRingtone?.isPlaying == true) {
                currentRingtone?.stop()
            }
        }
    }

    private fun hasRecentSms(): Boolean {
        return try {
            // Contournement : Chercher les SMS des 5 dernières minutes, peu importe le statut "lu"
            val fiveMinutesAgo = System.currentTimeMillis() - (5 * 60 * 1000)
            
            val cursor = contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.DATE, Telephony.Sms.ADDRESS),
                "${Telephony.Sms.DATE} > ?",
                arrayOf(fiveMinutesAgo.toString()),
                "date DESC"
            )
            
            val count = cursor?.count ?: 0
            if (count > 0 && cursor != null && cursor.moveToFirst()) {
                val address = cursor.getString(2) ?: "Inconnu"
                val date = cursor.getLong(1)
                Log.d("ReminderService", "📱 SMS RÉCENT (5min) TROUVÉ ! De: '$address', Date: $date")
            } else {
                Log.d("ReminderService", "⚪ Aucun SMS reçu dans les 5 dernières minutes")
            }
            cursor?.close()
            count > 0
        } catch (e: Exception) { 
            Log.e("ReminderService", "❌ Erreur SMS", e)
            false
        }
    }

    private fun hasMissedCall(): Boolean {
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
            if (count > 0) Log.d("ReminderService", "📞 APPEL MANQUÉ DÉTECTÉ (Total: $count)")
            count > 0
        } catch (e: Exception) { 
            Log.e("ReminderService", "❌ Erreur Appels", e)
            false
        }
    }

    private fun playAlertSound() {
        try {
            currentRingtone?.stop()
            val uriString = prefs.getString("ringtone_uri", null)
            val uri = if (uriString != null && uriString.isNotEmpty()) Uri.parse(uriString) else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            
            currentRingtone = RingtoneManager.getRingtone(applicationContext, uri)
            currentRingtone?.play()
            
            val vibrator = getSystemService(Vibrator::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(800, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(800)
            }
            handler.post { Toast.makeText(this, "🔔 Rappel !", Toast.LENGTH_SHORT).show() }
        } catch (e: Exception) { 
            Log.e("ReminderService", "❌ Erreur son", e)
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
        return builder.setContentTitle("Surveillance Active").setContentText("Dernière vérif : $time").setSmallIcon(R.drawable.ic_bell).setOngoing(true).setOnlyAlertOnce(true).build()
    }

    private fun buildNotification(time: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else { Notification.Builder(this) }
        return builder.setContentTitle("Surveillance Active").setContentText("Dernière vérif : $time").setSmallIcon(R.drawable.ic_bell).setOngoing(true).build()
    }
}
