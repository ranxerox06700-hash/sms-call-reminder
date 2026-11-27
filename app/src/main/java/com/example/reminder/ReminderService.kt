package com.example.reminder
import android.app.*
import android.content.ContentResolver
import android.content.Intent
import android.content.SharedPreferences
import android.database.ContentObserver
import android.media.Ringtone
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
    private lateinit var prefs: SharedPreferences
    private var currentRingtone: Ringtone? = null

    // Observateur intelligent : détecte immédiatement les changements (SMS lu, appel vu)
    private val contentObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            super.onChange(selfChange)
            val shouldAlert = hasUnreadSms() || hasRecentMissedCall()
            
            if (!shouldAlert) {
                // Si l'utilisateur a lu le SMS ou vu l'appel, on coupe le son IMMÉDIATEMENT
                currentRingtone?.stop()
            } else if (currentRingtone?.isPlaying == false) {
                // Sinon, on s'assure que le son joue si nécessaire
                playAlertSound()
            }
        }
    }

    private val checkRunnable = object : Runnable {
        override fun run() {
            // Vérification périodique de secours (au cas où l'observateur manquerait quelque chose)
            val shouldAlert = hasUnreadSms() || hasRecentMissedCall()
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
        startForeground(1, buildNotification())

        // On écoute les changements dans les SMS et le Journal d'appels
        contentResolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, contentObserver)
        contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, contentObserver)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intervalMillis = prefs.getInt("interval", 15) * 60 * 1000L
        handler.post(checkRunnable)
        return START_STICKY // Reste en veille indéfiniment
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(checkRunnable)
        currentRingtone?.stop()
        // On retire les observateurs pour nettoyer la mémoire
        contentResolver.unregisterContentObserver(contentObserver)
    }

    private fun hasUnreadSms(): Boolean {
        return try {
            val cursor = contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms._ID),
                "${Telephony.Sms.READ} = 0", // 0 = non lu
                null, null
            )
            val count = cursor?.count ?: 0
            cursor?.close()
            count > 0
        } catch (e: SecurityException) { false }
    }

    private fun hasRecentMissedCall(): Boolean {
        return try {
            // Ajout crucial : AND NEW = 1 (ne rappelle que si l'appel n'a pas encore été vu/fermé)
            val cursor = contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.TYPE, CallLog.Calls.NEW),
                "${CallLog.Calls.TYPE} = ${CallLog.Calls.MISSED_TYPE} AND ${CallLog.Calls.NEW} = 1",
                null,
                "${CallLog.Calls.DATE} DESC LIMIT 1"
            )
            val found = cursor != null && cursor.moveToFirst()
            cursor?.close()
            found
        } catch (e: SecurityException) { false }
    }

    private fun playAlertSound() {
        try {
            currentRingtone?.stop()
            val uriString = prefs.getString("ringtone_uri", null)
            val uri = if (uriString != null) Uri.parse(uriString) else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            currentRingtone = RingtoneManager.getRingtone(applicationContext, uri)
            currentRingtone?.play()
        } catch (e: Exception) { Log.e("ReminderService", "Erreur son", e) }
    }

    private fun createNotificationChannel() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Rappels SMS/Appels", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else { Notification.Builder(this) }
        return builder.setContentTitle("Rappel Actif (en veille)").setContentText("Surveillance des SMS et appels...").setSmallIcon(R.drawable.ic_bell).setOngoing(true).build()
    }
}
