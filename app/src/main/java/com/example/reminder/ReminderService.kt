package com.example.reminder

import android.app.*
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
import android.util.Log
import com.example.reminder.R
import java.text.SimpleDateFormat
import java.util.*

class ReminderService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var intervalMillis: Long = 60_000L
    private val channelId = "reminder_channel"
    private lateinit var prefs: SharedPreferences
    private var currentRingtone: Ringtone? = null
    private val dateFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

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
        val count = AlertState.count()
        val time = dateFormat.format(Date())
        notify1(buildNotification("$time — $count en attente"))

        if (count > 0) {
            Log.d("ReminderService", "🔔 RAPPEL ($count) : ${AlertState.labels()}")
            playSound()
        } else {
            Log.d("ReminderService", "✅ Silence (aucune notification en attente)")
            if (currentRingtone?.isPlaying == true) currentRingtone?.stop()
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
