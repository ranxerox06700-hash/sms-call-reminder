package com.example.reminder

import android.app.*
import android.content.ContentResolver
import android.content.Intent
import android.content.SharedPreferences
import android.database.Cursor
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
    
    private val MIN_ALERT_INTERVAL = 60 * 1000L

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
        Log.d("ReminderService", "🚀 Service créé (Mode diagnostic complet)")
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
        val hasRecentSms = scanAllSmsTables()
        val hasMissedCall = hasMissedCall()
        
        Log.d("ReminderService", "🔍 Vérif finale: SMS récent=$hasRecentSms | Appel manqué=$hasMissedCall")
        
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

    private fun scanAllSmsTables(): Boolean {
        val now = System.currentTimeMillis()
        val fiveMinutesAgo = now - (5 * 60 * 1000)
        var foundRecent = false
        
        Log.d("ReminderService", "🔬 === SCAN COMPLET DES TABLES SMS ===")
        Log.d("ReminderService", "⏰ Heure actuelle: $now")
        Log.d("ReminderService", "⏰ 5 minutes avant: $fiveMinutesAgo")
        
        // 1. Scanner Inbox (boîte de réception)
        foundRecent = foundRecent || scanTable(
            "Inbox",
            Telephony.Sms.Inbox.CONTENT_URI,
            fiveMinutesAgo
        )
        
        // 2. Scanner Sent (envoyés)
        foundRecent = foundRecent || scanTable(
            "Sent",
            Telephony.Sms.Sent.CONTENT_URI,
            fiveMinutesAgo
        )
        
        // 3. Scanner Drafts (brouillons)
        foundRecent = foundRecent || scanTable(
            "Drafts",
            Telephony.Sms.Draft.CONTENT_URI,
            fiveMinutesAgo
        )
        
        // 4. Scanner Outbox (boîte d'envoi)
        foundRecent = foundRecent || scanTable(
            "Outbox",
            Uri.parse("content://sms/outbox"),
            fiveMinutesAgo
        )
        
        // 5. Scanner Conversations
        foundRecent = foundRecent || scanTable(
            "Conversations",
            Uri.parse("content://sms/conversations"),
            fiveMinutesAgo
        )
        
        Log.d("ReminderService", "🔬 === FIN DU SCAN ===")
        
        return foundRecent
    }
    
    private fun scanTable(tableName: String, uri: Uri, fiveMinutesAgo: Long): Boolean {
        return try {
            // Récupérer les 10 SMS les plus récents de cette table
            val cursor = contentResolver.query(
                uri,
                arrayOf(
                    Telephony.Sms._ID,
                    Telephony.Sms.DATE,
                    Telephony.Sms.ADDRESS,
                    Telephony.Sms.BODY,
                    Telephony.Sms.READ
                ),
                null,
                null,
                "date DESC LIMIT 10"
            )
            
            if (cursor != null) {
                Log.d("ReminderService", "📂 Table '$tableName': ${cursor.count} SMS trouvés")
                
                var recentCount = 0
                if (cursor.moveToFirst()) {
                    do {
                        val id = cursor.getLong(0)
                        val date = cursor.getLong(1)
                        val address = cursor.getString(2) ?: "Inconnu"
                        val body = cursor.getString(3) ?: ""
                        val read = cursor.getInt(4)
                        
                        val isRecent = date > fiveMinutesAgo
                        val timeAgo = (System.currentTimeMillis() - date) / 1000 / 60
                        
                        if (isRecent) {
                            recentCount++
                            Log.d("ReminderService", "  🆕 SMS RÉCENT #$id: De='$address', Il y a ${timeAgo}min, Lu=$read, Message='${body.take(30)}...'")
                        } else if (recentCount == 0) {
                            // Afficher seulement le premier SMS ancien pour voir l'âge
                            Log.d("ReminderService", "  📜 SMS ancien #$id: De='$address', Il y a ${timeAgo}min, Lu=$read")
                        }
                    } while (cursor.moveToNext())
                }
                
                if (recentCount > 0) {
                    Log.d("ReminderService", "✅ Table '$tableName': $recentCount SMS récents trouvés !")
                }
                
                cursor.close()
                recentCount > 0
            } else {
                Log.d("ReminderService", "❌ Table '$tableName': Curseur null")
                false
            }
        } catch (e: Exception) {
            Log.e("ReminderService", "❌ Table '$tableName': Erreur - ${e.message}")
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
