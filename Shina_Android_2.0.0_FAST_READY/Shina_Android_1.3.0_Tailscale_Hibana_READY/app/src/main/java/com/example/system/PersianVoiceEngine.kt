package com.example.system

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.VoiceGender
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

enum class ListeningMode {
    IDLE,
    WAITING_FOR_WAKE_WORD,
    LISTENING_COMMAND
}

sealed interface VoiceEvent {
    data object WakeWordOnly : VoiceEvent
    data class CommandRecognized(val text: String, val triggeredByWakeWord: Boolean) : VoiceEvent
    data class Error(val messageFa: String) : VoiceEvent
}

class PersianVoiceEngine(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: Pair<String, Boolean>? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var recognitionSessionActive = false
    @Volatile private var learnedQuickPhrases: List<String> = emptyList()

    private val _listeningMode = MutableStateFlow(ListeningMode.IDLE)
    val listeningMode: StateFlow<ListeningMode> = _listeningMode.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _persianTtsAvailable = MutableStateFlow(false)
    val persianTtsAvailable: StateFlow<Boolean> = _persianTtsAvailable.asStateFlow()

    private val _isHandsFreeConversationActive = MutableStateFlow(false)
    val isHandsFreeConversationActive: StateFlow<Boolean> = _isHandsFreeConversationActive.asStateFlow()

    private val _events = MutableSharedFlow<VoiceEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<VoiceEvent> = _events.asSharedFlow()

    private var desiredContinuousWakeMode = false
    private var desiredHandsFreeConversation = false
    private var selectedVoiceGender = VoiceGender.FEMALE
    private var pendingResumeMode: ListeningMode? = null
    private var onTtsDoneAction: (() -> Unit)? = null

    init {
        initTts()
    }

    private fun initTts() {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val faIr = Locale("fa", "IR")
                val fa = Locale("fa")
                val resIr = tts?.setLanguage(faIr)
                val available = when {
                    resIr != null && resIr >= TextToSpeech.LANG_AVAILABLE -> true
                    else -> {
                        val resFa = tts?.setLanguage(fa)
                        resFa != null && resFa >= TextToSpeech.LANG_AVAILABLE
                    }
                }
                _persianTtsAvailable.value = available
                tts?.setSpeechRate(0.96f)
                ttsReady = true
                applySelectedVoice()
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                        mainHandler.post {
                            onTtsDoneAction?.invoke()
                            onTtsDoneAction = null
                            resumeAfterSpeakingIfNeeded()
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                        mainHandler.post {
                            onTtsDoneAction?.invoke()
                            onTtsDoneAction = null
                            resumeAfterSpeakingIfNeeded()
                        }
                    }
                })
                // TTS initialization is asynchronous. Do not drop the first greeting or reply.
                val queued = pendingSpeech
                pendingSpeech = null
                if (queued != null) {
                    mainHandler.post { speak(queued.first, thenListenForCommand = queued.second) }
                }
            } else {
                // Mark initialization complete so queued speech can fail gracefully instead of
                // remaining stuck forever. The user can still use typed chat and voice input.
                ttsReady = true
                Log.w(TAG, "TTS initialization failed with status $status")
                val queued = pendingSpeech
                pendingSpeech = null
                if (queued != null) {
                    _events.tryEmit(VoiceEvent.Error("موتور گفتار گوشی راه‌اندازی نشد؛ تنظیمات تبدیل متن به گفتار را بررسی کنید."))
                    mainHandler.postDelayed({ resumeAfterSpeakingIfNeeded() }, 350L)
                }
            }
        }
    }

    private fun resumeAfterSpeakingIfNeeded() {
        val next = pendingResumeMode
        pendingResumeMode = null
        if (next != null && hasAudioPermission()) {
            startRecognitionInternal(next)
        }
    }

    fun setVoiceGender(gender: VoiceGender) {
        selectedVoiceGender = gender
        mainHandler.post { applySelectedVoice() }
    }

    /** Updates short user-taught triggers so clear learned commands can fire from partial speech. */
    fun setLearnedQuickPhrases(phrases: List<String>) {
        learnedQuickPhrases = phrases
            .map { DeviceActionExecutor.normalizePersian(it).lowercase().trim() }
            .filter { it.length >= 2 }
            .distinct()
            .take(40)
    }


    fun isPersianTtsInitialized(): Boolean = ttsReady

    fun hasPersianTts(): Boolean = ttsReady && _persianTtsAvailable.value

    /** True only when the installed engine exposes a separate voice identifiable for this gender. */
    fun hasNativeVoiceForGender(gender: VoiceGender): Boolean {
        if (!ttsReady || !_persianTtsAvailable.value) return false
        val markers = if (gender == VoiceGender.FEMALE) {
            listOf("female", "woman", "girl", "fem", "zan")
        } else {
            listOf("male", "man", "boy", "masc", "mard")
        }
        return tts?.voices.orEmpty().any { voice ->
            voice.locale.language.equals("fa", ignoreCase = true) &&
                markers.any { marker -> voice.name.lowercase(Locale.ROOT).contains(marker) }
        }
    }

    /** Pause recognition while a server-generated MP3 voice is playing. */
    fun beginExternalSpeech(thenListenForCommand: Boolean = false) {
        val nextMode = when {
            thenListenForCommand || desiredHandsFreeConversation -> ListeningMode.LISTENING_COMMAND
            desiredContinuousWakeMode -> ListeningMode.WAITING_FOR_WAKE_WORD
            else -> null
        }
        pendingResumeMode = nextMode
        if (_listeningMode.value != ListeningMode.IDLE) {
            stopRecognitionInternal(keepDesiredWake = desiredContinuousWakeMode || desiredHandsFreeConversation)
        }
        _isSpeaking.value = true
    }

    fun finishExternalSpeech() {
        mainHandler.post {
            _isSpeaking.value = false
            resumeAfterSpeakingIfNeeded()
        }
    }

    /**
     * Select a real Persian TTS voice when the device exposes gender-labelled voices.
     * Otherwise use a clearly differentiated pitch preset on the available Persian voice.
     */
    private fun applySelectedVoice() {
        if (!ttsReady) return
        val engine = tts ?: return
        val persianVoices = engine.voices.orEmpty().filter { voice ->
            voice.locale.language.equals("fa", ignoreCase = true)
        }
        val genderVoice = persianVoices.firstOrNull { voice ->
            val voiceName = voice.name.lowercase(Locale.ROOT)
            when (selectedVoiceGender) {
                VoiceGender.FEMALE -> listOf("female", "woman", "girl", "fem", "zan").any { marker -> voiceName.contains(marker) }
                VoiceGender.MALE -> !voiceName.contains("female") &&
                    listOf("male", "man", "boy", "masc", "mard").any { marker -> voiceName.contains(marker) }
            }
        }

        if (genderVoice != null) {
            runCatching { engine.voice = genderVoice }
            engine.setPitch(1.0f)
        } else {
            // Android's TTS API does not expose a universal gender flag for every voice.
            // When only one Persian voice is installed, preserve its identity and offer
            // a softer/higher or deeper/lower speaking style as the fallback.
            engine.setLanguage(Locale("fa", "IR"))
            engine.setPitch(if (selectedVoiceGender == VoiceGender.FEMALE) 1.16f else 0.86f)
        }
        engine.setSpeechRate(0.96f)
    }

    fun speak(text: String, thenListenForCommand: Boolean = false) {
        if (text.isBlank()) return
        val nextMode = when {
            thenListenForCommand || desiredHandsFreeConversation -> ListeningMode.LISTENING_COMMAND
            desiredContinuousWakeMode -> ListeningMode.WAITING_FOR_WAKE_WORD
            else -> null
        }
        // Pause active mic while Shina speaks so she does not capture her own voice.
        if (_listeningMode.value != ListeningMode.IDLE) {
            pendingResumeMode = nextMode
            stopRecognitionInternal(
                keepDesiredWake = desiredContinuousWakeMode || desiredHandsFreeConversation
            )
        } else {
            pendingResumeMode = nextMode
        }

        if (!ttsReady) {
            pendingSpeech = text to thenListenForCommand
            return
        }

        if (tts != null && _persianTtsAvailable.value) {
            _isSpeaking.value = true
            val id = UUID.randomUUID().toString()
            val result = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
            if (result == TextToSpeech.ERROR || result == null) {
                _isSpeaking.value = false
                _events.tryEmit(VoiceEvent.Error("خواندن پاسخ با موتور گفتار گوشی ناموفق بود."))
                mainHandler.post { resumeAfterSpeakingIfNeeded() }
            }
        } else {
            // Do not pretend that a beep is a spoken reply when Persian TTS is unavailable.
            playWakeChime()
            _isSpeaking.value = false
            _events.tryEmit(VoiceEvent.Error("صدای فارسی روی گوشی در دسترس نیست؛ یک موتور گفتار فارسی نصب و فعال کنید."))
            mainHandler.postDelayed({ resumeAfterSpeakingIfNeeded() }, 650L)
        }
    }

    fun playWakeChime() {
        try {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75)
            tone.startTone(ToneGenerator.TONE_PROP_ACK, 180)
            mainHandler.postDelayed({ tone.release() }, 250L)
        } catch (e: Exception) {
            Log.w(TAG, "ToneGenerator failed", e)
        }
    }

    fun startWakeWordStandby() {
        desiredHandsFreeConversation = false
        _isHandsFreeConversationActive.value = false
        desiredContinuousWakeMode = true
        if (!hasAudioPermission()) return
        if (_isSpeaking.value) {
            pendingResumeMode = ListeningMode.WAITING_FOR_WAKE_WORD
            return
        }
        if (_listeningMode.value == ListeningMode.WAITING_FOR_WAKE_WORD && recognitionSessionActive) return
        startRecognitionInternal(ListeningMode.WAITING_FOR_WAKE_WORD)
    }

    fun startCommandListening() {
        desiredHandsFreeConversation = false
        _isHandsFreeConversationActive.value = false
        if (!hasAudioPermission()) {
            _events.tryEmit(VoiceEvent.Error("برای استفاده از فرمان صوتی، مجوز میکروفون لازم است."))
            return
        }
        tts?.stop()
        _isSpeaking.value = false
        pendingResumeMode = null
        playWakeChime()
        startRecognitionInternal(ListeningMode.LISTENING_COMMAND)
    }

    fun startHandsFreeConversation() {
        if (!hasAudioPermission()) {
            _events.tryEmit(VoiceEvent.Error("برای شروع مکالمهٔ بدون دخالت دست، اجازهٔ میکروفون لازم است."))
            return
        }
        desiredContinuousWakeMode = false
        desiredHandsFreeConversation = true
        _isHandsFreeConversationActive.value = true
        pendingResumeMode = ListeningMode.LISTENING_COMMAND
        tts?.stop()
        _isSpeaking.value = false
        playWakeChime()
    }

    fun listenForHandsFreeCommand() {
        if (desiredHandsFreeConversation && hasAudioPermission() && !_isSpeaking.value) {
            pendingResumeMode = null
            startRecognitionInternal(ListeningMode.LISTENING_COMMAND)
        }
    }

    fun stopAllListening() {
        desiredContinuousWakeMode = false
        desiredHandsFreeConversation = false
        _isHandsFreeConversationActive.value = false
        pendingResumeMode = null
        tts?.stop()
        _isSpeaking.value = false
        stopRecognitionInternal(keepDesiredWake = false)
    }

    private fun hasAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun startRecognitionInternal(mode: ListeningMode) {
        mainHandler.post {
            // Multiple lifecycle and TTS callbacks can request the same mode in one frame.
            // Keep an already-started recognizer instead of destroying/recreating it.
            if (_listeningMode.value == mode && recognitionSessionActive) return@post
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                _listeningMode.value = ListeningMode.IDLE
                if (mode == ListeningMode.LISTENING_COMMAND) {
                    _events.tryEmit(
                        VoiceEvent.Error("سرویس تشخیص گفتار روی این دستگاه فعال نیست؛ می‌توانید دستور را تایپ کنید.")
                    )
                }
                return@post
            }

            try {
                speechRecognizer?.destroy()
                recognitionSessionActive = false
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(createListener(mode))
                }

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
                    // Ask the installed recognition provider to prefer its local language model.
                    // Providers may ignore this hint or may not have a Persian offline pack.
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                }

                _partialText.value = ""
                _listeningMode.value = mode
                speechRecognizer?.startListening(intent)
                recognitionSessionActive = speechRecognizer != null
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start SpeechRecognizer", e)
                recognitionSessionActive = false
                _listeningMode.value = ListeningMode.IDLE
                if (mode == ListeningMode.LISTENING_COMMAND) {
                    _events.tryEmit(VoiceEvent.Error("خطا در راه‌اندازی میکروفون."))
                }
            }
        }
    }

    private fun stopRecognitionInternal(keepDesiredWake: Boolean) {
        mainHandler.post {
            if (!keepDesiredWake) {
                desiredContinuousWakeMode = false
            }
            _listeningMode.value = ListeningMode.IDLE
            recognitionSessionActive = false
            _rmsLevel.value = 0f
            _partialText.value = ""
            try {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
                speechRecognizer = null
            } catch (e: Exception) {
                Log.w(TAG, "Error stopping SpeechRecognizer", e)
            }
        }
    }

    private fun createListener(mode: ListeningMode): RecognitionListener {
        // This flag belongs to this recognizer instance so a partial-result action cannot
        // be emitted again by its later final-result/error callback.
        var partialCommandEmitted = false
        return object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                _rmsLevel.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            }

            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                _rmsLevel.value = 0f
            }

            override fun onError(error: Int) {
                if (partialCommandEmitted) {
                    // A partial command cancels this recognizer before its final callback.
                    // Recover the listening loop unless Shina is currently speaking.
                    recognitionSessionActive = false
                    _rmsLevel.value = 0f
                    _partialText.value = ""
                    val resumeMode = when {
                        desiredHandsFreeConversation -> ListeningMode.LISTENING_COMMAND
                        desiredContinuousWakeMode -> ListeningMode.WAITING_FOR_WAKE_WORD
                        else -> null
                    }
                    if (resumeMode != null) {
                        mainHandler.postDelayed({
                            if (!_isSpeaking.value && _listeningMode.value == ListeningMode.IDLE) {
                                startRecognitionInternal(resumeMode)
                            }
                        }, 900L)
                    }
                    return
                }
                recognitionSessionActive = false
                _rmsLevel.value = 0f
                _partialText.value = ""
                if (mode == ListeningMode.LISTENING_COMMAND && desiredHandsFreeConversation && !_isSpeaking.value &&
                    error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS &&
                    error != SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED &&
                    error != SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
                ) {
                    _listeningMode.value = ListeningMode.IDLE
                    val delay = when (error) {
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1_200L
                        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> 3_500L
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                        SpeechRecognizer.ERROR_SERVER,
                        SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> 1_600L
                        else -> 450L
                    }
                    mainHandler.postDelayed({
                        if (desiredHandsFreeConversation && !_isSpeaking.value &&
                            _listeningMode.value == ListeningMode.IDLE
                        ) {
                            startRecognitionInternal(ListeningMode.LISTENING_COMMAND)
                        }
                    }, delay)
                    return
                }
                if (mode == ListeningMode.WAITING_FOR_WAKE_WORD && desiredContinuousWakeMode && !_isSpeaking.value) {
                    val delay = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 800L else 400L
                    mainHandler.postDelayed({
                        if (desiredContinuousWakeMode && !_isSpeaking.value &&
                            _listeningMode.value == ListeningMode.WAITING_FOR_WAKE_WORD
                        ) {
                            startRecognitionInternal(ListeningMode.WAITING_FOR_WAKE_WORD)
                        }
                    }, delay)
                } else {
                    _listeningMode.value = ListeningMode.IDLE
                    if (mode == ListeningMode.LISTENING_COMMAND &&
                        error != SpeechRecognizer.ERROR_NO_MATCH &&
                        error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    ) {
                        _events.tryEmit(VoiceEvent.Error("صدایی دریافت نشد، دوباره تلاش کنید یا تایپ کنید."))
                    } else if (desiredContinuousWakeMode && !_isSpeaking.value) {
                        mainHandler.postDelayed({
                            if (desiredContinuousWakeMode && !_isSpeaking.value) {
                                startRecognitionInternal(ListeningMode.WAITING_FOR_WAKE_WORD)
                            }
                        }, 500L)
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                if (partialCommandEmitted) return
                recognitionSessionActive = false
                _rmsLevel.value = 0f
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val rawText = matches.firstOrNull()?.trim().orEmpty()
                _partialText.value = ""

                if (rawText.isBlank()) {
                    handleAfterNoCommand(mode)
                    return
                }

                handleRecognizedText(rawText, mode)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (partial.isNotBlank()) {
                    _partialText.value = partial
                    val wakeVariants = listOf("شینا", "شیتا", "سینا", "shina", "sheena", "china")
                    val wakeTriggeredEarly = mode == ListeningMode.WAITING_FOR_WAKE_WORD &&
                        wakeVariants.any { DeviceActionExecutor.normalizePersian(partial).lowercase().contains(it) }
                    val quickCommandReady = isEarlyExecutableVoiceCommand(partial)
                    if (!partialCommandEmitted && quickCommandReady &&
                        (mode == ListeningMode.LISTENING_COMMAND || wakeTriggeredEarly)
                    ) {
                        partialCommandEmitted = true
                        recognitionSessionActive = false
                        _listeningMode.value = ListeningMode.IDLE
                        _partialText.value = ""
                        runCatching { speechRecognizer?.cancel() }
                        val commandText = if (wakeTriggeredEarly) {
                            stripWakeWord(partial, wakeVariants)
                        } else {
                            partial
                        }
                        if (commandText.isNotBlank()) {
                            _events.tryEmit(
                                VoiceEvent.CommandRecognized(
                                    commandText,
                                    triggeredByWakeWord = wakeTriggeredEarly
                                )
                            )
                        }
                    }
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
    }

    private fun isEarlyExecutableVoiceCommand(rawText: String): Boolean {
        val normalized = DeviceActionExecutor.normalizePersian(rawText).lowercase()
        val phrases = listOf(
            "آهنگ بعدی", "موزیک بعدی", "موسیقی بعدی",
            "آهنگ قبلی", "موزیک قبلی", "موسیقی قبلی",
            "بعدی رو بذار", "بعدی رو بزار", "قبلی رو بذار", "قبلی رو بزار",
            "آهنگ بذار", "آهنگ بزار", "موزیک بذار", "موزیک بزار",
            "موسیقی پخش کن", "یه آهنگ میخوام", "یک آهنگ میخوام",
            "یه موزیک میخوام", "یک موزیک میخوام",
            "با تو نیستم", "با شما نیستم", "متوقف شو",
            "دیگه گوش نده", "توقف شنیدن", "شینا چیه", "شینا چی هستی", "تو کی هستی", "اسم تو چیه",
            "صدای موسیقی رو زیاد کن", "صدای موسیقی را زیاد کن", "صدای موزیک رو زیاد کن",
            "صدای آهنگ رو زیاد کن", "صدای موسیقی رو کم کن", "صدای موسیقی را کم کن",
            "صدای موزیک رو کم کن", "صدای آهنگ رو کم کن"
        )
        return phrases.any { normalized.contains(it) } ||
            learnedQuickPhrases.any { learned -> normalized.contains(learned) }
    }

    private fun handleRecognizedText(rawText: String, mode: ListeningMode) {
        val norm = DeviceActionExecutor.normalizePersian(rawText).lowercase()
        val wakeVariants = listOf("شینا", "شیتا", "سینا", "shina", "sheena", "china")

        val matchedWake = wakeVariants.firstOrNull { variant ->
            norm.contains(variant)
        }

        if (mode == ListeningMode.WAITING_FOR_WAKE_WORD) {
            if (matchedWake != null) {
                val remainder = stripWakeWord(rawText, wakeVariants)
                if (remainder.isBlank()) {
                    _listeningMode.value = ListeningMode.IDLE
                    _events.tryEmit(VoiceEvent.WakeWordOnly)
                } else {
                    _listeningMode.value = ListeningMode.IDLE
                    _events.tryEmit(VoiceEvent.CommandRecognized(remainder, triggeredByWakeWord = true))
                }
            } else {
                // Keep listening in wake standby
                if (desiredContinuousWakeMode && !_isSpeaking.value) {
                    mainHandler.postDelayed({
                        if (desiredContinuousWakeMode && !_isSpeaking.value) {
                            startRecognitionInternal(ListeningMode.WAITING_FOR_WAKE_WORD)
                        }
                    }, 300L)
                } else {
                    _listeningMode.value = ListeningMode.IDLE
                }
            }
        } else {
            val remainder = if (matchedWake != null) stripWakeWord(rawText, wakeVariants) else rawText
            _listeningMode.value = ListeningMode.IDLE
            if (remainder.isBlank() && matchedWake != null) {
                _events.tryEmit(VoiceEvent.WakeWordOnly)
            } else if (remainder.isNotBlank()) {
                _events.tryEmit(VoiceEvent.CommandRecognized(remainder, triggeredByWakeWord = false))
            } else {
                handleAfterNoCommand(mode)
            }
        }
    }

    private fun stripWakeWord(text: String, wakeVariants: List<String>): String {
        var cleaned = text.trim()
        val prefixes = listOf("سلام", "هی", "بگو", "ای")
        for (p in prefixes) {
            cleaned = cleaned.replace(Regex("^$p\\s+"), "")
        }
        for (w in wakeVariants) {
            cleaned = cleaned.replace(Regex(w, RegexOption.IGNORE_CASE), "")
        }
        return cleaned.replace(Regex("^[،,.:؛\\s]+|[،,.:؛\\s]+$"), "").trim()
    }

    private fun handleAfterNoCommand(mode: ListeningMode) {
        when {
            desiredHandsFreeConversation && !_isSpeaking.value -> {
                mainHandler.postDelayed({
                    if (desiredHandsFreeConversation && !_isSpeaking.value) {
                        startRecognitionInternal(ListeningMode.LISTENING_COMMAND)
                    }
                }, 350L)
            }
            desiredContinuousWakeMode && !_isSpeaking.value -> {
                mainHandler.postDelayed({
                    if (desiredContinuousWakeMode && !_isSpeaking.value) {
                        startRecognitionInternal(ListeningMode.WAITING_FOR_WAKE_WORD)
                    }
                }, 350L)
            }
            else -> _listeningMode.value = ListeningMode.IDLE
        }
    }

    fun release() {
        stopAllListening()
        pendingSpeech = null
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    companion object {
        private const val TAG = "PersianVoiceEngine"
    }
}
