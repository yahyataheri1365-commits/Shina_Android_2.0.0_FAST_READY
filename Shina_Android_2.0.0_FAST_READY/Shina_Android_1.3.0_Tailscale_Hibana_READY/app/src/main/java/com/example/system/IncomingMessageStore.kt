package com.example.system

import android.content.Context

object IncomingMessageStore {
    private const val PREFS = "shina_incoming_messages"
    private const val KEY_SENDER = "latest_sender"
    private const val KEY_BODY = "latest_body"

    fun save(context: Context, sender: String, body: String) {
        if (body.isBlank()) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_SENDER, sender.take(120))
            .putString(KEY_BODY, body.take(4000))
            .apply()
    }

    fun takeLatest(context: Context): Pair<String, String>? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val sender = prefs.getString(KEY_SENDER, null)
        val body = prefs.getString(KEY_BODY, null)
        if (body.isNullOrBlank()) return null
        prefs.edit().remove(KEY_SENDER).remove(KEY_BODY).apply()
        return (sender ?: "مخاطب") to body
    }
}
