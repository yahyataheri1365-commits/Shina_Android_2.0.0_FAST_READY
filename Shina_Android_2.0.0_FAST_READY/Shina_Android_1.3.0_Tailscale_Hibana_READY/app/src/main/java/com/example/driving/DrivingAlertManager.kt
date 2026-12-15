package com.example.driving

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

class DrivingAlertManager(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var alarmJob: Job? = null
    private var isPlaying = false

    @Suppress("DEPRECATION")
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun startAlarm(playSound: Boolean) {
        if (isPlaying) return
        isPlaying = true

        triggerVibration()

        if (!playSound) return

        alarmJob = scope.launch {
            val sampleRate = 22050
            val bufferSize = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            try {
                track.play()
                val chunk = ShortArray(1024)
                var sampleIndex = 0L
                val pulseSamples = sampleRate / 4 // 250ms alternating urgent siren

                while (isActive && isPlaying) {
                    val phaseStep = ((sampleIndex / pulseSamples) % 4).toInt()
                    val freq = when (phaseStep) {
                        0 -> 960.0
                        1 -> 1320.0
                        2 -> 960.0
                        else -> 0.0 // brief gap for sharp attention-grabbing cadence
                    }
                    for (i in chunk.indices) {
                        val value = if (freq == 0.0) {
                            0
                        } else {
                            val t = (sampleIndex + i).toDouble() / sampleRate
                            (sin(2 * PI * freq * t) * 26000.0).toInt().coerceIn(-32767, 32767)
                        }
                        chunk[i] = value.toShort()
                    }
                    sampleIndex += chunk.size
                    track.write(chunk, 0, chunk.size)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error playing drowsiness alarm", e)
            } finally {
                try {
                    track.stop()
                    track.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun triggerVibration() {
        try {
            val pattern = longArrayOf(0, 450, 180, 450, 180, 700, 250)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, 0)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Vibration failed", e)
        }
    }

    fun stopAlarm() {
        isPlaying = false
        alarmJob?.cancel()
        alarmJob = null
        try {
            vibrator?.cancel()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to cancel vibration", e)
        }
    }

    companion object {
        private const val TAG = "DrivingAlertManager"
    }
}
