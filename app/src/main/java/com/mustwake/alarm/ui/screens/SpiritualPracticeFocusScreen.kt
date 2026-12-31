package com.mustwake.alarm.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

import android.net.Uri
import android.media.AudioManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mustwake.alarm.data.AlarmEntity
import com.mustwake.alarm.data.AlarmDatabase
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import com.mustwake.alarm.spiritual.audio.SpiritualAudioPlayer
import com.mustwake.alarm.spiritual.audio.PracticeAudioState
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.provider.Settings
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.mustwake.alarm.spiritual.data.SpiritualPracticeEntity
import com.mustwake.alarm.spiritual.data.PracticeSessionEntity
import com.mustwake.alarm.spiritual.session.PracticeSessionManager
import com.mustwake.alarm.service.AlarmScheduler
import com.mustwake.alarm.spiritual.recognition.IndicConformerModelManager
import com.mustwake.alarm.spiritual.recognition.IndicConformerMicrophonePipeline
import com.mustwake.alarm.spiritual.recognition.PhraseRecognitionProfile
import com.mustwake.alarm.spiritual.recognition.ExactPhraseValidator
import com.mustwake.alarm.spiritual.recognition.PhraseRecognitionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SpiritualPracticeFocusScreen(
    alarm: AlarmEntity,
    practice: SpiritualPracticeEntity,
    occurrenceId: String?,
    onConfirmAwake: (String) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val dao = remember { AlarmDatabase.getDatabase(context).spiritualPracticeDao() }
    val scope = rememberCoroutineScope()
    val audioPlayer = remember { SpiritualAudioPlayer(context) }
    fun logDiagnostic(level: String = "INFO", event: String, details: String = "") {
        MustWakeDiagnostics.record(
            context = context,
            level = level,
            category = "SIMRAN_UI",
            event = event,
            details = details,
            alarmId = alarm.id,
            occurrenceId = occurrenceId
        )
    }
    var session by remember { mutableStateOf<PracticeSessionEntity?>(null) }
    var count by remember { mutableIntStateOf(0) }
    var countVisible by remember { mutableStateOf(practice.countVisible) }
    var isListening by remember { mutableStateOf(false) }
    var elapsedMillis by remember { mutableLongStateOf(0L) }
    var segmentStartedAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var accumulatedMillis by remember { mutableLongStateOf(0L) }
    var isPaused by remember { mutableStateOf(false) }
    var recognitionStatus by remember { mutableStateOf("Checking offline Punjabi model…") }
    var recognitionProvider by remember { mutableStateOf("AI4Bharat IndicConformer · Punjabi") }
    var modelProgress by remember { mutableStateOf<String?>(null) }
    var practiceAudioStatus by remember { mutableStateOf("Practice audio is not configured.") }
    var practiceAudioPlaying by remember { mutableStateOf(false) }
    var audioRouteLabel by remember { mutableStateOf("Checking audio output…") }
    var voicePermissionGranted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    var permissionDenied by remember { mutableStateOf(false) }
    var voiceTrained by remember(practice.id) { mutableStateOf(false) }
    var micRms by remember { mutableStateOf(0.0) }
    var micNoiseFloor by remember { mutableStateOf(0.0) }
    var micSnrDb by remember { mutableStateOf(0.0) }
    var micSampleRateHz by remember { mutableIntStateOf(0) }
    var activeMicDescription by remember { mutableStateOf("Not measured") }
    var micSamples by remember { mutableLongStateOf(0L) }
    var micSpeechDetected by remember { mutableStateOf(false) }
    var lastUtteranceDurationMillis by remember { mutableLongStateOf(0L) }
    var lastInferenceMillis by remember { mutableLongStateOf(0L) }
    var micUtterances by remember { mutableLongStateOf(0L) }
    var lastUtteranceResult by remember { mutableStateOf("No phrase evaluated yet.") }
    val microphonePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        voicePermissionGranted = granted
        permissionDenied = !granted
        logDiagnostic(if (granted) "INFO" else "WARN", "microphone_permission_result", "granted=$granted")
    }
    var retryNonce by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var inForeground by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                inForeground = false
                logDiagnostic("INFO", "simran_screen_backgrounded", "lifecycle=ON_STOP")
            }
            if (event == Lifecycle.Event.ON_START) {
                inForeground = true
                logDiagnostic("INFO", "simran_screen_foregrounded", "lifecycle=ON_START")
                // Picks up a permission granted from the Settings screen.
                voicePermissionGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                logDiagnostic("INFO", "microphone_permission_refreshed", "granted=$voicePermissionGranted")
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val targetCount = practice.repetitionTarget ?: 0
    val targetDuration = practice.durationMillis ?: 0L
    val complete = when (practice.targetMode) {
        "COUNT" -> targetCount > 0 && count >= targetCount
        "DURATION" -> targetDuration > 0L && elapsedMillis >= targetDuration
        "COUNT_AND_DURATION" -> targetCount > 0 && targetDuration > 0L && count >= targetCount && elapsedMillis >= targetDuration
        else -> false
    }

    DisposableEffect(audioPlayer) {
        audioPlayer.onPlaybackState = { state, error ->
            practiceAudioPlaying = state == PracticeAudioState.PLAYING
            practiceAudioStatus = when (state) {
                PracticeAudioState.NONE -> "Practice audio stopped"
                PracticeAudioState.PREPARING -> "Preparing practice audio…"
                PracticeAudioState.READY -> "Practice audio ready"
                PracticeAudioState.PLAYING -> "Practice audio playing"
                PracticeAudioState.PAUSED -> "Practice audio paused"
                PracticeAudioState.COMPLETED -> "Practice audio completed"
                PracticeAudioState.ERROR -> "Practice audio error: ${error ?: "unknown"}"
            }
        }
        onDispose { audioPlayer.onPlaybackState = null }
    }

    LaunchedEffect(Unit) {
        logDiagnostic("INFO", "simran_screen_opened", "practiceId=${practice.id}; language=${practice.languageTag}; permission=$voicePermissionGranted")
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        audioRouteLabel = when {
            outputs.any { it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER } -> "Bluetooth audio output"
            outputs.any { it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET } -> "Wired headset"
            else -> "Device audio output"
        }
        logDiagnostic("INFO", "audio_output_route_detected", audioRouteLabel)
    }

    LaunchedEffect(practice.id, retryNonce) {
        voiceTrained = false
        recognitionProvider = "AI4Bharat IndicConformer · Punjabi"
        recognitionStatus = "Checking offline Punjabi speech model…"
        try {
            val modelManager = IndicConformerModelManager(context)
            if (!modelManager.isReady()) {
                modelProgress = "Downloading Punjabi model (one-time download, approximately 660 MB)…"
                var lastProgressUpdateAt = 0L
                modelManager.download { downloaded, total ->
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastProgressUpdateAt >= 250L || total == downloaded) {
                        lastProgressUpdateAt = now
                        scope.launch(Dispatchers.Main.immediate) {
                            modelProgress = if (total != null && total > 0L) {
                                "Punjabi model · " + (downloaded / 1_048_576L) + " / " + (total / 1_048_576L) + " MB"
                            } else "Punjabi model · " + (downloaded / 1_048_576L) + " MB downloaded"
                        }
                    }
                }
            }
            voiceTrained = modelManager.isReady()
            modelProgress = null
            if (voiceTrained) {
                recognitionStatus = "Preparing Punjabi speech engine in the background…"
                val prepareStartedAt = android.os.SystemClock.elapsedRealtime()
                IndicConformerMicrophonePipeline.prepare(context, modelManager.modelPath(), modelManager.tokensPath())
                recognitionStatus = "Punjabi offline model and speech engine are ready."
                logDiagnostic(
                    "INFO",
                    "indicconformer_model_status",
                    "ready=true;recognizer_prepare_ms=" + (android.os.SystemClock.elapsedRealtime() - prepareStartedAt)
                )
            } else {
                recognitionStatus = "Punjabi model installation did not complete. Tap Retry."
                logDiagnostic("WARN", "indicconformer_model_status", "ready=false")
            }
        } catch (failure: Throwable) {
            modelProgress = null
            recognitionStatus = "Punjabi model unavailable: " + (failure.message ?: "download failed") + ". Tap Retry."
            logDiagnostic("ERROR", "indicconformer_model_install_failed", "type=" + failure.javaClass.simpleName)
        }
    }

    DisposableEffect(session?.sessionId) {
        val sessionId = session?.sessionId
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (sessionId == null || intent.getStringExtra(PracticeSessionManager.EXTRA_SESSION_ID) != sessionId) return
                scope.launch {
                    val latest = dao.getSession(sessionId)
                    if (latest != null) {
                        session = latest
                        count = latest.acceptedRepetitions
                        logDiagnostic("WARN", "microphone_stop_requested_by_rering_service", "state=${latest.state};rering=${latest.alarmRingingForNoDetection}")
                    }
                }
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(com.mustwake.alarm.service.AlarmRingingService.ACTION_SPIRITUAL_MICROPHONE_STOP_REQUEST), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    LaunchedEffect(practice.id, alarm.id, occurrenceId, voicePermissionGranted) {
        val manager = PracticeSessionManager(context)
        val existing = dao.getActiveSession(alarm.id, occurrenceId)?.takeIf { it.practiceId == practice.id && (occurrenceId == null || it.occurrenceId == null || it.occurrenceId == occurrenceId) }
        val active = existing ?: manager.startSession(
            alarm.id, practice.id, occurrenceId, alarm.spiritualNoDetectionTimeoutSeconds
        )
        // CREATED and re-ringing sessions wait for an explicit user action.
        session = active
        logDiagnostic("INFO", if (existing == null) "practice_session_created" else "practice_session_restored", "sessionId=${active.sessionId}; state=${active.state}; accepted=${active.acceptedRepetitions}; permission=$voicePermissionGranted")
        count = active.acceptedRepetitions
        accumulatedMillis = active.elapsedPracticeMillis
        segmentStartedAt = System.currentTimeMillis()
        elapsedMillis = active.elapsedPracticeMillis
        if (practice.audioMode == "LOCAL_FILE" && !practice.audioUri.isNullOrBlank()) {
            // Never auto-play devotional audio over the alarm or into the mic.
            practiceAudioStatus = "Practice audio ready. Play it during a paused break."
        } else {
            practiceAudioStatus = "No local practice audio selected."
        }
        // Opening the practice screen must never silence the alarm. Ringing remains
        // active until the practice reaches its explicit completion hand-off.
    }

    LaunchedEffect(session?.sessionId, session?.state, session?.alarmRingingForNoDetection, practice.id, voicePermissionGranted, complete, isPaused, inForeground, retryNonce, voiceTrained) {
        isListening = false
        val active = session ?: return@LaunchedEffect
        logDiagnostic("INFO", "indicconformer_recognition_effect_started", "permission=$voicePermissionGranted;model_ready=$voiceTrained;complete=$complete;paused=$isPaused;foreground=$inForeground;retry=$retryNonce")
        if (!voicePermissionGranted || complete || isPaused || !inForeground || active.state != "LISTENING" || active.alarmRingingForNoDetection) {
            recognitionStatus = when {
                !voicePermissionGranted -> "Microphone permission is required for offline voice counting."
                complete -> "Practice target reached."
                active.alarmRingingForNoDetection -> "No Jaap detected. Alarm is ringing. Tap Resume Jaap."
                active.state != "LISTENING" -> "Alarm is ringing. Tap Start Jaap when ready."
                else -> "Voice recognition paused."
            }
            recognitionProvider = "AI4Bharat IndicConformer · Punjabi"
            return@LaunchedEffect
        }
        if (!practice.languageTag.lowercase().startsWith("pa")) {
            recognitionStatus = "This installed offline model currently supports Punjabi practices only."
            recognitionProvider = "AI4Bharat IndicConformer · Punjabi"
            return@LaunchedEffect
        }
        if (!voiceTrained) {
            recognitionStatus = "Punjabi IndicConformer model is not ready. Wait for installation or tap Retry."
            return@LaunchedEffect
        }
        try {
            val modelManager = IndicConformerModelManager(context)
            recognitionProvider = "AI4Bharat IndicConformer · Punjabi · offline"
            recognitionStatus = "Starting Punjabi speech recognition…"
            isListening = false
            micRms = 0.0
            micSamples = 0L
            lastUtteranceResult = "Microphone starting…"
            val handoffStartedAt = android.os.SystemClock.elapsedRealtime()
            delay(250L)
            logDiagnostic("INFO", "audio_input_handoff_completed", "handoff_delay_ms=" + (android.os.SystemClock.elapsedRealtime() - handoffStartedAt) + ";engine=indicconformer_pa;alarm_silence_acknowledged=true")
            IndicConformerMicrophonePipeline(context).listen(
                modelPath = modelManager.modelPath(),
                tokensPath = modelManager.tokensPath(),
                captureContext = "spiritual_practice",
                onCaptureMetrics = { metrics ->
                    scope.launch(Dispatchers.Main.immediate) {
                        micRms = metrics.frameRms
                        micSamples = metrics.totalSamples
                        micNoiseFloor = metrics.noiseFloorRms
                        micSnrDb = 20.0 * kotlin.math.log10(
                            (metrics.frameRms.coerceAtLeast(0.000001)) /
                                metrics.noiseFloorRms.coerceAtLeast(0.000001)
                        )
                        micSpeechDetected = metrics.speechDetected
                        micSampleRateHz = 16_000
                    }
                },
                onUtteranceCaptured = { durationMillis, _, _ ->
                    scope.launch(Dispatchers.Main.immediate) {
                        micUtterances++
                        lastUtteranceDurationMillis = durationMillis
                        lastUtteranceResult = "Full utterance captured · ${durationMillis} ms · decoding…"
                    }
                },
                onInferenceCompleted = { _, inferenceMillis, _ ->
                    scope.launch(Dispatchers.Main.immediate) { lastInferenceMillis = inferenceMillis }
                },
                onStarted = {
                    scope.launch(Dispatchers.Main.immediate) {
                        isListening = true
                        recognitionStatus = "Microphone active · speak Waheguru in Punjabi."
                        micSampleRateHz = 16_000
                        activeMicDescription = "VOICE_RECOGNITION · mono PCM16"
                        logDiagnostic("INFO", "indicconformer_microphone_started", "sample_rate=16000;language=pa")
                    }
                },
                onStopped = {
                    scope.launch(Dispatchers.Main.immediate) {
                        isListening = false
                        logDiagnostic("INFO", "indicconformer_microphone_stopped", "audio_record_released=true")
                    }
                },
                onTranscript = { transcript ->
                    val profile = PhraseRecognitionProfile(
                        id = practice.id,
                        languageTag = practice.languageTag,
                        acceptedPhrases = buildSet {
                            add(practice.displayText)
                            if (practice.id.contains("waheguru", ignoreCase = true) || practice.displayText.contains("waheguru", ignoreCase = true)) {
                                addAll(setOf("ਵਾਹਿਗੁਰੂ", "ਵਾਹੇਗੁਰੂ", "ਵਾਹਿਗੁਰੂ ਜੀ", "waheguru", "wahe guru", "waheguru ji"))
                            }
                        }
                    )
                    val result = ExactPhraseValidator.validate(transcript, profile)
                    scope.launch(Dispatchers.Main.immediate) {
                        lastUtteranceResult = when (result) {
                            is PhraseRecognitionResult.Accepted -> {
                                val confidence = (result.similarity * 100).toInt()
                                "Accepted Punjabi phrase · ${result.normalizedPhrase} · ${confidence}% similarity" +
                                    if (result.exact) " · exact" else " · tolerant ASR match"
                            }
                            PhraseRecognitionResult.NoMatch -> "No speech detected."
                            PhraseRecognitionResult.Uncertain -> "Speech heard, but it did not sufficiently match the configured phrase."
                        }
                        logDiagnostic(if (result is PhraseRecognitionResult.Accepted) "INFO" else "WARN", "indicconformer_phrase_validated", "accepted=" + (result is PhraseRecognitionResult.Accepted) + ";transcript_present=" + !transcript.isNullOrBlank() + ";transcript_length=" + (transcript?.length ?: 0))
                        if (result is PhraseRecognitionResult.Accepted) {
                            // Never let a multi-repeat utterance overshoot the configured mission target.
                            val remainingTarget = if (targetCount > 0) (targetCount - count).coerceAtLeast(0) else result.repetitionCount
                            val repetitionsToAccept = minOf(result.repetitionCount, remainingTarget)
                            val accepted = repetitionsToAccept > 0 && PracticeSessionManager(context).recordValidUtterance(
                                active.sessionId,
                                alarm.spiritualNoDetectionTimeoutSeconds,
                                repetitionCount = repetitionsToAccept
                            )
                            val acceptedCount = if (accepted) repetitionsToAccept else 0
                            logDiagnostic("INFO", "indicconformer_detection_persist_result", "accepted_repetitions=$acceptedCount;recognized_repetitions=" + result.repetitionCount + ";remaining_target=$remainingTarget;exact=" + result.exact + ";similarity_percent=" + (result.similarity * 100).toInt())
                            if (acceptedCount > 0) {
                                val latest = dao.getSession(active.sessionId)
                                if (latest != null) {
                                    session = latest
                                    count = latest.acceptedRepetitions
                                    accumulatedMillis = latest.elapsedPracticeMillis
                                    logDiagnostic("INFO", "indicconformer_repetition_count_updated", "count=" + latest.acceptedRepetitions + ";elapsedMillis=" + latest.elapsedPracticeMillis)
                                }
                                recognitionStatus = "Waheguru detected · " + acceptedCount + " repetition(s) saved."
                            }
                        }
                    }
                }
            )
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Throwable) {
            modelProgress = null
            isListening = false
            logDiagnostic("ERROR", "indicconformer_microphone_pipeline_failed", error.javaClass.name + ": " + (error.message ?: "no message"))
            recognitionStatus = "Punjabi offline recognition unavailable: " + (error.message ?: "microphone or model error") + ". Tap Retry."
        } finally {
            isListening = false
            val latest = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { dao.getSession(active.sessionId) }
            if (latest?.alarmRingingForNoDetection == true) {
                logDiagnostic("INFO", "microphone_stop_ack_sent", "recorder_released=true;session_id=" + active.sessionId)
                runCatching {
                    context.startService(Intent(context, com.mustwake.alarm.service.AlarmRingingService::class.java).apply {
                        action = com.mustwake.alarm.service.AlarmRingingService.ACTION_SPIRITUAL_MICROPHONE_STOPPED_ACK
                        putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
                        putExtra(PracticeSessionManager.EXTRA_SESSION_ID, active.sessionId)
                        putExtra(com.mustwake.alarm.service.AlarmRingingService.EXTRA_ACK_SUCCESS, true)
                    })
                }.onFailure { logDiagnostic("ERROR", "microphone_stop_ack_dispatch_failed", it.toString()) }
            }
        }
    }

    LaunchedEffect(session?.sessionId, complete) {
        val current = session
        if (complete && current != null && current.state != "TARGET_COMPLETED") {
            val now = System.currentTimeMillis()
            dao.setSessionState(current.sessionId, "TARGET_COMPLETED", now)
            session = dao.getSession(current.sessionId) ?: current.copy(state = "TARGET_COMPLETED", updatedAtMillis = now)
        }
    }

    LaunchedEffect(session?.sessionId, session?.state, session?.alarmRingingForNoDetection, complete, isPaused) {
        while (session != null && session?.state == "LISTENING" && session?.alarmRingingForNoDetection == false && !complete && !isPaused) {
            delay(1_000L)
            val now = System.currentTimeMillis()
            elapsedMillis = accumulatedMillis + (now - segmentStartedAt).coerceAtLeast(0L)
            val current = session
            if (current != null) {
                dao.updateElapsedTime(current.sessionId, elapsedMillis, now)
                session = current.copy(elapsedPracticeMillis = elapsedMillis, updatedAtMillis = now)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { audioPlayer.release() }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 22.dp, vertical = 18.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("MUSTWAKE  ·  SIMRAN", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Box(Modifier.size(7.dp).background(if (isListening) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary, RoundedCornerShape(50)))
                    Text(
                        when {
                            complete -> "TARGET COMPLETE"
                            isPaused -> "PAUSED"
                            !voicePermissionGranted -> "MICROPHONE ACCESS NEEDED"
                            isListening -> "LISTENING"
                            modelProgress != null -> "PREPARING PUNJABI MODEL"
                            session?.alarmRingingForNoDetection == true -> "ALARM RINGING · JAAP PAUSED"
                            session?.state != "LISTENING" -> "READY TO START"
                            else -> "GETTING READY"
                        },
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier.size(72.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(24.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("ੴ", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                }
                Text(practice.displayText, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Remember the Naam. Focus on the moment.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )

                if (countVisible) {
                    Text(count.toString(), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (targetCount > 0) "OF $targetCount REPETITIONS" else "REPETITIONS",
                        color = MaterialTheme.colorScheme.secondary,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Text("Stay with your Simran", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                    Text("Your progress is being saved privately.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }

                OutlinedButton(
                    onClick = {
                        logDiagnostic("INFO", "practice_count_visibility_toggled", "visible=${!countVisible}")
                        countVisible = !countVisible
                        scope.launch {
                            dao.updatePractice(practice.copy(countVisible = countVisible, updatedAtMillis = System.currentTimeMillis()))
                        }
                    },
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.secondary)
                ) {
                    Icon(if (countVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (countVisible) "Hide count" else "Show count")
                }

                if (practice.audioMode == "LOCAL_FILE" && !practice.audioUri.isNullOrBlank()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp)).padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(practiceAudioStatus, color = if (practiceAudioPlaying) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                        Text("Output: $audioRouteLabel", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                enabled = !isListening && session?.state == "PAUSED" && session?.alarmRingingForNoDetection != true,
                                onClick = {
                                    if (practiceAudioPlaying) audioPlayer.pause()
                                    else runCatching { audioPlayer.play(Uri.parse(practice.audioUri)) }
                                        .onFailure { practiceAudioStatus = "Practice audio error: ${it.message ?: "could not play"}" }
                                }
                            ) {
                                Text(if (practiceAudioPlaying) "Pause audio" else "Resume audio")
                            }
                            OutlinedButton(onClick = {
                                practiceAudioStatus = "Replaying practice audio…"
                                runCatching { audioPlayer.play(Uri.parse(practice.audioUri)) }
                                    .onFailure { practiceAudioStatus = "Practice audio error: ${it.message ?: "could not play"}" }
                            }, enabled = !isListening && session?.state == "PAUSED" && session?.alarmRingingForNoDetection != true) { Text("Replay") }
                        }
                    }
                }

                Text(
                    "PRACTICE TIME  ·  " + (elapsedMillis / 60_000L).toString() + " MIN",
                    color = MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )

                Column(
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(18.dp)).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "ENGINE: $recognitionProvider",
                        color = MaterialTheme.colorScheme.tertiary,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        recognitionStatus,
                        color = if (isListening) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    modelProgress?.let {
                        Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    }
                    if (isListening || micSamples > 0L) {
                        Text("Mic RMS: " + String.format(java.util.Locale.ROOT, "%.5f", micRms) + " · input samples: " + micSamples, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Noise floor: " + String.format(java.util.Locale.ROOT, "%.5f", micNoiseFloor) + " · SNR: " + String.format(java.util.Locale.ROOT, "%.1f", micSnrDb) + " dB", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "Capture format: " + (if (micSampleRateHz > 0) "16.0 kHz → 16 kHz · mono PCM16" else "Microphone not started"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text("Active input: " + activeMicDescription, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Voice activity: " + if (micSpeechDetected) "SPEECH DETECTED" else "QUIET / WAITING", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "Complete utterances: $micUtterances · last segment: ${lastUtteranceDurationMillis} ms · last inference: ${lastInferenceMillis} ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text("Last phrase check: $lastUtteranceResult", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    Text("No personal voice training required. Punjabi speech is processed offline on this device.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    if (!voiceTrained || recognitionStatus.contains("unavailable", ignoreCase = true)) {
                        OutlinedButton(onClick = {
                            logDiagnostic("INFO", "indicconformer_retry_tapped", "previousStatus=" + recognitionStatus.take(180))
                            retryNonce++
                        }) { Text("Retry model / recognition") }
                    }
                    if (permissionDenied && !voicePermissionGranted) {
                        OutlinedButton(onClick = {
                            logDiagnostic("INFO", "app_settings_opened_for_microphone_permission")
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                        }) { Text("Open app settings") }
                    }
                    if (!voicePermissionGranted) {
                        Text("Microphone access is required for voice-verified repetitions.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = {
                            logDiagnostic("INFO", "microphone_permission_request_tapped")
                            microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }) {
                            Text("Enable microphone")
                        }
                    }
                }

                Text(
                    "Alarm audio should play before Jaap starts. START JAAP pauses it while the microphone listens; if no valid full phrase is accepted within " +
                        alarm.spiritualNoDetectionTimeoutSeconds + " seconds, the alarm rings again.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )

                val waitingForUserStart = session?.state != "LISTENING" || session?.alarmRingingForNoDetection == true
                if (waitingForUserStart) {
                    Button(
                    onClick = {
                        val current = session ?: return@Button
                        scope.launch {
                            val started = PracticeSessionManager(context).beginListening(
                                current.sessionId,
                                alarm.spiritualNoDetectionTimeoutSeconds
                            )
                            if (started) {
                                val latest = dao.getSession(current.sessionId) ?: return@launch
                                session = latest
                                accumulatedMillis = latest.elapsedPracticeMillis
                                segmentStartedAt = System.currentTimeMillis()
                                audioPlayer.pause()
                                isPaused = false
                                recognitionStatus = "Alarm silenced. Listening for Waheguru in Punjabi."
                                logDiagnostic("INFO", "practice_start_resume_button_succeeded", "count=" + latest.acceptedRepetitions + ";timeout=" + alarm.spiritualNoDetectionTimeoutSeconds)
                                retryNonce++
                            } else {
                                val latest = dao.getSession(current.sessionId)
                                if (latest != null) session = latest
                                recognitionStatus = "Could not confirm that the alarm is silent. Microphone was not started. Wait for the alarm state to settle, then retry."
                                logDiagnostic("WARN", "practice_start_resume_button_rejected", "state_changed_before_transition=true;microphone_started=false")
                            }
                        }
                    },
                    enabled = voicePermissionGranted && voiceTrained && practice.languageTag.lowercase().startsWith("pa") && !complete && session != null,
                    modifier = Modifier.fillMaxWidth().height(58.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (session?.alarmRingingForNoDetection == true) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (session?.alarmRingingForNoDetection == true) "RESUME JAAP" else if (waitingForUserStart) "START JAAP" else "JAAP ACTIVE",
                        fontWeight = FontWeight.Bold
                    )
                    }
                }

                Text(
                    "Only a correctly recognized full phrase increases the count.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (complete) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(22.dp))
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                    Text(
                        "YOUR JAAP IS COMPLETED",
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (targetCount > 0) "All $targetCount repetitions completed successfully."
                        else "Your spiritual practice target has been completed.",
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Voice recognition has stopped. Your progress is saved.",
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Button(
                    onClick = {
                        val current = session ?: return@Button
                        scope.launch {
                            val completed = PracticeSessionManager(context).completeAwaitingAwakeConfirmation(current.sessionId)
                            if (completed) {
                                session = dao.getSession(current.sessionId) ?: current.copy(state = "AWAITING_AWAKE_CONFIRMATION", updatedAtMillis = System.currentTimeMillis())
                                onConfirmAwake(current.sessionId)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary, contentColor = MaterialTheme.colorScheme.onSecondary)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("I’M AWAKE", fontWeight = FontWeight.Bold)
                }
            } else {
                Text("Your progress is saved automatically.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
