package com.mustwake.alarm.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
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
import com.mustwake.alarm.spiritual.audio.SpiritualAudioPlayer
import com.mustwake.alarm.spiritual.data.SpiritualPracticeEntity
import com.mustwake.alarm.spiritual.data.PracticeSessionEntity
import com.mustwake.alarm.spiritual.session.PracticeSessionManager
import com.mustwake.alarm.spiritual.recognition.WhisperModelManager
import com.mustwake.alarm.spiritual.recognition.WhisperMicrophonePipeline
import com.mustwake.alarm.spiritual.recognition.ExactPhraseValidator
import com.mustwake.alarm.spiritual.recognition.PhraseRecognitionProfile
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
    var session by remember { mutableStateOf<PracticeSessionEntity?>(null) }
    var count by remember { mutableIntStateOf(0) }
    var countVisible by remember { mutableStateOf(practice.countVisible) }
    var elapsedMillis by remember { mutableLongStateOf(0L) }
    var segmentStartedAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var accumulatedMillis by remember { mutableLongStateOf(0L) }
    var isPaused by remember { mutableStateOf(false) }
    var recognitionStatus by remember { mutableStateOf("Preparing offline Whisper…") }
    var modelProgress by remember { mutableStateOf<String?>(null) }
    var voicePermissionGranted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    val microphonePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> voicePermissionGranted = granted }
    val targetCount = practice.repetitionTarget ?: 0
    val targetDuration = practice.durationMillis ?: 0L
    val complete = when (practice.targetMode) {
        "COUNT" -> targetCount > 0 && count >= targetCount
        "DURATION" -> targetDuration > 0L && elapsedMillis >= targetDuration
        "COUNT_AND_DURATION" -> targetCount > 0 && targetDuration > 0L && count >= targetCount && elapsedMillis >= targetDuration
        else -> false
    }

    LaunchedEffect(practice.id, alarm.id, occurrenceId, voicePermissionGranted) {
        val manager = PracticeSessionManager(context)
        val existing = dao.getActiveSession(alarm.id, occurrenceId)?.takeIf { it.practiceId == practice.id && (occurrenceId == null || it.occurrenceId == null || it.occurrenceId == occurrenceId) }
        val active = if (existing == null) {
            // Always persist the deadline. Without microphone permission the
            // voice-only practice cannot progress and must not expose a manual counter.
            manager.startSession(alarm.id, practice.id, occurrenceId, alarm.spiritualNoDetectionTimeoutSeconds)
        } else {
            if (existing.state != "LISTENING" && voicePermissionGranted) {
                manager.resume(existing.sessionId, alarm.spiritualNoDetectionTimeoutSeconds)
                dao.getSession(existing.sessionId) ?: existing
            } else if (existing.state != "LISTENING") {
                dao.setSessionState(existing.sessionId, "LISTENING", System.currentTimeMillis())
                dao.getSession(existing.sessionId) ?: existing
            } else if (voicePermissionGranted) {
                manager.resume(existing.sessionId, alarm.spiritualNoDetectionTimeoutSeconds)
                dao.getSession(existing.sessionId) ?: existing
            } else existing
        }
        session = active
        count = active.acceptedRepetitions
        accumulatedMillis = active.elapsedPracticeMillis
        segmentStartedAt = System.currentTimeMillis()
        elapsedMillis = active.elapsedPracticeMillis
        if (practice.audioMode == "LOCAL_FILE" && !practice.audioUri.isNullOrBlank()) {
            runCatching { audioPlayer.play(Uri.parse(practice.audioUri)) }
        }
        // Opening the practice screen must never silence the alarm. Ringing remains
        // active until the practice reaches its explicit completion hand-off.
    }

    LaunchedEffect(session?.sessionId, practice.id, voicePermissionGranted, complete, isPaused) {
        val active = session ?: return@LaunchedEffect
        if (!voicePermissionGranted || complete || isPaused) {
            recognitionStatus = when {
                !voicePermissionGranted -> "Microphone permission is required for offline voice counting."
                else -> "Voice recognition paused."
            }
            modelProgress = null
            return@LaunchedEffect
        }
        val profile = recognitionProfileFor(practice.id, practice.displayText, practice.languageTag)
        if (!practice.voiceRecognitionValidated || profile == null) {
            recognitionStatus = "This practice does not have a validated offline voice profile. Voice counting is disabled."
            modelProgress = null
            return@LaunchedEffect
        }
        val manager = WhisperModelManager(context)
        try {
            recognitionStatus = "Checking offline Whisper model…"
            val modelPath = withContext(Dispatchers.IO) { manager.modelPathOrNull() } ?: run {
                recognitionStatus = "Downloading offline Whisper model…"
                manager.download { downloaded, total ->
                    modelProgress = if (total != null) {
                        "Whisper model: ${(downloaded * 100L / total).coerceIn(0L, 100L)}%"
                    } else {
                        "Whisper model: ${downloaded / (1024L * 1024L)} MB downloaded"
                    }
                }.absolutePath
            }
            modelProgress = null
            recognitionStatus = "Whisper ready. Say the complete displayed phrase."
            WhisperMicrophonePipeline(context).listen(modelPath, profile.languageTag) { transcript ->
                when (val result = ExactPhraseValidator.validate(transcript, profile)) {
                    is PhraseRecognitionResult.Accepted -> scope.launch {
                        val accepted = PracticeSessionManager(context)
                            .recordValidUtterance(active.sessionId, alarm.spiritualNoDetectionTimeoutSeconds)
                        if (accepted) {
                            val latest = dao.getSession(active.sessionId)
                            if (latest != null) {
                                session = latest
                                count = latest.acceptedRepetitions
                                accumulatedMillis = latest.elapsedPracticeMillis
                            }
                            recognitionStatus = "Full practice phrase detected. Repetition count updated."
                        }
                    }
                    PhraseRecognitionResult.NoMatch ->
                        recognitionStatus = "Listening. Only the complete selected phrase will count."
                    PhraseRecognitionResult.Uncertain ->
                        recognitionStatus = "Phrase did not exactly match. Count unchanged."
                }
            }
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Throwable) {
            modelProgress = null
            recognitionStatus = "Offline Whisper unavailable: ${error.message ?: "setup or microphone error"}. Reopen practice to retry."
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

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("SPIRITUAL PRACTICE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                Text(practice.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Text(practice.displayText, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Medium)
                if (countVisible) {
                    Text(count.toString(), style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Bold)
                    Text(if (targetCount > 0) "of $targetCount repetitions" else "Repetitions", color = MaterialTheme.colorScheme.secondary)
                } else {
                    Text("Focus on your practice", style = MaterialTheme.typography.titleMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        countVisible = !countVisible
                        scope.launch {
                            dao.updatePractice(practice.copy(countVisible = countVisible, updatedAtMillis = System.currentTimeMillis()))
                        }
                    }) {
                        Icon(if (countVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = if (countVisible) "Hide count" else "Show count")
                    }
                    Text(if (countVisible) "Hide count" else "Show count")
                }
                Text("Practice time: " + (elapsedMillis / 60_000L).toString() + " min", color = MaterialTheme.colorScheme.secondary)
                if (!voicePermissionGranted) {
                    Text("Voice activity timeout is off. Enable microphone access to re-ring after 10/15/20 seconds without detected speech.", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                        Text("Enable microphone for voice recognition")
                    }
                } else {
                    Text(recognitionStatus, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                    modelProgress?.let { Text(it, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall) }
                }
                OutlinedButton(onClick = {
                    val now = System.currentTimeMillis()
                    if (!isPaused) {
                        accumulatedMillis = elapsedMillis
                        isPaused = true
                        session?.let { current ->
                            val updated = current.copy(state = "PAUSED", elapsedPracticeMillis = elapsedMillis, updatedAtMillis = now)
                            session = updated
                            scope.launch { dao.updateElapsedTimeAndState(current.sessionId, elapsedMillis, "PAUSED", now) }
                        }
                        audioPlayer.pause()
                        session?.let { current ->
                            scope.launch {
                                PracticeSessionManager(context).pause(current.sessionId)
                            }
                        }
                    } else {
                        segmentStartedAt = now
                        isPaused = false
                        session?.let { current ->
                            val updated = current.copy(state = "LISTENING", updatedAtMillis = now)
                            session = updated
                            scope.launch {
                                dao.setSessionState(current.sessionId, "LISTENING", now)
                                if (voicePermissionGranted) {
                                    PracticeSessionManager(context).resume(current.sessionId, alarm.spiritualNoDetectionTimeoutSeconds)
                                }
                            }
                        }
                        audioPlayer.resume()
                    }
                }) { Text(if (isPaused) "Resume" else "Pause") }
                Text(
                    "Only a correctly recognized full phrase increases the count. No manual counting is available.",
                    color = MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (complete) {
                Button(
                    onClick = {
                        val current = session ?: return@Button
                        scope.launch {
                            val completed = PracticeSessionManager(context)
                                .completeAwaitingAwakeConfirmation(current.sessionId)
                            if (completed) {
                                session = dao.getSession(current.sessionId) ?: current.copy(
                                    state = "AWAITING_AWAKE_CONFIRMATION",
                                    updatedAtMillis = System.currentTimeMillis()
                                )
                                onConfirmAwake(current.sessionId)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Text(" I'M AWAKE")
                }
            } else {
                Text("Your progress is saved automatically.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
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
            "ik onkar satnam karta purakh nirbhau nirvair akal moorat ajooni saibhang gurprasad"
        )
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
