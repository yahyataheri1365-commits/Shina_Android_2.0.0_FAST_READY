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
import com.example.ui.screens.ActivationGate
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
                ActivationGate {
                    ShinaRootApp()
                }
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

    LaunchedEffect(Unit) {
        viewModel.speakWelcomeGreeting()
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
                        android.widget.Toast.makeText(context, "موتور نصب صدای گفتار در دسترس نیست؛ ابتدا Speech Services by Google را نصب کنید.", android.widget.Toast.LENGTH_LONG).show()
                    }
                },
                modifier = Modifier.padding(innerPadding)
            )
        }
    }

    if (uiState.showServerLoginDialog) {
        AlertDialog(
            onDismissRequest = {
                viewModel.dismissServerLoginDialog()
                serverOtpCode = ""
                viewModel.resetServerOtp()
            },
            title = { Text("ورود پیامکی به حساب شینا") },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text("شماره موبایل خود را وارد کنید تا کد شش‌رقمی ورود از سرور شینا برایتان ارسال شود.")
                    Text("اگر این شماره هنوز حسابی نداشته باشد، پس از تأیید شماره یک حساب عادی ساخته می‌شود.", style = MaterialTheme.typography.bodySmall)
                    Text("اتصال سرور از طریق اینترنت عمومی شینا انجام می‌شود؛ برای این آدرس نیازی به روشن بودن Tailscale گوشی نیست.", style = MaterialTheme.typography.bodySmall)
                    Text("shina.tail968d27.ts.net", style = MaterialTheme.typography.labelSmall)
                    OutlinedTextField(
                        value = serverPhone,
                        onValueChange = { serverPhone = it },
                        label = { Text("شماره موبایل حساب شینا") },
                        placeholder = { Text("0912…") },
                        singleLine = true,
                        enabled = !uiState.serverLoginLoading && !uiState.serverOtpSent
                    )
                    if (uiState.serverOtpSent) {
                        OutlinedTextField(
                            value = serverOtpCode,
                            onValueChange = {
                                serverOtpCode = it.filter { ch ->
                                    ch.isDigit() || ch in '۰'..'۹' || ch in '٠'..'٩'
                                }.take(6)
                            },
                            label = { Text("کد تأیید پیامکی") },
                            singleLine = true,
                            enabled = !uiState.serverLoginLoading
                        )
                        TextButton(
                            enabled = !uiState.serverLoginLoading && otpResendSeconds == 0,
                            onClick = {
                                serverOtpCode = ""
                                viewModel.requestServerOtp(serverPhone)
                            }
                        ) {
                            Text(
                                if (otpResendSeconds > 0) "ارسال دوباره کد (${otpResendSeconds} ثانیه)"
                                else "ارسال دوباره کد"
                            )
                        }
                    }
                    if (!uiState.serverLoginInfo.isNullOrBlank()) {
                        Text(
                            text = uiState.serverLoginInfo.orEmpty(),
                            color = ShinaCyan,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (!uiState.serverLoginError.isNullOrBlank()) {
                        Text(
                            text = uiState.serverLoginError.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !uiState.serverLoginLoading && if (uiState.serverOtpSent) {
                        serverOtpCode.length == 6
                    } else {
                        serverPhone.trim().length >= 8
                    },
                    onClick = {
                        if (uiState.serverOtpSent) {
                            viewModel.verifyServerOtp(serverPhone, serverOtpCode)
                        } else {
                            viewModel.requestServerOtp(serverPhone)
                        }
                    }
                ) {
                    if (uiState.serverLoginLoading) CircularProgressIndicator()
                    else Text(if (uiState.serverOtpSent) "تأیید کد و ورود" else "ارسال کد پیامکی")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !uiState.serverLoginLoading,
                    onClick = {
                        viewModel.dismissServerLoginDialog()
                        serverOtpCode = ""
                        viewModel.resetServerOtp()
                    }
                ) { Text("فعلاً استفاده آفلاین") }
            }
        )
    }

    uiState.pendingContactChoice?.let { pending ->
        AlertDialog(
            onDismissRequest = { viewModel.cancelContactChoice() },
            title = { Text("انتخاب مخاطب") },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text("چند مخاطب مشابه پیدا شد. شخص درست را انتخاب کن:")
                    pending.candidates.forEach { candidate ->
                        TextButton(
                            onClick = { viewModel.chooseContact(candidate) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth()) {
                                Text(candidate.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(candidate.phoneNumber, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { viewModel.cancelContactChoice() }) { Text("لغو") } }
        )
    }

    uiState.pendingCallConfirmation?.let { pending ->
        AlertDialog(
            onDismissRequest = { viewModel.cancelPendingCall() },
            title = { Text("تأیید تماس") },
            text = {
                Text("مخاطب: ${pending.displayName}\nشماره: ${pending.phoneNumber}\n\nآیا شماره‌گیر را باز کنم؟ تماس فقط پس از زدن دکمهٔ تماس در برنامهٔ تلفن آغاز می‌شود.")
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmPendingCall() }) { Text("بله، ادامه بده") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelPendingCall() }) { Text("لغو") }
            }
        )
    }

    uiState.pendingSmsConfirmation?.let { pending ->
        AlertDialog(
            onDismissRequest = { viewModel.cancelPendingSms() },
            title = { Text("تأیید پیامک") },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text("گیرنده: ${pending.displayName}\nشماره: ${pending.phoneNumber}")
                    Text("متن پیام:", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                    Text(pending.messageText, style = MaterialTheme.typography.bodyMedium)
                    Text("پس از تأیید، برنامهٔ پیامک با متن آماده باز می‌شود؛ ارسال نهایی با دکمهٔ گوشی انجام می‌شود.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmPendingSms() }) { Text("تأیید و باز کردن پیامک") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelPendingSms() }) { Text("لغو") }
            }
        )
    }
}
