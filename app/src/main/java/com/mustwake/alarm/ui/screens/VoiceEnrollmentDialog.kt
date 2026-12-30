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
    var busy by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var capturePreparing by remember { mutableStateOf(false) }
    var captureProgress by remember { mutableFloatStateOf(0f) }
    var captureLevel by remember { mutableFloatStateOf(0f) }
    var capturePeakLevel by remember { mutableFloatStateOf(0f) }
    var activeWindows by remember { mutableIntStateOf(0) }
    var totalWindows by remember { mutableIntStateOf(0) }
    var status by remember {
        mutableStateOf("Record 6–10 samples. Keep the phone at your normal use distance (about 20–50 cm), not touching your mouth. For each capture, say Waheguru once, then stay quiet until it ends. Include a few samples from your usual farther position.")
    }
    var error by remember { mutableStateOf<String?>(null) }
    var invalidSampleIndex by remember { mutableIntStateOf(-1) }
    var permissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionGranted = it
        if (!it) error = "Microphone permission is required for enrollment."
    }

    fun recordSample() {
        if (!permissionGranted) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (busy || positiveSamples.size >= 20) return

        busy = true
        capturing = true
        capturePreparing = true
        captureProgress = 0f
        captureLevel = 0f
        capturePeakLevel = 0f
        invalidSampleIndex = -1
        activeWindows = 0
        totalWindows = 0
        error = null
        val sampleNumber = positiveSamples.size + 1
        status = "Get ready · microphone capture starts in 1 second."
        MustWakeDiagnostics.record(
            context = context,
            category = "VOICE_ENROLLMENT",
            event = "voice_sample_capture_started",
            details = "practice_id=" + practiceId + "; sample_index=" + sampleNumber + "; duration_ms=7000; sample_count_before=" + positiveSamples.size
        )

        scope.launch {
            try {
                delay(1_000L)
                capturePreparing = false
                status = "Recording sample " + sampleNumber + ". Stay quiet for 0.5 seconds, then say Waheguru once and stay quiet."
                val captured = VoiceSampleRecorder(context).capture(7_000L) { progress ->
                    scope.launch(Dispatchers.Main.immediate) {
                        captureProgress = progress.fraction
                        captureLevel = progress.level.toFloat().coerceIn(0f, 1f)
                        capturePeakLevel = progress.peakWindowLevel.toFloat().coerceIn(0f, 1f)
                        activeWindows = progress.activeWindows
                        totalWindows = progress.totalWindows
                    }
                }

                positiveSamples = positiveSamples + listOf(captured.features)
                invalidSampleIndex = -1
                captureProgress = 1f
                capturing = false
                status = "VOICE CAPTURE CONFIRMED · sample " + positiveSamples.size + "/20 ✓ · sound activity " +
                    captured.activeWindows + "/" + captured.totalWindows + " windows · " +
                    captured.features.size + " MFCC frames."
                MustWakeDiagnostics.record(
                    context = context,
                    category = "VOICE_ENROLLMENT",
                    event = "voice_sample_capture_completed",
                    details = "practice_id=" + practiceId +
                        "; sample_index=" + positiveSamples.size +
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
                val reason = if (rawReason == "Failed requirement.") "Voice sample capture failed an internal requirement. Your samples remain available; export Diagnostics for the exact stack trace, or re-record this sample." else rawReason
                error = reason
                status = "Sample " + sampleNumber + " was not added. Fix the issue and record it again."
                MustWakeDiagnostics.record(
                    context = context,
                    level = "ERROR",
                    category = "VOICE_ENROLLMENT",
                    event = "voice_sample_capture_failed",
                    details = "practice_id=" + practiceId +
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
            error = "Record at least 6 valid samples before saving."
            return
        }
        busy = true
        capturing = false
        invalidSampleIndex = -1
        error = null
        status = "Checking sample consistency and building your local voice profile…"
        MustWakeDiagnostics.record(
            context = context,
            category = "VOICE_ENROLLMENT",
            event = "voice_profile_validation_started",
            details = "practice_id=" + practiceId +
                "; sample_count=" + positiveSamples.size +
                "; feature_frames=" + positiveSamples.joinToString(",") { it.size.toString() }
        )
        scope.launch {
            var phase = "calibration"
            try {
                val calibration = withContext(Dispatchers.Default) {
                    calibrateVoiceSamples(positiveSamples)
                }
                phase = "profile_save"
                MustWakeDiagnostics.record(
                    context = context,
                    category = "VOICE_ENROLLMENT",
                    event = "voice_profile_calibration_completed",
                    details = "practice_id=" + practiceId +
                        "; threshold=" + String.format(Locale.ROOT, "%.6f", calibration.first) +
                        "; leave_one_out_scores=" + calibration.second.joinToString(",") { String.format(Locale.ROOT, "%.6f", it) }
                )
                val threshold = calibration.first
                phase = "profile_save_and_read_back"
                val loadResult = withContext(Dispatchers.IO) {
                    store.save(
                        VoiceTemplateStore.Profile(
                            practiceId = practiceId,
                            threshold = threshold,
                            templates = positiveSamples,
                            negativeThreshold = threshold * 2.0,
                            negativeTemplates = emptyList()
                        )
                    )
                    store.loadDetailed(practiceId)
                }

                phase = "read_back_verification"
                val saved = loadResult.profile
                    ?: throw IllegalStateException("Profile read-back failed: " + (loadResult.failureReason ?: "unknown profile validation error."))
                if (saved.templates.size != positiveSamples.size) {
                    throw IllegalStateException("Profile verification failed: saved sample count does not match the captured sample count.")
                }
                MustWakeDiagnostics.record(
                    context = context,
                    category = "VOICE_ENROLLMENT",
                    event = "voice_profile_saved_and_verified",
                    details = "practice_id=" + practiceId +
                        "; sample_count=" + saved.templates.size +
                        "; threshold=" + String.format(Locale.ROOT, "%.6f", saved.threshold) +
                        "; format_version=7"
                )
                status = "Your voice profile is saved and verified on this device."
                onSaved()
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                val reason = failure.message ?: "No error message was provided."
                if (failure is VoiceEnrollmentSampleException) {
                    invalidSampleIndex = failure.sampleNumber - 1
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
                        "; sample_count=" + positiveSamples.size +
                        "; feature_frames=" + positiveSamples.joinToString(",") { it.size.toString() } +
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
                    "On-device enrollment. Raw recordings are discarded after MFCC extraction. Only derived voice features are saved locally. Keep quiet for the first 0.5 seconds so background noise can be measured, then say the full phrase once. The recorder closes the sample after trailing silence, so extra speech is not added. Use your normal alarm phone position; do not press the microphone against your mouth.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Your voice captured: " + positiveSamples.size + "/20 (minimum 6)",
                    style = MaterialTheme.typography.titleSmall
                )
                LinearProgressIndicator(
                    progress = { (positiveSamples.size / 20f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                if (capturing) {
                    Text(
                        if (capturePreparing) "Get ready · capture starts in 1 second"
                        else "Recording sample " + (positiveSamples.size + 1) + " · " + (captureProgress * 7f).toInt() + "/7 seconds"
                    )
                    LinearProgressIndicator(progress = { captureProgress }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Microphone level: " +
                            (if (captureLevel < 0.00055f) "very low / no clear input" else "sound activity detected · usable sample not confirmed yet") +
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
                        onClick = { recordSample() },
                        modifier = Modifier.weight(1f),
                        enabled = !busy && positiveSamples.size < 20
                    ) { Text("Record my phrase") }
                    OutlinedButton(
                        onClick = {
                            val removeIndex = invalidSampleIndex.takeIf { it in positiveSamples.indices }
                                ?: positiveSamples.lastIndex
                            positiveSamples = positiveSamples.filterIndexed { index, _ -> index != removeIndex }
                            invalidSampleIndex = -1
                            error = null
                            status = "Removed sample " + (removeIndex + 1) + ". Current count: " + positiveSamples.size + "."
                        },
                        enabled = !busy && positiveSamples.isNotEmpty()
                    ) {
                        Text(if (invalidSampleIndex in positiveSamples.indices) "Remove sample " + (invalidSampleIndex + 1) else "Undo last")
                    }
                }
                Text(
                    "Each 7-second capture uses the same gain and resampling path as live detection. The live input meter confirms sound reached the microphone; “Voice captured N/20” confirms a usable MFCC sample was extracted and added. Sound detection alone does not prove the phrase was recognized.",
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
                enabled = !busy && positiveSamples.size >= 6,
                onClick = { validateAndSave() }
            ) { Text("Validate and save my voice") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        }
    )
}

private class VoiceEnrollmentSampleException(
    val sampleNumber: Int,
    message: String
) : IllegalStateException(message)

private fun calibrateVoiceSamples(samples: List<List<FloatArray>>): Pair<Double, List<Double>> {
    if (samples.size !in 6..20) {
        throw IllegalStateException("Enrollment requires 6 to 20 captured samples. Current count: " + samples.size + ".")
    }
    samples.forEachIndexed { index, frames ->
        val featureProblem = VoiceMfcc.validateFeatures(frames, minimumFrames = 8)
        if (featureProblem != null) {
            throw VoiceEnrollmentSampleException(
                index + 1,
                "Sample " + (index + 1) + " failed MFCC validation: " + featureProblem + " Remove that sample and record it again."
            )
        }
    }

    val scores = samples.indices.map { index ->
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
                "Could not compare sample " + (index + 1) + ": " + (failure.message ?: "invalid voice feature data."),
                failure
            )
        }
        if (!result.score.isFinite()) {
            throw VoiceEnrollmentSampleException(
                index + 1,
                "Sample " + (index + 1) + " could not align with the other recordings across the supported speaking speeds. Record the full phrase again without long pauses."
            )
        }
        result.score
    }

    val sorted = scores.sorted()
    val percentileIndex = ceil((sorted.size - 1) * 0.90).toInt().coerceIn(sorted.indices)
    val threshold = (sorted[percentileIndex] * 1.35).coerceIn(0.0001, 1.5)
    if (!threshold.isFinite() || threshold <= 0.0) {
        throw IllegalStateException("Could not calculate a valid voice-match threshold. Re-record the samples in a quiet room.")
    }
    return threshold to scores
}

private fun enrollmentRmsMeterProgress(rms: Float): Float {
    if (!rms.isFinite() || rms <= 0f) return 0f
    val decibels = 20.0 * kotlin.math.log10(rms.toDouble().coerceAtLeast(1e-7))
    return ((decibels + 75.0) / 60.0).toFloat().coerceIn(0f, 1f)
}
