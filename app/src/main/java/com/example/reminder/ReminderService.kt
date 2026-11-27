package com.example.reminder
import android.app.*
import android.content.ContentResolver
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.CallLog
import android.provider.Telephony

class ReminderService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var intervalMillis: Long = 15 * 60 * 1000L
    private val channelId = "reminder_channel"

    private val checkRunnable = object : Runnable {
        override fun run() {
            if (hasUnreadSms() || hasRecentMissedCall()) playAlertSound()
            handler.postDelayed(this, intervalMillis)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Rappels", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val builder = Notification.Builder(this, channelId).setContentTitle("Rappel Actif").setContentText("Vérification en cours...").setSmallIcon(android.R.drawable.ic_dialog_info)
        startForeground(1, builder.build())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getIntExtra("INTERVAL_MINUTES", 15)?.let { intervalMillis = it * 60 * 1000L }
        handler.post(checkRunnable)
        return START_STICKY
    }

    override fun onDestroy() { super.onDestroy(); handler.removeCallbacks(checkRunnable) }

    private fun hasUnreadSms(): Boolean {
        val cursor = contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms._ID), "${Telephony.Sms.READ} = 0", null, null)
        val count = cursor?.count ?: 0
        cursor?.close()
        return count > 0
    }

    private fun hasRecentMissedCall(): Boolean {
        val cursor = contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.TYPE), "${CallLog.Calls.TYPE} = ${CallLog.Calls.MISSED_TYPE}", null, "${CallLog.Calls.DATE} DESC LIMIT 1")
        val found = cursor != null && cursor.moveToFirst()
        cursor?.close()
        return found
    }

    private fun playAlertSound() {
        val ringtone = RingtoneManager.getRingtone(applicationContext, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
        ringtone?.play()
    }
}
