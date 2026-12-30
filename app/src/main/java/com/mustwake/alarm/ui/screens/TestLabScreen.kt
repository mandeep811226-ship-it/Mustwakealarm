package com.mustwake.alarm.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import com.mustwake.alarm.spiritual.recognition.SubsequenceDtwMatcher
import com.mustwake.alarm.spiritual.recognition.VoiceMicrophoneStats
import com.mustwake.alarm.spiritual.recognition.VoiceActivityGate
import com.mustwake.alarm.spiritual.recognition.VoiceSampleRecorder
import com.mustwake.alarm.spiritual.recognition.VoiceTemplateMicrophonePipeline
import com.mustwake.alarm.spiritual.recognition.VoiceTemplateStore
import com.mustwake.alarm.spiritual.recognition.VoiceUtteranceEvaluation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TestLabScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { VoiceTemplateStore(context) }
    var practiceId by remember { mutableStateOf("builtin.waheguru") }
    var microphoneGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    var profile by remember { mutableStateOf<VoiceTemplateStore.Profile?>(null) }
    var showEnrollmentDialog by remember { mutableStateOf(false) }
    var profileMessage by remember { mutableStateOf("Checking local voice profile…") }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var recordingClip by remember { mutableStateOf(false) }
    var capturePreparing by remember { mutableStateOf(false) }
    var captureProgress by remember { mutableFloatStateOf(0f) }
    var captureLevel by remember { mutableFloatStateOf(0f) }
    var capturePeakLevel by remember { mutableFloatStateOf(0f) }
    var captureActiveWindows by remember { mutableIntStateOf(0) }
    var captureTotalWindows by remember { mutableIntStateOf(0) }
    var job by remember { mutableStateOf<Job?>(null) }
    var status by remember { mutableStateOf("Refresh the profile, then capture a test clip or start live listening.") }
    var count by remember { mutableIntStateOf(0) }
    var lastScore by remember { mutableStateOf("—") }
    var lastNegativeScore by remember { mutableStateOf("—") }
    var lastEvaluation by remember { mutableStateOf("No test audio evaluated yet.") }
    var inputLevel by remember { mutableFloatStateOf(0f) }
    var totalSamplesCaptured by remember { mutableLongStateOf(0L) }
    var audioActivityWindows by remember { mutableLongStateOf(0L) }
    var featureFramesCaptured by remember { mutableLongStateOf(0L) }
    var utterancesEvaluated by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        microphoneGranted = granted
        if (!granted) error = "Microphone permission is required for recording and live testing."
    }

    LaunchedEffect(practiceId, refreshNonce) {
        profileMessage = "Checking profile for " + practiceId.trim() + "…"
        val loadResult = withContext(Dispatchers.IO) { store.loadDetailed(practiceId.trim()) }
        profile = loadResult.profile
        profileMessage = if (profile == null) {
            "Profile unavailable: " + (loadResult.failureReason ?: "Unknown profile error.") + " Record your voice in Spiritual Practices, then tap Refresh profile."
        } else {
            "Profile ready · " + profile!!.templates.size + " of your voice samples · " +
                profile!!.templates.sumOf { it.size } + " feature frames."
        }
    }

    fun log(event: String, details: String, level: String = "INFO") {
        MustWakeDiagnostics.record(
            context = context,
            level = level,
            category = "VOICE_TEST_LAB",
            event = event,
            details = "practice_id=" + practiceId.trim() + "; " + details
        )
    }

    fun stop() {
        status = "Stopping live microphone test…"
        job?.cancel()
    }

    DisposableEffect(Unit) {
        onDispose { job?.cancel() }
    }

    fun requestMicOrRun(action: () -> Unit) {
        if (!microphoneGranted) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else action()
    }

    fun startLiveTest() {
        val activeProfile = profile ?: run {
            error = "Profile missing. Train this Practice ID and tap Refresh profile."
            return
        }
        if (running || recordingClip) return
        error = null
        count = 0
        lastScore = "—"
        lastNegativeScore = "—"
        lastEvaluation = "Waiting for your voice…"
        inputLevel = 0f
        totalSamplesCaptured = 0L
        audioActivityWindows = 0L
        featureFramesCaptured = 0L
        utterancesEvaluated = 0L
        running = true
        status = "Microphone starting. Say the saved phrase; this live test stays active until you press Stop."
        log("live_voice_test_started", "positive_samples=" + activeProfile.templates.size +
            "; negative_samples=" + activeProfile.negativeTemplates.size)
        job = scope.launch {
            try {
                VoiceTemplateMicrophonePipeline(context).listen(
                    profile = activeProfile,
                    onLevel = { level ->
                        scope.launch(Dispatchers.Main.immediate) {
                            inputLevel = level.toFloat().coerceIn(0f, 1f)
                        }
                    },
                    onStats = { stats ->
                        scope.launch(Dispatchers.Main.immediate) {
                            inputLevel = stats.rmsLevel.toFloat().coerceIn(0f, 1f)
                            totalSamplesCaptured = stats.totalSamplesCaptured
                            audioActivityWindows = stats.audioActivityWindows
                            featureFramesCaptured = stats.featureFramesCaptured
                            utterancesEvaluated = stats.utterancesEvaluated
                            if (stats.totalSamplesCaptured >= 16_000L && stats.audioActivityWindows == 0L) {
                                status = "Microphone is running, but no sound activity is reaching it. Check mic access, distance and device input."
                            } else if (stats.audioActivityWindows > 0 && stats.utterancesEvaluated == 0L) {
                                status = "Audio is reaching the microphone. Keep speaking the full phrase; waiting for an utterance boundary."
                            }
                        }
                    },
                    onUtteranceEvaluated = { evaluation ->
                        scope.launch(Dispatchers.Main.immediate) {
                            lastEvaluation = evaluationLabel(evaluation)
                            if (evaluation.positiveScore.isFinite()) {
                                lastScore = String.format(Locale.ROOT, "%.4f", evaluation.positiveScore)
                            }
                            if (evaluation.negativeScore.isFinite()) {
                                lastNegativeScore = String.format(Locale.ROOT, "%.4f", evaluation.negativeScore)
                            }
                            log(
                                "live_utterance_evaluated",
                                "result=" + evaluation.reason +
                                    "; accepted=" + evaluation.accepted +
                                    "; feature_frames=" + evaluation.featureFrames +
                                    "; positive_score=" + evaluation.positiveScore +
                                    "; negative_score=" + evaluation.negativeScore
                            )
                        }
                    },
                    onMatch = { match ->
                        scope.launch(Dispatchers.Main.immediate) {
                            count += 1
                            lastScore = String.format(Locale.ROOT, "%.4f", match.score)
                            lastNegativeScore = if (match.negativeScore.isFinite()) {
                                String.format(Locale.ROOT, "%.4f", match.negativeScore)
                            } else "Not used (single-speaker profile)"
                            lastEvaluation = "MATCH ACCEPTED · your enrolled phrase pattern matched."
                            status = "Live match " + count + " detected. Keep speaking naturally or press Stop."
                            log("live_voice_match_accepted", "match_number=" + count +
                                "; positive_score=" + match.score +
                                "; negative_score=" + match.negativeScore +
                                "; template_index=" + match.templateIndex)
                        }
                    }
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                error = failure.message ?: "Live detector failed without an error message."
                status = "Live test stopped because the microphone pipeline failed."
                log("live_voice_test_failed", "error_type=" + failure.javaClass.simpleName +
                    "; error=" + (failure.message ?: "unknown"), "ERROR")
            } finally {
                running = false
                job = null
                if (status.startsWith("Stopping")) {
                    status = "Live microphone test stopped. Test activity never changes alarm progress."
                    log("live_voice_test_stopped", "live_matches=" + count)
                }
            }
        }
    }

    fun captureTestClip() {
        val activeProfile = profile ?: run {
            error = "Profile missing. Train this Practice ID and tap Refresh profile."
            return
        }
        if (running || recordingClip) return
        recordingClip = true
        capturePreparing = true
        captureProgress = 0f
        captureLevel = 0f
        capturePeakLevel = 0f
        captureActiveWindows = 0
        captureTotalWindows = 0
        error = null
        lastEvaluation = "Get ready · test capture starts in 1 second."
        status = "Get ready. Speak the complete enrolled phrase after the ready cue."
        log("test_clip_capture_started", "duration_ms=5000;ready_delay_ms=1000")
        scope.launch {
            try {
                delay(1_000L)
                capturePreparing = false
                status = "Recording test clip. Speak the complete phrase now."
                val captured = VoiceSampleRecorder(context).capture(5_000L) { progress ->
                    scope.launch(Dispatchers.Main.immediate) {
                        captureProgress = progress.fraction
                        captureLevel = progress.level.toFloat().coerceIn(0f, 1f)
                        capturePeakLevel = progress.peakWindowLevel.toFloat().coerceIn(0f, 1f)
                        captureActiveWindows = progress.activeWindows
                        captureTotalWindows = progress.totalWindows
                    }
                }
                val positive = withContext(Dispatchers.Default) {
                    SubsequenceDtwMatcher(activeProfile.templates, activeProfile.threshold).score(captured.features)
                }
                val negative = if (activeProfile.negativeTemplates.isNotEmpty()) {
                    withContext(Dispatchers.Default) {
                        SubsequenceDtwMatcher(activeProfile.negativeTemplates, activeProfile.negativeThreshold).score(captured.features)
                    }
                } else null
                val accepted = positive.accepted && negative?.accepted != true
                lastScore = if (positive.score.isFinite()) String.format(Locale.ROOT, "%.4f", positive.score) else "No finite score"
                lastNegativeScore = when {
                    negative == null -> "Not used (single-speaker profile)"
                    negative.score.isFinite() -> String.format(Locale.ROOT, "%.4f", negative.score)
                    else -> "No finite score"
                }
                lastEvaluation = if (accepted) {
                    "TEST CLIP MATCHED · " + captured.features.size + " MFCC frames captured."
                } else if (negative?.accepted == true) {
                    "TEST CLIP REJECTED · matched an optional negative profile."
                } else {
                    "TEST CLIP NOT MATCHED · audio was captured, but it did not meet the voice threshold."
                }
                status = "Test clip completed · sound activity " + captured.activeWindows +
                    "/" + captured.totalWindows + " windows · captured " + captured.voicedDurationMillis + " ms of sound activity."
                captureProgress = 1f
                log("test_clip_capture_evaluated", "accepted=" + accepted +
                    "; feature_frames=" + captured.features.size +
                    "; active_windows=" + captured.activeWindows +
                    "; total_windows=" + captured.totalWindows +
                    "; active_rms=" + captured.rmsLevel +
                    "; overall_rms=" + captured.overallRmsLevel +
                    "; peak=" + captured.peakLevel +
                    "; clipped_percent=" + captured.clippedPercent +
                    "; positive_score=" + positive.score +
                    "; negative_score=" + (negative?.score ?: "not_used"))
            } catch (failure: Throwable) {
                capturePreparing = false
                error = failure.message ?: "Test clip recording failed."
                status = "Test clip was not evaluated."
                log("test_clip_capture_failed", "error_type=" + failure.javaClass.simpleName +
                    "; error=" + (failure.message ?: "unknown"), "ERROR")
            } finally {
                recordingClip = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Voice Detector Test Lab") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Offline voice validation", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Test the same offline DTW voice-template engine used by Spiritual Practice alarms. Nothing in this lab changes alarm progress or dismisses an alarm.",
                style = MaterialTheme.typography.bodyMedium
            )

            OutlinedTextField(
                value = practiceId,
                onValueChange = { if (!running && !recordingClip) { practiceId = it; profile = null; profileMessage = "Checking local voice profile…" } },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Practice ID") },
                supportingText = { Text("Example: builtin.waheguru · Use the exact ID shown for the practice.") },
                singleLine = true
            )

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Train or refresh your voice profile", style = MaterialTheme.typography.titleMedium)
                    Text("You can record your voice here. You do not need to leave Test Lab and return to Spiritual Practices.")
                    Button(onClick = { showEnrollmentDialog = true }, enabled = !running && !recordingClip && practiceId.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text(if (profile == null) "Record my voice · Create profile" else "Record again · Retrain profile") }
                    Text("Enrollment profile", style = MaterialTheme.typography.titleMedium)
                    Text(profileMessage)
                    Text(
                        "Single-speaker profile: your voice samples are required. Other speakers are not guaranteed to be rejected.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(
                        onClick = { refreshNonce++ },
                        enabled = !running && !recordingClip,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Refresh profile") }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Microphone: " + if (microphoneGranted) "Granted" else "Not granted", modifier = Modifier.weight(1f))
                if (!microphoneGranted) {
                    OutlinedButton(onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                        Text("Grant")
                    }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("1 · Capture a single test sample", style = MaterialTheme.typography.titleMedium)
                    Text("Records for 5 seconds, visibly checks input level, then compares the captured clip with your saved profile.")
                    if (recordingClip) {
                        Text(if (capturePreparing) "Get ready · capture starts in 1 second" else "Recording test clip · " + (captureProgress * 5f).toInt() + "/5 seconds")
                        LinearProgressIndicator(progress = { captureProgress }, modifier = Modifier.fillMaxWidth())
                        Text("Input level: " + if (captureLevel < 0.0015f) "very low / no clear input" else "sound activity detected · waiting for feature extraction")
                        LinearProgressIndicator(progress = { captureLevel }, modifier = Modifier.fillMaxWidth())
                        Text("Peak input level: " + String.format(Locale.ROOT, "%.3f", capturePeakLevel), style = MaterialTheme.typography.bodySmall)
                        Text("Active sound windows: " + captureActiveWindows + "/" + captureTotalWindows)
                    }
                    Button(
                        onClick = { requestMicOrRun { captureTestClip() } },
                        enabled = profile != null && !running && !recordingClip,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null)
                        Text("Capture 3-second test clip")
                    }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("2 · Live microphone test", style = MaterialTheme.typography.titleMedium)
                    Text("The microphone stays active until Stop. The meter and counters confirm audio input, feature extraction and phrase evaluations separately. Sound activity is not the same as a successful phrase match.")
                    Text("Microphone input level")
                    LinearProgressIndicator(progress = { inputLevel.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text(
                        when {
                            !running -> "Microphone is not streaming."
                            inputLevel < VoiceActivityGate.START_RMS.toFloat() -> "Microphone is open, but the current input level is very low."
                            else -> "Audio input detected."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("Audio samples captured: " + totalSamplesCaptured)
                    Text("Sound-activity windows: " + audioActivityWindows)
                    Text("MFCC feature frames: " + featureFramesCaptured)
                    Text("Utterances evaluated: " + utterancesEvaluated)
                    Button(
                        onClick = {
                            if (running) stop()
                            else requestMicOrRun { startLiveTest() }
                        },
                        enabled = profile != null && !recordingClip,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(if (running) Icons.Default.Stop else Icons.Default.Mic, contentDescription = null)
                        Text(if (running) "Stop live test" else "Start live voice test")
                    }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Results", style = MaterialTheme.typography.titleMedium)
                    Text("Live matches: " + count, style = MaterialTheme.typography.headlineMedium)
                    Text("Positive DTW score: " + lastScore)
                    Text("Negative DTW score: " + lastNegativeScore)
                    Text("Last evaluation: " + lastEvaluation)
                    Text(status)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    if (showEnrollmentDialog) {
        VoiceEnrollmentDialog(
            practiceId = practiceId.trim(),
            practiceName = "Test Lab voice profile",
            onSaved = {
                showEnrollmentDialog = false
                refreshNonce++
                status = "Voice profile saved. You can now capture a test clip or start live listening."
                log("test_lab_enrollment_saved", "profile_refresh_requested=true")
            },
            onDismiss = { showEnrollmentDialog = false }
        )
    }
}

private fun evaluationLabel(evaluation: VoiceUtteranceEvaluation): String {
    val positive = if (evaluation.positiveScore.isFinite()) {
        String.format(Locale.ROOT, "%.4f", evaluation.positiveScore)
    } else "not available"
    val negative = if (evaluation.negativeScore.isFinite()) {
        String.format(Locale.ROOT, "%.4f", evaluation.negativeScore)
    } else "not used"
    val reason = when (evaluation.reason) {
        "MATCHED" -> "MATCH ACCEPTED"
        "NO_POSITIVE_MATCH" -> "Sound found, but phrase did not match your profile"
        "NEGATIVE_TEMPLATE_REJECTED" -> "Rejected by optional negative-speaker profile"
        "TOO_SHORT" -> "Utterance too short to evaluate"
        "DEBOUNCED" -> "Duplicate match suppressed by debounce"
        else -> evaluation.reason
    }
    return reason + " · frames " + evaluation.featureFrames +
        " · positive " + positive + " · negative " + negative
}
