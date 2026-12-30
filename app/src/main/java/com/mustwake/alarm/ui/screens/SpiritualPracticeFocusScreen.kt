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
import android.provider.Settings
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.mustwake.alarm.spiritual.data.SpiritualPracticeEntity
import com.mustwake.alarm.spiritual.data.PracticeSessionEntity
import com.mustwake.alarm.spiritual.session.PracticeSessionManager
import com.mustwake.alarm.spiritual.recognition.WhisperModelManager
import com.mustwake.alarm.spiritual.recognition.WhisperMicrophonePipeline
import com.mustwake.alarm.spiritual.recognition.VoiceTemplateStore
import com.mustwake.alarm.spiritual.recognition.VoiceTemplateMicrophonePipeline
import com.mustwake.alarm.spiritual.recognition.ExactPhraseValidator
import com.mustwake.alarm.spiritual.recognition.PhraseRecognitionProfile
import com.mustwake.alarm.spiritual.recognition.PhraseNormalizer
import com.mustwake.alarm.spiritual.recognition.PhraseRecognitionResult
import com.mustwake.alarm.spiritual.recognition.GroqSpeechToText
import com.mustwake.alarm.research.ResearchSecrets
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
    var recognitionStatus by remember { mutableStateOf("Preparing offline voice engine…") }
    var recognitionProvider by remember { mutableStateOf("Waiting for engine selection") }
    var modelProgress by remember { mutableStateOf<String?>(null) }
    var practiceAudioStatus by remember { mutableStateOf("Practice audio is not configured.") }
    var practiceAudioPlaying by remember { mutableStateOf(false) }
    var audioRouteLabel by remember { mutableStateOf("Checking audio output…") }
    var voicePermissionGranted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    var permissionDenied by remember { mutableStateOf(false) }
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

    LaunchedEffect(practice.id, alarm.id, occurrenceId, voicePermissionGranted) {
        val manager = PracticeSessionManager(context)
        val existing = dao.getActiveSession(alarm.id, occurrenceId)?.takeIf { it.practiceId == practice.id && (occurrenceId == null || it.occurrenceId == null || it.occurrenceId == occurrenceId) }
        val active = if (existing == null) {
            // Always persist the deadline. Without microphone permission the
            // voice-only practice cannot progress and must not expose a manual counter.
            manager.startSession(alarm.id, practice.id, occurrenceId, alarm.spiritualNoDetectionTimeoutSeconds)
        } else {
            if (existing.state == "LISTENING") {
                existing
            } else {
                manager.resume(existing.sessionId, alarm.spiritualNoDetectionTimeoutSeconds)
                dao.getSession(existing.sessionId) ?: existing
            }
        }
        session = active
        logDiagnostic("INFO", if (existing == null) "practice_session_created" else "practice_session_restored", "sessionId=${active.sessionId}; state=${active.state}; accepted=${active.acceptedRepetitions}; permission=$voicePermissionGranted")
        count = active.acceptedRepetitions
        accumulatedMillis = active.elapsedPracticeMillis
        segmentStartedAt = System.currentTimeMillis()
        elapsedMillis = active.elapsedPracticeMillis
        if (practice.audioMode == "LOCAL_FILE" && !practice.audioUri.isNullOrBlank()) {
            practiceAudioStatus = "Preparing practice audio…"
            runCatching { audioPlayer.play(Uri.parse(practice.audioUri)) }
                .onFailure { practiceAudioStatus = "Practice audio error: ${it.message ?: "could not open audio"}" }
        } else {
            practiceAudioStatus = "No local practice audio selected."
        }
        // Opening the practice screen must never silence the alarm. Ringing remains
        // active until the practice reaches its explicit completion hand-off.
    }

    LaunchedEffect(session?.sessionId, practice.id, voicePermissionGranted, complete, isPaused, inForeground, retryNonce) {
        isListening = false
        val active = session ?: return@LaunchedEffect
        logDiagnostic("INFO", "recognition_effect_started", "permission=$voicePermissionGranted; complete=$complete; paused=$isPaused; foreground=$inForeground; retry=$retryNonce")
        if (!voicePermissionGranted || complete || isPaused || !inForeground) {
            isListening = false
            recognitionStatus = when {
                !voicePermissionGranted -> "Microphone permission is required for offline voice counting."
                complete -> "Practice target reached."
                else -> "Voice recognition paused."
            }
            modelProgress = null
            return@LaunchedEffect
        }
        val profile = recognitionProfileFor(practice.id, practice.displayText, practice.languageTag)
        if ((!practice.voiceRecognitionValidated && !practice.id.startsWith("custom.")) || profile == null) {
            recognitionStatus = "This practice does not have a validated offline voice profile. Voice counting is disabled."
            modelProgress = null
            return@LaunchedEffect
        }
        val enrolledProfile = withContext(Dispatchers.IO) {
            VoiceTemplateStore(context).load(practice.id)
        }
        if (enrolledProfile != null && practice.displayText.length <= 40) {
            try {
                recognitionProvider = "On-device enrolled voice"
                recognitionStatus = "Starting private voice-template detector…"
                isListening = true
                logDiagnostic("INFO", "enrolled_voice_detector_selected", "template_count=${enrolledProfile.templates.size};cloud=false;whisper=false")
                VoiceTemplateMicrophonePipeline(context).listen(
                    profile = enrolledProfile,
                    onLevel = { level ->
                        scope.launch(Dispatchers.Main.immediate) {
                            recognitionStatus = "Voice detector active · mic level ${(level * 100).toInt()}%"
                        }
                    },
                    onMatch = { match ->
                        scope.launch {
                            val accepted = PracticeSessionManager(context)
                                .recordValidUtterance(active.sessionId, alarm.spiritualNoDetectionTimeoutSeconds)
                            if (accepted) {
                                val latest = dao.getSession(active.sessionId)
                                if (latest != null) {
                                    session = latest
                                    count = latest.acceptedRepetitions
                                    accumulatedMillis = latest.elapsedPracticeMillis
                                }
                                recognitionStatus = "Enrolled phrase matched · count updated"
                                logDiagnostic("INFO", "enrolled_voice_match_accepted", "score=${match.score};template=${match.templateIndex}")
                            } else {
                                logDiagnostic("WARN", "enrolled_voice_match_guarded", "score=${match.score}")
                            }
                        }
                    }
                )
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                isListening = false
                recognitionStatus = "Voice detector stopped: ${error.message ?: error.javaClass.simpleName}"
                logDiagnostic("ERROR", "enrolled_voice_detector_failed", "type=${error.javaClass.simpleName}")
            }
            return@LaunchedEffect
        }
        val manager = WhisperModelManager(context)
        try {
            recognitionStatus = "Checking offline Whisper model…"
            logDiagnostic("INFO", "whisper_model_check_started", "language=${profile.languageTag}")
            val modelPath = withContext(Dispatchers.IO) { manager.modelPathOrNull() } ?: run {
                recognitionStatus = "Downloading offline Whisper model…"
                logDiagnostic("INFO", "whisper_model_download_started", "language=${profile.languageTag}")
                manager.download { downloaded, total ->
                    modelProgress = if (total != null) {
                        "Whisper model: ${(downloaded * 100L / total).coerceIn(0L, 100L)}%"
                    } else {
                        "Whisper model: ${downloaded / (1024L * 1024L)} MB downloaded"
                    }
                }.absolutePath
            }
            modelProgress = null
            logDiagnostic("INFO", "whisper_model_ready", "modelPathAvailable=true")
            recognitionStatus = "Starting microphone…"
            logDiagnostic("INFO", "microphone_pipeline_start_requested", "language=${profile.languageTag}")
            val groqKey = ResearchSecrets.get(context, "groq_api_key").trim()
            val groqModel = context.getSharedPreferences("mustwake_groq", Context.MODE_PRIVATE)
                .getString("model", "whisper-large-v3-turbo") ?: "whisper-large-v3-turbo"
            val cloudTranscriber: (suspend (ShortArray) -> String?)? = if (groqKey.startsWith("gsk_")) {
                {
                    samples -> withContext(Dispatchers.IO) {
                        GroqSpeechToText.transcribe(groqKey, groqModel, profile.languageTag, samples)
                    }
                }
            } else null
            logDiagnostic("INFO", "recognition_provider_selected", "primary=${if (cloudTranscriber != null) "Groq" else "Whisper"};fallback=Whisper;model=$groqModel")
            recognitionStatus = if (cloudTranscriber != null) "Groq primary · Whisper offline fallback ready" else "Groq key not configured · Offline Whisper active"
            WhisperMicrophonePipeline(context).listen(
                modelPath = modelPath,
                languageTag = profile.languageTag,
                cloudTranscriber = cloudTranscriber,
                onRecognitionState = { state ->
                    scope.launch(Dispatchers.Main.immediate) {
                        recognitionStatus = state
                        when {
                            state.contains("Transcribed by Groq", ignoreCase = true) -> recognitionProvider = "Groq ✓"
                            state.contains("Whisper:", ignoreCase = true) || state.contains("Transcribed by Whisper", ignoreCase = true) -> recognitionProvider = "Offline Whisper"
                            state.contains("falling back to offline Whisper", ignoreCase = true) -> recognitionProvider = "Groq failed · Whisper fallback"
                            state.contains("Groq not configured", ignoreCase = true) -> recognitionProvider = "Offline Whisper (Groq not configured)"
                            state.contains("Groq: sending", ignoreCase = true) -> recognitionProvider = "Groq processing…"
                        }
                    }
                    logDiagnostic("INFO", "recognition_state", "state=$state")
                },
                onTranscript = { transcript ->
                logDiagnostic("INFO", "whisper_transcript_received", "transcriptPresent=${!transcript.isNullOrBlank()}; transcriptLength=${transcript?.length ?: 0}")
                when (val result = ExactPhraseValidator.validate(transcript, profile)) {
                    is PhraseRecognitionResult.Accepted -> {
                        logDiagnostic("INFO", "phrase_validation_accepted", "normalizedLength=${result.normalizedPhrase.length}")
                        scope.launch {
                            val accepted = PracticeSessionManager(context)
                                .recordValidUtterance(active.sessionId, alarm.spiritualNoDetectionTimeoutSeconds)
                            logDiagnostic("INFO", "valid_utterance_persist_result", "accepted=$accepted")
                            if (accepted) {
                                val latest = dao.getSession(active.sessionId)
                                if (latest != null) {
                                    session = latest
                                    count = latest.acceptedRepetitions
                                    accumulatedMillis = latest.elapsedPracticeMillis
                                    logDiagnostic("INFO", "repetition_count_updated", "count=${latest.acceptedRepetitions}; elapsedMillis=${latest.elapsedPracticeMillis}")
                                } else {
                                    logDiagnostic("WARN", "session_missing_after_valid_utterance", "sessionId=${active.sessionId}")
                                }
                                recognitionStatus = "Phrase accepted · count updated (provider shown above in recognition events)."
                            } else {
                                logDiagnostic("WARN", "valid_utterance_not_persisted", "sessionId=${active.sessionId}")
                            }
                        }
                    }
                    PhraseRecognitionResult.NoMatch -> {
                        logDiagnostic("INFO", "phrase_validation_no_match")
                        scope.launch(Dispatchers.Main.immediate) {
                            recognitionStatus = "Transcription completed, but no usable phrase matched. Count unchanged."
                        }
                    }
                    PhraseRecognitionResult.Uncertain -> {
                        logDiagnostic("WARN", "phrase_validation_uncertain")
                        scope.launch(Dispatchers.Main.immediate) {
                            recognitionStatus = "Transcript did not exactly match the full phrase. Count unchanged. Try once more."
                        }
                    }
                }
            }, onListening = {
                scope.launch(Dispatchers.Main.immediate) {
                    isListening = true
                    recognitionStatus = "Listening • say the complete displayed phrase"
                }
                logDiagnostic("INFO", "microphone_pipeline_listening_callback")
            })
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Throwable) {
            modelProgress = null
            isListening = false
            logDiagnostic("ERROR", "recognition_pipeline_failed", "${error::class.java.name}: ${error.message ?: "no message"}")
            recognitionStatus = "Offline Whisper unavailable: ${error.message ?: "setup or microphone error"}. Tap Retry."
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

    LaunchedEffect(session?.sessionId, complete, isPaused) {
        while (session != null && !complete && !isPaused) {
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

    Scaffold(containerColor = Color(0xFF10110F)) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 22.dp, vertical = 18.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("MUSTWAKE  ·  SIMRAN", color = Color(0xFFD6B36A), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.background(Color(0xFF1C2922), RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Box(Modifier.size(7.dp).background(if (isListening) Color(0xFF70D6A0) else Color(0xFFD6B36A), RoundedCornerShape(50)))
                    Text(
                        when {
                            complete -> "TARGET COMPLETE"
                            isPaused -> "PAUSED"
                            !voicePermissionGranted -> "MICROPHONE ACCESS NEEDED"
                            isListening -> "LISTENING"
                            modelProgress != null -> "PREPARING OFFLINE VOICE"
                            else -> "GETTING READY"
                        },
                        color = Color(0xFFB9D7C5),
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
                    modifier = Modifier.size(72.dp).background(Color(0xFF242219), RoundedCornerShape(24.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("ੴ", color = Color(0xFFD6B36A), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                }
                Text(practice.displayText, color = Color(0xFFF5F1E8), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Remember the Naam. Focus on the moment.",
                    color = Color(0xFFB6B0A2),
                    style = MaterialTheme.typography.bodyMedium
                )

                if (countVisible) {
                    Text(count.toString(), color = Color(0xFFF5F1E8), style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (targetCount > 0) "OF $targetCount REPETITIONS" else "REPETITIONS",
                        color = Color(0xFFD6B36A),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Text("Stay with your Simran", color = Color(0xFFF5F1E8), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                    Text("Your progress is being saved privately.", color = Color(0xFF8E938C), style = MaterialTheme.typography.bodySmall)
                }

                OutlinedButton(
                    onClick = {
                        logDiagnostic("INFO", "practice_count_visibility_toggled", "visible=${!countVisible}")
                        countVisible = !countVisible
                        scope.launch {
                            dao.updatePractice(practice.copy(countVisible = countVisible, updatedAtMillis = System.currentTimeMillis()))
                        }
                    },
                    border = BorderStroke(1.dp, Color(0xFF5B5139)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFE0C17B))
                ) {
                    Icon(if (countVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (countVisible) "Hide count" else "Show count")
                }

                if (practice.audioMode == "LOCAL_FILE" && !practice.audioUri.isNullOrBlank()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().background(Color(0xFF1A1B18), RoundedCornerShape(16.dp)).padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(practiceAudioStatus, color = if (practiceAudioPlaying) Color(0xFF9CD9B2) else Color(0xFFD6C28E), style = MaterialTheme.typography.bodySmall)
                        Text("Output: $audioRouteLabel", color = Color(0xFF9B9C94), style = MaterialTheme.typography.labelSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { if (practiceAudioPlaying) audioPlayer.pause() else audioPlayer.resume() }) {
                                Text(if (practiceAudioPlaying) "Pause audio" else "Resume audio")
                            }
                            OutlinedButton(onClick = {
                                practiceAudioStatus = "Replaying practice audio…"
                                runCatching { audioPlayer.play(Uri.parse(practice.audioUri)) }
                                    .onFailure { practiceAudioStatus = "Practice audio error: ${it.message ?: "could not play"}" }
                            }) { Text("Replay") }
                        }
                    }
                }

                Text(
                    "PRACTICE TIME  ·  " + (elapsedMillis / 60_000L).toString() + " MIN",
                    color = Color(0xFFD6B36A),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )

                Column(
                    modifier = Modifier.fillMaxWidth().background(Color(0xFF1A1B18), RoundedCornerShape(18.dp)).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "ENGINE: $recognitionProvider",
                        color = Color(0xFF9CD9B2),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        recognitionStatus,
                        color = if (isListening) Color(0xFF9CD9B2) else Color(0xFFD6C28E),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    modelProgress?.let {
                        Text(it, color = Color(0xFFB6B0A2), style = MaterialTheme.typography.labelSmall)
                    }
                    if (recognitionStatus.startsWith("Offline Whisper unavailable")) {
                        OutlinedButton(onClick = {
                            logDiagnostic("INFO", "recognition_retry_tapped", "previousStatus=${recognitionStatus.take(180)}")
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
                        Text("Microphone access is required for voice-verified repetitions.", color = Color(0xFFB6B0A2), style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = {
                            logDiagnostic("INFO", "microphone_permission_request_tapped")
                            microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }) {
                            Text("Enable microphone")
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        val now = System.currentTimeMillis()
                        logDiagnostic("INFO", if (!isPaused) "practice_pause_tapped" else "practice_resume_tapped", "count=$count; elapsedMillis=$elapsedMillis")
                        if (!isPaused) {
                            accumulatedMillis = elapsedMillis
                            isPaused = true
                            session?.let { current ->
                                val updated = current.copy(state = "PAUSED", elapsedPracticeMillis = elapsedMillis, updatedAtMillis = now)
                                session = updated
                                scope.launch { dao.updateElapsedTimeAndState(current.sessionId, elapsedMillis, "PAUSED", now) }
                                scope.launch { PracticeSessionManager(context).pause(current.sessionId) }
                            }
                            audioPlayer.pause()
                        } else {
                            segmentStartedAt = now
                            isPaused = false
                            session?.let { current ->
                                session = current.copy(state = "LISTENING", updatedAtMillis = now)
                                scope.launch {
                                    dao.setSessionState(current.sessionId, "LISTENING", now)
                                    if (voicePermissionGranted) PracticeSessionManager(context).resume(current.sessionId, alarm.spiritualNoDetectionTimeoutSeconds)
                                }
                            }
                            audioPlayer.resume()
                        }
                    },
                    modifier = Modifier.width(160.dp).height(52.dp),
                    border = BorderStroke(1.dp, Color(0xFF6C6C66)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFF0D5A0))
                ) {
                    Text(if (isPaused) "RESUME" else "PAUSE", fontWeight = FontWeight.Bold)
                }

                Text(
                    "Only a correctly recognized full phrase increases the count.",
                    color = Color(0xFF9B9C94),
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
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD6B36A), contentColor = Color(0xFF171710))
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("I’M AWAKE", fontWeight = FontWeight.Bold)
                }
            } else {
                Text("Your progress is saved automatically.", color = Color(0xFF777A73), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun recognitionProfileFor(
    practiceId: String,
    displayText: String,
    languageTag: String
): PhraseRecognitionProfile? {
    val phrases = when {
        practiceId.contains("waheguru_simran") -> setOf(
            "ਵਾਹਿਗੁਰੂ", "ਵਾਹਿਗੁਰੂ ਜੀ", "ਵਾਹੇਗੁਰੂ", "वाहेगुरु", "वाहिगुरु",
            "waheguru", "wahe guru", "waheguru ji"
        )
        practiceId.contains("satnam_waheguru") -> setOf(
            "ਸਤਿਨਾਮ ਵਾਹਿਗੁਰੂ", "ਸਤ ਨਾਮ ਵਾਹਿਗੁਰੂ",
            "सतनाम वाहेगुरु", "satnam waheguru"
        )
        practiceId.contains("mool_mantar") -> setOf(
            displayText,
            "ੴ ਸਤਿ ਨਾਮੁ ਕਰਤਾ ਪੁਰਖੁ ਨਿਰਭਉ ਨਿਰਵੈਰੁ ਅਕਾਲ ਮੂਰਤਿ ਅਜੂਨੀ ਸੈਭੰ ਗੁਰ ਪ੍ਰਸਾਦਿ",
            "ਇੱਕ ਓਅੰਕਾਰ ਸਤਿ ਨਾਮੁ ਕਰਤਾ ਪੁਰਖੁ ਨਿਰਭਉ ਨਿਰਵੈਰੁ ਅਕਾਲ ਮੂਰਤਿ ਅਜੂਨੀ ਸੈਭੰ ਗੁਰ ਪ੍ਰਸਾਦਿ",
            "ik onkar satnam karta purakh nirbhau nirvair akal moorat ajooni saibhang gurprasad"
        )
        // A custom practice accepts exactly the phrase the user typed.
        practiceId.startsWith("custom.") && PhraseNormalizer.normalize(displayText).isNotBlank() -> setOf(displayText)
        else -> return null
    }
    return PhraseRecognitionProfile(
        id = "practice:$practiceId",
        languageTag = when (languageTag.lowercase()) {
            "pa", "pa-in" -> "pa-IN"
            "hi", "hi-in" -> "hi-IN"
            else -> languageTag.ifBlank { "pa-IN" }
        },
        acceptedPhrases = phrases
    )
}
