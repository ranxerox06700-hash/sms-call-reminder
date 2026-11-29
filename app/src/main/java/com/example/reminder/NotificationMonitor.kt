package com.example.reminder

import android.app.Notification
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import android.util.Log

class NotificationMonitor : NotificationListenerService() {

    private val smsPackages = mutableSetOf(
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms",
        "com.android.messaging",
        "com.whatsapp",
        "org.telegram.messenger",
        "org.thoughtcrime.securesms",
        "com.facebook.orca",
        "com.instagram.android",
        "com.viber.voip",
        "com.snapchat.android"
    )

    private val callPackages = mutableSetOf(
        "com.google.android.dialer",
        "com.android.dialer",
        "com.samsung.android.dialer",
        "com.android.server.telecom",
        "com.samsung.android.incallui",
        "com.android.incallui"
    )

    private fun watched(): Set<String> {
        val set = HashSet<String>()
        set.addAll(smsPackages)
        set.addAll(callPackages)
        try { Telephony.Sms.getDefaultSmsPackage(this)?.let { set.add(it) } } catch (e: Exception) {}
        try {
            val tm = getSystemService(TelecomManager::class.java)
            tm?.defaultDialerPackage?.let { set.add(it) }
        } catch (e: Exception) {}
        return set
    }

    private fun categorize(packageName: String): String {
        return when {
            smsPackages.contains(packageName) -> AlertState.CATEGORY_SMS
            callPackages.contains(packageName) -> AlertState.CATEGORY_CALL
            else -> {
                try {
                    val defaultSms = Telephony.Sms.getDefaultSmsPackage(this)
                    if (packageName == defaultSms) return AlertState.CATEGORY_SMS
                } catch (e: Exception) {}
                try {
                    val tm = getSystemService(TelecomManager::class.java)
                    if (packageName == tm?.defaultDialerPackage) return AlertState.CATEGORY_CALL
                } catch (e: Exception) {}
                AlertState.CATEGORY_OTHER
            }
        }
    }

    override fun onListenerConnected() {
        AlertState.clear()
        try {
            activeNotifications?.forEach { handle(it) }
        } catch (e: Exception) {
            Log.e("NotifMonitor", "Erreur connexion", e)
        }
        Log.d("NotifMonitor", "✅ Connecté. SMS: ${AlertState.countByCategory(AlertState.CATEGORY_SMS)} | Appels: ${AlertState.countByCategory(AlertState.CATEGORY_CALL)}")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        handle(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val key = sbn.packageName + "|" + sbn.key
        AlertState.remove(key)
        Log.d("NotifMonitor", "🗑️ Notification retirée -> restant ${AlertState.count()}")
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
            val category = categorize(sbn.packageName)

            val key = sbn.packageName + "|" + sbn.key
            AlertState.add(key, title, category)
            Log.d("NotifMonitor", "📩 [$category] $title | $text -> total ${AlertState.count()}")
        } catch (e: Exception) {
            Log.e("NotifMonitor", "Erreur handle", e)
        }
    }
}
