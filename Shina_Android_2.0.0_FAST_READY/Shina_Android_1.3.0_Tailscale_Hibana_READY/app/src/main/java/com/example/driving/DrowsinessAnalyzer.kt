package com.example.driving

import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.atomic.AtomicBoolean

enum class DrivingGuardStatus {
    INACTIVE,
    NO_FACE,
    ALERT,
    WARNING,
    DROWSY_ALARM
}

data class DrowsinessMetrics(
    val status: DrivingGuardStatus = DrivingGuardStatus.INACTIVE,
    val leftEyeOpenProb: Float? = null,
    val rightEyeOpenProb: Float? = null,
    val headPitchDeg: Float = 0f,
    val headYawDeg: Float = 0f,
    val eyesClosedDurationMs: Long = 0L,
    val alertnessPercent: Int = 100,
    val drowsinessEventsCount: Int = 0
)

class DrowsinessAnalyzer(
    private val getThresholdMs: () -> Long,
    private val isAlarmLocked: () -> Boolean,
    private val onMetricsUpdated: (DrowsinessMetrics) -> Unit,
    private val onDrowsyAlarmTriggered: () -> Unit
) : ImageAnalysis.Analyzer {

    private val detector: FaceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setMinFaceSize(0.25f)
            .enableTracking()
            .build()
    )

    private val isProcessing = AtomicBoolean(false)
    private var eyesClosedSinceMs: Long? = null
    private var headNodSinceMs: Long? = null
    private var lastFaceSeenMs: Long = SystemClock.elapsedRealtime()
    private var alarmTriggeredInCurrentEpisode = false
    private var drowsinessEventsCount = 0

    fun resetEpisode() {
        eyesClosedSinceMs = null
        headNodSinceMs = null
        alarmTriggeredInCurrentEpisode = false
    }

    fun close() {
        try {
            detector.close()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to close ML Kit FaceDetector", e)
        }
    }

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null || !isProcessing.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        val inputImage = InputImage.fromMediaImage(
            mediaImage,
            imageProxy.imageInfo.rotationDegrees
        )

        detector.process(inputImage)
            .addOnSuccessListener { faces ->
                processFaces(faces)
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "ML Kit face detection failed", e)
            }
            .addOnCompleteListener {
                isProcessing.set(false)
                imageProxy.close()
            }
    }

    private fun processFaces(faces: List<Face>) {
        val now = SystemClock.elapsedRealtime()
        val thresholdMs = getThresholdMs().coerceIn(800L, 2500L)

        // Choose largest face (driver closest to front camera)
        val face = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
        if (face == null) {
            val noFaceDuration = now - lastFaceSeenMs
            val status = when {
                isAlarmLocked() -> DrivingGuardStatus.DROWSY_ALARM
                noFaceDuration > 2500L -> DrivingGuardStatus.NO_FACE
                else -> DrivingGuardStatus.ALERT
            }
            onMetricsUpdated(
                DrowsinessMetrics(
                    status = status,
                    alertnessPercent = if (status == DrivingGuardStatus.DROWSY_ALARM) 10 else 65,
                    drowsinessEventsCount = drowsinessEventsCount
                )
            )
            return
        }

        lastFaceSeenMs = now
        val leftEye = face.leftEyeOpenProbability
        val rightEye = face.rightEyeOpenProbability
        val headPitch = face.headEulerAngleX
        val headYaw = face.headEulerAngleY

        val eyesAreClosed = when {
            leftEye != null && rightEye != null -> {
                (leftEye < EYE_CLOSED_THRESHOLD && rightEye < EYE_CLOSED_THRESHOLD) ||
                    ((leftEye + rightEye) / 2f < AVG_EYE_CLOSED_THRESHOLD)
            }
            leftEye != null -> leftEye < EYE_CLOSED_THRESHOLD
            rightEye != null -> rightEye < EYE_CLOSED_THRESHOLD
            else -> false
        }

        val headNoddingDown = headPitch < -18f

        if (eyesAreClosed) {
            if (eyesClosedSinceMs == null) {
                eyesClosedSinceMs = now
            }
        } else {
            eyesClosedSinceMs = null
        }

        if (headNoddingDown) {
            if (headNodSinceMs == null) {
                headNodSinceMs = now
            }
        } else {
            headNodSinceMs = null
        }

        val closedDuration = eyesClosedSinceMs?.let { now - it } ?: 0L
        val nodDuration = headNodSinceMs?.let { now - it } ?: 0L
        val effectiveFatigueDuration = maxOf(closedDuration, nodDuration)

        if (effectiveFatigueDuration >= thresholdMs) {
            if (!alarmTriggeredInCurrentEpisode && !isAlarmLocked()) {
                alarmTriggeredInCurrentEpisode = true
                drowsinessEventsCount++
                onDrowsyAlarmTriggered()
            }
        } else if (!eyesAreClosed && !headNoddingDown && !isAlarmLocked()) {
            alarmTriggeredInCurrentEpisode = false
        }

        val status = when {
            isAlarmLocked() || effectiveFatigueDuration >= thresholdMs -> DrivingGuardStatus.DROWSY_ALARM
            effectiveFatigueDuration >= 500L -> DrivingGuardStatus.WARNING
            else -> DrivingGuardStatus.ALERT
        }

        val avgOpen = when {
            leftEye != null && rightEye != null -> (leftEye + rightEye) / 2f
            leftEye != null -> leftEye
            rightEye != null -> rightEye
            else -> 1f
        }
        val fatiguePenalty = (effectiveFatigueDuration.toFloat() / thresholdMs.toFloat()).coerceIn(0f, 1f)
        val alertness = ((avgOpen * 0.6f + (1f - fatiguePenalty) * 0.4f) * 100f)
            .toInt()
            .coerceIn(5, 100)

        onMetricsUpdated(
            DrowsinessMetrics(
                status = status,
                leftEyeOpenProb = leftEye,
                rightEyeOpenProb = rightEye,
                headPitchDeg = headPitch,
                headYawDeg = headYaw,
                eyesClosedDurationMs = effectiveFatigueDuration,
                alertnessPercent = alertness,
                drowsinessEventsCount = drowsinessEventsCount
            )
        )
    }

    companion object {
        private const val TAG = "DrowsinessAnalyzer"
        private const val EYE_CLOSED_THRESHOLD = 0.36f
        private const val AVG_EYE_CLOSED_THRESHOLD = 0.34f
    }
}
