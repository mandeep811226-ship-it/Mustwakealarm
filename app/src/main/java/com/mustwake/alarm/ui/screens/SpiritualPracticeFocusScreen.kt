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
import com.mustwake.alarm.spiritual.recognition.VoiceTemplateStore
import com.mustwake.alarm.spiritual.recognition.VoiceTemplateMicrophonePipeline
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
    var recognitionStatus by remember { mutableStateOf("Preparing on-device DTW detector…") }
    var recognitionProvider by remember { mutableStateOf("On-device DTW") }
    var modelProgress by remember { mutableStateOf<String?>(null) }
    var practiceAudioStatus by remember { mutableStateOf("Practice audio is not configured.") }
    var practiceAudioPlaying by remember { mutableStateOf(false) }
    var audioRouteLabel by remember { mutableStateOf("Checking audio output…") }
    var voicePermissionGranted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    var permissionDenied by remember { mutableStateOf(false) }
    var showVoiceEnrollment by remember { mutableStateOf(false) }
    var voiceTrained by remember(practice.id) { mutableStateOf(false) }
    var micRms by remember { mutableStateOf(0.0) }
    var micNoiseFloor by remember { mutableStateOf(0.0) }
    var micSnrDb by remember { mutableStateOf(0.0) }
    var micSampleRateHz by remember { mutableIntStateOf(0) }
    var micAgcEnabled by remember { mutableStateOf(false) }
    var activeMicDescription by remember { mutableStateOf("Not measured") }
    var micSamples by remember { mutableLongStateOf(0L) }
    var micActivityWindows by remember { mutableLongStateOf(0L) }
    var micFeatureFrames by remember { mutableLongStateOf(0L) }
    var micUtterances by remember { mutableLongStateOf(0L) }
    var lastUtteranceResult by remember { mutableStateOf("No phrase evaluated yet.") }
    var resumeAudioAfterEnrollment by remember { mutableStateOf(false) }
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

    LaunchedEffect(practice.id) {
        voiceTrained = withContext(Dispatchers.IO) { VoiceTemplateStore(context).isTrained(practice.id) }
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

    LaunchedEffect(session?.sessionId, session?.state, session?.alarmRingingForNoDetection, practice.id, voicePermissionGranted, complete, isPaused, inForeground, retryNonce) {
        isListening = false
        val active = session ?: return@LaunchedEffect
        logDiagnostic("INFO", "dtw_recognition_effect_started", "permission=$voicePermissionGranted; complete=$complete; paused=$isPaused; foreground=$inForeground; retry=$retryNonce")
        if (!voicePermissionGranted || complete || isPaused || !inForeground || active.state != "LISTENING" || active.alarmRingingForNoDetection) {
            recognitionStatus = when {
                !voicePermissionGranted -> "Microphone permission is required for on-device voice counting."
                complete -> "Practice target reached."
                active.alarmRingingForNoDetection -> "No Jaap detected. Alarm is ringing. Tap Resume Jaap."
                active.state != "LISTENING" -> "Alarm is ringing. Tap Start Jaap when ready."
                else -> "Voice recognition paused."
            }
            recognitionProvider = "On-device DTW"
            modelProgress = null
            return@LaunchedEffect
        }
        try {
            recognitionStatus = "Loading your personal voice profile…"
            val profileLoad = withContext(Dispatchers.IO) { VoiceTemplateStore(context).loadDetailed(practice.id) }
            val enrolledProfile = profileLoad.profile
            if (enrolledProfile == null) {
                voiceTrained = false
                recognitionStatus = "Voice profile unavailable: " + (profileLoad.failureReason ?: "unknown profile error") + " Open Spiritual Practices and record at least 6 samples of your own voice."
                recognitionProvider = "DTW · enrollment required"
                modelProgress = null
                logDiagnostic("WARN", "dtw_profile_unavailable", "profile_present=false;re_enrollment_required=true;reason=${profileLoad.failureReason ?: "unknown"}")
                return@LaunchedEffect
            }
            modelProgress = null
            recognitionProvider = "On-device DTW · personal voice template"
            recognitionStatus = "Starting microphone after alarm has been silenced…"
            isListening = false
            micRms = 0.0
            micNoiseFloor = 0.0
            micSnrDb = 0.0
            micSampleRateHz = 0
            micAgcEnabled = false
            activeMicDescription = "Measuring active input…"
            micSamples = 0L
            micActivityWindows = 0L
            micFeatureFrames = 0L
            micUtterances = 0L
            lastUtteranceResult = "Microphone starting…"
            // Let alarm-player audio focus and routing settle before AudioRecord claims the mic.
            val handoffStartedAt = android.os.SystemClock.elapsedRealtime()
            delay(200L)
            logDiagnostic("INFO", "audio_input_handoff_completed",
                "handoff_delay_ms=" + (android.os.SystemClock.elapsedRealtime() - handoffStartedAt) +
                    ";voice_templates=" + enrolledProfile.templates.size + ";speaker_verification=disabled;alarm_silence_acknowledged=true")
            VoiceTemplateMicrophonePipeline(context).listen(
                profile = enrolledProfile,
                onLevel = { level -> scope.launch(Dispatchers.Main.immediate) { micRms = level } },
                onStats = { stats ->
                    scope.launch(Dispatchers.Main.immediate) {
                        micRms = stats.rmsLevel
                        micNoiseFloor = stats.noiseFloorRms
                        micSnrDb = stats.signalToNoiseDb
                        micSampleRateHz = stats.inputSampleRateHz
                        micAgcEnabled = stats.agcEnabled
                        activeMicDescription = stats.activeMicrophones
                        micSamples = stats.totalSamplesCaptured
                        micActivityWindows = stats.audioActivityWindows
                        micFeatureFrames = stats.featureFramesCaptured
                        micUtterances = stats.utterancesEvaluated
                    }
                },
                onUtteranceEvaluated = { evaluation ->
                    scope.launch(Dispatchers.Main.immediate) {
                        lastUtteranceResult = evaluation.reason + " · frames=" + evaluation.featureFrames +
                            " · target=" + (if (evaluation.positiveScore.isFinite()) String.format(java.util.Locale.ROOT, "%.4f", evaluation.positiveScore) else "n/a") +
                            " · non-target=" + (if (evaluation.negativeScore.isFinite()) String.format(java.util.Locale.ROOT, "%.4f", evaluation.negativeScore) else "no match")
                        logDiagnostic(
                            if (evaluation.accepted) "INFO" else "WARN",
                            "dtw_utterance_evaluated",
                            "reason=${evaluation.reason};accepted=${evaluation.accepted};frames=${evaluation.featureFrames};positive_score=${evaluation.positiveScore};negative_score=${evaluation.negativeScore};speaker_verification=disabled"
                        )
                    }
                },
                onStarted = {
                    scope.launch(Dispatchers.Main.immediate) {
                        isListening = true
                        recognitionStatus = "Microphone active · speak the full phrase."
                        logDiagnostic("INFO", "dtw_microphone_started", "audio_record_state=RECORDING")
                    }
                },
                onStopped = {
                    scope.launch(Dispatchers.Main.immediate) {
                        isListening = false
                        logDiagnostic("INFO", "dtw_microphone_stopped", "audio_record_released=true")
                    }
                },
                onMatch = { match ->
                    logDiagnostic("INFO", "dtw_personal_voice_match", "voice_match_score=${match.score};optional_negative_score=${match.negativeScore};template=${match.templateIndex}")
                    scope.launch(Dispatchers.Main.immediate) {
                        val accepted = PracticeSessionManager(context)
                            .recordValidUtterance(active.sessionId, alarm.spiritualNoDetectionTimeoutSeconds)
                        logDiagnostic("INFO", "dtw_detection_persist_result", "accepted=$accepted")
                        if (accepted) {
                            val latest = dao.getSession(active.sessionId)
                            if (latest != null) {
                                session = latest
                                count = latest.acceptedRepetitions
                                accumulatedMillis = latest.elapsedPracticeMillis
                                logDiagnostic("INFO", "dtw_repetition_count_updated", "count=${latest.acceptedRepetitions};elapsedMillis=${latest.elapsedPracticeMillis}")
                            }
                            recognitionStatus = "Your enrolled voice phrase was detected · count updated."
                        }
                    }
                }
            )
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Throwable) {
            modelProgress = null
            isListening = false
            logDiagnostic("ERROR", "dtw_microphone_pipeline_failed", "${error::class.java.name}: ${error.message ?: "no message"}")
            recognitionStatus = "On-device DTW unavailable: ${error.message ?: "microphone or profile error"}. Tap Retry."
        } finally {
            isListening = false
            val latest = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { dao.getSession(active.sessionId) }
            if (latest?.alarmRingingForNoDetection == true) {
                logDiagnostic("INFO", "microphone_stop_ack_sent", "recorder_released=true;session_id=${active.sessionId}")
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
                            modelProgress != null -> "PREPARING ON-DEVICE DTW"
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
                            "Capture rate: " + (if (micSampleRateHz > 0) {
                                String.format(java.util.Locale.ROOT, "%.1f", micSampleRateHz / 1000.0) + " kHz → 16 kHz"
                            } else "Detecting microphone route…") +
                                " · AGC " + (if (micAgcEnabled) "on" else "off/unavailable"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text("Active mic: " + activeMicDescription, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("VAD-active frames: $micActivityWindows · MFCC frames: $micFeatureFrames · phrase scans: $micUtterances", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Last phrase check: $lastUtteranceResult", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                    if (!voiceTrained) {
                        OutlinedButton(
                            onClick = { resumeAudioAfterEnrollment = practiceAudioPlaying; if (practiceAudioPlaying) audioPlayer.pause(); showVoiceEnrollment = true },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.secondary)
                        ) { Text("Train my voice (offline)") }
                    } else {
                        Text("Your target phrase and non-target rejection samples are saved on this device. Live counting uses offline DTW matching; speaker identity is not verified.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    if (recognitionStatus.startsWith("On-device DTW unavailable")) {
                        OutlinedButton(onClick = {
                            logDiagnostic("INFO", "dtw_recognition_retry_tapped", "previousStatus=${recognitionStatus.take(180)}")
                            retryNonce++
                        }) { Text("Retry") }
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
                                recognitionStatus = "Alarm silenced. Listening for your enrolled phrase."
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
                    enabled = voicePermissionGranted && voiceTrained && !complete && session != null,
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
    if (showVoiceEnrollment) {
        VoiceEnrollmentDialog(
            practiceId = practice.id,
            practiceName = practice.name,
            onSaved = {
                showVoiceEnrollment = false
                scope.launch {
                    voiceTrained = withContext(Dispatchers.IO) { VoiceTemplateStore(context).isTrained(practice.id) }
                    if (resumeAudioAfterEnrollment) audioPlayer.resume()
                    retryNonce++
                }
            },
            onDismiss = { showVoiceEnrollment = false; if (resumeAudioAfterEnrollment) audioPlayer.resume() }
        )
    }
}

