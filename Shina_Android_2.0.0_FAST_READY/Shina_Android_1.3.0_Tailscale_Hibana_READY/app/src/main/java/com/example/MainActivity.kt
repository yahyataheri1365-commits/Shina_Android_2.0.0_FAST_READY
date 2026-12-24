package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Build
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.ShinaTab
import com.example.ui.ShinaViewModel
import com.example.ui.screens.CommandsSettingsScreen
import com.example.ui.screens.DrivingGuardScreen
import com.example.ui.screens.ShinaAssistantScreen
import com.example.ui.screens.PhoneLoginScreen
import com.example.ui.screens.StartupReadinessScreen
import com.example.ui.theme.ShinaCardSurface
import com.example.ui.theme.ShinaCyan
import com.example.ui.theme.ShinaCyanContainer
import com.example.ui.theme.ShinaMidnightSurface
import com.example.ui.theme.ShinaTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI or ViewModel creation
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            ShinaTheme {
                ShinaRootApp()
            }
        }
    }
}

@Composable
fun ShinaRootApp(
    viewModel: ShinaViewModel = viewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var serverUsername by remember { mutableStateOf("") }
    var serverPassword by remember { mutableStateOf("") }
    var serverPhone by remember { mutableStateOf("") }
    var serverOtpCode by remember { mutableStateOf("") }
    var otpResendSeconds by remember { mutableStateOf(0) }

    LaunchedEffect(uiState.isBootstrapping, uiState.showServerLoginDialog) {
        if (!uiState.isBootstrapping && !uiState.showServerLoginDialog) {
            viewModel.speakWelcomeGreeting()
        }
    }

    LaunchedEffect(uiState.serverLoginInfo) {
        if (!uiState.serverLoginInfo.isNullOrBlank()) {
            otpResendSeconds = 60
            while (otpResendSeconds > 0) {
                delay(1_000)
                otpResendSeconds -= 1
            }
        }
    }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    var pendingHandsFreeStart by remember { mutableStateOf(false) }
    var pendingWakeEnable by remember { mutableStateOf(false) }
    var suppressAutoWakeOnce by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        when {
            granted && pendingHandsFreeStart -> {
                pendingHandsFreeStart = false
                suppressAutoWakeOnce = true
                viewModel.startHandsFreeConversation()
            }
            granted && pendingWakeEnable -> {
                pendingWakeEnable = false
                suppressAutoWakeOnce = true
                viewModel.setWakeWordEnabled(true)
            }
            else -> {
                pendingHandsFreeStart = false
                pendingWakeEnable = false
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            android.widget.Toast.makeText(
                context,
                "اعلان دائمی ممکن است در فهرست اعلان‌ها نمایش داده نشود؛ کنترل سرویس در تنظیمات شینا باقی می‌ماند.",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            viewModel.startDrivingMonitor()
        }
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onContactsPermissionResult(granted)
    }

    val devicePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onDevicePermissionResult(granted)
    }

    // Microphone access is requested only after the user explicitly enables wake-word
    // listening or starts a hands-free session. SMS login alone never opens the microphone prompt.

    // Resume a previously user-enabled wake-word session only while the app is visible.
    // The preference now defaults to OFF; granting microphone permission alone never opts in.
    LaunchedEffect(hasMicPermission, uiState.settings.wakeWordEnabled) {
        if (hasMicPermission && uiState.settings.wakeWordEnabled) {
            if (suppressAutoWakeOnce) {
                suppressAutoWakeOnce = false
            } else {
                viewModel.onMicPermissionGranted(autoStartWakeWord = true)
            }
        }
    }

    // Trigger contacts permission prompt seamlessly when user asks to call a contact
    LaunchedEffect(uiState.pendingPermissionAction) {
        val pending = uiState.pendingPermissionAction
        if (pending != null) {
            contactsPermissionLauncher.launch(pending.permission)
        }
    }

    LaunchedEffect(uiState.pendingDevicePermissionAction) {
        val pending = uiState.pendingDevicePermissionAction
        if (pending != null) {
            devicePermissionLauncher.launch(pending.permission)
        }
    }

    // Re-arm the selected wake-word session whenever the Activity returns to the foreground.
    // The persistent notification remains visible while Android allows microphone FGS operation.
    val activityLifecycleOwner = context as? LifecycleOwner
    DisposableEffect(
        activityLifecycleOwner,
        hasMicPermission,
        uiState.settings.wakeWordEnabled,
        uiState.isHandsFreeConversationActive
    ) {
        val observer = LifecycleEventObserver { _, event ->
            if (
                event == Lifecycle.Event.ON_RESUME &&
                hasMicPermission &&
                uiState.settings.wakeWordEnabled &&
                !uiState.isHandsFreeConversationActive
            ) {
                viewModel.onMicPermissionGranted(autoStartWakeWord = true)
            }
        }
        activityLifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose {
            activityLifecycleOwner?.lifecycle?.removeObserver(observer)
        }
    }

    // BackHandler returns from secondary tabs to Shina Assistant home
    BackHandler(enabled = uiState.selectedTab != ShinaTab.ASSISTANT) {
        viewModel.selectTab(ShinaTab.ASSISTANT)
    }

    if (uiState.isBootstrapping) {
        StartupReadinessScreen(
            message = uiState.startupMessage,
            progress = uiState.startupProgress,
            onContinueOffline = { viewModel.continueStartupOffline() }
        )
    } else if (uiState.showServerLoginDialog) {
        PhoneLoginScreen(
            phone = serverPhone,
            otpCode = serverOtpCode,
            otpSent = uiState.serverOtpSent,
            isLoading = uiState.serverLoginLoading,
            infoMessage = uiState.serverLoginInfo,
            errorMessage = uiState.serverLoginError,
            resendSeconds = otpResendSeconds,
            onPhoneChange = { serverPhone = it },
            onOtpChange = { serverOtpCode = it },
            onRequestOtp = { viewModel.requestServerOtp(serverPhone) },
            onVerifyOtp = { viewModel.verifyServerOtp(serverPhone, serverOtpCode) },
            onResendOtp = {
                serverOtpCode = ""
                viewModel.requestServerOtp(serverPhone)
            },
            onChangePhone = {
                serverOtpCode = ""
                viewModel.resetServerOtp()
            },
            onContinueOffline = {
                serverOtpCode = ""
                viewModel.resetServerOtp()
                viewModel.continueStartupOffline()
            }
        )
    } else {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            NavigationBar(
                containerColor = ShinaMidnightSurface,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                NavigationBarItem(
                    selected = uiState.selectedTab == ShinaTab.ASSISTANT,
                    onClick = { viewModel.selectTab(ShinaTab.ASSISTANT) },
                    icon = {
                        Icon(
                            imageVector = if (uiState.selectedTab == ShinaTab.ASSISTANT) {
                                Icons.Filled.GraphicEq
                            } else {
                                Icons.Outlined.GraphicEq
                            },
                            contentDescription = null
                        )
                    },
                    label = { Text(stringResource(R.string.tab_assistant)) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = ShinaCyan,
                        selectedTextColor = ShinaCyan,
                        indicatorColor = ShinaCyanContainer
                    ),
                    modifier = Modifier.testTag("nav_assistant")
                )

                NavigationBarItem(
                    selected = uiState.selectedTab == ShinaTab.DRIVING_GUARD,
                    onClick = { viewModel.selectTab(ShinaTab.DRIVING_GUARD) },
                    icon = {
                        Icon(
                            imageVector = if (uiState.selectedTab == ShinaTab.DRIVING_GUARD) {
                                Icons.Filled.DirectionsCar
                            } else {
                                Icons.Outlined.DirectionsCar
                            },
                            contentDescription = null
                        )
                    },
                    label = { Text(stringResource(R.string.tab_driving_guard)) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = ShinaCyan,
                        selectedTextColor = ShinaCyan,
                        indicatorColor = ShinaCyanContainer
                    ),
                    modifier = Modifier.testTag("nav_driving_guard")
                )

                NavigationBarItem(
                    selected = uiState.selectedTab == ShinaTab.COMMANDS,
                    onClick = { viewModel.selectTab(ShinaTab.COMMANDS) },
                    icon = {
                        Icon(
                            imageVector = if (uiState.selectedTab == ShinaTab.COMMANDS) {
                                Icons.Filled.Tune
                            } else {
                                Icons.Outlined.Tune
                            },
                            contentDescription = null
                        )
                    },
                    label = { Text(stringResource(R.string.tab_commands)) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = ShinaCyan,
                        selectedTextColor = ShinaCyan,
                        indicatorColor = ShinaCyanContainer
                    ),
                    modifier = Modifier.testTag("nav_commands")
                )
            }
        }
    ) { innerPadding ->
        when (uiState.selectedTab) {
            ShinaTab.ASSISTANT -> ShinaAssistantScreen(
                uiState = uiState,
                hasMicPermission = hasMicPermission,
                onRequestMicPermission = {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onOrbClick = { viewModel.toggleListening() },
                onWakeWordDemoClick = { viewModel.triggerWakeWordDemo() },
                onSendTextCommand = { viewModel.submitUserInput(it) },
                onProviderSelected = { viewModel.selectAiProvider(it) },
                onCloudLoginClick = { viewModel.openServerLoginDialog() },
                onToggleHandsFree = {
                    if (uiState.isHandsFreeConversationActive) {
                        viewModel.stopHandsFreeConversation()
                    } else if (!hasMicPermission) {
                        pendingHandsFreeStart = true
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        viewModel.startHandsFreeConversation()
                    }
                },
                onVoiceGenderChanged = { viewModel.setVoiceGender(it) },
                onToggleFlashlight = { viewModel.quickToggleFlashlight() },
                onToggleMusic = { viewModel.quickToggleMusic() },
                onCallMom = { viewModel.quickCallContact("مامان") },
                onChooseContact = { viewModel.chooseContact(it) },
                onCancelContactChoice = { viewModel.cancelContactChoice() },
                onOpenTelegram = { viewModel.quickOpenApp("تلگرام") },
                onOpenInstagram = { viewModel.quickOpenApp("اینستاگرام") },
                onOpenDrivingMode = {
                    viewModel.selectTab(ShinaTab.DRIVING_GUARD)
                    if (hasCameraPermission) {
                        viewModel.startDrivingMonitor()
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                modifier = Modifier.padding(innerPadding)
            )

            ShinaTab.DRIVING_GUARD -> DrivingGuardScreen(
                uiState = uiState,
                hasCameraPermission = hasCameraPermission,
                onRequestCameraPermission = {
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                },
                onStartMonitor = { viewModel.startDrivingMonitor() },
                onStopMonitor = { viewModel.stopDrivingMonitor() },
                onMetricsUpdated = { viewModel.onDrowsinessMetricsUpdated(it) },
                onDrowsyAlarmTriggered = { viewModel.onDrowsyAlarmTriggered() },
                onDismissAlarm = { viewModel.dismissDrowsyAlarm() },
                isAlarmLocked = { viewModel.isAlarmLocked() },
                modifier = Modifier.padding(innerPadding)
            )

            ShinaTab.COMMANDS -> CommandsSettingsScreen(
                settings = uiState.settings,
                onWakeWordToggle = { enabled ->
                    if (!enabled) {
                        viewModel.setWakeWordEnabled(false)
                    } else if (!hasMicPermission) {
                        pendingWakeEnable = true
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            runCatching {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                        viewModel.setWakeWordEnabled(true)
                    }
                },
                onVoiceReplyToggle = { viewModel.setVoiceReplyEnabled(it) },
                onAlarmSoundToggle = { viewModel.setAlarmSoundEnabled(it) },
                onSensitivityChange = { viewModel.setDrowsinessThreshold(it) },
                onRunSampleCommand = { phrase ->
                    viewModel.selectTab(ShinaTab.ASSISTANT)
                    viewModel.submitUserInput(phrase)
                },
                onInstallVoiceData = {
                    runCatching {
                        context.startActivity(android.content.Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
                    }.onFailure {
                        android.widget.Toast.makeText(context, "موتور نصب صدای گفتار در دسترس نیست؛ ابتدا یک موتور TTS سازگار نصب کنید.", android.widget.Toast.LENGTH_LONG).show()
                    }
                },
                onRecognitionSettings = {
                    val settingsIntent = android.content.Intent("android.speech.action.RECOGNIZER_SETTINGS")
                    runCatching {
                        if (settingsIntent.resolveActivity(context.packageManager) != null) {
                            context.startActivity(settingsIntent)
                        } else {
                            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS))
                        }
                    }.onFailure {
                        android.widget.Toast.makeText(context, "تنظیمات موتور تشخیص گفتار روی این گوشی در دسترس نیست.", android.widget.Toast.LENGTH_LONG).show()
                    }
                },
                modifier = Modifier.padding(innerPadding)
            )
        }
    }

    }
}
