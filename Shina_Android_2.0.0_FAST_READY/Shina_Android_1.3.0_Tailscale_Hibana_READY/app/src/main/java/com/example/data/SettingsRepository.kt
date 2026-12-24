package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "shina_settings")

enum class VoiceGender { FEMALE, MALE }

data class ShinaSettings(
    val wakeWordEnabled: Boolean = false,
    val voiceReplyEnabled: Boolean = true,
    val alarmSoundEnabled: Boolean = true,
    val drowsinessThresholdSeconds: Float = 1.2f,
    val voiceGender: VoiceGender = VoiceGender.FEMALE
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        val VOICE_REPLY_ENABLED = booleanPreferencesKey("voice_reply_enabled")
        val ALARM_SOUND_ENABLED = booleanPreferencesKey("alarm_sound_enabled")
        val DROWSINESS_THRESHOLD_SEC = floatPreferencesKey("drowsiness_threshold_sec")
        val VOICE_GENDER = stringPreferencesKey("voice_gender")
        val CUSTOM_VOICE_COMMANDS = stringPreferencesKey("custom_voice_commands")
        val SELECTED_AI_PROVIDER = stringPreferencesKey("selected_ai_provider")
    }

    val settingsFlow: Flow<ShinaSettings> = context.dataStore.data.map { prefs ->
        ShinaSettings(
            wakeWordEnabled = prefs[Keys.WAKE_WORD_ENABLED] ?: false,
            voiceReplyEnabled = prefs[Keys.VOICE_REPLY_ENABLED] ?: true,
            alarmSoundEnabled = prefs[Keys.ALARM_SOUND_ENABLED] ?: true,
            drowsinessThresholdSeconds = (prefs[Keys.DROWSINESS_THRESHOLD_SEC] ?: 1.2f)
                .coerceIn(0.8f, 2.5f),
            voiceGender = if (prefs[Keys.VOICE_GENDER] == VoiceGender.MALE.name) VoiceGender.MALE else VoiceGender.FEMALE
        )
    }

    suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WAKE_WORD_ENABLED] = enabled }
    }

    suspend fun setVoiceReplyEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.VOICE_REPLY_ENABLED] = enabled }
    }

    suspend fun setAlarmSoundEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ALARM_SOUND_ENABLED] = enabled }
    }

    suspend fun setDrowsinessThreshold(seconds: Float) {
        context.dataStore.edit { it[Keys.DROWSINESS_THRESHOLD_SEC] = seconds.coerceIn(0.8f, 2.5f) }
    }

    suspend fun setVoiceGender(gender: VoiceGender) {
        context.dataStore.edit { it[Keys.VOICE_GENDER] = gender.name }
    }

    /**
     * User-defined trigger -> locally executable command mappings.
     * Only normalized text is stored; no audio recordings are retained.
     */
    val customVoiceCommandsFlow: Flow<Map<String, String>> = context.dataStore.data.map { prefs ->
        val json = runCatching {
            JSONObject(prefs[Keys.CUSTOM_VOICE_COMMANDS] ?: "{}")
        }.getOrElse { JSONObject() }
        buildMap {
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val command = json.optString(key).trim()
                if (key.isNotBlank() && command.isNotBlank()) put(key, command)
            }
        }
    }

    suspend fun saveCustomVoiceCommand(trigger: String, command: String) {
        context.dataStore.edit { prefs ->
            val json = runCatching {
                JSONObject(prefs[Keys.CUSTOM_VOICE_COMMANDS] ?: "{}")
            }.getOrElse { JSONObject() }
            json.put(trigger, command)
            prefs[Keys.CUSTOM_VOICE_COMMANDS] = json.toString()
        }
    }

    suspend fun clearCustomVoiceCommands() {
        context.dataStore.edit { prefs -> prefs.remove(Keys.CUSTOM_VOICE_COMMANDS) }
    }

    val selectedAiProviderIdFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.SELECTED_AI_PROVIDER] ?: "auto"
    }

    suspend fun saveSelectedAiProviderId(providerId: String) {
        val safeId = providerId.takeIf { it == "auto" || it.matches(Regex("[A-Za-z0-9_-]{3,64}")) } ?: "auto"
        context.dataStore.edit { prefs -> prefs[Keys.SELECTED_AI_PROVIDER] = safeId }
    }
}
