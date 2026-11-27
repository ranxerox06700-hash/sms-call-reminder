package com.example.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import android.util.Log

class CallReceiver : BroadcastReceiver() {
    private var lastState = TelephonyManager.CALL_STATE_IDLE

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
        
        Log.d("CallReceiver", "📞 État appel: $state, Numéro: $number, Dernier état: $lastState")
        
        // Détection d'un appel manqué : on était en train de sonner (RINGING) et maintenant c'est IDLE
        if (lastState == TelephonyManager.CALL_STATE_RINGING && 
            state == TelephonyManager.CALL_STATE_IDLE) {
            val prefs = context.getSharedPreferences("ReminderPrefs", Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            prefs.edit().putLong("last_missed_call", now).apply()
            Log.d("CallReceiver", "📵 APPEL MANQUÉ détecté à $now")
        }
        
        lastState = when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> TelephonyManager.CALL_STATE_RINGING
            TelephonyManager.EXTRA_STATE_OFFHOOK -> TelephonyManager.CALL_STATE_OFFHOOK
            else -> TelephonyManager.CALL_STATE_IDLE
        }
    }
}
