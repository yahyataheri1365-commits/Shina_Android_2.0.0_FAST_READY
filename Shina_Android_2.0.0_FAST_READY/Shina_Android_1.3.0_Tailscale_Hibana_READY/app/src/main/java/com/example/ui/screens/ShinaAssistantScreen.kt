package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.VoiceGender
import com.example.system.ContactCandidate
import com.example.system.ListeningMode
import com.example.ui.AiCallState
import com.example.ui.ChatMessage
import com.example.ui.ShinaUiState
import com.example.ui.theme.ShinaCardSurface
import com.example.ui.theme.ShinaCyan
import com.example.ui.theme.ShinaElevatedSurface
import com.example.ui.theme.ShinaEmerald
import com.example.ui.theme.ShinaIndigo
import com.example.ui.theme.ShinaObsidian

@Composable
fun ShinaAssistantScreen(
    uiState: ShinaUiState,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onOrbClick: () -> Unit,
    onWakeWordDemoClick: () -> Unit,
    onSendTextCommand: (String) -> Unit,
    onProviderSelected: (String) -> Unit,
    onCloudLoginClick: () -> Unit,
    onToggleHandsFree: () -> Unit,
    onVoiceGenderChanged: (VoiceGender) -> Unit,
    onToggleFlashlight: () -> Unit,
    onToggleMusic: () -> Unit,
    onCallMom: () -> Unit,
    onChooseContact: (ContactCandidate) -> Unit,
    onCancelContactChoice: () -> Unit,
    onOpenTelegram: () -> Unit,
    onOpenInstagram: () -> Unit,
    onOpenDrivingMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    var commandText by rememberSaveable { mutableStateOf("") }
    var providerMenuExpanded by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) listState.animateScrollToItem(uiState.messages.lastIndex)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF061724), Color(0xFF0A1D31), Color(0xFF071522))
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .align(Alignment.Center)
                .padding(horizontal = 15.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(7.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "شینا",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "همراه هوشمند و فارسی‌زبان شما",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    StatusBadgePill(
                        listeningMode = uiState.listeningMode,
                        isSpeaking = uiState.isSpeaking,
                        isThinking = uiState.aiState is AiCallState.Loading,
                        isHandsFree = uiState.isHandsFreeConversationActive
                    )
                    TextButton(onClick = onCloudLoginClick) {
                        Text(if (uiState.isServerConnected) "حساب شینا ثبت شده" else "ورود / اتصال به سرور")
                    }
                }
            }

            Spacer(Modifier.height(3.dp))

            AnimatedVisibility(visible = !hasMicPermission) {
                Surface(
                    shape = RoundedCornerShape(15.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.MicOff, contentDescription = null, tint = ShinaCyan)
                            Spacer(Modifier.width(7.dp))
                            Text(
                                stringResource(R.string.mic_permission_needed),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        TextButton(onClick = onRequestMicPermission) {
                            Text(stringResource(R.string.btn_grant_permission))
                        }
                    }
                }
            }

            val liveStatusText = when {
                uiState.partialTranscript.isNotBlank() -> "«${uiState.partialTranscript}»"
                uiState.isSpeaking -> "شینا در حال صحبت است…"
                uiState.aiState is AiCallState.Loading -> "شینا در حال فکر کردن است…"
                uiState.isHandsFreeConversationActive && uiState.listeningMode == ListeningMode.LISTENING_COMMAND -> "گوش می‌دهم؛ صحبت کنید…"
                uiState.isHandsFreeConversationActive -> "مکالمهٔ آزاد فعال است؛ منتظر صدای شما…"
                uiState.listeningMode == ListeningMode.LISTENING_COMMAND -> stringResource(R.string.status_listening_command)
                uiState.listeningMode == ListeningMode.WAITING_FOR_WAKE_WORD -> stringResource(R.string.status_waiting_wake)
                else -> "برای شروع، مکالمهٔ آزاد را فعال کنید"
            }
            ShinaMascotHero(
                isSpeaking = uiState.isSpeaking,
                status = liveStatusText,
                onClick = {
                    if (!hasMicPermission) onRequestMicPermission() else onOrbClick()
                }
            )

            // Unified voice controls: the selected voice is saved on this device.
            Surface(
                color = ShinaCardSurface.copy(alpha = 0.92f),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth().border(1.dp, ShinaCyan.copy(alpha = 0.15f), RoundedCornerShape(20.dp))
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("صدای پاسخ شینا", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                        Text("فارسی", color = ShinaCyan, style = MaterialTheme.typography.labelSmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.fillMaxWidth()) {
                        VoiceChoice(
                            label = "صدای زن",
                            selected = uiState.settings.voiceGender == VoiceGender.FEMALE,
                            onClick = { onVoiceGenderChanged(VoiceGender.FEMALE) },
                            modifier = Modifier.weight(1f)
                        )
                        VoiceChoice(
                            label = "صدای مرد",
                            selected = uiState.settings.voiceGender == VoiceGender.MALE,
                            onClick = { onVoiceGenderChanged(VoiceGender.MALE) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (uiState.canChooseAiProvider && uiState.availableAiProviders.isNotEmpty()) {
                val selectedProvider = uiState.availableAiProviders.firstOrNull { it.id == uiState.selectedAiProviderId }
                Surface(
                    color = ShinaCardSurface.copy(alpha = 0.96f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().border(1.dp, ShinaCyan.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                ) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("موتور هوش مصنوعی چت", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (selectedProvider == null) "انتخاب خودکار بر اساس تنظیم سرور"
                                    else "${selectedProvider.name} · ${selectedProvider.model}",
                                    color = ShinaCyan,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Box {
                                AssistChip(
                                    onClick = { providerMenuExpanded = true },
                                    label = { Text("انتخاب مدل") },
                                    leadingIcon = { Icon(Icons.Outlined.Forum, contentDescription = null) }
                                )
                                DropdownMenu(
                                    expanded = providerMenuExpanded,
                                    onDismissRequest = { providerMenuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text("خودکار")
                                                Text("انتخاب مسیر پیش‌فرض سرور", style = MaterialTheme.typography.labelSmall)
                                            }
                                        },
                                        onClick = {
                                            providerMenuExpanded = false
                                            onProviderSelected("auto")
                                        }
                                    )
                                    uiState.availableAiProviders.forEach { provider ->
                                        DropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text(provider.name)
                                                    Text(provider.model, style = MaterialTheme.typography.labelSmall)
                                                }
                                            },
                                            onClick = {
                                                providerMenuExpanded = false
                                                onProviderSelected(provider.id)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        Text(
                            "فهرست از سرور شینا دریافت می‌شود؛ کلیدهای API روی سرور می‌مانند.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(8.dp))

            Button(
                onClick = onToggleHandsFree,
                modifier = Modifier.fillMaxWidth().height(51.dp).testTag("hands_free_toggle"),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (uiState.isHandsFreeConversationActive) Color(0xFF8B3150) else ShinaCyan,
                    contentColor = if (uiState.isHandsFreeConversationActive) Color.White else Color(0xFF062331)
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Icon(
                    imageVector = if (uiState.isHandsFreeConversationActive) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = null
                )
                Spacer(Modifier.width(9.dp))
                Text(
                    text = if (uiState.isHandsFreeConversationActive) "پایان مکالمهٔ بدون دخالت دست"
                    else "شروع مکالمهٔ بدون دخالت دست",
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(7.dp))

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                QuickCommandChip(Icons.Default.GraphicEq, "پاسخ بیدارباش", false, "wake_shina_chip", onWakeWordDemoClick)
                QuickCommandChip(
                    icon = if (uiState.isTorchOn) Icons.Default.FlashlightOff else Icons.Default.FlashlightOn,
                    label = if (uiState.isTorchOn) stringResource(R.string.action_flashlight_off) else stringResource(R.string.action_flashlight_on),
                    isActive = uiState.isTorchOn,
                    testTag = "quick_flashlight_chip",
                    onClick = onToggleFlashlight
                )
                QuickCommandChip(
                    icon = if (uiState.isMusicPlaying) Icons.Default.Stop else Icons.Default.MusicNote,
                    label = if (uiState.isMusicPlaying) stringResource(R.string.action_stop_music) else stringResource(R.string.action_play_music),
                    isActive = uiState.isMusicPlaying,
                    testTag = "quick_music_chip",
                    onClick = onToggleMusic
                )
                QuickCommandChip(Icons.Default.Call, stringResource(R.string.action_call_mom), false, "quick_call_mom_chip", onCallMom)
                QuickCommandChip(Icons.Outlined.Forum, stringResource(R.string.action_open_telegram), false, "quick_telegram_chip", onOpenTelegram)
                QuickCommandChip(Icons.Default.CameraAlt, stringResource(R.string.action_open_instagram), false, "quick_instagram_chip", onOpenInstagram)
                QuickCommandChip(Icons.Default.DirectionsCar, stringResource(R.string.action_driving_mode), uiState.isDrivingMonitorActive, "quick_driving_chip", onOpenDrivingMode)
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(uiState.messages, key = { it.id }) { message -> ChatMessageBubble(message) }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = commandText,
                    onValueChange = { commandText = it },
                    placeholder = { Text("پیامت را برای شینا بنویس…", style = MaterialTheme.typography.bodyMedium) },
                    singleLine = true,
                    shape = RoundedCornerShape(25.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ShinaCardSurface,
                        unfocusedContainerColor = ShinaCardSurface,
                        focusedBorderColor = ShinaCyan,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (commandText.isNotBlank()) {
                            onSendTextCommand(commandText)
                            commandText = ""
                        }
                    }),
                    modifier = Modifier.weight(1f).testTag("command_text_input")
                )
                Spacer(Modifier.width(8.dp))
                FilledIconButton(
                    onClick = {
                        if (commandText.isNotBlank()) {
                            onSendTextCommand(commandText)
                            commandText = ""
                        } else if (!hasMicPermission) onRequestMicPermission() else onOrbClick()
                    },
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = ShinaCyan, contentColor = Color(0xFF062331)),
                    modifier = Modifier.size(50.dp).testTag("send_or_mic_button")
                ) {
                    Icon(
                        imageVector = if (commandText.isNotBlank()) Icons.AutoMirrored.Filled.Send else Icons.Default.Mic,
                        contentDescription = stringResource(if (commandText.isNotBlank()) R.string.cd_send_command else R.string.cd_mic_toggle)
                    )
                }
            }
        }
    }

    uiState.pendingContactChoice?.let { pending ->
        AlertDialog(
            onDismissRequest = onCancelContactChoice,
            title = { Text("انتخاب مخاطب") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("چند مخاطب با این نام وجود دارد. شخص درست را انتخاب کن:")
                    pending.candidates.forEach { candidate ->
                        TextButton(
                            onClick = { onChooseContact(candidate) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
                                Text(candidate.displayName, fontWeight = FontWeight.SemiBold)
                                Text(candidate.phoneNumber, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onCancelContactChoice) { Text("لغو") } }
        )
    }

}


@Composable
private fun ShinaMascotHero(
    isSpeaking: Boolean,
    status: String,
    onClick: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "shina_mascot_motion")
    val floatY by transition.animateFloat(
        initialValue = -3.5f,
        targetValue = 3.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mascot_float"
    )
    val speechPulse by animateFloatAsState(
        targetValue = if (isSpeaking) 1.055f else 1f,
        animationSpec = tween(durationMillis = 220),
        label = "mascot_speech_pulse"
    )
    val glow by transition.animateFloat(
        initialValue = 0.24f,
        targetValue = 0.48f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mascot_glow"
    )

    val activeGlow = (glow * if (isSpeaking) 1.45f else 1f).coerceAtMost(0.78f)

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(184.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(174.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color(0xFF1B9CB5).copy(alpha = activeGlow),
                                Color(0xFF12617E).copy(alpha = activeGlow * 0.42f),
                                Color.Transparent
                            )
                        )
                    )
                    .border(1.dp, ShinaCyan.copy(alpha = activeGlow), CircleShape)
            )
            Image(
                painter = painterResource(R.drawable.shina_robot_mascot),
                contentDescription = "ربات دوست‌داشتنی شینا؛ برای صحبت لمس کنید",
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                modifier = Modifier
                    .size(176.dp)
                    .offset(y = floatY.dp)
                    .graphicsLayer {
                        scaleX = speechPulse + glow * 0.025f
                        scaleY = speechPulse + glow * 0.025f
                    }
                    .clickable(onClick = onClick)
            )
            Text(
                text = "✦",
                color = ShinaCyan.copy(alpha = 0.9f),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 20.dp, end = 10.dp)
            )
            Text(
                text = "✧",
                color = ShinaCyan.copy(alpha = 0.75f),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 31.dp)
            )
        }
        Text(
            text = "سلام! خوش اومدی، من شینا هستم",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFEAFBFF),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 1.dp)
        )
        Text(
            text = status,
            style = MaterialTheme.typography.bodySmall,
            color = ShinaCyan,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun VoiceChoice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(13.dp),
        color = if (selected) Color(0xFF164C5A) else ShinaElevatedSurface,
        modifier = modifier
            .height(39.dp)
            .border(1.dp, if (selected) ShinaCyan else ShinaIndigo.copy(alpha = 0.25f), RoundedCornerShape(13.dp))
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                color = if (selected) ShinaCyan else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun StatusBadgePill(
    listeningMode: ListeningMode,
    isSpeaking: Boolean,
    isThinking: Boolean,
    isHandsFree: Boolean
) {
    val (label, color) = when {
        isSpeaking -> "در حال صحبت" to ShinaEmerald
        isThinking -> "در حال پردازش" to ShinaIndigo
        isHandsFree -> "مکالمهٔ آزاد" to ShinaCyan
        listeningMode == ListeningMode.LISTENING_COMMAND -> "گوش می‌دهم" to ShinaCyan
        listeningMode == ListeningMode.WAITING_FOR_WAKE_WORD -> "آمادهٔ شنیدن شینا" to ShinaCyan
        else -> "آماده" to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(ShinaCardSurface)
            .border(1.dp, color.copy(alpha = 0.5f), CircleShape)
            .padding(horizontal = 11.dp, vertical = 7.dp)
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun QuickCommandChip(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    AssistChip(
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp)) },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = if (isActive) MaterialTheme.colorScheme.primaryContainer else ShinaCardSurface,
            labelColor = if (isActive) ShinaCyan else MaterialTheme.colorScheme.onSurface,
            leadingIconContentColor = if (isActive) ShinaCyan else ShinaIndigo
        ),
        border = AssistChipDefaults.assistChipBorder(
            enabled = true,
            borderColor = if (isActive) ShinaCyan else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier.testTag(testTag)
    )
}

@Composable
private fun ChatMessageBubble(message: ChatMessage) {
    val alignment = if (message.isUser) Alignment.CenterStart else Alignment.CenterEnd
    val containerColor = if (message.isUser) ShinaElevatedSurface else ShinaCardSurface
    val borderColor = if (message.isUser) ShinaIndigo.copy(alpha = 0.35f) else ShinaCyan.copy(alpha = 0.35f)

    Box(Modifier.fillMaxWidth(), contentAlignment = alignment) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 17.dp,
                topEnd = 17.dp,
                bottomStart = if (message.isUser) 4.dp else 17.dp,
                bottomEnd = if (message.isUser) 17.dp else 4.dp
            ),
            color = containerColor,
            modifier = Modifier
                .widthIn(max = 310.dp)
                .border(1.dp, borderColor, RoundedCornerShape(17.dp))
                .animateContentSize()
        ) {
            Column(Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        if (message.isUser) "شما" else "شینا",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (message.isUser) ShinaIndigo else ShinaCyan
                    )
                    if (!message.actionBadge.isNullOrBlank()) {
                        Text(
                            "• ${message.actionBadge}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(message.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}
