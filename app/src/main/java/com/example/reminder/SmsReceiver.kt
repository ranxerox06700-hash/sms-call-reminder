package com.example.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            val prefs = context.getSharedPreferences("ReminderPrefs", Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            prefs.edit().putLong("last_received_sms", now).apply()
            Log.d("SmsReceiver", "📩 NOUVEAU SMS REÇU à $now")
        }
    }
}
