package com.example.system

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telephony.Telephony
import android.telephony.Telephony

/**
 * Caches only SMS-app notification previews in memory.
 * Nothing is spoken automatically and message content is never sent to Shina Next.
 */
class ShinaSmsNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if ((sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val allowedPackages = SMS_PACKAGES + listOfNotNull(Telephony.Sms.getDefaultSmsPackage(this))
        if (sbn.packageName !in allowedPackages) return

        val extras = sbn.notification.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val body = sequenceOf(
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        ).filterNotNull().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()

        if (sender.isBlank() || body.isBlank()) return
        SmsNotificationStore.remember(
            key = sbn.key,
            sender = sender.take(100),
            body = body.take(2000),
            postedAt = sbn.postTime
        )
    }

    companion object {
        private val SMS_PACKAGES = setOf(
            "com.google.android.apps.messaging",
            "com.android.messaging",
            "com.android.mms",
            "com.samsung.android.messaging",
            "com.miui.mms",
            "com.coloros.mms",
            "com.oppo.messaging",
            "com.vivo.messaging",
            "com.oneplus.mms",
            "com.huawei.messaging"
        )
    }
}

/** Volatile, bounded, in-memory cache. Messages are consumed only on an explicit voice request. */
object SmsNotificationStore {
    data class Message(val sender: String, val body: String, val postedAt: Long)

    private const val MAX_MESSAGES = 10
    private val lock = Any()
    private val messages = LinkedHashMap<String, Message>()

    fun remember(key: String, sender: String, body: String, postedAt: Long) {
        synchronized(lock) {
            messages.remove(key)
            messages[key] = Message(sender, body, postedAt)
            while (messages.size > MAX_MESSAGES) {
                messages.remove(messages.keys.first())
            }
        }
    }

    fun consumeRecent(): List<Message> = synchronized(lock) {
        val result = messages.values.sortedBy { it.postedAt }
        messages.clear()
        result
    }
}
