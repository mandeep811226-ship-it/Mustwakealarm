package com.mustwake.alarm.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import com.mustwake.alarm.spiritual.recognition.SubsequenceDtwMatcher
import com.mustwake.alarm.spiritual.recognition.VoiceActivityGate
import com.mustwake.alarm.spiritual.recognition.VoiceMfcc
import com.mustwake.alarm.spiritual.recognition.VoiceSampleRecorder
import com.mustwake.alarm.spiritual.recognition.VoiceTemplateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.ceil

@Composable
fun VoiceEnrollmentDialog(
    practiceId: String,
    practiceName: String,
    onSaved: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { VoiceTemplateStore(context) }
    var positiveSamples by remember { mutableStateOf<List<List<FloatArray>>>(emptyList()) }
    var negativeSamples by remember { mutableStateOf<List<List<FloatArray>>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var capturePreparing by remember { mutableStateOf(false) }
    var captureProgress by remember { mutableFloatStateOf(0f) }
    var captureLevel by remember { mutableFloatStateOf(0f) }
    var capturePeakLevel by remember { mutableFloatStateOf(0f) }
    var activeWindows by remember { mutableIntStateOf(0) }
    var totalWindows by remember { mutableIntStateOf(0) }
    var status by remember {
        mutableStateOf("Record at least 6 target samples and 3 negative samples. For negative samples, repeat the exact word that caused false counts (for example, Hello). Keep the phone 20–50 cm away. Stay quiet for the first 0.5 seconds, say the phrase once, then stay quiet until capture stops.")
    }
    var error by remember { mutableStateOf<String?>(null) }
    var invalidSampleIndex by remember { mutableIntStateOf(-1) }
    var invalidSampleIsNegative by remember { mutableStateOf(false) }
    var captureSampleKind by remember { mutableStateOf("target") }
    var captureSampleNumber by remember { mutableIntStateOf(0) }
    var permissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionGranted = it
        if (!it) error = "Microphone permission is required for enrollment."
    }

    fun recordSample(isNegative: Boolean = false) {
        if (!permissionGranted) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val currentSamples = if (isNegative) negativeSamples else positiveSamples
        if (busy || currentSamples.size >= 20) return

        busy = true
        capturing = true
        capturePreparing = true
        captureProgress = 0f
        captureLevel = 0f
        capturePeakLevel = 0f
        invalidSampleIndex = -1
        invalidSampleIsNegative = isNegative
        activeWindows = 0
        totalWindows = 0
        error = null
        val sampleNumber = currentSamples.size + 1
        captureSampleKind = if (isNegative) "non-target" else "target"
        captureSampleNumber = sampleNumber
        val sampleKind = if (isNegative) "negative" else "positive"
        val captureInstruction = if (isNegative) {
            "Say the same non-target word once (for example, Hello), then stay quiet."
        } else {
            "Say the complete target phrase once, then stay quiet."
        }
        status = "Get ready · capture starts in 1 second. Wait for “Speak now” before speaking."
        MustWakeDiagnostics.record(
            context = context,
            category = "VOICE_ENROLLMENT",
            event = if (isNegative) "voice_negative_sample_capture_started" else "voice_sample_capture_started",
            details = "practice_id=" + practiceId +
                "; sample_kind=" + sampleKind +
                "; sample_index=" + sampleNumber +
                "; duration_ms=7000; sample_count_before=" + currentSamples.size
        )

        scope.launch {
            try {
                delay(1_000L)
                capturePreparing = false
                status = "Recording " + sampleKind + " sample " + sampleNumber +
                    ". Stay quiet for 0.5 seconds. " + captureInstruction
                val captured = VoiceSampleRecorder(context).capture(7_000L) { progress ->
                    scope.launch(Dispatchers.Main.immediate) {
                        captureProgress = progress.fraction
                        captureLevel = progress.level.toFloat().coerceIn(0f, 1f)
                        capturePeakLevel = progress.peakWindowLevel.toFloat().coerceIn(0f, 1f)
                        activeWindows = progress.activeWindows
                        totalWindows = progress.totalWindows
                        status = when {
                            progress.totalWindows < 25 -> "Measuring room noise · stay quiet for the first half-second."
                            progress.activeWindows == 0 -> "Speak now · say the complete phrase once, then stay quiet."
                            else -> "Phrase activity detected · finish the phrase once, then stay quiet."
                        }
                    }
                }

                if (isNegative) {
                    negativeSamples = negativeSamples + listOf(captured.features)
                } else {
                    positiveSamples = positiveSamples + listOf(captured.features)
                }
                invalidSampleIndex = -1
                captureProgress = 1f
                capturing = false
                val newCount = if (isNegative) negativeSamples.size else positiveSamples.size
                status = (if (isNegative) "NEGATIVE SAMPLE CONFIRMED · " else "TARGET SAMPLE CONFIRMED · ") +
                    sampleKind + " sample " + newCount + "/20 ✓ · sound activity " +
                    captured.activeWindows + "/" + captured.totalWindows + " windows · " +
                    captured.features.size + " MFCC frames."
                MustWakeDiagnostics.record(
                    context = context,
                    category = "VOICE_ENROLLMENT",
                    event = if (isNegative) "voice_negative_sample_capture_completed" else "voice_sample_capture_completed",
                    details = "practice_id=" + practiceId +
                        "; sample_kind=" + sampleKind +
                        "; sample_index=" + newCount +
                        "; feature_frames=" + captured.features.size +
                        "; active_windows=" + captured.activeWindows +
                        "; total_windows=" + captured.totalWindows +
                        "; active_rms=" + String.format(Locale.ROOT, "%.5f", captured.rmsLevel) +
                        "; overall_rms=" + String.format(Locale.ROOT, "%.5f", captured.overallRmsLevel) +
                        "; peak=" + String.format(Locale.ROOT, "%.5f", captured.peakLevel) +
                        "; clipped_percent=" + String.format(Locale.ROOT, "%.3f", captured.clippedPercent) +
                        "; voiced_duration_ms=" + captured.voicedDurationMillis +
                        "; calibration_noise_floor_rms=" + String.format(Locale.ROOT, "%.5f", captured.calibrationNoiseFloorRms) +
                        "; speech_boundary_detected=" + captured.speechBoundaryDetected +
                        "; captured_duration_ms=" + captured.durationMillis +
                        "; input_sample_rate_hz=" + captured.inputSampleRateHz +
                        "; agc_enabled=" + captured.agcEnabled +
                        "; active_microphones=" + captured.activeMicrophones +
                        "; feature_validation=passed"
                )
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                capturing = false
                capturePreparing = false
                val rawReason = failure.message ?: "No error message was provided."
                val reason = if (rawReason == "Failed requirement.") {
                    "Voice sample capture failed an internal requirement. Your samples remain available; export Diagnostics for the exact stack trace, or re-record this sample."
                } else rawReason
                error = reason
                status = "Sample " + sampleNumber + " was not added. Fix the issue and record it again."
                MustWakeDiagnostics.record(
                    context = context,
                    level = "ERROR",
                    category = "VOICE_ENROLLMENT",
                    event = if (isNegative) "voice_negative_sample_capture_failed" else "voice_sample_capture_failed",
                    details = "practice_id=" + practiceId +
                        "; sample_kind=" + sampleKind +
                        "; sample_index=" + sampleNumber +
                        "; error_type=" + failure.javaClass.simpleName +
                        "; error=" + reason +
                        "; stack=" + failure.stackTrace.take(6).joinToString(" <- ") { it.className + "." + it.methodName + ":" + it.lineNumber }
                )
            } finally {
                busy = false
            }
        }
    }

    fun validateAndSave() {
        if (busy) return
        if (positiveSamples.size < 6) {
            error = "Record at least 6 valid target-phrase samples before saving."
            return
        }
        if (negativeSamples.size < 3) {
            error = "Record at least 3 non-target samples. Repeat the exact false-positive word (for example, Hello) in each sample."
            return
        }
        busy = true
        capturing = false
        invalidSampleIndex = -1
        error = null
        status = "Checking target and non-target voice samples, then building your local rejection profile…"
        MustWakeDiagnostics.record(
            context = context,
            category = "VOICE_ENROLLMENT",
            event = "voice_profile_validation_started",
            details = "practice_id=" + practiceId +
                "; positive_sample_count=" + positiveSamples.size +
                "; negative_sample_count=" + negativeSamples.size +
                "; positive_feature_frames=" + positiveSamples.joinToString(",") { it.size.toString() } +
                "; negative_feature_frames=" + negativeSamples.joinToString(",") { it.size.toString() }
        )
        scope.launch {
            var phase = "calibration"
            try {
                val calibration = withContext(Dispatchers.Default) {
                    calibrateVoiceSamples(positiveSamples, negativeSamples)
                }
                phase = "profile_save"
                MustWakeDiagnostics.record(
                    context = context,
                    category = "VOICE_ENROLLMENT",
                    event = "voice_profile_calibration_completed",
                    details = "practice_id=" + practiceId +
                        "; positive_threshold=" + String.format(Locale.ROOT, "%.6f", calibration.positiveThreshold) +
                        "; negative_threshold=" + String.format(Locale.ROOT, "%.6f", calibration.negativeThreshold) +
                        "; positive_leave_one_out_scores=" + calibration.positiveScores.joinToString(",") { String.format(Locale.ROOT, "%.6f", it) } +
                        "; negative_leave_one_out_scores=" + calibration.negativeScores.joinToString(",") { String.format(Locale.ROOT, "%.6f", it) } +
                        "; cross_class_min_positive_to_negative=" + String.format(Locale.ROOT, "%.6f", calibration.positiveToNegativeScores.minOrNull() ?: Double.POSITIVE_INFINITY) +
                        "; cross_class_min_negative_to_positive=" + String.format(Locale.ROOT, "%.6f", calibration.negativeToPositiveScores.minOrNull() ?: Double.POSITIVE_INFINITY)
                )
                phase = "profile_save_and_read_back"
                val loadResult = withContext(Dispatchers.IO) {
                    store.save(
                        VoiceTemplateStore.Profile(
                            practiceId = practiceId,
                            threshold = calibration.positiveThreshold,
                            templates = positiveSamples,
                            negativeThreshold = calibration.negativeThreshold,
                            negativeTemplates = negativeSamples
                        )
                    )
                    store.loadDetailed(practiceId)
                }

                phase = "read_back_verification"
                val saved = loadResult.profile
                    ?: throw IllegalStateException("Profile read-back failed: " + (loadResult.failureReason ?: "unknown profile validation error."))
                if (saved.templates.size != positiveSamples.size || saved.negativeTemplates.size != negativeSamples.size) {
                    throw IllegalStateException("Profile verification failed: saved positive or negative sample count does not match the captured samples.")
                }
                MustWakeDiagnostics.record(
                    context = context,
                    category = "VOICE_ENROLLMENT",
                    event = "voice_profile_saved_and_verified",
                    details = "practice_id=" + practiceId +
                        "; positive_sample_count=" + saved.templates.size +
                        "; negative_sample_count=" + saved.negativeTemplates.size +
                        "; threshold=" + String.format(Locale.ROOT, "%.6f", saved.threshold) +
                        "; negative_threshold=" + String.format(Locale.ROOT, "%.6f", saved.negativeThreshold) +
                        "; format_version=7"
                )
                status = "Your target phrase and non-target rejection profile are saved and verified on this device."
                onSaved()
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                val reason = failure.message ?: "No error message was provided."
                if (failure is VoiceEnrollmentSampleException) {
                    invalidSampleIndex = failure.sampleNumber - 1
                    invalidSampleIsNegative = failure.isNegativeSample
                }
                error = reason
                status = "Profile was not saved. Your captured samples are still in this dialog."
                MustWakeDiagnostics.record(
                    context = context,
                    level = "ERROR",
                    category = "VOICE_ENROLLMENT",
                    event = "voice_profile_save_failed",
                    details = "practice_id=" + practiceId +
                        "; phase=" + phase +
                        "; positive_sample_count=" + positiveSamples.size +
                        "; negative_sample_count=" + negativeSamples.size +
                        "; error_type=" + failure.javaClass.simpleName +
                        "; error=" + reason +
                        "; stack=" + failure.stackTrace.take(8).joinToString(" <- ") {
                            it.className + "." + it.methodName + ":" + it.lineNumber
                        }
                )
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Train voice · " + practiceName) },
        text = {
            Column(modifier = Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "On-device enrollment. Raw recordings are discarded after MFCC extraction. Only derived voice features are saved locally. After recording begins, wait for the on-screen “Speak now” cue, say the phrase once, then stay quiet. For non-target samples, repeat the exact word that caused false counts (for example, Hello) at least 3 times. Use your normal alarm phone position.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Target phrase samples: " + positiveSamples.size + "/20 (minimum 6)",
                    style = MaterialTheme.typography.titleSmall
                )
                LinearProgressIndicator(
                    progress = { (positiveSamples.size / 20f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "Non-target rejection samples: " + negativeSamples.size + "/20 (minimum 3)",
                    style = MaterialTheme.typography.titleSmall
                )
                LinearProgressIndicator(
                    progress = { (negativeSamples.size / 20f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                if (capturing) {
                    Text(
                        if (capturePreparing) "Get ready · capture starts in 1 second"
                        else "Recording " + captureSampleKind + " sample " + captureSampleNumber + " · " + (captureProgress * 7f).toInt() + "/7 seconds"
                    )
                    LinearProgressIndicator(progress = { captureProgress }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Microphone level: " +
                            (if (captureLevel < 0.00055f) "very low / no clear input" else "sound activity detected · waiting for phrase boundary") +
                            " · active windows " + activeWindows + "/" + totalWindows,
                        style = MaterialTheme.typography.bodySmall
                    )
                    LinearProgressIndicator(progress = { enrollmentRmsMeterProgress(captureLevel) }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Peak input level: " + String.format(Locale.ROOT, "%.3f", capturePeakLevel),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { recordSample(isNegative = false) },
                        modifier = Modifier.weight(1f),
                        enabled = !busy && positiveSamples.size < 20
                    ) { Text("Record target phrase") }
                    OutlinedButton(
                        onClick = { recordSample(isNegative = true) },
                        modifier = Modifier.weight(1f),
                        enabled = !busy && negativeSamples.size < 20
                    ) { Text("Record non-target word") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val removeIndex = if (!invalidSampleIsNegative && invalidSampleIndex in positiveSamples.indices) {
                                invalidSampleIndex
                            } else positiveSamples.lastIndex
                            if (removeIndex >= 0) {
                                positiveSamples = positiveSamples.filterIndexed { index, _ -> index != removeIndex }
                            }
                            invalidSampleIndex = -1
                            error = null
                            status = "Removed target sample. Current target count: " + positiveSamples.size + "."
                        },
                        modifier = Modifier.weight(1f),
                        enabled = !busy && positiveSamples.isNotEmpty()
                    ) { Text("Undo target") }
                    OutlinedButton(
                        onClick = {
                            val removeIndex = if (invalidSampleIsNegative && invalidSampleIndex in negativeSamples.indices) {
                                invalidSampleIndex
                            } else negativeSamples.lastIndex
                            if (removeIndex >= 0) {
                                negativeSamples = negativeSamples.filterIndexed { index, _ -> index != removeIndex }
                            }
                            invalidSampleIndex = -1
                            error = null
                            status = "Removed non-target sample. Current rejection count: " + negativeSamples.size + "."
                        },
                        modifier = Modifier.weight(1f),
                        enabled = !busy && negativeSamples.isNotEmpty()
                    ) { Text("Undo non-target") }
                }
                Text(
                    "A target sample must contain the full practice phrase. A non-target sample must contain the same unrelated word you want rejected (for example, say Hello once per capture). The matcher now checks both classes; speaker identity is not verified.",
                    style = MaterialTheme.typography.bodySmall
                )
                if (busy && !capturing) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(status, style = MaterialTheme.typography.bodySmall)
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && positiveSamples.size >= 6 && negativeSamples.size >= 3,
                onClick = { validateAndSave() }
            ) { Text("Validate and save voice profile") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        }
    )
}

private class VoiceEnrollmentSampleException(
    val sampleNumber: Int,
    val isNegativeSample: Boolean,
    message: String
) : IllegalStateException(message)

private data class VoiceCalibration(
    val positiveThreshold: Double,
    val negativeThreshold: Double,
    val positiveScores: List<Double>,
    val negativeScores: List<Double>,
    val positiveToNegativeScores: List<Double>,
    val negativeToPositiveScores: List<Double>
)

private fun calibrateVoiceSamples(
    positiveSamples: List<List<FloatArray>>,
    negativeSamples: List<List<FloatArray>>
): VoiceCalibration {
    if (positiveSamples.size !in 6..20) {
        throw IllegalStateException("Enrollment requires 6 to 20 target samples. Current count: " + positiveSamples.size + ".")
    }
    if (negativeSamples.size !in 3..20) {
        throw IllegalStateException("Enrollment requires at least 3 non-target samples. Record the exact false-positive word (for example, Hello) three times.")
    }

    fun validate(samples: List<List<FloatArray>>, isNegative: Boolean) {
        samples.forEachIndexed { index, frames ->
            val featureProblem = VoiceMfcc.validateFeatures(frames, minimumFrames = 8)
            if (featureProblem != null) {
                throw VoiceEnrollmentSampleException(
                    index + 1,
                    isNegative,
                    (if (isNegative) "Non-target sample " else "Target sample ") +
                        (index + 1) + " failed MFCC validation: " + featureProblem + " Remove that sample and record it again."
                )
            }
        }
    }

    validate(positiveSamples, isNegative = false)
    validate(negativeSamples, isNegative = true)

    fun leaveOneOutScores(samples: List<List<FloatArray>>, isNegative: Boolean): List<Double> =
        samples.indices.map { index ->
            val otherSamples = samples.filterIndexed { sampleIndex, _ -> sampleIndex != index }
            val result = try {
                SubsequenceDtwMatcher(
                    otherSamples,
                    threshold = 2.0,
                    maxWarpRatio = SubsequenceDtwMatcher.DEFAULT_MAX_WARP_RATIO,
                    minimumTemplateCoverage = 1.0
                ).score(samples[index])
            } catch (failure: IllegalArgumentException) {
                throw IllegalStateException(
                    "Could not compare " + (if (isNegative) "non-target" else "target") +
                        " sample " + (index + 1) + ": " + (failure.message ?: "invalid voice feature data."),
                    failure
                )
            }
            if (!result.score.isFinite()) {
                throw VoiceEnrollmentSampleException(
                    index + 1,
                    isNegative,
                    (if (isNegative) "Non-target sample " else "Target sample ") +
                        (index + 1) + " could not align with the other recordings. Record the complete phrase again without long pauses."
                )
            }
            result.score
        }

    fun thresholdFromScores(scores: List<Double>): Double {
        val sorted = scores.sorted()
        val percentileIndex = ceil((sorted.size - 1) * 0.90).toInt().coerceIn(sorted.indices)
        return (sorted[percentileIndex] * 1.35).coerceIn(0.0001, 1.5)
    }

    val positiveScores = leaveOneOutScores(positiveSamples, isNegative = false)
    val negativeScores = leaveOneOutScores(negativeSamples, isNegative = true)
    val positiveThreshold = thresholdFromScores(positiveScores)
    val negativeWithinThreshold = thresholdFromScores(negativeScores)
    val negativeThreshold = maxOf(negativeWithinThreshold, positiveThreshold * 1.35).coerceAtMost(1.5)

    if (!positiveThreshold.isFinite() || positiveThreshold <= 0.0 ||
        !negativeThreshold.isFinite() || negativeThreshold <= positiveThreshold
    ) {
        throw IllegalStateException("Could not calculate separated target and non-target thresholds. Re-record clearer examples.")
    }

    val negativeMatcher = SubsequenceDtwMatcher(
        negativeSamples,
        threshold = 2.0,
        maxWarpRatio = SubsequenceDtwMatcher.DEFAULT_MAX_WARP_RATIO,
        minimumTemplateCoverage = 1.0
    )
    val positiveMatcher = SubsequenceDtwMatcher(
        positiveSamples,
        threshold = 2.0,
        maxWarpRatio = SubsequenceDtwMatcher.DEFAULT_MAX_WARP_RATIO,
        minimumTemplateCoverage = 1.0
    )
    val positiveToNegativeScores = positiveSamples.map { negativeMatcher.score(it).score }
    val negativeToPositiveScores = negativeSamples.map { positiveMatcher.score(it).score }
    if (positiveToNegativeScores.any { !it.isFinite() } || negativeToPositiveScores.any { !it.isFinite() }) {
        throw IllegalStateException("Target and non-target examples could not be compared. Re-record them at similar phone distance.")
    }
    if (positiveToNegativeScores.any { it <= negativeThreshold }) {
        throw IllegalStateException("A target sample is too similar to your non-target examples. Record the target phrase more clearly or use a less similar rejection word.")
    }
    if (negativeToPositiveScores.any { it <= positiveThreshold }) {
        throw IllegalStateException("A non-target sample is too similar to the target phrase and could be counted. Record the exact false-positive word again, clearly and at normal speed.")
    }

    return VoiceCalibration(
        positiveThreshold,
        negativeThreshold,
        positiveScores,
        negativeScores,
        positiveToNegativeScores,
        negativeToPositiveScores
    )
}

private fun enrollmentRmsMeterProgress(rms: Float): Float {
    if (!rms.isFinite() || rms <= 0f) return 0f
    val decibels = 20.0 * kotlin.math.log10(rms.toDouble().coerceAtLeast(1e-7))
    return ((decibels + 75.0) / 60.0).toFloat().coerceIn(0f, 1f)
}
