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
    
    private val MIN_ALERT_INTERVAL = 30 * 1000L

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
        Log.d("ReminderService", "🛑 Service arrêté")
    }

    private fun checkAndAlert() {
        val currentTime = dateFormat.format(Date())
        updateNotificationSilently(currentTime)
        
        val now = System.currentTimeMillis()
        val hasUnreadSms = hasUnreadSms()
        val hasMissedCall = hasMissedCall()
        
        Log.d("ReminderService", "🔍 Check: SMS=$hasUnreadSms | Call=$hasMissedCall | LastAlert=${now - lastAlertTime}ms ago")
        
        if (hasUnreadSms || hasMissedCall) {
            if (now - lastAlertTime >= MIN_ALERT_INTERVAL) {
                val alertType = when {
                    hasUnreadSms && hasMissedCall -> "SMS & Appel"
                    hasUnreadSms -> "Nouveau SMS"
                    else -> "Appel Manqué"
                }
                
                lastAlertTime = now
                Log.d("ReminderService", "🔔 RAPPEL DÉCLENCHE: $alertType")
                playAlertSound(alertType)
            } else {
                Log.d("ReminderService", "⏳ Cooldown actif, attente...")
            }
        } else {
            Log.d("ReminderService", "✅ Rien à rappeler (silence)")
            if (currentRingtone?.isPlaying == true) {
                currentRingtone?.stop()
            }
        }
    }

    private fun hasUnreadSms(): Boolean {
        return try {
            // REQUÊTE EXACTE qui a fonctionné dans MainActivity
            val uri = Telephony.Sms.Inbox.CONTENT_URI
            val selection = "${Telephony.Sms.READ} = 0"
            
            Log.d("ReminderService", "🔍 Requête SMS: URI=$uri, Selection='$selection'")
            
            val cursor = contentResolver.query(
                uri,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
                selection,
                null,
                "${Telephony.Sms.DATE} DESC"
            )
            
            var hasUnread = false
            if (cursor != null) {
                hasUnread = cursor.count > 0
                Log.d("ReminderService", "📊 Nombre de SMS non lus trouvés : ${cursor.count}")
                
                if (hasUnread && cursor.moveToFirst()) {
                    val address = cursor.getString(1) ?: "Inconnu"
                    val body = cursor.getString(2) ?: ""
                    Log.d("ReminderService", "📱 SMS NON LU: De='$address' | Message='${body.take(40)}...'")
                }
                cursor.close()
            } else {
                Log.d("ReminderService", "❌ Le curseur SMS est null (problème de permission)")
            }
            hasUnread
        } catch (e: Exception) { 
            Log.e("ReminderService", "❌ Erreur requête SMS: ${e.message}", e)
            false
        }
    }

    private fun hasMissedCall(): Boolean {
        return try {
            val cursor = contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER),
                "${CallLog.Calls.TYPE} = ${CallLog.Calls.MISSED_TYPE} AND ${CallLog.Calls.NEW} = 1",
                null,
                "${CallLog.Calls.DATE} DESC"
            )
            
            var hasMissed = false
            if (cursor != null) {
                hasMissed = cursor.count > 0
                Log.d("ReminderService", "📊 Nombre d'appels manqués non vus trouvés : ${cursor.count}")
                
                if (hasMissed && cursor.moveToFirst()) {
                    val number = cursor.getString(1) ?: "Inconnu"
                    Log.d("ReminderService", "📞 APPEL MANQUÉ: Numéro='$number'")
                }
                cursor.close()
            }
            hasMissed
        } catch (e: Exception) { 
            Log.e("ReminderService", "❌ Erreur requête Appels: ${e.message}", e)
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
