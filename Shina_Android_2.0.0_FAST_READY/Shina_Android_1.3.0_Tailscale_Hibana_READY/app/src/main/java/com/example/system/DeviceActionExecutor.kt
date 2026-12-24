package com.example.system

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin
import java.util.concurrent.ConcurrentHashMap

sealed interface DeviceActionResult {
    data class Success(val messageFa: String) : DeviceActionResult
    data class NeedsPermission(val permission: String, val messageFa: String) : DeviceActionResult
    data class Failure(val messageFa: String) : DeviceActionResult
}

data class ContactCandidate(val displayName: String, val phoneNumber: String)

data class SmsSendStatus(
    val operationId: String,
    val succeeded: Boolean,
    val messageFa: String
)

sealed interface ContactLookupResult {
    data class Found(val displayName: String, val phoneNumber: String) : ContactLookupResult
    data class Ambiguous(val candidates: List<ContactCandidate>) : ContactLookupResult
    data class NeedsPermission(val permission: String, val messageFa: String) : ContactLookupResult
    data class Failure(val messageFa: String) : ContactLookupResult
}

class DeviceActionExecutor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private data class SmsPartsTracker(
        val totalParts: Int,
        var completedParts: Int = 0,
        var failedParts: Int = 0,
        var lastErrorFa: String = ""
    )

    private val smsSentAction = "${context.packageName}.SHINA_SMS_SENT"
    private val smsPartsTrackers = ConcurrentHashMap<String, SmsPartsTracker>()
    private val _smsSendStatuses = MutableSharedFlow<SmsSendStatus>(extraBufferCapacity = 16)
    val smsSendStatuses = _smsSendStatuses.asSharedFlow()

    private val smsSentReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context?, intent: Intent?) {
            if (intent?.action != smsSentAction) return
            val operationId = intent.getStringExtra(EXTRA_SMS_OPERATION_ID) ?: return
            val tracker = smsPartsTrackers[operationId] ?: return
            val success = resultCode == Activity.RESULT_OK
            val completed = synchronized(tracker) {
                tracker.completedParts += 1
                if (!success) {
                    tracker.failedParts += 1
                    tracker.lastErrorFa = when (resultCode) {
                        SmsManager.RESULT_ERROR_NO_SERVICE -> "سرویس شبکه در دسترس نبود."
                        SmsManager.RESULT_ERROR_RADIO_OFF -> "رادیوی تلفن یا سیم‌کارت خاموش بود."
                        SmsManager.RESULT_ERROR_NULL_PDU -> "ساختار پیامک توسط سیستم معتبر شناخته نشد."
                        else -> "اپراتور یا سیستم تلفن ارسال پیامک را نپذیرفت."
                    }
                }
                tracker.completedParts >= tracker.totalParts
            }
            if (completed) {
                smsPartsTrackers.remove(operationId, tracker)
                val sent = tracker.failedParts == 0
                _smsSendStatuses.tryEmit(
                    SmsSendStatus(
                        operationId = operationId,
                        succeeded = sent,
                        messageFa = if (sent) {
                            "درخواست ارسال همهٔ بخش‌های پیامک توسط سیستم تلفن پذیرفته شد."
                        } else {
                            tracker.lastErrorFa.ifBlank { "ارسال پیامک ناموفق بود." }
                        }
                    )
                )
            }
        }
    }


    /** Adjusts the media stream only; ring and call volume are deliberately untouched. */
    fun adjustMusicVolume(increase: Boolean): DeviceActionResult {
        return try {
            val direction = if (increase) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
            DeviceActionResult.Success(
                if (increase) "صدای موسیقی را بیشتر کردم." else "صدای موسیقی را کمتر کردم."
            )
        } catch (error: Exception) {
            Log.w(TAG, "Could not adjust music stream volume", error)
            DeviceActionResult.Failure("تغییر صدای موسیقی در این دستگاه امکان‌پذیر نشد.")
        }
    }

    private val _isTorchOn = MutableStateFlow(false)
    val isTorchOn: StateFlow<Boolean> = _isTorchOn.asStateFlow()

    private val _isBuiltInMusicPlaying = MutableStateFlow(false)
    val isBuiltInMusicPlaying: StateFlow<Boolean> = _isBuiltInMusicPlaying.asStateFlow()

    private var musicJob: Job? = null
    private var torchCameraId: String? = findTorchCameraId()

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchCameraId) {
                _isTorchOn.value = enabled
            }
        }
    }

    init {
        try {
            cameraManager.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            Log.w(TAG, "Unable to register TorchCallback", e)
        }
        try {
            ContextCompat.registerReceiver(
                context.applicationContext,
                smsSentReceiver,
                IntentFilter(smsSentAction),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unable to register SMS result receiver", e)
        }
    }

    fun release() {
        stopBuiltInMusic()
        try {
            cameraManager.unregisterTorchCallback(torchCallback)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to unregister TorchCallback", e)
        }
        try {
            context.applicationContext.unregisterReceiver(smsSentReceiver)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to unregister SMS result receiver", e)
        }
        smsPartsTrackers.clear()
    }

    private fun findTorchCameraId(): String? {
        return try {
            cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facingBack = chars.get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_BACK
                hasFlash && facingBack
            } ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error finding flash camera", e)
            null
        }
    }

    fun setFlashlight(enable: Boolean): DeviceActionResult {
        val camId = torchCameraId ?: findTorchCameraId().also { torchCameraId = it }
            ?: return DeviceActionResult.Failure("این دستگاه چراغ قوه پشتیبانی نمی‌کند.")

        return try {
            cameraManager.setTorchMode(camId, enable)
            _isTorchOn.value = enable
            if (enable) {
                DeviceActionResult.Success("چراغ قوه گوشی روشن شد.")
            } else {
                DeviceActionResult.Success("چراغ قوه گوشی خاموش شد.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to toggle torch", e)
            DeviceActionResult.Failure("امکان تغییر وضعیت چراغ قوه در حال حاضر وجود ندارد.")
        }
    }

    fun playMusic(query: String? = null): DeviceActionResult {
        // 1. If a specific external music player (Spotify, YouTube Music, system music) is available, try launching it
        val pm = context.packageManager
        if (!query.isNullOrBlank()) {
            val searchIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                putExtra("query", query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (searchIntent.resolveActivity(pm) != null) {
                return try {
                    context.startActivity(searchIntent)
                    DeviceActionResult.Success("در حال پخش موزیک «$query»...")
                } catch (e: Exception) {
                    Log.w(TAG, "Search music launch failed, trying fallback", e)
                    playMusicFallback()
                }
            }
        }

        // 2. Try dispatching system media PLAY key if audio session already active
        if (audioManager.isMusicActive) {
            return DeviceActionResult.Success("موزیک در حال پخش است.")
        }

        // 3. Try launching installed music apps
        val musicPackages = listOf(
            "com.spotify.music",
            "com.google.android.apps.youtube.music"
        )
        for (pkg in musicPackages) {
            val launchIntent = pm.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                dispatchPlayKey()
                return DeviceActionResult.Success("پخش‌کننده موزیک باز شد.")
            }
        }

        val categoryMusicIntent = Intent.makeMainSelectorActivity(
            Intent.ACTION_MAIN,
            Intent.CATEGORY_APP_MUSIC
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (categoryMusicIntent.resolveActivity(pm) != null) {
            return try {
                context.startActivity(categoryMusicIntent)
                dispatchPlayKey()
                DeviceActionResult.Success("پخش‌کننده موزیک باز شد و پخش آغاز می‌شود.")
            } catch (e: Exception) {
                Log.w(TAG, "CATEGORY_APP_MUSIC failed", e)
                playMusicFallback()
            }
        }

        return playMusicFallback()
    }

    private fun dispatchMediaKey(keyCode: Int): Boolean {
        return try {
            val downEvent = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
            val upEvent = KeyEvent(KeyEvent.ACTION_UP, keyCode)
            // AudioManager dispatchMediaKeyEvent returns Unit on Android; successful
            // dispatch without an exception is the strongest signal available here.
            audioManager.dispatchMediaKeyEvent(downEvent)
            audioManager.dispatchMediaKeyEvent(upEvent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not dispatch media key $keyCode", e)
            false
        }
    }

    private fun dispatchPlayKey() {
        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
    }

    /** Sends a next-track command to the active Android media session. */
    fun skipToNextTrack(): DeviceActionResult {
        return if (dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)) {
            DeviceActionResult.Success("فرمان رفتن به آهنگ بعدی به پخش‌کنندهٔ موسیقی ارسال شد.")
        } else {
            DeviceActionResult.Failure("پخش‌کنندهٔ فعالی برای رفتن به آهنگ بعدی پیدا نشد.")
        }
    }

    /** Sends a previous-track command to the active Android media session. */
    fun skipToPreviousTrack(): DeviceActionResult {
        return if (dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)) {
            DeviceActionResult.Success("فرمان رفتن به آهنگ قبلی به پخش‌کنندهٔ موسیقی ارسال شد.")
        } else {
            DeviceActionResult.Failure("پخش‌کنندهٔ فعالی برای رفتن به آهنگ قبلی پیدا نشد.")
        }
    }

    private fun playMusicFallback(): DeviceActionResult {
        // Never report synthetic ambient tones as if a requested song were playing.
        return DeviceActionResult.Failure(
            "پخش‌کنندهٔ موسیقی سازگار پیدا نشد. برای پخش آهنگ واقعی، یک برنامهٔ موسیقی روی گوشی نصب و فعال کنید."
        )
    }

    private fun startBuiltInAmbientMusic() {
        musicJob?.cancel()
        _isBuiltInMusicPlaying.value = true
        musicJob = scope.launch {
            val sampleRate = 22050
            val bufferSize = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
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
                // Calm pentatonic chord progression (Hz) for pleasant driving ambience
                val chords = listOf(
                    doubleArrayOf(220.0, 261.63, 329.63), // Am
                    doubleArrayOf(174.61, 220.0, 261.63), // F
                    doubleArrayOf(196.0, 246.94, 293.66), // G
                    doubleArrayOf(164.81, 196.0, 246.94)  // Em
                )
                val samplesPerChord = sampleRate * 2 // 2 seconds per chord
                val chunk = ShortArray(1024)
                var sampleIndex = 0L

                while (isActive && _isBuiltInMusicPlaying.value) {
                    val chordIdx = ((sampleIndex / samplesPerChord) % chords.size).toInt()
                    val posInChord = (sampleIndex % samplesPerChord).toDouble() / samplesPerChord
                    val envelope = sin(PI * posInChord).coerceIn(0.0, 1.0)
                    val notes = chords[chordIdx]

                    for (i in chunk.indices) {
                        val t = (sampleIndex + i).toDouble() / sampleRate
                        val wave = (sin(2 * PI * notes[0] * t) * 0.45 +
                            sin(2 * PI * notes[1] * t) * 0.30 +
                            sin(2 * PI * notes[2] * t) * 0.25)
                        val value = (wave * envelope * 5500.0).toInt().coerceIn(-32767, 32767)
                        chunk[i] = value.toShort()
                    }
                    sampleIndex += chunk.size
                    track.write(chunk, 0, chunk.size)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Built-in music playback error", e)
            } finally {
                try {
                    track.stop()
                    track.release()
                } catch (_: Exception) {
                }
                _isBuiltInMusicPlaying.value = false
            }
        }
    }

    fun stopBuiltInMusic(): DeviceActionResult {
        musicJob?.cancel()
        musicJob = null
        _isBuiltInMusicPlaying.value = false
        try {
            val pauseEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE)
            val pauseUp = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE)
            audioManager.dispatchMediaKeyEvent(pauseEvent)
            audioManager.dispatchMediaKeyEvent(pauseUp)
        } catch (_: Exception) {
        }
        return DeviceActionResult.Success("پخش موزیک متوقف شد.")
    }

    /** Look up a contact without starting a call. Ambiguous matches are returned for explicit user choice. */
    fun lookupContact(contactQuery: String): ContactLookupResult {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPermission) {
            return ContactLookupResult.NeedsPermission(
                permission = Manifest.permission.READ_CONTACTS,
                messageFa = "برای پیدا کردن شمارهٔ «$contactQuery» لطفاً مجوز مخاطبین را بدهید."
            )
        }

        val normalizedQuery = normalizePersian(contactQuery).trim()
        if (normalizedQuery.isBlank()) return ContactLookupResult.Failure("نام مخاطب مشخص نشده است.")

        val aliases = buildList {
            add(normalizedQuery)
            when (normalizedQuery) {
                "مامان", "مادر", "مادرم", "مامانم" -> addAll(listOf("مامان", "مادر", "mom", "mother"))
                "بابا", "پدر", "پدرم", "بابام" -> addAll(listOf("بابا", "پدر", "dad", "father"))
            }
        }.distinct()

        data class ScoredContact(val candidate: ContactCandidate, val score: Int)
        val bestByNumber = linkedMapOf<String, ScoredContact>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (nameIdx < 0 || numIdx < 0) return ContactLookupResult.Failure("ساختار دفترچه تلفن قابل خواندن نیست.")
                while (cursor.moveToNext()) {
                    val rawName = cursor.getString(nameIdx).orEmpty().trim()
                    val rawNumber = cursor.getString(numIdx).orEmpty().trim()
                    if (rawName.isBlank() || rawNumber.isBlank()) continue
                    val normName = normalizePersian(rawName)
                    val score = aliases.maxOf { alias ->
                        when {
                            normName.equals(alias, ignoreCase = true) -> 100
                            normName.startsWith(alias, ignoreCase = true) -> 80
                            normName.contains(alias, ignoreCase = true) -> 60
                            alias.contains(normName, ignoreCase = true) && normName.length >= 2 -> 40
                            else -> 0
                        }
                    }
                    if (score <= 0) continue
                    val numberKey = rawNumber.filter { it.isDigit() || it == '+' }
                    val candidate = ContactCandidate(rawName, rawNumber)
                    val existing = bestByNumber[numberKey]
                    if (existing == null || score > existing.score) {
                        bestByNumber[numberKey] = ScoredContact(candidate, score)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error querying contacts", e)
            return ContactLookupResult.Failure("خطا در خواندن دفترچه تلفن.")
        }

        if (bestByNumber.isEmpty()) {
            return ContactLookupResult.Failure("مخاطبی با نام «$contactQuery» در دفترچه تلفن پیدا نشد.")
        }
        val maxScore = bestByNumber.values.maxOf { it.score }
        val bestCandidates = bestByNumber.values
            .filter { it.score == maxScore }
            .map { it.candidate }
            .sortedBy { normalizePersian(it.displayName) }
            .take(5)
        return if (bestCandidates.size == 1) {
            val match = bestCandidates.first()
            ContactLookupResult.Found(match.displayName, match.phoneNumber)
        } else {
            ContactLookupResult.Ambiguous(bestCandidates)
        }
    }

    private fun normalizePhoneNumber(phoneNumber: String): String {
        val normalized = normalizePersian(phoneNumber)
        return buildString {
            normalized.forEach { digit ->
                when (digit) {
                    in '۰'..'۹' -> append(('0'.code + digit.code - '۰'.code).toChar())
                    in '٠'..'٩' -> append(('0'.code + digit.code - '٠'.code).toChar())
                    else -> if (digit.isDigit() || digit == '+') append(digit)
                }
            }
        }
    }

    /** Places a direct voice call only after an explicit call command and a unique contact match. */
    fun callNumber(phoneNumber: String): DeviceActionResult {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            return DeviceActionResult.NeedsPermission(
                Manifest.permission.CALL_PHONE,
                "برای برقراری تماس مستقیم، مجوز تماس تلفنی لازم است."
            )
        }
        val cleanNumber = normalizePhoneNumber(phoneNumber)
        if (cleanNumber.count { it.isDigit() } !in 4..20) {
            return DeviceActionResult.Failure("شمارهٔ مخاطب معتبر نیست؛ تماس برقرار نشد.")
        }
        return try {
            val callIntent = Intent(Intent.ACTION_CALL, Uri.fromParts("tel", cleanNumber, null)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(callIntent)
            DeviceActionResult.Success("درخواست تماس مستقیم به سیستم تلفن داده شد.")
        } catch (security: SecurityException) {
            Log.e(TAG, "Direct call permission was rejected", security)
            DeviceActionResult.NeedsPermission(
                Manifest.permission.CALL_PHONE,
                "مجوز برقراری تماس فعال نیست؛ تماس انجام نشد."
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error placing direct call", e)
            DeviceActionResult.Failure("سیستم تلفن نتوانست تماس را برقرار کند.")
        }
    }

    /**
     * Sends one user-requested SMS through the selected/default SIM. Completion is reported
     * only after Android's SmsManager sent-result callback confirms every message segment.
     */
    @Suppress("DEPRECATION")
    fun sendSms(phoneNumber: String, message: String, operationId: String): DeviceActionResult {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            return DeviceActionResult.NeedsPermission(
                Manifest.permission.SEND_SMS,
                "برای ارسال مستقیم پیامک، مجوز پیامک لازم است."
            )
        }

        val cleanMessage = message.trim()
        if (cleanMessage.isBlank()) return DeviceActionResult.Failure("متن پیام خالی است؛ پیامکی ارسال نشد.")

        val cleanNumber = normalizePhoneNumber(phoneNumber)
        if (cleanNumber.count { it.isDigit() } !in 4..20) {
            return DeviceActionResult.Failure("شمارهٔ مخاطب معتبر نیست؛ پیامکی ارسال نشد.")
        }

        return try {
            val manager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java) ?: SmsManager.getDefault()
            } else {
                SmsManager.getDefault()
            }
            val parts = manager.divideMessage(cleanMessage)
            if (parts.isEmpty()) return DeviceActionResult.Failure("متن پیام قابل تبدیل به پیامک نیست.")
            if (parts.size > MAX_SMS_PARTS) {
                return DeviceActionResult.Failure("پیام بیش از حد طولانی است؛ لطفاً آن را به حداکثر $MAX_SMS_PARTS بخش پیامکی کوتاه کنید.")
            }

            val tracker = SmsPartsTracker(totalParts = parts.size)
            smsPartsTrackers[operationId] = tracker
            val sentIntents = ArrayList<PendingIntent>(parts.size)
            parts.indices.forEach { index ->
                val callbackIntent = Intent(smsSentAction)
                    .setPackage(context.packageName)
                    .setData(Uri.parse("shina-sms://sent/$operationId/$index"))
                    .putExtra(EXTRA_SMS_OPERATION_ID, operationId)
                val requestCode = operationId.hashCode() * 31 + index
                sentIntents.add(
                    PendingIntent.getBroadcast(
                        context,
                        requestCode,
                        callbackIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
            }

            if (parts.size == 1) {
                manager.sendTextMessage(cleanNumber, null, parts[0], sentIntents[0], null)
            } else {
                manager.sendMultipartTextMessage(cleanNumber, null, parts, sentIntents, null)
            }
            DeviceActionResult.Success("درخواست ارسال پیامک ثبت شد؛ نتیجهٔ واقعی ارسال بررسی می‌شود.")
        } catch (security: SecurityException) {
            smsPartsTrackers.remove(operationId)
            Log.e(TAG, "Direct SMS permission was rejected", security)
            DeviceActionResult.NeedsPermission(
                Manifest.permission.SEND_SMS,
                "مجوز ارسال پیامک فعال نیست؛ پیامکی ارسال نشد."
            )
        } catch (e: Exception) {
            smsPartsTrackers.remove(operationId)
            Log.e(TAG, "Direct SMS dispatch failed", e)
            DeviceActionResult.Failure("سیستم پیامک نتوانست درخواست ارسال را ثبت کند. سیم‌کارت پیش‌فرض پیامک و وضعیت شبکه را بررسی کنید.")
        }
    }

    /**
     * Opens a navigation app with a destination search. The map application obtains and
     * handles the device's current location itself; Shina does not read or store location here.
     */
    fun openNavigation(destination: String): DeviceActionResult {
        val cleanDestination = destination.trim()
        if (cleanDestination.isBlank()) {
            return DeviceActionResult.Failure("مقصد مسیریابی مشخص نیست.")
        }
        return try {
            val encodedDestination = Uri.encode(cleanDestination)
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("geo:0,0?q=$encodedDestination")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            DeviceActionResult.Success(
                "مقصد «$cleanDestination» در برنامه نقشه باز شد. برای محاسبه مسیر، موقعیت مکانی را در نقشه فعال کنید."
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unable to open navigation destination", e)
            DeviceActionResult.Failure("برنامه نقشه سازگار پیدا نشد یا امکان باز کردن مقصد وجود ندارد.")
        }
    }

    fun openApp(appName: String): DeviceActionResult {
        val norm = normalizePersian(appName).lowercase()
        val pm = context.packageManager

        // System utility intents
        when {
            "تنظیم" in norm || "settings" in norm -> {
                val intent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return DeviceActionResult.Success("تنظیمات گوشی باز شد.")
            }
            "دوربین" in norm || "camera" in norm -> {
                val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (intent.resolveActivity(pm) != null) {
                    context.startActivity(intent)
                    return DeviceActionResult.Success("دوربین باز شد.")
                }
            }
            "ساعت" in norm || "آلارم" in norm || "alarm" in norm -> {
                val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (intent.resolveActivity(pm) != null) {
                    context.startActivity(intent)
                    return DeviceActionResult.Success("برنامه ساعت باز شد.")
                }
            }
            "تلفن" in norm || "شماره" in norm || "dial" in norm -> {
                val intent = Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return DeviceActionResult.Success("شماره‌گیر باز شد.")
            }
        }

        val candidates: List<Pair<String, List<String>>> = listOf(
            "تلگرام" to listOf(
                "org.telegram.messenger",
                "org.telegram.messenger.web",
                "org.thunderdog.challegram",
                "org.telegram.plus"
            ),
            "telegram" to listOf(
                "org.telegram.messenger",
                "org.telegram.messenger.web",
                "org.thunderdog.challegram"
            ),
            "اینستاگرام" to listOf("com.instagram.android", "com.instagram.lite"),
            "اینستا" to listOf("com.instagram.android", "com.instagram.lite"),
            "instagram" to listOf("com.instagram.android", "com.instagram.lite"),
            "واتساپ" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "ایتا" to listOf("ir.eitaa.messenger"),
            "بله" to listOf("ir.nasim"),
            "روبیکا" to listOf("ir.resaneh1.iptv"),
            "سروش" to listOf("mobi.mmdt.ott"),
            "نشان" to listOf("org.rajman.neshan.traffic.navigator"),
            "بلد" to listOf("ir.mci.balad"),
            "اسنپ" to listOf("cab.snapp.passenger"),
            "تپسی" to listOf("ir.tapsi.passenger"),
            "نقشه" to listOf("com.google.android.apps.maps", "org.rajman.neshan.traffic.navigator"),
            "مپ" to listOf("com.google.android.apps.maps"),
            "maps" to listOf("com.google.android.apps.maps"),
            "اسپاتیفای" to listOf("com.spotify.music"),
            "spotify" to listOf("com.spotify.music"),
            "یوتیوب" to listOf("com.google.android.youtube", "com.google.android.apps.youtube.music"),
            "youtube" to listOf("com.google.android.youtube"),
            "کروم" to listOf("com.android.chrome"),
            "chrome" to listOf("com.android.chrome")
        )

        val matchedPackages = candidates
            .firstOrNull { (key, _) -> key in norm || norm in key }
            ?.second
            .orEmpty()

        for (pkg in matchedPackages) {
            val launchIntent = pm.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                return DeviceActionResult.Success("برنامه $appName باز شد.")
            }
        }

        return if (matchedPackages.isNotEmpty()) {
            DeviceActionResult.Failure("برنامه «$appName» روی این گوشی نصب نیست.")
        } else {
            DeviceActionResult.Failure("برنامه «$appName» شناسایی نشد یا روی گوشی نصب نیست.")
        }
    }

    companion object {
        private const val TAG = "DeviceActionExecutor"
        private const val EXTRA_SMS_OPERATION_ID = "com.example.extra.SMS_OPERATION_ID"
        // Bound multipart sends to avoid accidental oversized messages.
        private const val MAX_SMS_PARTS = 10

        fun normalizePersian(text: String): String {
            return text
                .replace('\u064A', '\u06CC') // Arabic Yeh -> Persian Yeh
                .replace('\u0643', '\u06A9') // Arabic Kaf -> Persian Kaf
                .replace('\u0629', '\u0647') // Teh Marbuta -> Heh
                .replace('\u0622', '\u0627') // Alef Madda -> Alef
                .replace('\u0623', '\u0627') // Alef Hamza Above -> Alef
                .replace('\u0625', '\u0627') // Alef Hamza Below -> Alef
                .replace("\u200C", " ")      // ZWNJ -> space
                .replace(Regex("\\s+"), " ")
                .trim()
        }
    }
}
