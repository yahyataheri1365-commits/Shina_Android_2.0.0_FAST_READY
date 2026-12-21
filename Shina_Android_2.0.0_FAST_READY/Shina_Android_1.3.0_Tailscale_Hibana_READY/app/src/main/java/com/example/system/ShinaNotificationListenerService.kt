package com.example.system

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

/**
 * Handles message-style notifications only. The user must explicitly grant notification
 * access in Android settings. Message bodies stay on-device and are never sent to AI.
 */
class ShinaNotificationListenerService : NotificationListenerService() {
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingAnnouncement: String? = null
    private var lastFingerprint: String? = null

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(applicationContext) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                val language = tts?.setLanguage(Locale("fa", "IR"))
                tts?.setSpeechRate(0.94f)
                if (language == TextToSpeech.LANG_MISSING_DATA || language == TextToSpeech.LANG_NOT_SUPPORTED) {
                    ttsReady = false
                }
                pendingAnnouncement?.let { announce(it) }
                pendingAnnouncement = null
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName || sbn.isOngoing) return
        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return
        val isMessage = notification.category == Notification.CATEGORY_MESSAGE ||
            extras.containsKey(Notification.EXTRA_MESSAGES) ||
            extras.containsKey(Notification.EXTRA_CONVERSATION_TITLE)
        if (!isMessage) return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val body = extractMessageText(notification)
        if (body.isBlank()) return
        val fingerprint = "${sbn.packageName}|${title}|${body}"
        if (fingerprint == lastFingerprint) return
        lastFingerprint = fingerprint

        val appName = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        }.getOrDefault("یک برنامه")
        val sender = title.ifBlank { appName }
        IncomingMessageStore.save(applicationContext, sender, body)
        val prompt = "یک پیام جدید از $sender در $appName دارید. برای خواندن آن بگویید: شینا، پیام را بخوان."
        if (ttsReady) announce(prompt) else pendingAnnouncement = prompt
    }

    private fun extractMessageText(notification: Notification): String {
        val extras = notification.extras ?: return ""
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        if (bigText.isNotBlank()) return bigText
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (text.isNotBlank()) return text
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }
            .orEmpty()
        if (lines.isNotEmpty()) return lines.joinToString(". ")
        val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES).orEmpty()
        return messages.mapNotNull { item ->
            val bundle = item as? android.os.Bundle
            bundle?.getCharSequence("text")?.toString()?.takeIf(String::isNotBlank)
        }.joinToString(". ")
    }

    private fun announce(message: String) {
        if (!ttsReady) {
            pendingAnnouncement = message
            return
        }
        runCatching {
            tts?.speak(message, TextToSpeech.QUEUE_ADD, null, "shina-message-${System.currentTimeMillis()}")
        }.onFailure { Log.w(TAG, "Notification announcement failed", it) }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ShinaNotification"
    }
}
