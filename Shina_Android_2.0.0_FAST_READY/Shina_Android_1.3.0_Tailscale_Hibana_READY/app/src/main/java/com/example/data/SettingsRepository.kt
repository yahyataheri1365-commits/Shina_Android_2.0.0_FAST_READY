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
}
