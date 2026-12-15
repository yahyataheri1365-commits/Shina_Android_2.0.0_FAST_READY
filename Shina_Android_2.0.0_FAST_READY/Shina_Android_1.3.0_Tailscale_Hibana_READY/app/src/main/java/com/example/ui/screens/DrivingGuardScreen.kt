package com.example.ui.screens

import android.util.Log
import android.view.ViewGroup
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.driving.DrivingGuardStatus
import com.example.driving.DrowsinessAnalyzer
import com.example.driving.DrowsinessMetrics
import com.example.ui.ShinaUiState
import com.example.ui.theme.ShinaAmber
import com.example.ui.theme.ShinaCardSurface
import com.example.ui.theme.ShinaCrimson
import com.example.ui.theme.ShinaCyan
import com.example.ui.theme.ShinaElevatedSurface
import com.example.ui.theme.ShinaEmerald
import com.example.ui.theme.ShinaObsidian
import java.util.concurrent.Executors
import kotlin.math.roundToInt

@Composable
fun DrivingGuardScreen(
    uiState: ShinaUiState,
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onStartMonitor: () -> Unit,
    onStopMonitor: () -> Unit,
    onMetricsUpdated: (DrowsinessMetrics) -> Unit,
    onDrowsyAlarmTriggered: () -> Unit,
    onDismissAlarm: () -> Unit,
    isAlarmLocked: () -> Boolean,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    DisposableEffect(uiState.isDrivingMonitorActive) {
        view.keepScreenOn = uiState.isDrivingMonitorActive
        onDispose {
            view.keepScreenOn = false
        }
    }

    val metrics = uiState.drowsinessMetrics
    val statusColor by animateColorAsState(
        targetValue = when (metrics.status) {
            DrivingGuardStatus.DROWSY_ALARM -> ShinaCrimson
            DrivingGuardStatus.WARNING -> ShinaAmber
            DrivingGuardStatus.ALERT -> ShinaEmerald
            DrivingGuardStatus.NO_FACE -> ShinaAmber
            DrivingGuardStatus.INACTIVE -> MaterialTheme.colorScheme.outline
        },
        label = "driving_status_color"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ShinaObsidian, MaterialTheme.colorScheme.surface)
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .align(Alignment.Center)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.driving_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.driving_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(statusColor.copy(alpha = 0.16f))
                        .border(1.5.dp, statusColor, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.DirectionsCar,
                        contentDescription = null,
                        tint = statusColor
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (!hasCameraPermission) {
                CameraPermissionCard(onGrantClick = onRequestCameraPermission)
            } else {
                // Camera Preview & Status HUD
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(270.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(ShinaCardSurface)
                        .border(2.dp, statusColor, RoundedCornerShape(24.dp))
                ) {
                    if (uiState.isDrivingMonitorActive) {
                        DriverCameraPreview(
                            thresholdMs = (uiState.settings.drowsinessThresholdSeconds * 1000L).toLong(),
                            isAlarmLocked = isAlarmLocked,
                            onMetricsUpdated = onMetricsUpdated,
                            onDrowsyAlarmTriggered = onDrowsyAlarmTriggered,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.RemoveRedEye,
                                contentDescription = null,
                                tint = ShinaCyan,
                                modifier = Modifier.size(56.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "برای مراقبت هوشمند از چشمان راننده، دکمه شروع پایش را بزنید یا به شینا بگویید «حالت رانندگی رو فعال کن».",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    // Status Overlay Chip at bottom of camera frame
                    val statusLabel = when (metrics.status) {
                        DrivingGuardStatus.ALERT -> stringResource(R.string.driving_status_alert)
                        DrivingGuardStatus.WARNING -> stringResource(R.string.driving_status_warning)
                        DrivingGuardStatus.DROWSY_ALARM -> stringResource(R.string.driving_status_drowsy)
                        DrivingGuardStatus.NO_FACE -> stringResource(R.string.driving_status_no_face)
                        DrivingGuardStatus.INACTIVE -> stringResource(R.string.driving_status_inactive)
                    }

                    Surface(
                        color = ShinaObsidian.copy(alpha = 0.82f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(12.dp)
                            .border(1.dp, statusColor, RoundedCornerShape(50))
                    ) {
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Start / Stop Monitor Primary Button
                Button(
                    onClick = {
                        if (uiState.isDrivingMonitorActive) onStopMonitor() else onStartMonitor()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (uiState.isDrivingMonitorActive) ShinaCrimson else ShinaCyan,
                        contentColor = if (uiState.isDrivingMonitorActive) Color.White
                        else MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("toggle_driving_monitor_button")
                ) {
                    Icon(
                        imageVector = if (uiState.isDrivingMonitorActive) Icons.Default.Stop
                        else Icons.Default.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (uiState.isDrivingMonitorActive) R.string.driving_stop
                            else R.string.driving_start
                        ),
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Live Eye & Head Telemetry Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = ShinaCardSurface),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "شاخص هوشیاری لحظه‌ای",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${metrics.alertnessPercent}٪",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = statusColor
                            )
                        }
                        LinearProgressIndicator(
                            progress = { metrics.alertnessPercent / 100f },
                            color = statusColor,
                            trackColor = ShinaElevatedSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(50))
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TelemetryMiniBox(
                                label = "باز بودن چشم چپ",
                                value = metrics.leftEyeOpenProb?.let { "${(it * 100).roundToInt()}٪" } ?: "—",
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryMiniBox(
                                label = "باز بودن چشم راست",
                                value = metrics.rightEyeOpenProb?.let { "${(it * 100).roundToInt()}٪" } ?: "—",
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TelemetryMiniBox(
                                label = "مدت بسته‌ماندن چشم",
                                value = "${metrics.eyesClosedDurationMs} ms",
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryMiniBox(
                                label = "هشدارهای ثبت‌شده",
                                value = "${metrics.drowsinessEventsCount}",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Full-Screen Pulsing Crimson Drowsiness Emergency Overlay
        AnimatedVisibility(
            visible = uiState.isDrowsyAlarmActive,
            modifier = Modifier.fillMaxSize()
        ) {
            DrowsinessEmergencyOverlay(onDismiss = onDismissAlarm)
        }
    }
}

@Composable
private fun DriverCameraPreview(
    thresholdMs: Long,
    isAlarmLocked: () -> Boolean,
    onMetricsUpdated: (DrowsinessMetrics) -> Unit,
    onDrowsyAlarmTriggered: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    var cameraError by remember { mutableStateOf<String?>(null) }

    val analyzer = remember {
        DrowsinessAnalyzer(
            getThresholdMs = { thresholdMs },
            isAlarmLocked = isAlarmLocked,
            onMetricsUpdated = onMetricsUpdated,
            onDrowsyAlarmTriggered = onDrowsyAlarmTriggered
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            analyzer.close()
            analysisExecutor.shutdown()
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }

                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    try {
                        val cameraProvider = cameraProviderFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val imageAnalysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also {
                                it.setAnalyzer(analysisExecutor, analyzer)
                            }

                        val selector = when {
                            cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) ->
                                CameraSelector.DEFAULT_FRONT_CAMERA
                            cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) ->
                                CameraSelector.DEFAULT_BACK_CAMERA
                            else -> null
                        }

                        if (selector == null) {
                            cameraError = "دوربینی روی این دستگاه یافت نشد."
                        } else {
                            cameraProvider.unbindAll()
                            cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                selector,
                                preview,
                                imageAnalysis
                            )
                        }
                    } catch (e: Exception) {
                        Log.e("DriverCameraPreview", "CameraX bind failed", e)
                        cameraError = "خطا در راه‌اندازی دوربین: ${e.localizedMessage ?: "نامشخص"}"
                    }
                }, ContextCompat.getMainExecutor(ctx))

                previewView
            },
            modifier = Modifier.fillMaxSize()
        )

        if (cameraError != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ShinaObsidian.copy(alpha = 0.85f))
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = cameraError.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ShinaAmber,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun CameraPermissionCard(onGrantClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ShinaCardSurface),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Videocam,
                contentDescription = null,
                tint = ShinaCyan,
                modifier = Modifier.size(56.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.driving_camera_permission_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.driving_camera_permission_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onGrantClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ShinaCyan,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("grant_camera_button")
            ) {
                Text(stringResource(R.string.btn_grant_permission))
            }
        }
    }
}

@Composable
private fun TelemetryMiniBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ShinaElevatedSurface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun DrowsinessEmergencyOverlay(onDismiss: () -> Unit) {
    val infiniteTransition = rememberInfiniteTransition(label = "alarm_flash")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.72f,
        targetValue = 0.96f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 350),
            repeatMode = RepeatMode.Reverse
        ),
        label = "flash_alpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ShinaCrimson.copy(alpha = alpha))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.widthIn(max = 480.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(84.dp)
            )
            Text(
                text = "هشدار! بیدار شوید!",
                style = MaterialTheme.typography.displaySmall,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Text(
                text = "بسته‌شدن چشم و خطر خواب‌آلودگی در رانندگی تشخیص داده شد. لطفاً در مکان امن توقف کنید.",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.95f),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = ShinaCrimson
                ),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .testTag("dismiss_drowsy_alarm_button")
            ) {
                Icon(imageVector = Icons.Default.NotificationsOff, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.driving_dismiss_alarm),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
