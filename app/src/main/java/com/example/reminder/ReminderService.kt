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

    // --- Torche ---
    private var torchId: String? = null
    private var torchOn = false
    private var torchTicks = 0

    private val torchBlink = object : Runnable {
        override fun run() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
            try {
                val cm = getSystemService(CameraManager::class.java)
                val id = torchId ?: return
                torchOn = !torchOn
                cm.setTorchMode(id, torchOn)
                torchTicks++
                if (torchTicks >= 12) {   // 12 x 200 ms = 2,4 s
                    cm.setTorchMode(id, false)
                    torchOn = false
                } else {
                    handler.postDelayed(this, 200)
                }
            } catch (e: Exception) {
                Log.e("ReminderService", "Erreur torche", e)
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val cm = getSystemService(CameraManager::class.java)
                torchId = cm.cameraIdList.firstOrNull { id ->
                    cm.getCameraCharacteristics(id)
                        .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                }
                Log.d("ReminderService", "🔦 Torche détectée : $torchId")
            } catch (e: Exception) {
                Log.e("ReminderService", "Pas de torche", e)
            }
        }
        startForeground(1, buildNotification("Démarrage…"))
        Log.d("ReminderService", "🚀 Service démarré")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val minutes = prefs.getInt("interval", 1).coerceAtLeast(1)
        intervalMillis = minutes * 60_000L
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, intervalMillis)
        Log.d("ReminderService", "⏱️ Intervalle : $minutes min")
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
            Log.d("ReminderService", "🔔 RAPPEL ($count) : ${AlertState.labels()}")
            sendAlertNotification(count)
            playSound()
            flashTorch()
            flashScreen()
        } else {
            Log.d("ReminderService", "✅ Silence (aucune notification en attente)")
            if (currentRingtone?.isPlaying == true) currentRingtone?.stop()
        }
    }

    private fun flashTorch() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        if (torchId == null) return
        handler.removeCallbacks(torchBlink)
        torchOn = false
        torchTicks = 0
        handler.post(torchBlink)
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

    private fun sendAlertNotification(count: Int) {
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
                .setContentTitle("🔔 Rappel SMS/Appels")
                .setContentText("$count notification(s) en attente")
                .setStyle(Notification.BigTextStyle().bigText("Notifications en attente :\n$labels"))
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
            Log.d("ReminderService", "📱 Notification d'alerte envoyée (ID: $notificationId)")
        } catch (e: Exception) {
            Log.e("ReminderService", "Erreur notification alerte", e)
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

    private fun playSound() {
        try {
            currentRingtone?.stop()
            val s = prefs.getString("ringtone_uri", null)
            val uri = if (!s.isNullOrEmpty()) Uri.parse(s)
                      else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            currentRingtone = RingtoneManager.getRingtone(applicationContext, uri)
            currentRingtone?.play()

            val v = getSystemService(Vibrator::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v?.vibrate(VibrationEffect.createOneShot(700, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION") v?.vibrate(700)
            }
        } catch (e: Exception) {
            Log.e("ReminderService", "Erreur son", e)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(torchBlink)
        currentRingtone?.stop()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && torchId != null) {
            try { getSystemService(CameraManager::class.java).setTorchMode(torchId!!, false) } catch (e: Exception) {}
        }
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
