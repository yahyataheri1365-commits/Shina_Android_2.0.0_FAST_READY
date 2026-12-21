package com.example.system

import android.Manifest
import android.content.Context
import android.content.Intent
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
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

sealed interface DeviceActionResult {
    data class Success(val messageFa: String) : DeviceActionResult
    data class NeedsPermission(val permission: String, val messageFa: String) : DeviceActionResult
    data class Failure(val messageFa: String) : DeviceActionResult
}

data class ContactCandidate(val displayName: String, val phoneNumber: String)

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
    }

    fun release() {
        stopBuiltInMusic()
        try {
            cameraManager.unregisterTorchCallback(torchCallback)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to unregister TorchCallback", e)
        }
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

    private fun dispatchPlayKey() {
        try {
            val downEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY)
            val upEvent = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY)
            audioManager.dispatchMediaKeyEvent(downEvent)
            audioManager.dispatchMediaKeyEvent(upEvent)
        } catch (e: Exception) {
            Log.w(TAG, "Could not dispatch media play key", e)
        }
    }

    private fun playMusicFallback(): DeviceActionResult {
        if (_isBuiltInMusicPlaying.value) {
            return DeviceActionResult.Success("آهنگ ملایم رانندگی در حال پخش است.")
        }
        startBuiltInAmbientMusic()
        return DeviceActionResult.Success("پخش موزیک ملایم و آرامش‌بخش رانندگی آغاز شد.")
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
                "همسر", "همسرم", "خانمم", "شوهرم", "زنم", "مردم" -> addAll(
                    listOf("همسر", "همسرم", "خانمم", "شوهرم", "زنم", "مردم", "wife", "husband", "spouse")
                )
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

    /** Opens the system dialer only after the user confirms the selected contact. */
    fun openDialerConfirmed(phoneNumber: String): DeviceActionResult {
        return try {
            val dialIntent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phoneNumber, null)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(dialIntent)
            DeviceActionResult.Success("شماره‌گیر باز شد؛ برای شروع تماس، دکمهٔ تماس گوشی را بزنید.")
        } catch (e: Exception) {
            Log.e(TAG, "Error launching confirmed dialer", e)
            DeviceActionResult.Failure("امکان باز کردن شماره‌گیر گوشی وجود ندارد.")
        }
    }

    /** Places a call only after the user explicitly requested calling a resolved contact. */
    fun placeCall(phoneNumber: String): DeviceActionResult {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            return DeviceActionResult.NeedsPermission(
                Manifest.permission.CALL_PHONE,
                "برای برقراری تماس مستقیم، مجوز تماس تلفنی لازم است."
            )
        }
        return try {
            val callIntent = Intent(Intent.ACTION_CALL, Uri.fromParts("tel", phoneNumber, null)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(callIntent)
            DeviceActionResult.Success("در حال تماس با مخاطب هستم.")
        } catch (e: SecurityException) {
            Log.e(TAG, "Direct call permission was rejected", e)
            DeviceActionResult.Failure("مجوز تماس مستقیم در دسترس نیست؛ شماره‌گیر را باز کنید و تماس را دستی آغاز کنید.")
        } catch (e: Exception) {
            Log.e(TAG, "Direct call failed", e)
            DeviceActionResult.Failure("برقراری تماس در حال حاضر ممکن نیست.")
        }
    }

    /** Opens the user's messaging app with the approved text prefilled; it never sends silently. */
    fun openSmsComposerConfirmed(phoneNumber: String, message: String): DeviceActionResult {
        val cleanMessage = message.trim()
        if (cleanMessage.isBlank()) return DeviceActionResult.Failure("متن پیام خالی است.")
        return try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", phoneNumber, null)).apply {
                putExtra("sms_body", cleanMessage)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            DeviceActionResult.Success("برنامهٔ پیامک با گیرنده و متن آماده باز شد؛ ارسال نهایی با دکمهٔ گوشی انجام می‌شود.")
        } catch (e: Exception) {
            Log.e(TAG, "Error launching SMS composer", e)
            DeviceActionResult.Failure("برنامهٔ پیامک گوشی در دسترس نیست.")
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
