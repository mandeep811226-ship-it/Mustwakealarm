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
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import com.mustwake.alarm.ui.theme.MustWakePalette
import kotlin.math.sin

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
    var showRecognitionDetails by rememberSaveable { mutableStateOf(false) }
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

    Scaffold(containerColor = MustWakePalette.Ivory) { padding ->
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(padding)
        ) {
            val compact = maxHeight < 760.dp
            val pageGap = if (compact) 7.dp else 10.dp
            val sidePadding = if (compact) 14.dp else 20.dp
            val verticalPadding = if (compact) 6.dp else 12.dp
            val focusHeight = if (compact) 166.dp else 194.dp

            Column(
                Modifier.fillMaxSize().padding(
                    horizontal = sidePadding,
                    vertical = verticalPadding
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(pageGap)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            "MUSTWAKE  ·  SIMRAN",
                            color = MustWakePalette.Gold,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            practice.name,
                            color = MustWakePalette.MutedCocoa,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Surface(
                        color = when {
                            complete -> MustWakePalette.PaleOlive
                            isListening -> MustWakePalette.PaleOlive
                            else -> MustWakePalette.SoftGold
                        },
                        shape = RoundedCornerShape(50)
                    ) {
                        Row(
                            Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                Modifier.size(7.dp).background(
                                    if (isListening || complete) MustWakePalette.OnOliveContainer else MustWakePalette.Gold,
                                    RoundedCornerShape(50)
                                )
                            )
                            Text(
                                when {
                                    complete -> "COMPLETED"
                                    isPaused -> "PAUSED"
                                    !voicePermissionGranted -> "MIC ACCESS NEEDED"
                                    isListening && micSpeechDetected -> "VOICE DETECTED"
                                    isListening -> "LISTENING"
                                    modelProgress != null -> "PREPARING MODEL"
                                    session?.alarmRingingForNoDetection == true -> "ALARM RINGING"
                                    session?.state != "LISTENING" -> "READY"
                                    else -> "GETTING READY"
                                },
                                color = MustWakePalette.Cocoa,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (complete) {
Button(
                        onClick = {
                            val current = session ?: return@Button
                            scope.launch {
                                val completedSession = PracticeSessionManager(context)
                                    .completeAwaitingAwakeConfirmation(current.sessionId)
                                if (completedSession) {
                                    session = dao.getSession(current.sessionId)
                                        ?: current.copy(
                                            state = "AWAITING_AWAKE_CONFIRMATION",
                                            updatedAtMillis = System.currentTimeMillis()
                                        )
                                    onConfirmAwake(current.sessionId)
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MustWakePalette.Olive,
                            contentColor = MustWakePalette.OnOlive
                        )
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("I’M AWAKE", fontWeight = FontWeight.Bold)
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth().height(focusHeight),
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
                    border = BorderStroke(1.dp, MustWakePalette.Border)
                ) {
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = if (compact) 9.dp else 13.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Box(
                            Modifier.size(if (compact) 42.dp else 50.dp)
                                .background(MustWakePalette.SoftGold, RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "ੴ",
                                color = MustWakePalette.Gold,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            practice.displayText,
                            color = MustWakePalette.Cocoa,
                            style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            maxLines = 1
                        )
                        Text(
                            "Remember the Naam. Focus on the moment.",
                            color = MustWakePalette.MutedCocoa,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            maxLines = 1
                        )
                        AudioPulseVisualizer(
                            level = micRms,
                            listening = isListening,
                            voiceDetected = micSpeechDetected,
                            modifier = Modifier.fillMaxWidth().height(if (compact) 42.dp else 54.dp)
                        )
                        Text(
                            when {
                                complete -> "Your Jaap is complete"
                                !voicePermissionGranted -> "Allow microphone access to begin"
                                isListening && micSpeechDetected -> "Listening to your voice"
                                isListening -> "Listening · speak your Jaap naturally"
                                else -> "Voice visualiser activates when Jaap starts"
                            },
                            color = if (isListening && micSpeechDetected) MustWakePalette.Olive else MustWakePalette.MutedCocoa,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.WarmCanvas)
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = if (compact) 9.dp else 12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    if (countVisible) "YOUR PROGRESS" else "MINDFUL SESSION",
                                    color = MustWakePalette.MutedCocoa,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                if (countVisible && targetCount > 0) {
                                    Text(
                                        "of $targetCount repetitions",
                                        color = MustWakePalette.Gold,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    logDiagnostic("INFO", "practice_count_visibility_toggled", "visible=${!countVisible}")
                                    countVisible = !countVisible
                                    scope.launch {
                                        dao.updatePractice(
                                            practice.copy(
                                                countVisible = countVisible,
                                                updatedAtMillis = System.currentTimeMillis()
                                            )
                                        )
                                    }
                                },
                                border = BorderStroke(1.dp, MustWakePalette.Border),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MustWakePalette.Terracotta),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Icon(
                                    if (countVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(if (countVisible) "Hide count" else "Show count", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        if (countVisible) {
                            Text(
                                count.toString(),
                                color = MustWakePalette.Cocoa,
                                style = if (compact) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.displayMedium,
                                fontWeight = FontWeight.Bold,
                                lineHeight = if (compact) 39.sp else 48.sp
                            )
                        } else {
                            Text(
                                "Stay with your Simran",
                                color = MustWakePalette.Cocoa,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "PRACTICE TIME",
                                color = MustWakePalette.MutedCocoa,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "${elapsedMillis / 60_000L} MIN",
                                color = MustWakePalette.DeepTerracotta,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (complete) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MustWakePalette.PaleOlive)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MustWakePalette.OnOliveContainer)
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "YOUR JAAP IS COMPLETED",
                                    color = MustWakePalette.OnOliveContainer,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    if (targetCount > 0) "All $targetCount repetitions saved." else "Your practice target is complete.",
                                    color = MustWakePalette.OnOliveContainer.copy(alpha = 0.78f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                } else {                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
                        border = BorderStroke(1.dp, MustWakePalette.Border)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "OFFLINE VOICE RECOGNITION",
                                    color = MustWakePalette.Olive,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                if (!voiceTrained || recognitionStatus.contains("unavailable", ignoreCase = true)) {
                                    TextButton(
                                        onClick = {
                                            logDiagnostic("INFO", "indicconformer_retry_tapped", "previousStatus=" + recognitionStatus.take(180))
                                            retryNonce++
                                        },
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 5.dp, vertical = 2.dp)
                                    ) {
                                        Text("Retry", color = MustWakePalette.Terracotta, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            Text(
                                recognitionStatus,
                                color = if (isListening) MustWakePalette.Olive else MustWakePalette.DeepTerracotta,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2
                            )
                            modelProgress?.let { progress ->
                                Text(progress, color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = MustWakePalette.Olive,
                                    trackColor = MustWakePalette.PaleOlive
                                )
                            }
                            Text(
                                "AI4Bharat IndicConformer · Punjabi · On-device",
                                color = MustWakePalette.MutedCocoa,
                                style = MaterialTheme.typography.labelSmall
                            )
                            if (!voicePermissionGranted) {
                                Text(
                                    "Microphone access is needed for voice counting.",
                                    color = MustWakePalette.MutedCocoa,
                                    style = MaterialTheme.typography.labelSmall
                                )
                                OutlinedButton(
                                    onClick = {
                                        if (permissionDenied) {
                                            context.startActivity(
                                                Intent(
                                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    Uri.fromParts("package", context.packageName, null)
                                                )
                                            )
                                        } else {
                                            microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 5.dp)
                                ) {
                                    Text(if (permissionDenied) "Open app settings" else "Enable microphone")
                                }
                            }
                            TextButton(
                                onClick = { showRecognitionDetails = !showRecognitionDetails },
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 2.dp)
                            ) {
                                Text(
                                    if (showRecognitionDetails) "Hide microphone details" else "Show microphone details",
                                    style = MaterialTheme.typography.labelMedium
                                )
                                Spacer(Modifier.width(5.dp))
                                Icon(
                                    if (showRecognitionDetails) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            AnimatedVisibility(
                                visible = showRecognitionDetails,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically()
                            ) {
                                Column(
                                    Modifier.fillMaxWidth()
                                        .heightIn(max = 118.dp)
                                        .verticalScroll(rememberScrollState())
                                        .background(MustWakePalette.WarmCanvas, RoundedCornerShape(13.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text("ENGINEERING READINGS", color = MustWakePalette.Olive, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    Text("Input RMS ${String.format(java.util.Locale.ROOT, "%.5f", micRms)} · Samples $micSamples", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelSmall)
                                    Text("Noise floor ${String.format(java.util.Locale.ROOT, "%.5f", micNoiseFloor)} · SNR ${String.format(java.util.Locale.ROOT, "%.1f", micSnrDb)} dB", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelSmall)
                                    Text("16 kHz mono PCM16 · $activeMicDescription", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelSmall)
                                    Text("Voice activity ${if (micSpeechDetected) "Speech detected" else "Quiet / waiting"} · Utterances $micUtterances", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelSmall)
                                    Text("Last segment ${lastUtteranceDurationMillis} ms · Inference ${lastInferenceMillis} ms", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelSmall)
                                    Text("Last phrase check · $lastUtteranceResult", color = MustWakePalette.DeepTerracotta, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    if (practice.audioMode == "LOCAL_FILE" && !practice.audioUri.isNullOrBlank()) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                if (practiceAudioPlaying) "Practice audio playing" else practiceAudioStatus,
                                modifier = Modifier.weight(1f),
                                color = MustWakePalette.MutedCocoa,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                            OutlinedButton(
                                enabled = !isListening && session?.state == "PAUSED" && session?.alarmRingingForNoDetection != true,
                                onClick = {
                                    if (practiceAudioPlaying) audioPlayer.pause()
                                    else runCatching { audioPlayer.play(Uri.parse(practice.audioUri)) }
                                        .onFailure { practiceAudioStatus = "Practice audio error: ${it.message ?: "could not play"}" }
                                },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) { Text(if (practiceAudioPlaying) "Pause" else "Play", style = MaterialTheme.typography.labelSmall) }
                        }
                    }

                    Text(
                        "No valid Jaap for ${alarm.spiritualNoDetectionTimeoutSeconds}s → alarm resumes · progress saved",
                        color = MustWakePalette.MutedCocoa,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )

                    val waitingForUserStart = session?.state != "LISTENING" ||
                        session?.alarmRingingForNoDetection == true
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
                            enabled = voicePermissionGranted && voiceTrained &&
                                practice.languageTag.lowercase().startsWith("pa") &&
                                session != null,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(17.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MustWakePalette.Terracotta,
                                contentColor = Color.White,
                                disabledContainerColor = MustWakePalette.Nude,
                                disabledContentColor = MustWakePalette.MutedCocoa
                            )
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (session?.alarmRingingForNoDetection == true) "RESUME JAAP" else "START JAAP",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MustWakePalette.PaleOlive,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Row(
                                Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = MustWakePalette.OnOliveContainer, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(7.dp))
                                Text("JAAP ACTIVE · KEEP GOING", color = MustWakePalette.OnOliveContainer, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                if (complete) {
                    Text(
                        "Your progress is saved automatically.",
                        color = MustWakePalette.MutedCocoa,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}
@Composable
private fun AudioPulseVisualizer(
    level: Double,
    listening: Boolean,
    voiceDetected: Boolean,
    modifier: Modifier = Modifier
) {
    val phase = remember { Animatable(0f) }
    LaunchedEffect(listening) {
        if (listening) {
            while (true) {
                phase.animateTo(1f, animationSpec = tween(900, easing = LinearEasing))
                phase.snapTo(0f)
            }
        } else {
            phase.snapTo(0f)
        }
    }

    val waveformColors = listOf(
        MustWakePalette.Terracotta,
        MustWakePalette.Gold,
        MustWakePalette.Olive,
        MustWakePalette.HeroAccent
    )
    Canvas(
        modifier = modifier
            .semantics { contentDescription = if (listening) "Live microphone waveform" else "Microphone waveform idle" }
    ) {
        val count = 31
        val step = size.width / count
        val barWidth = (step * 0.34f).coerceAtLeast(2.dp.toPx())
        val middle = (count - 1) / 2f
        val db = 20.0 * kotlin.math.log10(level.coerceAtLeast(0.000001))
        val inputLevel = ((db + 60.0) / 48.0).toFloat().coerceIn(0f, 1f)
        val motion = phase.value

        for (index in 0 until count) {
            val centerFactor = 1f - (kotlin.math.abs(index - middle) / middle)
            val envelope = 0.25f + (centerFactor * 0.75f)
            val oscillation = kotlin.math.abs(sin(index * 0.92f + motion * (Math.PI * 2.0)).toFloat())
            val amplitude = when {
                listening && voiceDetected -> (0.10f + inputLevel * (0.25f + oscillation * 0.75f)) * envelope
                listening -> (0.12f + oscillation * 0.22f) * envelope
                else -> 0.08f * envelope
            }
            val barHeight = (6.dp.toPx() + amplitude * size.height * 0.78f).coerceAtMost(size.height * 0.92f)
            val left = index * step + (step - barWidth) / 2f
            val top = (size.height - barHeight) / 2f
            val color = waveformColors[index % waveformColors.size]
                .copy(alpha = if (listening) 0.92f else 0.42f)
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth, barWidth)
            )
        }
    }
}
