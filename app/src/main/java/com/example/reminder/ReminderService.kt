package com.example.reminder

import android.app.*
import android.content.Intent
import android.content.SharedPreferences
import android.hardware.camera2.CameraManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import com.example.reminder.R
import java.text.SimpleDateFormat
import java.util.*

class ReminderService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var intervalMillis: Long = 60_000L
    private val channelId = "reminder_channel"
    private val alertChannelId = "alert_channel"
    private lateinit var prefs: SharedPreferences
    private var currentRingtone: Ringtone? = null
    private val dateFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    
    private val dayNames = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")

    // CORRECTION : relire l'intervalle à chaque tick
    private val tick = object : Runnable {
        override fun run() {
            // Relire l'intervalle à chaque itération pour prendre en compte les changements
            val minutes = prefs.getInt("interval", 1).coerceAtLeast(1)
            val newIntervalMillis = minutes * 60_000L
            
            if (newIntervalMillis != intervalMillis) {
                Log.d("ReminderService", "⏱️ Nouvel intervalle détecté : $minutes min")
                intervalMillis = newIntervalMillis
            }
            
            check()
            handler.postDelayed(this, intervalMillis)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("ReminderPrefs", MODE_PRIVATE)
        createChannel()
        createAlertChannel()
        startForeground(1, buildNotification("Démarrage…"))
        Log.d("ReminderService", "🚀 Service démarré")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val minutes = prefs.getInt("interval", 1).coerceAtLeast(1)
        intervalMillis = minutes * 60_000L
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, intervalMillis)
        Log.d("ReminderService", "⏱️ Intervalle initial : $minutes min")
        return START_STICKY
    }

    private fun check() {
        val time = dateFormat.format(Date())
        
        if (isInSilencePeriod()) {
            Log.d("ReminderService", "🔕 Période de silence active")
            notify1(buildNotification("$time — 🔕 Mode silence actif"))
            if (currentRingtone?.isPlaying == true) currentRingtone?.stop()
            return 
        }

        val count = AlertState.count()
        notify1(buildNotification("$time — $count en attente"))

        if (count > 0) {
            val smsCount = AlertState.countByCategory(AlertState.CATEGORY_SMS)
            val callCount = AlertState.countByCategory(AlertState.CATEGORY_CALL)
            
            Log.d("ReminderService", "🔔 RAPPEL : SMS=$smsCount | Appels=$callCount")
            
            val message = buildString {
                if (smsCount > 0) append("$smsCount SMS")
                if (smsCount > 0 && callCount > 0) append(" + ")
                if (callCount > 0) append("$callCount appel(s)")
            }
            
            sendAlertNotification(count, message)
            playSoundForCategory(smsCount > 0, callCount > 0)
            flashTorch()
            flashScreen()
        } else {
            Log.d("ReminderService", "✅ Silence (aucune notification en attente)")
            if (currentRingtone?.isPlaying == true) currentRingtone?.stop()
        }
    }

    private fun playSoundForCategory(hasSms: Boolean, hasCall: Boolean) {
        try {
            currentRingtone?.stop()
            
            val uri: Uri = when {
                hasSms && hasCall -> {
                    playSmsThenCall()
                    return
                }
                hasSms -> {
                    val s = prefs.getString("ringtone_sms_uri", null)
                    if (!s.isNullOrEmpty()) Uri.parse(s) 
                    else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                }
                hasCall -> {
                    val s = prefs.getString("ringtone_call_uri", null)
                    if (!s.isNullOrEmpty()) Uri.parse(s) 
                    else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                }
                else -> {
                    val s = prefs.getString("ringtone_sms_uri", null)
                    if (!s.isNullOrEmpty()) Uri.parse(s) 
                    else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                }
            }
            
            currentRingtone = RingtoneManager.getRingtone(applicationContext, uri)
            currentRingtone?.play()
            vibrate()
        } catch (e: Exception) {
            Log.e("ReminderService", "Erreur son", e)
        }
    }
    
    private fun playSmsThenCall() {
        try {
            val smsUriStr = prefs.getString("ringtone_sms_uri", null)
            val smsUri = if (!smsUriStr.isNullOrEmpty()) Uri.parse(smsUriStr) 
                         else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            currentRingtone = RingtoneManager.getRingtone(applicationContext, smsUri)
            currentRingtone?.play()
            vibrate()
            Log.d("ReminderService", "🔔 Sonnerie SMS jouée")
            
            handler.postDelayed({
                try {
                    currentRingtone?.stop()
                    val callUriStr = prefs.getString("ringtone_call_uri", null)
                    val callUri = if (!callUriStr.isNullOrEmpty()) Uri.parse(callUriStr) 
                                  else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    currentRingtone = RingtoneManager.getRingtone(applicationContext, callUri)
                    currentRingtone?.play()
                    vibrate()
                    Log.d("ReminderService", "📞 Sonnerie appel jouée")
                } catch (e: Exception) {
                    Log.e("ReminderService", "Erreur sonnerie appel", e)
                }
            }, 3000)
        } catch (e: Exception) {
            Log.e("ReminderService", "Erreur playSmsThenCall", e)
        }
    }
    
    private fun vibrate() {
        val v = getSystemService(Vibrator::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v?.vibrate(VibrationEffect.createOneShot(700, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION") v?.vibrate(700)
        }
    }

    private fun flashTorch() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        try {
            val cm = getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.firstOrNull { 
                cm.getCameraCharacteristics(it)
                    .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return
            
            var on = false
            var ticks = 0
            val blink = object : Runnable {
                override fun run() {
                    if (ticks >= 12) {
                        try { cm.setTorchMode(id, false) } catch (e: Exception) {}
                        return
                    }
                    try {
                        cm.setTorchMode(id, on)
                        on = !on
                        ticks++
                        handler.postDelayed(this, 200)
                    } catch (e: Exception) {}
                }
            }
            handler.post(blink)
        } catch (e: Exception) {
            Log.e("ReminderService", "Erreur torche", e)
        }
    }

    private fun flashScreen() {
        try {
            val i = Intent(this, ScreenFlashActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(i)
        } catch (e: Exception) {
            Log.e("ReminderService", "Écran clignotant bloqué", e)
        }
    }

    private fun sendAlertNotification(count: Int, message: String) {
        try {
            val labels = AlertState.labels()
            val notificationId = (System.currentTimeMillis() / 1000).toInt()

            val openIntent = Intent(this, MainActivity::class.java)
            openIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            val pendingIntent = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

            val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                Notification.Builder(this, alertChannelId) else Notification.Builder(this)

            val notification = b
                .setContentTitle("🔔 Rappel : $message")
                .setContentText(labels)
                .setStyle(Notification.BigTextStyle().bigText(labels))
                .setSmallIcon(R.drawable.ic_bell)
                .setPriority(Notification.PRIORITY_HIGH)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setOnlyAlertOnce(false)
                .setContentIntent(pendingIntent)
                .setVibrate(longArrayOf(0, 500, 200, 500, 200, 500))
                .setLights(0xFF0000.toInt(), 300, 1000)
                .build()

            getSystemService(NotificationManager::class.java).notify(notificationId, notification)
        } catch (e: Exception) {
            Log.e("ReminderService", "Erreur notification", e)
        }
    }

    private fun isInSilencePeriod(): Boolean {
        val calendar = Calendar.getInstance()
        val currentTimeInMinutes = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)

        val dayIndex = when (calendar.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 0
            Calendar.TUESDAY -> 1
            Calendar.WEDNESDAY -> 2
            Calendar.THURSDAY -> 3
            Calendar.FRIDAY -> 4
            Calendar.SATURDAY -> 5
            Calendar.SUNDAY -> 6
            else -> 0
        }

        val dayName = dayNames[dayIndex]
        if (!prefs.getBoolean("silence_enabled_$dayName", false)) return false

        val startTime = prefs.getInt("silence_start_$dayName", 22 * 60)
        val endTime = prefs.getInt("silence_end_$dayName", 7 * 60)

        return if (startTime <= endTime) {
            currentTimeInMinutes in startTime..endTime
        } else {
            currentTimeInMinutes >= startTime || currentTimeInMinutes <= endTime
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(tick)
        currentRingtone?.stop()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val c = NotificationChannel(channelId, "Surveillance", NotificationManager.IMPORTANCE_LOW)
            c.setSound(null, null)
            c.enableVibration(false)
            getSystemService(NotificationManager::class.java).createNotificationChannel(c)
        }
    }

    private fun createAlertChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val c = NotificationChannel(alertChannelId, "Alertes (montres & appareils)", NotificationManager.IMPORTANCE_HIGH)
            c.enableVibration(true)
            c.enableLights(true)
            c.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            c.setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(c)
        }
    }

    private fun notify1(n: Notification) {
        getSystemService(NotificationManager::class.java).notify(1, n)
    }

    private fun buildNotification(text: String): Notification {
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, channelId) else Notification.Builder(this)
        return b.setContentTitle("Rappel SMS/Appels actif")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_bell)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSound(null)
            .build()
    }
}
