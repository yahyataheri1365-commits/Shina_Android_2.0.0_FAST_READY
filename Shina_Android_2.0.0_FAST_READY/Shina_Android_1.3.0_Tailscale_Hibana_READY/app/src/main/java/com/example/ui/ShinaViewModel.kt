package com.example.ui

import android.app.Application
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import java.io.File
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ShinaAiRepository
import com.example.ai.ShinaIntentAction
import com.example.ai.ShinaAuthenticationException
import com.example.data.SettingsRepository
import com.example.data.ShinaSettings
import com.example.data.VoiceGender
import com.example.driving.DrivingAlertManager
import com.example.driving.DrivingGuardStatus
import com.example.driving.DrowsinessMetrics
import com.example.system.DeviceActionExecutor
import com.example.system.DeviceActionResult
import com.example.system.ContactLookupResult
import com.example.system.ContactCandidate
import com.example.system.ListeningMode
import com.example.system.PersianVoiceEngine
import com.example.system.ShinaWakeWordForegroundService
import com.example.system.VoiceEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.random.Random

enum class ShinaTab {
    ASSISTANT,
    DRIVING_GUARD,
    COMMANDS
}

sealed interface AiCallState {
    data object Idle : AiCallState
    data object Loading : AiCallState
    data class Error(val message: String) : AiCallState
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val actionBadge: String? = null
)

enum class ContactTask { CALL, SMS }

data class PendingPermissionAction(
    val permission: String,
    val contactNameToRetry: String,
    val task: ContactTask = ContactTask.CALL,
    val messageText: String? = null
)

data class PendingCallConfirmation(val displayName: String, val phoneNumber: String)
data class PendingContactChoice(val candidates: List<ContactCandidate>, val task: ContactTask, val messageText: String? = null)
data class AwaitingSmsBody(val displayName: String, val phoneNumber: String)
data class PendingSmsConfirmation(val displayName: String, val phoneNumber: String, val messageText: String)

data class ShinaUiState(
    val selectedTab: ShinaTab = ShinaTab.ASSISTANT,
    val aiState: AiCallState = AiCallState.Idle,
    val listeningMode: ListeningMode = ListeningMode.IDLE,
    val isSpeaking: Boolean = false,
    val isHandsFreeConversationActive: Boolean = false,
    val partialTranscript: String = "",
    val rmsLevel: Float = 0f,
    val isTorchOn: Boolean = false,
    val isMusicPlaying: Boolean = false,
    val messages: List<ChatMessage> = listOf(
        ChatMessage(
            isUser = false,
            text = "سلام جیگر، خوش اومدی عزیزم ❤️ اول شماره موبایلت رو وارد کن تا کد ورود برات بیاد و بریم مراحل بعد، خوشگلم.",
            actionBadge = "آماده"
        )
    ),
    val pendingPermissionAction: PendingPermissionAction? = null,
    val pendingCallConfirmation: PendingCallConfirmation? = null,
    val pendingContactChoice: PendingContactChoice? = null,
    val awaitingSmsBody: AwaitingSmsBody? = null,
    val pendingSmsConfirmation: PendingSmsConfirmation? = null,
    val awaitingMusicQuery: Boolean = false,
    val isDrivingMonitorActive: Boolean = false,
    val drowsinessMetrics: DrowsinessMetrics = DrowsinessMetrics(),
    val isDrowsyAlarmActive: Boolean = false,
    val settings: ShinaSettings = ShinaSettings(),
    val isServerConnected: Boolean = false,
    val showServerLoginDialog: Boolean = false,
    val serverLoginLoading: Boolean = false,
    val serverLoginError: String? = null,
    val serverLoginInfo: String? = null,
    val serverOtpSent: Boolean = false
)

class ShinaViewModel(application: Application) : AndroidViewModel(application) {
    private val aiRepository = ShinaAiRepository(application)
    private val voiceEngine = PersianVoiceEngine(application)
    private val actionExecutor = DeviceActionExecutor(application)
    private val alertManager = DrivingAlertManager(application)
    private val settingsRepository = SettingsRepository(application)

    private val _uiState = MutableStateFlow(ShinaUiState())
    val uiState: StateFlow<ShinaUiState> = _uiState.asStateFlow()

    private var alarmLocked = false
    private var remoteTtsPlayer: MediaPlayer? = null
    private var remoteTtsFile: File? = null

    init {
        observeEngineFlows()
        observeVoiceEvents()
        viewModelScope.launch {
            val connected = runCatching { aiRepository.hasServerSession() }.getOrDefault(false)
            _uiState.update { it.copy(isServerConnected = connected, showServerLoginDialog = !connected) }
        }
    }

    private fun observeEngineFlows() {
        viewModelScope.launch {
            settingsRepository.settingsFlow
                .collect { settings -> voiceEngine.setVoiceGender(settings.voiceGender) }
        }
        viewModelScope.launch {
            combine(
                voiceEngine.listeningMode,
                voiceEngine.isSpeaking,
                voiceEngine.partialText,
                voiceEngine.rmsLevel,
                voiceEngine.isHandsFreeConversationActive,
                actionExecutor.isTorchOn,
                actionExecutor.isBuiltInMusicPlaying,
                settingsRepository.settingsFlow
            ) { values ->
                @Suppress("UNCHECKED_CAST")
                EngineSnapshot(
                    listeningMode = values[0] as ListeningMode,
                    isSpeaking = values[1] as Boolean,
                    partialText = values[2] as String,
                    rmsLevel = values[3] as Float,
                    isHandsFreeConversationActive = values[4] as Boolean,
                    isTorchOn = values[5] as Boolean,
                    isMusicPlaying = values[6] as Boolean,
                    settings = values[7] as ShinaSettings
                )
            }.collect { snap ->
                _uiState.update { state ->
                    state.copy(
                        listeningMode = snap.listeningMode,
                        isSpeaking = snap.isSpeaking,
                        partialTranscript = snap.partialText,
                        rmsLevel = snap.rmsLevel,
                        isHandsFreeConversationActive = snap.isHandsFreeConversationActive,
                        isTorchOn = snap.isTorchOn,
                        isMusicPlaying = snap.isMusicPlaying,
                        settings = snap.settings
                    )
                }
            }
        }
    }

    private fun observeVoiceEvents() {
        viewModelScope.launch {
            voiceEngine.events.collect { event ->
                when (event) {
                    is VoiceEvent.WakeWordOnly -> {
                        handleWakeWordGreeting()
                    }
                    is VoiceEvent.CommandRecognized -> {
                        submitUserInput(event.text, fromVoice = true)
                    }
                    is VoiceEvent.Error -> {
                        if (_uiState.value.isHandsFreeConversationActive) {
                            voiceEngine.stopAllListening()
                        }
                        appendAssistantMessage(event.messageFa, speak = false)
                    }
                }
            }
        }
    }

    fun speakWelcomeGreeting() {
        speakAssistant("سلام جیگر، خوش اومدی عزیزم. ❤️ اول شماره موبایلت رو وارد کن تا کد ورود برات بیاد و بریم مراحل بعد، خوشگلم.")
    }

    fun openServerLoginDialog() {
        _uiState.update { it.copy(showServerLoginDialog = true, serverLoginError = null) }
    }

    fun dismissServerLoginDialog() {
        _uiState.update { it.copy(showServerLoginDialog = false, serverLoginError = null) }
    }

    fun resetServerOtp() {
        _uiState.update {
            it.copy(serverOtpSent = false, serverLoginInfo = null, serverLoginError = null)
        }
    }

    fun requestServerOtp(phone: String) {
        if (_uiState.value.serverLoginLoading) return
        _uiState.update { it.copy(serverLoginLoading = true, serverLoginError = null, serverLoginInfo = null) }
        viewModelScope.launch {
            try {
                aiRepository.requestLoginOtp(phone)
                _uiState.update {
                    it.copy(
                        serverLoginLoading = false,
                        serverOtpSent = true,
                        serverLoginInfo = "درخواست کد تأیید ثبت شد. پیامک را بررسی کنید."
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Shina SMS OTP request failed", e)
                _uiState.update {
                    it.copy(
                        serverLoginLoading = false,
                        serverLoginError = e.localizedMessage ?: "ارسال کد پیامکی ناموفق بود."
                    )
                }
            }
        }
    }

    fun verifyServerOtp(phone: String, code: String) {
        if (_uiState.value.serverLoginLoading) return
        _uiState.update { it.copy(serverLoginLoading = true, serverLoginError = null, serverLoginInfo = null) }
        viewModelScope.launch {
            try {
                aiRepository.verifyLoginOtp(phone, code)
                _uiState.update {
                    it.copy(
                        serverLoginLoading = false,
                        isServerConnected = true,
                        showServerLoginDialog = false,
                        serverLoginError = null,
                        serverLoginInfo = null,
                        serverOtpSent = false,
                        messages = (it.messages + ChatMessage(
                            isUser = false,
                            text = "ورود به حساب شینا موفق بود. اکنون از هوش مصنوعی تنظیم‌شده روی سرور مرکزی استفاده می‌کنم.",
                            actionBadge = "اتصال آنلاین"
                        )).takeLast(40)
                    )
                }
                if (_uiState.value.settings.voiceReplyEnabled) {
                    speakAssistant("آفرین جیگر، وارد شدی. ❤️ حالا لطفاً اجازه میکروفون رو فعال کن تا صدات رو بشنوم و بتونیم با هم صحبت کنیم. دسترسی‌های مخاطبین، دوربین و مکان رو هم فقط وقتی از اون قابلیت‌ها استفاده کنی، جداگانه ازت می‌پرسم.")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Shina SMS OTP verification failed", e)
                _uiState.update {
                    it.copy(
                        serverLoginLoading = false,
                        serverLoginError = e.localizedMessage ?: "تأیید کد پیامکی ناموفق بود."
                    )
                }
            }
        }
    }

    fun loginToServer(username: String, password: String) {
        if (_uiState.value.serverLoginLoading) return
        _uiState.update { it.copy(serverLoginLoading = true, serverLoginError = null) }
        viewModelScope.launch {
            try {
                aiRepository.loginToServer(username, password)
                _uiState.update {
                    it.copy(
                        serverLoginLoading = false,
                        isServerConnected = true,
                        showServerLoginDialog = false,
                        serverLoginError = null,
                        messages = (it.messages + ChatMessage(
                            isUser = false,
                            text = "اتصال امن به سرور شینا برقرار شد. اکنون از هوش مصنوعی تنظیم‌شده روی سرور استفاده می‌کنم.",
                            actionBadge = "اتصال آنلاین"
                        )).takeLast(40)
                    )
                }
                if (_uiState.value.settings.voiceReplyEnabled) {
                    speakAssistant("اتصال به سرور شینا موفق بود. بفرمایید.")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Shina server login failed", e)
                _uiState.update {
                    it.copy(serverLoginLoading = false, serverLoginError = e.localizedMessage ?: "ورود به سرور شینا ناموفق بود.")
                }
            }
        }
    }

    fun selectTab(tab: ShinaTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun onMicPermissionGranted(autoStartWakeWord: Boolean) {
        if (autoStartWakeWord && _uiState.value.settings.wakeWordEnabled &&
            !_uiState.value.isHandsFreeConversationActive
        ) {
            runCatching { ShinaWakeWordForegroundService.start(getApplication()) }
                .onFailure { Log.w(TAG, "Background wake service could not start", it) }
            voiceEngine.startWakeWordStandby()
        }
    }

    fun startHandsFreeConversation() {
        if (!_uiState.value.isHandsFreeConversationActive) {
            runCatching { ShinaWakeWordForegroundService.start(getApplication()) }
                .onFailure { Log.w(TAG, "Background conversation service could not start", it) }
            voiceEngine.startHandsFreeConversation()
            _uiState.update {
                it.copy(
                    messages = (it.messages + ChatMessage(
                        isUser = false,
                        text = "مکالمهٔ بدون دخالت دست فعال شد. هر زمان آماده بودید صحبت کنید.",
                        actionBadge = "مکالمهٔ آزاد"
                    )).takeLast(40)
                )
            }
            if (_uiState.value.settings.voiceReplyEnabled) {
                speakAssistant("مکالمهٔ بدون دخالت دست فعال شد. بفرمایید، گوش می‌دهم.", thenListenForCommand = true)
            } else {
                voiceEngine.listenForHandsFreeCommand()
            }
        }
    }

    fun stopHandsFreeConversation() {
        if (_uiState.value.settings.wakeWordEnabled) {
            voiceEngine.startWakeWordStandby()
            runCatching { ShinaWakeWordForegroundService.start(getApplication()) }
        } else {
            voiceEngine.stopAllListening()
            ShinaWakeWordForegroundService.stop(getApplication())
        }
        _uiState.update {
            it.copy(
                isHandsFreeConversationActive = false,
                messages = (it.messages + ChatMessage(
                    isUser = false,
                    text = "مکالمهٔ بدون دخالت دست متوقف شد.",
                    actionBadge = "پایان مکالمه"
                )).takeLast(40)
            )
        }
    }

    fun toggleHandsFreeConversation() {
        if (_uiState.value.isHandsFreeConversationActive) stopHandsFreeConversation()
        else startHandsFreeConversation()
    }

    fun setVoiceGender(gender: VoiceGender) {
        viewModelScope.launch { settingsRepository.setVoiceGender(gender) }
    }

    fun toggleListening() {
        val currentMode = _uiState.value.listeningMode
        if (currentMode == ListeningMode.IDLE) {
            voiceEngine.startCommandListening()
        } else if (currentMode == ListeningMode.WAITING_FOR_WAKE_WORD) {
            voiceEngine.startCommandListening()
        } else {
            if (_uiState.value.settings.wakeWordEnabled) {
                voiceEngine.startWakeWordStandby()
            } else {
                voiceEngine.stopAllListening()
            }
        }
    }

    fun startWakeWordStandby() {
        runCatching { ShinaWakeWordForegroundService.start(getApplication()) }
            .onFailure { Log.w(TAG, "Background wake service could not start", it) }
        voiceEngine.startWakeWordStandby()
    }

    fun stopListening() {
        voiceEngine.stopAllListening()
        ShinaWakeWordForegroundService.stop(getApplication())
    }

    fun triggerWakeWordDemo() {
        handleWakeWordGreeting()
    }

    private fun handleWakeWordGreeting() {
        // Short, varied Persian voice greetings make the wake-word response feel personal.
        // Keep each phrase TTS-friendly and resume command listening after playback.
        val greetings = listOf(
            "جانم جیگر؟",
            "جانم عزیزم؟",
            "بله قربونت، گوش می‌کنم.",
            "جان دلم؟ بگو عزیزم.",
            "بله عزیزم، در خدمتم."
        )
        val greeting = greetings[Random.nextInt(greetings.size)]
        _uiState.update {
            it.copy(
                aiState = AiCallState.Idle,
                messages = (it.messages + ChatMessage(isUser = true, text = "شینا") +
                    ChatMessage(isUser = false, text = greeting, actionBadge = "بیدارباش")).takeLast(40)
            )
        }
        if (_uiState.value.settings.voiceReplyEnabled) {
            speakAssistant(greeting, thenListenForCommand = true)
        } else {
            // With voice replies disabled, the wake-word event must still return to standby.
            // Otherwise SpeechRecognizer remains IDLE after the first "شینا".
            voiceEngine.startWakeWordStandby()
        }
    }

    private fun extractNavigationDestination(rawText: String): String? {
        val normalized = DeviceActionExecutor.normalizePersian(rawText).lowercase()
        val patterns = listOf(
            Regex("""(?:می\s*خوام\s*برم|می\s*خواهم\s*برم|می\s*خواهم\s*بروم|برو\s+به|بریم\s+به|مسیریابی(?:\s+کن)?\s+به|مسیر(?:یابی)?\s+به|من\s+را\s+ببر\s+به)\s+(.+)""")
        )
        val destination = patterns.firstNotNullOfOrNull { pattern ->
            pattern.find(normalized)?.groupValues?.getOrNull(1)
        }?.trim()?.trimEnd('؟', '?', '.', ',', '،', '!')
        return destination?.takeIf { it.isNotBlank() && it.length <= 160 }
    }

    /**
     * Deterministic device controls that must remain usable without the Shina server.
     * Only unambiguous flashlight and generic music commands are handled here; free-form
     * conversation and commands requiring AI interpretation still need the online service.
     */
    private fun handleLocalDeviceCommand(
        rawText: String,
        normalized: String,
        fromVoice: Boolean
    ): Boolean {
        val mentionsFlashlight = "چراغ قوه" in normalized || "فلش" in normalized
        val wantsFlashlightOn = mentionsFlashlight &&
            listOf("روشن", "فعال").any { it in normalized }
        val wantsFlashlightOff = mentionsFlashlight &&
            listOf("خاموش", "غیرفعال", "غیر فعال").any { it in normalized }

        val mentionsMusic = listOf("موزیک", "موسیقی", "آهنگ").any { it in normalized }
        val wantsMusicStop = mentionsMusic &&
            listOf("توقف", "قطع", "متوقف", "خاموش").any { it in normalized }
        val wantsMusicStart = mentionsMusic &&
            listOf("پخش", "بذار", "بزار", "شروع").any { it in normalized }

        if (!wantsFlashlightOn && !wantsFlashlightOff && !wantsMusicStop && !wantsMusicStart) {
            return false
        }

        _uiState.update { state ->
            state.copy(
                aiState = AiCallState.Idle,
                messages = (state.messages + ChatMessage(isUser = true, text = rawText)).takeLast(40)
            )
        }

        val result: DeviceActionResult
        val badge: String
        when {
            wantsFlashlightOn || wantsFlashlightOff -> {
                result = actionExecutor.setFlashlight(wantsFlashlightOn)
                badge = "چراغ قوه"
            }
            wantsMusicStop -> {
                result = actionExecutor.stopBuiltInMusic()
                badge = "موزیک"
            }
            else -> {
                result = actionExecutor.playMusic()
                badge = "موزیک"
            }
        }

        val reply = when (result) {
            is DeviceActionResult.Success -> result.messageFa
            is DeviceActionResult.Failure -> result.messageFa
            is DeviceActionResult.NeedsPermission -> result.messageFa
        }
        appendAssistantMessage(reply, badge = badge, speak = fromVoice, listenNext = fromVoice)
        return true
    }

    fun submitUserInput(rawText: String, fromVoice: Boolean = false) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return

        // Local voice controls keep a hands-free session manageable without touching the screen.
        val normalized = DeviceActionExecutor.normalizePersian(trimmed).lowercase()

        // Keep simple hardware/media controls functional when the phone has no internet.
        if (handleLocalDeviceCommand(trimmed, normalized, fromVoice)) return

        // Navigation is a deterministic device action: handle it locally without waiting for AI/network.
        val navigationDestination = extractNavigationDestination(trimmed)
        if (navigationDestination != null) {
            _uiState.update { state ->
                state.copy(
                    aiState = AiCallState.Idle,
                    messages = (state.messages + ChatMessage(isUser = true, text = trimmed)).takeLast(40)
                )
            }
            when (val result = actionExecutor.openNavigation(navigationDestination)) {
                is DeviceActionResult.Success -> appendAssistantMessage(
                    result.messageFa, badge = "مسیریابی", speak = fromVoice, listenNext = fromVoice
                )
                is DeviceActionResult.Failure -> appendAssistantMessage(
                    result.messageFa, badge = "مسیریابی", speak = fromVoice, listenNext = fromVoice
                )
                is DeviceActionResult.NeedsPermission -> appendAssistantMessage(
                    result.messageFa, badge = "مسیریابی", speak = fromVoice, listenNext = fromVoice
                )
            }
            return
        }

        if (handlePendingCommandInput(trimmed, normalized)) return

        val stopConversationPhrases = listOf(
            "توقف مکالمه", "پایان مکالمه", "قطع مکالمه", "مکالمه رو قطع کن", "مکالمه را متوقف کن",
            "مکالمه رو متوقف کن", "توقف شنیدن", "شنیدن رو متوقف کن", "دیگه گوش نده", "مکالمه رو ببند"
        )
        val resumeConversationPhrases = listOf(
            "ادامه مکالمه", "ادامه بده", "دوباره گوش کن", "مکالمه رو ادامه بده"
        )
        if (fromVoice && _uiState.value.isHandsFreeConversationActive &&
            stopConversationPhrases.any { normalized.contains(it) }
        ) {
            stopHandsFreeConversation()
            return
        }
        if (fromVoice && resumeConversationPhrases.any { normalized.contains(it) }) {
            startHandsFreeConversation()
            return
        }

        // Instant zero-latency wake response if user only typed/said "شینا"
        if (normalized == "شینا" || normalized == "شیتا" || normalized == "سلام شینا") {
            handleWakeWordGreeting()
            return
        }

        // If user says "بیدارم" during driving alarm, dismiss it immediately
        if (alarmLocked && ("بیدار" in normalized || "قطع" in normalized)) {
            dismissDrowsyAlarm()
            return
        }

        _uiState.update { state ->
            state.copy(
                aiState = AiCallState.Loading,
                messages = (state.messages + ChatMessage(isUser = true, text = trimmed)).takeLast(40)
            )
        }

        viewModelScope.launch {
            try {
                val historyPairs = _uiState.value.messages
                    .dropLast(1)
                    .zipWithNext()
                    .filter { (a, b) -> a.isUser && !b.isUser }
                    .map { (a, b) -> a.text to b.text }

                val parsed = aiRepository.processCommand(trimmed, historyPairs)
                _uiState.update { it.copy(aiState = AiCallState.Idle) }
                executeParsedResponse(parsed.action, parsed.target, parsed.replyFa, parsed.content)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI command timed out", e)
                val msg = "زمان پاسخ‌گویی هوش مصنوعی به پایان رسید. لطفاً دوباره تلاش کنید."
                _uiState.update { it.copy(aiState = AiCallState.Error(msg)) }
                appendAssistantMessage(msg, speak = fromVoice)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI command failed", e)
                val errMsg = e.localizedMessage ?: "خطا در ارتباط با هوش مصنوعی شینا."
                if (e is ShinaAuthenticationException) {
                    _uiState.update {
                        it.copy(aiState = AiCallState.Error(errMsg), showServerLoginDialog = true, serverLoginError = errMsg)
                    }
                    appendAssistantMessage("برای پاسخ هوشمند آنلاین باید وارد حساب شینا شوید. فرمان‌های محلی همچنان قابل استفاده‌اند.", speak = fromVoice)
                } else {
                    _uiState.update { it.copy(aiState = AiCallState.Error(errMsg)) }
                    appendAssistantMessage("خطای هوش مصنوعی: $errMsg", speak = fromVoice)
                }
            }
        }
    }

    private fun executeParsedResponse(
        action: ShinaIntentAction,
        target: String?,
        aiReplyFa: String,
        content: String? = null
    ) {
        when (action) {
            ShinaIntentAction.WAKE_GREETING -> {
                val reply = "جانم بفرمایید در خدمتم"
                appendAssistantMessage(reply, badge = "بیدارباش", speak = true, listenNext = true)
            }
            ShinaIntentAction.PLAY_MUSIC -> {
                if (target.isNullOrBlank()) {
                    _uiState.update { it.copy(awaitingMusicQuery = true) }
                    appendAssistantMessage("چه خواننده یا آهنگی دوست داری؟", badge = "موسیقی", speak = true, listenNext = true)
                } else {
                    when (val result = actionExecutor.playMusic(target)) {
                        is DeviceActionResult.Success ->
                            appendAssistantMessage(aiReplyFa.ifBlank { result.messageFa }, badge = "موزیک", speak = true)
                        is DeviceActionResult.Failure ->
                            appendAssistantMessage(result.messageFa, badge = "خطا", speak = true)
                        is DeviceActionResult.NeedsPermission ->
                            appendAssistantMessage(result.messageFa, speak = true)
                    }
                }
            }
            ShinaIntentAction.STOP_MUSIC -> {
                val res = actionExecutor.stopBuiltInMusic()
                val text = if (res is DeviceActionResult.Success) res.messageFa else aiReplyFa
                appendAssistantMessage(text, badge = "موزیک", speak = true)
            }
            ShinaIntentAction.CALL_CONTACT -> {
                val contactName = target?.takeIf { it.isNotBlank() }
                if (contactName == null) {
                    appendAssistantMessage("نام مخاطب را بگو تا پیدایش کنم.", badge = "تماس", speak = true, listenNext = true)
                } else {
                    prepareContactAction(contactName, ContactTask.CALL)
                }
            }
            ShinaIntentAction.SEND_MESSAGE -> {
                val contactName = target?.takeIf { it.isNotBlank() }
                if (contactName == null) {
                    appendAssistantMessage("نام مخاطب پیام را بگو.", badge = "پیامک", speak = true, listenNext = true)
                } else {
                    prepareContactAction(contactName, ContactTask.SMS, content)
                }
            }
            ShinaIntentAction.OPEN_APP -> {
                val appName = target.orEmpty()
                when (val result = actionExecutor.openApp(appName)) {
                    is DeviceActionResult.Success ->
                        appendAssistantMessage(aiReplyFa.ifBlank { result.messageFa }, badge = appName, speak = true)
                    is DeviceActionResult.Failure ->
                        appendAssistantMessage(result.messageFa, badge = "برنامه", speak = true)
                    is DeviceActionResult.NeedsPermission ->
                        appendAssistantMessage(result.messageFa, speak = true)
                }
            }
            ShinaIntentAction.TORCH_ON -> {
                when (val result = actionExecutor.setFlashlight(true)) {
                    is DeviceActionResult.Success ->
                        appendAssistantMessage(aiReplyFa.ifBlank { result.messageFa }, badge = "چراغ قوه", speak = true)
                    is DeviceActionResult.Failure ->
                        appendAssistantMessage(result.messageFa, badge = "چراغ قوه", speak = true)
                    is DeviceActionResult.NeedsPermission ->
                        appendAssistantMessage(result.messageFa, speak = true)
                }
            }
            ShinaIntentAction.TORCH_OFF -> {
                when (val result = actionExecutor.setFlashlight(false)) {
                    is DeviceActionResult.Success ->
                        appendAssistantMessage(aiReplyFa.ifBlank { result.messageFa }, badge = "چراغ قوه", speak = true)
                    is DeviceActionResult.Failure ->
                        appendAssistantMessage(result.messageFa, badge = "چراغ قوه", speak = true)
                    is DeviceActionResult.NeedsPermission ->
                        appendAssistantMessage(result.messageFa, speak = true)
                }
            }
            ShinaIntentAction.START_DRIVING_MODE -> {
                _uiState.update { it.copy(selectedTab = ShinaTab.DRIVING_GUARD, isDrivingMonitorActive = true) }
                appendAssistantMessage(
                    aiReplyFa.ifBlank { "نگهبان هوشمند رانندگی فعال شد. مراقب چشمان شما هستم." },
                    badge = "رانندگی",
                    speak = true
                )
            }
            ShinaIntentAction.STOP_DRIVING_MODE -> {
                stopDrivingMonitor()
                appendAssistantMessage(
                    aiReplyFa.ifBlank { "حالت پایش رانندگی متوقف شد." },
                    badge = "رانندگی",
                    speak = true
                )
            }
            ShinaIntentAction.CHAT -> {
                appendAssistantMessage(aiReplyFa, badge = "هوش مصنوعی", speak = true)
            }
        }
    }

    private fun prepareContactAction(contactName: String, task: ContactTask, messageText: String? = null) {
        when (val result = actionExecutor.lookupContact(contactName)) {
            is ContactLookupResult.Found -> {
                when (task) {
                    ContactTask.CALL -> {
                        _uiState.update { it.copy(pendingCallConfirmation = PendingCallConfirmation(result.displayName, result.phoneNumber)) }
                        appendAssistantMessage(
                            "مخاطب «${result.displayName}» را پیدا کردم. با این شماره تماس بگیرم؟ بگو بله یا لغو کن.",
                            badge = "تأیید تماس",
                            speak = true,
                            listenNext = true
                        )
                    }
                    ContactTask.SMS -> {
                        if (messageText.isNullOrBlank()) {
                            _uiState.update { it.copy(awaitingSmsBody = AwaitingSmsBody(result.displayName, result.phoneNumber)) }
                            appendAssistantMessage(
                                "مخاطب «${result.displayName}» را پیدا کردم. چه متنی برایش بنویسم؟",
                                badge = "متن پیام",
                                speak = true,
                                listenNext = true
                            )
                        } else {
                            _uiState.update { it.copy(pendingSmsConfirmation = PendingSmsConfirmation(result.displayName, result.phoneNumber, messageText.trim())) }
                            appendAssistantMessage(
                                "متن پیام برای ${result.displayName} آماده شد. ارسال را تأیید می‌کنی؟",
                                badge = "تأیید پیام",
                                speak = true,
                                listenNext = true
                            )
                        }
                    }
                }
            }
            is ContactLookupResult.Ambiguous -> {
                _uiState.update {
                    it.copy(pendingContactChoice = PendingContactChoice(result.candidates, task, messageText))
                }
                appendAssistantMessage(
                    "چند مخاطب با این نام پیدا کردم. لطفاً از فهرست، شخص درست را انتخاب کن.",
                    badge = if (task == ContactTask.CALL) "انتخاب مخاطب تماس" else "انتخاب مخاطب پیام",
                    speak = true
                )
            }
            is ContactLookupResult.NeedsPermission -> {
                _uiState.update {
                    it.copy(pendingPermissionAction = PendingPermissionAction(
                        permission = result.permission,
                        contactNameToRetry = contactName,
                        task = task,
                        messageText = messageText
                    ))
                }
                appendAssistantMessage(result.messageFa, badge = "مجوز مخاطبین", speak = true)
            }
            is ContactLookupResult.Failure -> appendAssistantMessage(result.messageFa, badge = "مخاطبین", speak = true)
        }
    }

    private fun handlePendingCommandInput(trimmed: String, normalized: String): Boolean {
        val isConfirm = listOf("بله", "آره", "اره", "تأیید", "تایید", "انجام بده", "تأیید می کنم", "تایید می کنم").any { normalized == it || normalized.startsWith("$it ") }
        val isCancel = listOf("لغو", "نه", "خیر", "بیخیال", "بی خیال", "انصراف", "پشیمان شدم").any { normalized == it || normalized.startsWith("$it ") }

        val pendingCall = _uiState.value.pendingCallConfirmation
        if (pendingCall != null) {
            _uiState.update { it.copy(messages = (it.messages + ChatMessage(isUser = true, text = trimmed)).takeLast(40)) }
            if (isConfirm) confirmPendingCall() else if (isCancel) cancelPendingCall()
            else appendAssistantMessage("برای تماس با ${pendingCall.displayName} بگو بله یا لغو کن.", speak = true, listenNext = true)
            return true
        }

        val pendingSms = _uiState.value.pendingSmsConfirmation
        if (pendingSms != null) {
            _uiState.update { it.copy(messages = (it.messages + ChatMessage(isUser = true, text = trimmed)).takeLast(40)) }
            if (isConfirm) confirmPendingSms() else if (isCancel) cancelPendingSms()
            else appendAssistantMessage("متن پیام آماده است. برای باز کردن برنامهٔ پیامک بگو بله یا لغو کن.", speak = true, listenNext = true)
            return true
        }

        val awaitingSms = _uiState.value.awaitingSmsBody
        if (awaitingSms != null) {
            _uiState.update { it.copy(awaitingSmsBody = null, messages = (it.messages + ChatMessage(isUser = true, text = trimmed)).takeLast(40)) }
            if (isCancel) {
                appendAssistantMessage("نوشتن پیام لغو شد.", badge = "لغو پیام", speak = true)
            } else {
                _uiState.update { it.copy(pendingSmsConfirmation = PendingSmsConfirmation(awaitingSms.displayName, awaitingSms.phoneNumber, trimmed)) }
                appendAssistantMessage("متن پیام برای ${awaitingSms.displayName}: $trimmed. ارسال را تأیید می‌کنی؟", badge = "تأیید پیام", speak = true, listenNext = true)
            }
            return true
        }

        if (_uiState.value.awaitingMusicQuery) {
            _uiState.update { it.copy(awaitingMusicQuery = false, messages = (it.messages + ChatMessage(isUser = true, text = trimmed)).takeLast(40)) }
            when (val result = actionExecutor.playMusic(trimmed)) {
                is DeviceActionResult.Success -> appendAssistantMessage(result.messageFa, badge = "موسیقی", speak = true)
                is DeviceActionResult.Failure -> appendAssistantMessage(result.messageFa, badge = "موسیقی", speak = true)
                is DeviceActionResult.NeedsPermission -> appendAssistantMessage(result.messageFa, speak = true)
            }
            return true
        }
        return false
    }

    fun chooseContact(candidate: ContactCandidate) {
        val pending = _uiState.value.pendingContactChoice ?: return
        _uiState.update { it.copy(pendingContactChoice = null) }
        when (pending.task) {
            ContactTask.CALL -> {
                _uiState.update { it.copy(pendingCallConfirmation = PendingCallConfirmation(candidate.displayName, candidate.phoneNumber)) }
                appendAssistantMessage(
                    "مخاطب «${candidate.displayName}» انتخاب شد. برای باز کردن شماره‌گیر تأیید می‌کنی؟",
                    badge = "تأیید تماس",
                    speak = true,
                    listenNext = true
                )
            }
            ContactTask.SMS -> {
                if (pending.messageText.isNullOrBlank()) {
                    _uiState.update { it.copy(awaitingSmsBody = AwaitingSmsBody(candidate.displayName, candidate.phoneNumber)) }
                    appendAssistantMessage("مخاطب «${candidate.displayName}» انتخاب شد. چه متنی برایش بنویسم؟", badge = "متن پیام", speak = true, listenNext = true)
                } else {
                    _uiState.update { it.copy(pendingSmsConfirmation = PendingSmsConfirmation(candidate.displayName, candidate.phoneNumber, pending.messageText.trim())) }
                    appendAssistantMessage("متن پیام برای ${candidate.displayName} آماده شد. تأیید می‌کنی؟", badge = "تأیید پیام", speak = true, listenNext = true)
                }
            }
        }
    }

    fun cancelContactChoice() {
        if (_uiState.value.pendingContactChoice == null) return
        _uiState.update { it.copy(pendingContactChoice = null) }
        appendAssistantMessage("انتخاب مخاطب لغو شد.", badge = "لغو", speak = true)
    }

    fun confirmPendingCall() {
        val pending = _uiState.value.pendingCallConfirmation ?: return
        _uiState.update { it.copy(pendingCallConfirmation = null) }
        when (val result = actionExecutor.openDialerConfirmed(pending.phoneNumber)) {
            is DeviceActionResult.Success -> appendAssistantMessage("شماره‌گیر برای ${pending.displayName} باز شد. برای شروع تماس دکمهٔ تماس را بزن.", badge = "تماس", speak = true)
            is DeviceActionResult.Failure -> appendAssistantMessage(result.messageFa, badge = "تماس", speak = true)
            is DeviceActionResult.NeedsPermission -> appendAssistantMessage(result.messageFa, badge = "تماس", speak = true)
        }
    }

    fun cancelPendingCall() {
        if (_uiState.value.pendingCallConfirmation == null) return
        _uiState.update { it.copy(pendingCallConfirmation = null) }
        appendAssistantMessage("تماس لغو شد.", badge = "لغو تماس", speak = true)
    }

    fun confirmPendingSms() {
        val pending = _uiState.value.pendingSmsConfirmation ?: return
        _uiState.update { it.copy(pendingSmsConfirmation = null) }
        when (val result = actionExecutor.openSmsComposerConfirmed(pending.phoneNumber, pending.messageText)) {
            is DeviceActionResult.Success -> appendAssistantMessage(result.messageFa, badge = "پیامک", speak = true)
            is DeviceActionResult.Failure -> appendAssistantMessage(result.messageFa, badge = "پیامک", speak = true)
            is DeviceActionResult.NeedsPermission -> appendAssistantMessage(result.messageFa, badge = "پیامک", speak = true)
        }
    }

    fun cancelPendingSms() {
        if (_uiState.value.pendingSmsConfirmation == null && _uiState.value.awaitingSmsBody == null) return
        _uiState.update { it.copy(pendingSmsConfirmation = null, awaitingSmsBody = null) }
        appendAssistantMessage("ارسال پیام لغو شد.", badge = "لغو پیام", speak = true)
    }

    fun onContactsPermissionResult(granted: Boolean) {
        val pending = _uiState.value.pendingPermissionAction
        _uiState.update { it.copy(pendingPermissionAction = null) }
        if (granted && pending != null) {
            prepareContactAction(pending.contactNameToRetry, pending.task, pending.messageText)
        } else if (!granted) {
            appendAssistantMessage("مجوز دسترسی به مخاطبین داده نشد.", speak = false)
        }
    }

    fun clearPendingPermission() {
        _uiState.update { it.copy(pendingPermissionAction = null) }
    }

    // Direct quick-action triggers (work even instantaneously with 1 tap)
    fun quickToggleFlashlight() {
        val targetOn = !_uiState.value.isTorchOn
        val res = actionExecutor.setFlashlight(targetOn)
        val msg = when (res) {
            is DeviceActionResult.Success -> res.messageFa
            is DeviceActionResult.Failure -> res.messageFa
            is DeviceActionResult.NeedsPermission -> res.messageFa
        }
        appendAssistantMessage(msg, badge = "چراغ قوه", speak = true)
    }

    fun quickToggleMusic() {
        if (_uiState.value.isMusicPlaying) {
            val res = actionExecutor.stopBuiltInMusic()
            if (res is DeviceActionResult.Success) {
                appendAssistantMessage(res.messageFa, badge = "موزیک", speak = true)
            }
        } else {
            val res = actionExecutor.playMusic()
            val msg = when (res) {
                is DeviceActionResult.Success -> res.messageFa
                is DeviceActionResult.Failure -> res.messageFa
                is DeviceActionResult.NeedsPermission -> res.messageFa
            }
            appendAssistantMessage(msg, badge = "موزیک", speak = true)
        }
    }

    fun quickCallContact(name: String) {
        prepareContactAction(name, ContactTask.CALL)
    }

    fun quickOpenApp(appName: String) {
        val res = actionExecutor.openApp(appName)
        val msg = when (res) {
            is DeviceActionResult.Success -> res.messageFa
            is DeviceActionResult.Failure -> res.messageFa
            is DeviceActionResult.NeedsPermission -> res.messageFa
        }
        appendAssistantMessage(msg, badge = appName, speak = true)
    }

    // Driving Drowsiness Monitor Controls
    fun startDrivingMonitor() {
        alarmLocked = false
        _uiState.update {
            it.copy(
                isDrivingMonitorActive = true,
                isDrowsyAlarmActive = false,
                drowsinessMetrics = DrowsinessMetrics(status = DrivingGuardStatus.ALERT)
            )
        }
    }

    fun stopDrivingMonitor() {
        alarmLocked = false
        alertManager.stopAlarm()
        _uiState.update {
            it.copy(
                isDrivingMonitorActive = false,
                isDrowsyAlarmActive = false,
                drowsinessMetrics = DrowsinessMetrics(status = DrivingGuardStatus.INACTIVE)
            )
        }
    }

    fun isAlarmLocked(): Boolean = alarmLocked

    fun onDrowsinessMetricsUpdated(metrics: DrowsinessMetrics) {
        _uiState.update { it.copy(drowsinessMetrics = metrics) }
    }

    fun onDrowsyAlarmTriggered() {
        if (alarmLocked) return
        alarmLocked = true
        _uiState.update { it.copy(isDrowsyAlarmActive = true) }
        alertManager.startAlarm(_uiState.value.settings.alarmSoundEnabled)
        if (_uiState.value.settings.voiceReplyEnabled) {
            speakAssistant("هشدار! چشمان شما بسته است، لطفاً بیدار شوید و توقف کنید!")
        }
    }

    fun dismissDrowsyAlarm() {
        alarmLocked = false
        alertManager.stopAlarm()
        _uiState.update { it.copy(isDrowsyAlarmActive = false) }
        if (_uiState.value.settings.voiceReplyEnabled) {
            speakAssistant("خوشحالم بیدارید، با احتیاط رانندگی کنید.")
        }
    }

    // Settings Controls
    fun setWakeWordEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setWakeWordEnabled(enabled)
            if (enabled) {
                runCatching { ShinaWakeWordForegroundService.start(getApplication()) }
                    .onFailure { Log.w(TAG, "Background wake service could not start", it) }
                voiceEngine.startWakeWordStandby()
            } else {
                voiceEngine.stopAllListening()
                ShinaWakeWordForegroundService.stop(getApplication())
            }
        }
    }

    fun setVoiceReplyEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setVoiceReplyEnabled(enabled) }
    }

    fun setAlarmSoundEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAlarmSoundEnabled(enabled) }
    }

    fun setDrowsinessThreshold(seconds: Float) {
        viewModelScope.launch { settingsRepository.setDrowsinessThreshold(seconds) }
    }

    private fun speakAssistant(text: String, thenListenForCommand: Boolean = false) {
        runCatching { remoteTtsPlayer?.stop() }
        runCatching { remoteTtsPlayer?.release() }
        remoteTtsPlayer = null
        remoteTtsFile?.delete()
        remoteTtsFile = null
        val gender = _uiState.value.settings.voiceGender
        // Use the phone's installed Persian voice when it has a matching gender-specific voice.
        if (voiceEngine.hasNativeVoiceForGender(gender) || !voiceEngine.isPersianTtsInitialized()) {
            voiceEngine.speak(text, thenListenForCommand)
            return
        }
        // If Persian is missing or only one gender is available, use Shina server's neural Persian voice.
        viewModelScope.launch {
            voiceEngine.beginExternalSpeech(thenListenForCommand)
            try {
                val audioBytes = aiRepository.synthesizePersianSpeech(text, gender)
                val audioFile = File(getApplication<Application>().cacheDir, "shina-voice-${UUID.randomUUID()}.mp3")
                withContext(Dispatchers.IO) { audioFile.writeBytes(audioBytes) }
                remoteTtsFile?.delete()
                remoteTtsFile = audioFile
                remoteTtsPlayer?.release()
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    setDataSource(audioFile.absolutePath)
                    setOnPreparedListener { it.start() }
                    setOnCompletionListener {
                        runCatching { it.release() }
                        if (remoteTtsPlayer === it) remoteTtsPlayer = null
                        remoteTtsFile?.delete()
                        remoteTtsFile = null
                        voiceEngine.finishExternalSpeech()
                    }
                    setOnErrorListener { failedPlayer, _, _ ->
                        runCatching { failedPlayer.release() }
                        if (remoteTtsPlayer === failedPlayer) remoteTtsPlayer = null
                        remoteTtsFile?.delete()
                        remoteTtsFile = null
                        voiceEngine.finishExternalSpeech()
                        true
                    }
                }
                remoteTtsPlayer = player
                player.prepareAsync()
            } catch (e: Exception) {
                Log.w(TAG, "Online Persian TTS failed; falling back to device TTS", e)
                remoteTtsPlayer?.release()
                remoteTtsPlayer = null
                remoteTtsFile?.delete()
                remoteTtsFile = null
                voiceEngine.finishExternalSpeech()
                voiceEngine.speak(text, thenListenForCommand)
            }
        }
    }

    private fun appendAssistantMessage(
        text: String,
        badge: String? = null,
        speak: Boolean = false,
        listenNext: Boolean = false
    ) {
        _uiState.update { state ->
            state.copy(
                messages = (state.messages + ChatMessage(
                    isUser = false,
                    text = text,
                    actionBadge = badge
                )).takeLast(40)
            )
        }
        if (speak && _uiState.value.settings.voiceReplyEnabled) {
            speakAssistant(
                text,
                thenListenForCommand = listenNext || _uiState.value.isHandsFreeConversationActive
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        alertManager.stopAlarm()
        ShinaWakeWordForegroundService.stop(getApplication())
        runCatching { remoteTtsPlayer?.release() }
        remoteTtsPlayer = null
        remoteTtsFile?.delete()
        remoteTtsFile = null
        actionExecutor.release()
        voiceEngine.release()
    }

    private data class EngineSnapshot(
        val listeningMode: ListeningMode,
        val isSpeaking: Boolean,
        val partialText: String,
        val rmsLevel: Float,
        val isHandsFreeConversationActive: Boolean,
        val isTorchOn: Boolean,
        val isMusicPlaying: Boolean,
        val settings: ShinaSettings
    )

    companion object {
        private const val TAG = "ShinaViewModel"
    }
}
