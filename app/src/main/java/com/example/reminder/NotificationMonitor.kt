package com.example.reminder

import android.app.Notification
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import android.util.Log

class NotificationMonitor : NotificationListenerService() {

    private val extraPackages = listOf(
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms",
        "com.android.messaging",
        "com.whatsapp",
        "org.telegram.messenger",
        "org.thoughtcrime.securesms",
        "com.facebook.orca",
        "com.google.android.dialer",
        "com.android.dialer",
        "com.samsung.android.dialer",
        "com.android.server.telecom",
        "com.samsung.android.incallui",
        "com.android.incallui"
    )

    private fun watched(): Set<String> {
        val set = HashSet<String>(extraPackages)
        try { Telephony.Sms.getDefaultSmsPackage(this)?.let { set.add(it) } } catch (e: Exception) {}
        try {
            val tm = getSystemService(TelecomManager::class.java)
            tm?.defaultDialerPackage?.let { set.add(it) }
        } catch (e: Exception) {}
        return set
    }

    override fun onListenerConnected() {
        AlertState.clear()
        try {
            activeNotifications?.forEach { handle(it) }
        } catch (e: Exception) {
            Log.e("NotifMonitor", "Erreur connexion", e)
        }
        Log.d("NotifMonitor", "✅ Connecté. Alertes en cours : ${AlertState.count()}")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        handle(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val key = sbn.packageName + "|" + sbn.key
        AlertState.remove(key)
        Log.d("NotifMonitor", "🗑️ Notification retirée (${sbn.packageName}) -> restant ${AlertState.count()}")
    }

    private fun handle(sbn: StatusBarNotification) {
        try {
            if (sbn.packageName == packageName) return
            if (!watched().contains(sbn.packageName)) return
            if (sbn.isOngoing) return
            if ((sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

            val extras = sbn.notification.extras
            val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: sbn.packageName
            val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""

            val key = sbn.packageName + "|" + sbn.key
            AlertState.add(key, title)
            Log.d("NotifMonitor", "📩 Alerte ajoutée : $title | $text -> total ${AlertState.count()}")
        } catch (e: Exception) {
            Log.e("NotifMonitor", "Erreur handle", e)
        }
    }
}
