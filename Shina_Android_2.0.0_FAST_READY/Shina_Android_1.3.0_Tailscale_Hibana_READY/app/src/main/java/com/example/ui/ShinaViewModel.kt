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
import com.example.ai.ShinaProviderInfo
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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

data class PendingContactChoice(val candidates: List<ContactCandidate>, val task: ContactTask, val messageText: String? = null)
data class AwaitingSmsBody(val displayName: String, val phoneNumber: String)
data class PendingDevicePermissionAction(
    val permission: String,
    val displayName: String,
    val phoneNumber: String,
    val task: ContactTask,
    val messageText: String? = null
)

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
            text = "سلام عزیزم، من شینا هستم. برای شروع آماده‌ام.",
            actionBadge = "آماده"
        )
    ),
    val pendingPermissionAction: PendingPermissionAction? = null,
    val pendingDevicePermissionAction: PendingDevicePermissionAction? = null,
    val pendingContactChoice: PendingContactChoice? = null,
    val awaitingSmsBody: AwaitingSmsBody? = null,
    val awaitingMusicQuery: Boolean = false,
    val isDrivingMonitorActive: Boolean = false,
    val drowsinessMetrics: DrowsinessMetrics = DrowsinessMetrics(),
    val isDrowsyAlarmActive: Boolean = false,
    val settings: ShinaSettings = ShinaSettings(),
    val isBootstrapping: Boolean = true,
    val startupMessage: String = "در حال آماده‌سازی شینا…",
    val startupProgress: Float = 0.06f,
    val isServerReachable: Boolean = false,
    val isServerConnected: Boolean = false,
    val availableAiProviders: List<ShinaProviderInfo> = emptyList(),
    val selectedAiProviderId: String = "auto",
    val canChooseAiProvider: Boolean = false,
    val isLoadingAiProviders: Boolean = false,
    val showServerLoginDialog: Boolean = true,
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
    @Volatile private var customVoiceCommands: Map<String, String> = emptyMap()
    private val pendingSmsRecipients = mutableMapOf<String, String>()
    private var remoteTtsPlayer: MediaPlayer? = null
    private var remoteTtsFile: File? = null

    init {
        observeEngineFlows()
        observeVoiceEvents()
        observeSmsResults()
        observeLearnedVoiceCommands()
        runStartupBootstrap()
    }

    private fun observeLearnedVoiceCommands() {
        viewModelScope.launch {
            settingsRepository.customVoiceCommandsFlow.collect { commands ->
                customVoiceCommands = commands
                voiceEngine.setLearnedQuickPhrases(commands.keys.toList())
            }
        }
    }

    /**
     * Startup checks local preferences, cached sign-in and backend health.
     * It does not claim to download models or music files; no such catalog API is configured.
     */
    private fun runStartupBootstrap() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBootstrapping = true,
                    startupMessage = "در حال بارگیری تنظیمات و آماده‌سازی صدا…",
                    startupProgress = 0.18f
                )
            }

            val settings = runCatching { settingsRepository.settingsFlow.first() }
                .getOrDefault(ShinaSettings())
            voiceEngine.setVoiceGender(settings.voiceGender)
            val storedCommands = runCatching { settingsRepository.customVoiceCommandsFlow.first() }
                .getOrDefault(emptyMap())
            customVoiceCommands = storedCommands
            voiceEngine.setLearnedQuickPhrases(storedCommands.keys.toList())

            _uiState.update {
                it.copy(
                    settings = settings,
                    startupMessage = "در حال بررسی نشست ذخیره‌شده…",
                    startupProgress = 0.42f
                )
            }
            val cachedSession = runCatching { aiRepository.hasCachedSession() }.getOrDefault(false)

            _uiState.update {
                it.copy(
                    startupMessage = "در حال بررسی اتصال امن به سرور شینا…",
                    startupProgress = 0.68f
                )
            }
            val serverReachable = withTimeoutOrNull(4_000L) {
                aiRepository.checkServerHealth()
            } ?: false

            val hasSession = if (cachedSession) {
                if (serverReachable) {
                    // A timeout cannot be interpreted as proof of authentication.
                    withTimeoutOrNull(4_000L) {
                        aiRepository.hasServerSession()
                    } ?: false
                } else {
                    true
                }
            } else {
                false
            }

            val savedProviderId = runCatching { settingsRepository.selectedAiProviderIdFlow.first() }.getOrDefault("auto")
            val providerCatalog = if (serverReachable && hasSession) {
                try {
                    withTimeoutOrNull(4_500L) { aiRepository.fetchProviders() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w(TAG, "Could not load Shina provider catalog during startup", error)
                    null
                }
            } else null
            val providers = providerCatalog?.providers.orEmpty()
            val canChooseProvider = providerCatalog?.canChooseProvider == true
            val selectedProviderId = when {
                !canChooseProvider -> "auto"
                savedProviderId == "auto" -> "auto"
                providers.any { it.id == savedProviderId } -> savedProviderId
                else -> "auto"
            }

            if (!_uiState.value.isBootstrapping) return@launch

            _uiState.update {
                it.copy(
                    isBootstrapping = false,
                    startupProgress = 1f,
                    startupMessage = when {
                        serverReachable && hasSession -> "اتصال و تنظیمات آماده است."
                        serverReachable -> "سرور در دسترس است؛ ورود به حساب لازم است."
                        hasSession -> "اینترنت در دسترس نیست؛ حالت محلی فعال می‌شود."
                        else -> "آماده‌سازی محلی انجام شد؛ برای چت آنلاین می‌توانی وارد شوی."
                    },
                    isServerReachable = serverReachable,
                    isServerConnected = serverReachable && hasSession,
                    availableAiProviders = providers,
                    selectedAiProviderId = selectedProviderId,
                    canChooseAiProvider = canChooseProvider,
                    isLoadingAiProviders = false,
                    showServerLoginDialog = !hasSession
                )
            }
        }
    }

    fun continueStartupOffline() {
        viewModelScope.launch {
            // Offline mode is available only to a user who has previously completed OTP login.
            // A cached authenticated session is required; this button must never create an anonymous session.
            val hasAuthenticatedSession = runCatching {
                aiRepository.hasCachedSession()
            }.getOrDefault(false)
            if (!hasAuthenticatedSession) {
                _uiState.update {
                    it.copy(
                        isBootstrapping = false,
                        isServerConnected = false,
                        showServerLoginDialog = true,
                        startupProgress = 1f,
                        startupMessage = "برای فعال‌کردن شینا، ابتدا شماره موبایل و کد پیامکی را تأیید کن."
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    isBootstrapping = false,
                    isServerReachable = false,
                    isServerConnected = false,
                    showServerLoginDialog = false,
                    startupProgress = 1f,
                    startupMessage = "نشست قبلی تأیید شده؛ امکانات محلی آفلاین فعال‌اند."
                )
            }
            appendAssistantMessage(
                "اتصال اینترنت در دسترس نیست. چون قبلاً وارد حساب شده‌ای، فقط فرمان‌های محلی آفلاین فعال‌اند؛ چت هوش مصنوعی آنلاین پس از اتصال دوباره فعال می‌شود.",
                badge = "حالت آفلاین",
                speak = false
            )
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
                        val spoken = DeviceActionExecutor.normalizePersian(event.text).lowercase().trim()
                        val commandText = if (event.triggeredByWakeWord &&
                            spoken in listOf("چیه", "چی هستی", "کی هستی", "اسم تو چیه", "خودت رو معرفی کن")
                        ) "شینا $spoken" else event.text
                        submitUserInput(commandText, fromVoice = true)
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

    private fun observeSmsResults() {
        viewModelScope.launch {
            actionExecutor.smsSendStatuses.collect { status ->
                val recipient = pendingSmsRecipients.remove(status.operationId) ?: "مخاطب"
                val reply = if (status.succeeded) {
                    "پیامک به «$recipient» با موفقیت توسط سیستم تلفن برای ارسال به شبکهٔ اپراتور پذیرفته شد. گزارش تحویل نهایی به گوشی مقصد ممکن است در دسترس نباشد."
                } else {
                    "ارسال پیامک به «$recipient» ناموفق بود. ${status.messageFa}"
                }
                appendAssistantMessage(
                    reply,
                    badge = if (status.succeeded) "ارسال پیامک" else "خطای پیامک",
                    speak = true
                )
            }
        }
    }

    fun speakWelcomeGreeting() {
        speakAssistant("سلام عزیزم، خوش اومدی. شینا آمادهٔ شنیدن و همراهیته.")
    }

    fun selectAiProvider(providerId: String) {
        val state = _uiState.value
        if (!state.canChooseAiProvider) return
        if (providerId != "auto" && state.availableAiProviders.none { it.id == providerId }) return
        _uiState.update { it.copy(selectedAiProviderId = providerId) }
        viewModelScope.launch {
            runCatching { settingsRepository.saveSelectedAiProviderId(providerId) }
                .onFailure { Log.w(TAG, "Could not save selected AI provider", it) }
        }
    }

    fun refreshAiProviders() {
        if (!_uiState.value.isServerConnected) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingAiProviders = true) }
            try {
                val catalog = aiRepository.fetchProviders()
                val saved = settingsRepository.selectedAiProviderIdFlow.first()
                val selected = if (catalog.canChooseProvider && catalog.providers.any { it.id == saved }) saved else "auto"
                _uiState.update {
                    it.copy(
                        availableAiProviders = catalog.providers,
                        canChooseAiProvider = catalog.canChooseProvider,
                        selectedAiProviderId = selected,
                        isLoadingAiProviders = false
                    )
                }
                settingsRepository.saveSelectedAiProviderId(selected)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Could not refresh Shina provider catalog", error)
                _uiState.update { it.copy(isLoadingAiProviders = false) }
            }
        }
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
                refreshAiProviders()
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
                refreshAiProviders()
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
            "بله عزیزم؟",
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
        val mentionsVolume = listOf("صدا", "ولوم").any { it in normalized }
        val wantsMusicVolumeUp = mentionsMusic && mentionsVolume &&
            listOf("زیاد", "بیشتر", "بالا", "بلندتر").any { it in normalized }
        val wantsMusicVolumeDown = mentionsMusic && mentionsVolume &&
            listOf("کم", "کمتر", "پایین", "آهسته‌تر").any { it in normalized }
        val wantsMusicNext = listOf(
            "آهنگ بعدی", "موزیک بعدی", "موسیقی بعدی",
            "بعدی رو بذار", "بعدی رو بزار", "برو آهنگ بعد"
        ).any { it in normalized }
        val wantsMusicPrevious = listOf(
            "آهنگ قبلی", "موزیک قبلی", "موسیقی قبلی",
            "قبلی رو بذار", "قبلی رو بزار", "آهنگ قبل"
        ).any { it in normalized }
        val wantsMusicStop = mentionsMusic &&
            listOf("توقف", "قطع", "متوقف", "خاموش").any { it in normalized }
        val wantsMusicStart = mentionsMusic && (
            listOf("پخش", "بذار", "بزار", "شروع", "میخوام", "می خواهم", "می‌خوام").any { it in normalized }
        )

        if (!wantsFlashlightOn && !wantsFlashlightOff && !wantsMusicStop &&
            !wantsMusicStart && !wantsMusicNext && !wantsMusicPrevious &&
            !wantsMusicVolumeUp && !wantsMusicVolumeDown
        ) {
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
            wantsMusicVolumeUp -> {
                result = actionExecutor.adjustMusicVolume(increase = true)
                badge = "صدای موسیقی"
            }
            wantsMusicVolumeDown -> {
                result = actionExecutor.adjustMusicVolume(increase = false)
                badge = "صدای موسیقی"
            }
            wantsMusicStop -> {
                result = actionExecutor.stopBuiltInMusic()
                badge = "موزیک"
            }
            wantsMusicNext -> {
                result = actionExecutor.skipToNextTrack()
                badge = "آهنگ بعدی"
            }
            wantsMusicPrevious -> {
                result = actionExecutor.skipToPreviousTrack()
                badge = "آهنگ قبلی"
            }
            else -> {
                var queryText = normalized
                listOf("شینا", "لطفا", "لطفاً", "یک", "یه", "برام", "برای من", "آهنگ", "موزیک", "موسیقی", "پخش", "بذار", "بزار", "شروع", "کن", "میخوام", "می خواهم", "می‌خوام").forEach { noise ->
                    queryText = queryText.replace(Regex("(?:^|\\s)${Regex.escape(noise)}(?=\\s|$)"), " ")
                }
                val musicQuery = queryText.replace(Regex("\\s+"), " ").trim().takeIf { it.length >= 2 }
                result = actionExecutor.playMusic(musicQuery)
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

    private fun normalizeShortcutPhrase(rawText: String): String {
        var value = DeviceActionExecutor.normalizePersian(rawText).lowercase()
            .replace("‌", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        value = value.removePrefix("شینا ").trim()
        return value
    }

    /** Accept explicit teaching syntax with a spoken/punctuated boundary between trigger and action. */
    private fun parseTeachRequest(rawText: String): Pair<String, String>? {
        val text = normalizeShortcutPhrase(rawText)
        val prefix = "(?:لطفا\\s+)?(?:یاد بگیر|یادت بده|آموزش بده|به خاطر بسپار)\\s+(?:که\\s+)?(?:هر وقت\\s+)?وقتی\\s+"
        val patterns = listOf(
            Regex("""^${prefix}(?:به من )?(?:گفتم|بگم|بگویم|میگم|می گم)\s+(.+?)\s*[،,:]\s*(.+)$"""),
            Regex("""^${prefix}(.+?)\s+(?:بهت )?(?:گفتم|بگم|بگویم|میگم|می گم)\s*[،,:]\s*(.+)$"""),
            Regex("""^${prefix}(?:به من )?(?:گفتم|بگم|بگویم|میگم|می گم)\s+(.+?)\s+(?:بعدش|سپس|اون وقت|آن وقت)\s+(.+)$"""),
            Regex("""^${prefix}(?:به من )?(?:گفتم|بگم|بگویم|میگم|می گم)\s+(.+?)\s+(?:این کار رو انجام بده|این کار را انجام بده|انجام بده|اجرا کن)\s+(.+)$""")
        )
        val match = patterns.firstNotNullOfOrNull { it.find(text) }
        if (match != null) {
            val trigger = normalizeShortcutPhrase(match.groupValues[1])
            var action = match.groupValues[2].trim()
            action = action.replace(Regex("^(?:این کار رو انجام بده|این کار را انجام بده|انجام بده|اجرا کن)\\s*"), "").trim()
            if (trigger.isNotBlank() && action.isNotBlank()) return trigger to action
        }

        // Speech engines often omit punctuation; recognize a known safe command suffix.
        val withoutDelimiter = Regex("""^${prefix}(?:به من )?(?:گفتم|بگم|بگویم|میگم|می گم)\s+(.+)$""")
            .find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val knownActions = listOf(
            "صدای موسیقی رو زیاد کن", "صدای موسیقی را زیاد کن", "صدای موسیقی رو کم کن", "صدای موسیقی را کم کن",
            "چراغ قوه رو روشن کن", "چراغ قوه را روشن کن", "چراغ قوه رو خاموش کن", "چراغ قوه را خاموش کن",
            "حالت رانندگی رو فعال کن", "حالت رانندگی را فعال کن",
            "تلگرام رو باز کن", "اینستاگرام رو باز کن", "واتساپ رو باز کن", "نشان رو باز کن",
            "آهنگ پخش کن", "موزیک پخش کن", "موسیقی پخش کن", "آهنگ بذار", "آهنگ بزار",
            "آهنگ بعدی", "موزیک بعدی", "موسیقی بعدی", "آهنگ قبلی", "موزیک قبلی", "موسیقی قبلی"
        )
        val action = knownActions.firstOrNull { withoutDelimiter.endsWith(it) } ?: return null
        val trigger = normalizeShortcutPhrase(withoutDelimiter.removeSuffix(action))
        return if (trigger.isNotBlank()) trigger to action else null
    }

    private suspend fun saveTaughtVoiceCommand(trigger: String, action: String): Boolean {
        val normalizedTrigger = normalizeShortcutPhrase(trigger)
        if (normalizedTrigger.length !in 2..40 || normalizedTrigger.startsWith("شینا")) return false
        val reserved = listOf("متوقف شو", "دیگه گوش نده", "با تو نیستم", "با شما نیستم", "شینا")
        if (reserved.any { normalizedTrigger == it || normalizedTrigger.contains(it) }) return false
        if (action.length !in 2..100 || !aiRepository.supportsOfflineShortcutCommand(action)) return false
        settingsRepository.saveCustomVoiceCommand(normalizedTrigger, action)
        customVoiceCommands = customVoiceCommands + (normalizedTrigger to action)
        voiceEngine.setLearnedQuickPhrases(customVoiceCommands.keys.toList())
        return true
    }
    private fun handleOfflineQuickReply(rawText: String, normalized: String, fromVoice: Boolean): Boolean {
        val reply = when {
            listOf("شینا چیه", "شینا چی هستی", "تو کی هستی", "اسم تو چیه", "خودت رو معرفی کن").any { normalized.contains(it) } ->
                "من شینا هستم؛ دستیار هوشمند فارسی‌زبانت برای گفت‌وگو، فرمان‌های گوشی و همراهی روزانه. بعضی کارها را بدون اینترنت هم انجام می‌دهم."
            listOf("ساعت چنده", "ساعت چند است", "الان ساعت چنده").any { normalized.contains(it) } -> {
                val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale("fa", "IR")).format(java.util.Date())
                "الان ساعت $time است."
            }
            normalized == "سلام" || normalized == "سلام شینا" -> "سلام عزیزم، من اینجام. بگو چه کاری انجام بدم."
            else -> null
        } ?: return false
        _uiState.update { state ->
            state.copy(
                aiState = AiCallState.Idle,
                messages = (state.messages + ChatMessage(isUser = true, text = rawText)).takeLast(40)
            )
        }
        appendAssistantMessage(reply, badge = "پاسخ سریع آفلاین", speak = fromVoice, listenNext = fromVoice)
        return true
    }
    fun submitUserInput(rawText: String, fromVoice: Boolean = false, allowLearnedShortcut: Boolean = true) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return

        // Normalize voice text once so deterministic phone controls do not wait for the AI server.
        val normalized = DeviceActionExecutor.normalizePersian(trimmed).lowercase()

        // Acknowledge that the user was speaking to someone else, then return to wake standby.
        if (fromVoice && listOf("با تو نیستم", "با شما نیستم", "با شینا نیستم").any { it in normalized }) {
            _uiState.update { it.copy(isHandsFreeConversationActive = false) }
            if (_uiState.value.settings.wakeWordEnabled) {
                runCatching { ShinaWakeWordForegroundService.start(getApplication()) }
                voiceEngine.startWakeWordStandby()
            } else {
                voiceEngine.stopAllListening()
                ShinaWakeWordForegroundService.stop(getApplication())
            }
            appendAssistantMessage("باشه عزیزم.", badge = "بازگشت به انتظار", speak = true)
            return
        }

        // Explicit stop phrases disable listening and its persistent service until re-enabled.
        val stopListeningPhrases = listOf(
            "متوقف شو", "متوقف شو شینا", "شنیدن رو متوقف کن", "شنیدن را متوقف کن",
            "دیگه گوش نده", "دیگه نشنو", "ساکت شو شینا", "شینا خاموش شو",
            "توقف شنیدن", "شنیدن متوقف شود"
        )
        if (fromVoice && stopListeningPhrases.any { it in normalized }) {
            setWakeWordEnabled(false)
            voiceEngine.stopAllListening()
            ShinaWakeWordForegroundService.stop(getApplication())
            _uiState.update { it.copy(isHandsFreeConversationActive = false) }
            appendAssistantMessage("باشه.", badge = "شنیدن متوقف شد", speak = true)
            return
        }
        if (allowLearnedShortcut) {
            val training = parseTeachRequest(trimmed)
            if (training != null) {
                viewModelScope.launch {
                    val saved = runCatching { saveTaughtVoiceCommand(training.first, training.second) }.getOrDefault(false)
                    if (saved) {
                        appendAssistantMessage("یاد گرفتم. از این به بعد وقتی بگویی «${training.first}»، فرمان «${training.second}» را روی همین گوشی اجرا می‌کنم.",
                            badge = "آموزش فرمان",
                            speak = fromVoice
                        )
                    } else {
                        appendAssistantMessage("این فرمان برای آموزش محلی پشتیبانی نمی‌شود. فعلاً فقط فرمان‌های امن گوشی مثل موسیقی، صدا، چراغ‌قوه، بازکردن برنامه و حالت رانندگی قابل ذخیره‌اند.",
                            badge = "آموزش ناموفق",
                            speak = fromVoice
                        )
                    }
                }
                return
            }

            val shortcutText = normalizeShortcutPhrase(trimmed)
            val learnedAction = customVoiceCommands.entries.firstOrNull { (trigger, _) ->
                shortcutText == trigger || shortcutText.endsWith(" $trigger")
            }?.value
            if (learnedAction != null) {
                submitUserInput(learnedAction, fromVoice = fromVoice, allowLearnedShortcut = false)
                return
            }
        }

        if (handleOfflineQuickReply(trimmed, normalized, fromVoice)) return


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

                val providerId = _uiState.value.selectedAiProviderId
                val parsed = aiRepository.processCommand(trimmed, historyPairs, providerId)
                _uiState.update { it.copy(aiState = AiCallState.Idle) }
                executeParsedResponse(parsed.action, parsed.target, parsed.replyFa, parsed.content, parsed.providerName, parsed.model)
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
        content: String? = null,
        providerName: String? = null,
        model: String? = null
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
            ShinaIntentAction.VOLUME_UP -> {
                val result = actionExecutor.adjustMusicVolume(increase = true)
                val reply = when (result) {
                    is DeviceActionResult.Success -> result.messageFa
                    is DeviceActionResult.Failure -> result.messageFa
                    is DeviceActionResult.NeedsPermission -> result.messageFa
                }
                appendAssistantMessage(reply, badge = "صدای موسیقی", speak = true)
            }
            ShinaIntentAction.VOLUME_DOWN -> {
                val result = actionExecutor.adjustMusicVolume(increase = false)
                val reply = when (result) {
                    is DeviceActionResult.Success -> result.messageFa
                    is DeviceActionResult.Failure -> result.messageFa
                    is DeviceActionResult.NeedsPermission -> result.messageFa
                }
                appendAssistantMessage(reply, badge = "صدای موسیقی", speak = true)
            }
            ShinaIntentAction.NEXT_TRACK -> {
                val result = actionExecutor.skipToNextTrack()
                val reply = when (result) {
                    is DeviceActionResult.Success -> result.messageFa
                    is DeviceActionResult.Failure -> result.messageFa
                    is DeviceActionResult.NeedsPermission -> result.messageFa
                }
                appendAssistantMessage(reply, badge = "آهنگ بعدی", speak = true)
            }
            ShinaIntentAction.PREVIOUS_TRACK -> {
                val result = actionExecutor.skipToPreviousTrack()
                val reply = when (result) {
                    is DeviceActionResult.Success -> result.messageFa
                    is DeviceActionResult.Failure -> result.messageFa
                    is DeviceActionResult.NeedsPermission -> result.messageFa
                }
                appendAssistantMessage(reply, badge = "آهنگ قبلی", speak = true)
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
                val providerBadge = listOfNotNull(providerName, model?.takeIf { it.isNotBlank() })
                    .distinct().joinToString(" · ").take(48).ifBlank { "هوش مصنوعی" }
                appendAssistantMessage(aiReplyFa, badge = providerBadge, speak = true)
            }
        }
    }

    private fun prepareContactAction(contactName: String, task: ContactTask, messageText: String? = null) {
        when (val result = actionExecutor.lookupContact(contactName)) {
            is ContactLookupResult.Found -> {
                when (task) {
                    ContactTask.CALL -> performDirectCall(result.displayName, result.phoneNumber)
                    ContactTask.SMS -> {
                        if (messageText.isNullOrBlank()) {
                            _uiState.update { it.copy(awaitingSmsBody = AwaitingSmsBody(result.displayName, result.phoneNumber)) }
                            appendAssistantMessage(
                                "مخاطب «${result.displayName}» را پیدا کردم. متن پیام چیه؟",
                                badge = "متن پیام",
                                speak = true,
                                listenNext = true
                            )
                        } else {
                            performDirectSms(result.displayName, result.phoneNumber, messageText)
                        }
                    }
                }
            }
            is ContactLookupResult.Ambiguous -> {
                _uiState.update {
                    it.copy(pendingContactChoice = PendingContactChoice(result.candidates, task, messageText))
                }
                appendAssistantMessage(
                    "چند مخاطب با این نام پیدا کردم. از پنجرهٔ انتخاب، شخص درست را انتخاب کن.",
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

    private fun performDirectCall(displayName: String, phoneNumber: String) {
        when (val result = actionExecutor.callNumber(phoneNumber)) {
            is DeviceActionResult.Success ->
                appendAssistantMessage("در حال برقراری تماس مستقیم با «$displayName» هستم.", badge = "تماس", speak = true)
            is DeviceActionResult.NeedsPermission -> {
                _uiState.update {
                    it.copy(
                        pendingDevicePermissionAction = PendingDevicePermissionAction(
                            permission = result.permission,
                            displayName = displayName,
                            phoneNumber = phoneNumber,
                            task = ContactTask.CALL
                        )
                    )
                }
                appendAssistantMessage(
                    "برای تماس مستقیم با «$displayName»، مجوز تماس تلفنی اندروید را بده.",
                    badge = "مجوز تماس",
                    speak = false
                )
            }
            is DeviceActionResult.Failure -> appendAssistantMessage(result.messageFa, badge = "تماس", speak = true)
        }
    }

    private fun performDirectSms(displayName: String, phoneNumber: String, messageText: String) {
        val cleanText = messageText.trim()
        if (cleanText.isBlank()) {
            appendAssistantMessage("متن پیام خالی است. متن پیام را بگو تا ارسال کنم.", badge = "متن پیام", speak = true, listenNext = true)
            _uiState.update { it.copy(awaitingSmsBody = AwaitingSmsBody(displayName, phoneNumber)) }
            return
        }

        val operationId = UUID.randomUUID().toString()
        pendingSmsRecipients[operationId] = displayName
        when (val result = actionExecutor.sendSms(phoneNumber, cleanText, operationId)) {
            is DeviceActionResult.Success -> appendAssistantMessage(
                "در حال ارسال پیامک به «$displayName» هستم؛ نتیجهٔ واقعی ارسال را بررسی می‌کنم.",
                badge = "در حال ارسال",
                speak = false
            )
            is DeviceActionResult.NeedsPermission -> {
                pendingSmsRecipients.remove(operationId)
                _uiState.update {
                    it.copy(
                        pendingDevicePermissionAction = PendingDevicePermissionAction(
                            permission = result.permission,
                            displayName = displayName,
                            phoneNumber = phoneNumber,
                            task = ContactTask.SMS,
                            messageText = cleanText
                        )
                    )
                }
                appendAssistantMessage(
                    "برای ارسال مستقیم پیامک به «$displayName»، مجوز پیامک اندروید را بده.",
                    badge = "مجوز پیامک",
                    speak = false
                )
            }
            is DeviceActionResult.Failure -> {
                pendingSmsRecipients.remove(operationId)
                appendAssistantMessage(result.messageFa, badge = "پیامک", speak = true)
            }
        }
    }

    private fun handlePendingCommandInput(trimmed: String, normalized: String): Boolean {
        val isCancel = listOf("لغو", "نه", "خیر", "بیخیال", "بی خیال", "انصراف", "پشیمان شدم")
            .any { normalized == it || normalized.startsWith("$it ") }

        val awaitingSms = _uiState.value.awaitingSmsBody
        if (awaitingSms != null) {
            _uiState.update {
                it.copy(
                    awaitingSmsBody = null,
                    messages = (it.messages + ChatMessage(isUser = true, text = trimmed)).takeLast(40)
                )
            }
            if (isCancel) {
                appendAssistantMessage("نوشتن پیام لغو شد.", badge = "لغو پیام", speak = true)
            } else if (trimmed.isBlank()) {
                _uiState.update { it.copy(awaitingSmsBody = awaitingSms) }
                appendAssistantMessage("متن پیام خالی است؛ لطفاً متن پیام را بگو.", badge = "متن پیام", speak = true, listenNext = true)
            } else {
                performDirectSms(awaitingSms.displayName, awaitingSms.phoneNumber, trimmed)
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
            ContactTask.CALL -> performDirectCall(candidate.displayName, candidate.phoneNumber)
            ContactTask.SMS -> {
                if (pending.messageText.isNullOrBlank()) {
                    _uiState.update { it.copy(awaitingSmsBody = AwaitingSmsBody(candidate.displayName, candidate.phoneNumber)) }
                    appendAssistantMessage(
                        "مخاطب «${candidate.displayName}» انتخاب شد. متن پیام چیه؟",
                        badge = "متن پیام",
                        speak = true,
                        listenNext = true
                    )
                } else {
                    performDirectSms(candidate.displayName, candidate.phoneNumber, pending.messageText)
                }
            }
        }
    }

    fun cancelContactChoice() {
        if (_uiState.value.pendingContactChoice == null) return
        _uiState.update { it.copy(pendingContactChoice = null) }
        appendAssistantMessage("انتخاب مخاطب لغو شد.", badge = "لغو", speak = true)
    }

    fun onDevicePermissionResult(granted: Boolean) {
        val pending = _uiState.value.pendingDevicePermissionAction ?: return
        _uiState.update { it.copy(pendingDevicePermissionAction = null) }
        if (!granted) {
            val action = if (pending.task == ContactTask.CALL) "تماس" else "ارسال پیامک"
            appendAssistantMessage("مجوز لازم برای $action داده نشد؛ عملی انجام نشد.", badge = "مجوز رد شد", speak = true)
            return
        }
        when (pending.task) {
            ContactTask.CALL -> performDirectCall(pending.displayName, pending.phoneNumber)
            ContactTask.SMS -> performDirectSms(pending.displayName, pending.phoneNumber, pending.messageText.orEmpty())
        }
    }

    fun cancelPendingSms() {
        if (_uiState.value.awaitingSmsBody == null) return
        _uiState.update { it.copy(awaitingSmsBody = null) }
        appendAssistantMessage("نوشتن پیام لغو شد.", badge = "لغو پیام", speak = true)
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
