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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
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
import com.mustwake.alarm.spiritual.recognition.OfflinePhraseRecognitionEngine
import com.mustwake.alarm.spiritual.recognition.PhraseRecognitionProfile
import com.mustwake.alarm.spiritual.recognition.PhraseRecognitionResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun SpiritualPracticeFocusScreen(
    alarm: AlarmEntity,
    practice: SpiritualPracticeEntity,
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
    var recognitionStatus by remember { mutableStateOf("Checking offline speech recognition…") }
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

    LaunchedEffect(practice.id, alarm.id, voicePermissionGranted) {
        val manager = PracticeSessionManager(context)
        val existing = dao.getActiveSession(alarm.id)?.takeIf { it.practiceId == practice.id }
        val active = if (existing == null) {
            if (voicePermissionGranted) {
                manager.startSession(alarm.id, practice.id, null, alarm.spiritualNoDetectionTimeoutSeconds)
            } else {
                PracticeSessionEntity(
                    sessionId = UUID.randomUUID().toString(),
                    alarmId = alarm.id,
                    occurrenceId = null,
                    practiceId = practice.id,
                    state = "LISTENING",
                    sessionStartedAtMillis = System.currentTimeMillis(),
                    updatedAtMillis = System.currentTimeMillis()
                ).also { dao.saveSession(it) }
            }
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
        if (existing == null) {
            // Silence only the initial alarm when the user first enters this practice.
            // Re-opening the focus screen after a timeout must not silence a re-ring.
            val silenceAlarm = android.content.Intent(context, com.mustwake.alarm.service.AlarmRingingService::class.java).apply {
                action = com.mustwake.alarm.service.AlarmRingingService.ACTION_SPIRITUAL_DETECTION_RESUMED
                putExtra(com.mustwake.alarm.service.AlarmScheduler.EXTRA_ALARM_ID, alarm.id)
            }
            runCatching { context.startForegroundService(silenceAlarm) }
        }
    }

    LaunchedEffect(session?.sessionId, practice.id, voicePermissionGranted, complete, isPaused) {
        val active = session ?: return@LaunchedEffect
        if (!voicePermissionGranted || complete || isPaused) {
            recognitionStatus = if (!voicePermissionGranted) "Microphone permission is off. Manual counting is available." else "Voice recognition paused."
            return@LaunchedEffect
        }
        val profile = recognitionProfileFor(practice.id, practice.displayText, practice.name, practice.languageTag)
        val engine = OfflinePhraseRecognitionEngine(
            context = context,
            profile = profile,
            onVoiceActivity = {
                scope.launch {
                    PracticeSessionManager(context).recordVoiceActivity(active.sessionId, alarm.spiritualNoDetectionTimeoutSeconds)
                }
            },
            onResult = { result ->
                when (result) {
                    is PhraseRecognitionResult.Accepted -> scope.launch {
                        val accepted = PracticeSessionManager(context).recordValidUtterance(active.sessionId, alarm.spiritualNoDetectionTimeoutSeconds)
                        if (accepted) {
                            val latest = dao.getSession(active.sessionId)
                            if (latest != null) {
                                session = latest
                                count = latest.acceptedRepetitions
                                accumulatedMillis = latest.elapsedPracticeMillis
                            }
                            recognitionStatus = "Recognized: " + result.normalizedPhrase
                        }
                    }
                    is PhraseRecognitionResult.Uncertain -> recognitionStatus = "Phrase not clear. Repeat the full phrase; count was not changed."
                    PhraseRecognitionResult.NoMatch -> recognitionStatus = "Listening. Only the selected Jaap phrase will count."
                    is PhraseRecognitionResult.Failure -> recognitionStatus = "Offline recognition error (" + result.errorCode + "). Manual counting remains available."
                }
            }
        )
        if (!engine.isAvailable) {
            recognitionStatus = "Offline speech recognition is not available on this phone. Manual counting is the fallback."
        } else {
            recognitionStatus = "Offline speech recognition is ready. Say the complete displayed phrase."
            try {
                while (true) {
                    engine.start()
                    delay(2_500L)
                }
            } finally {
                engine.release()
            }
        }
    }

    LaunchedEffect(session?.sessionId, complete) {
        val current = session
        if (complete && current != null && current.state != "TARGET_COMPLETED") {
            val updated = current.copy(state = "TARGET_COMPLETED", updatedAtMillis = System.currentTimeMillis())
            session = updated
            dao.saveSession(updated)
        }
    }

    LaunchedEffect(session?.sessionId, complete, isPaused) {
        while (session != null && !complete && !isPaused) {
            delay(1_000L)
            val now = System.currentTimeMillis()
            elapsedMillis = accumulatedMillis + (now - segmentStartedAt).coerceAtLeast(0L)
            val current = session
            if (current != null) {
                val updated = current.copy(elapsedPracticeMillis = elapsedMillis, updatedAtMillis = now)
                session = updated
                dao.saveSession(updated)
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
                }
                OutlinedButton(onClick = {
                    val now = System.currentTimeMillis()
                    if (!isPaused) {
                        accumulatedMillis = elapsedMillis
                        isPaused = true
                        session?.let { current ->
                            val updated = current.copy(state = "PAUSED", elapsedPracticeMillis = elapsedMillis, updatedAtMillis = now)
                            session = updated
                            scope.launch { dao.saveSession(updated) }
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
                                dao.saveSession(updated)
                                if (voicePermissionGranted) {
                                    PracticeSessionManager(context).resume(current.sessionId, alarm.spiritualNoDetectionTimeoutSeconds)
                                    val monitor = android.content.Intent(context, SpiritualVoiceActivityService::class.java).apply {
                                        action = SpiritualVoiceActivityService.ACTION_START_MONITOR
                                        putExtra(SpiritualVoiceActivityService.EXTRA_SESSION_ID, current.sessionId)
                                        putExtra(SpiritualVoiceActivityService.EXTRA_ALARM_ID, alarm.id)
                                        putExtra(SpiritualVoiceActivityService.EXTRA_TIMEOUT_SECONDS, alarm.spiritualNoDetectionTimeoutSeconds)
                                    }
                                    context.startForegroundService(monitor)
                                }
                            }
                        }
                        audioPlayer.resume()
                    }
                }) { Text(if (isPaused) "Resume" else "Pause") }
                Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Manual fallback", style = MaterialTheme.typography.titleMedium)
                        Text("Use only if offline speech recognition is unavailable or misses a phrase.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.height(14.dp))
                        FilledTonalButton(
                            onClick = {
                                val current = session ?: return@FilledTonalButton
                                val now = System.currentTimeMillis()
                                val updated = current.copy(
                                    acceptedRepetitions = count + 1,
                                    elapsedPracticeMillis = elapsedMillis,
                                    updatedAtMillis = now
                                )
                                count += 1
                                session = updated
                                scope.launch { dao.saveSession(updated) }
                            },
                            enabled = !complete,
                            shape = CircleShape
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Text(" Count one")
                        }
                    }
                }
            }
            if (complete) {
                Button(
                    onClick = {
                        val current = session ?: return@Button
                        scope.launch {
                            PracticeSessionManager(context).pause(current.sessionId)
                                                        dao.setSessionState(current.sessionId, "AWAITING_AWAKE_CONFIRMATION", System.currentTimeMillis())
                            onConfirmAwake(current.sessionId)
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
    name: String,
    languageTag: String
): PhraseRecognitionProfile {
    val phrases = when {
        practiceId.contains("waheguru_simran") -> setOf(
            "ਵਾਹਿਗੁਰੂ", "ਵਾਹਿਗੁਰੂ ਜੀ", "ਵਾਹੇਗੁਰੂ", "वाहेगुरु", "वाहिगुरु",
            "waheguru", "wahe guru", "waheguru ji"
        )
        practiceId.contains("satnam_waheguru") -> setOf(
            "ਸਤਿਨਾਮ ਵਾਹਿਗੁਰੂ", "ਸਤ ਨਾਮ ਵਾਹਿਗੁਰੂ", "ਸਤਿਨਾਮ", "ਸਤ ਨਾਮ",
            "सतनाम वाहेगुरु", "सतनाम", "satnam waheguru", "satnam"
        )
        practiceId.contains("mool_mantar") -> setOf(
            displayText,
            "ੴ ਸਤਿ ਨਾਮੁ ਕਰਤਾ ਪੁਰਖੁ ਨਿਰਭਉ ਨਿਰਵੈਰੁ ਅਕਾਲ ਮੂਰਤਿ ਅਜੂਨੀ ਸੈਭੰ ਗੁਰ ਪ੍ਰਸਾਦਿ",
            "ik onkar satnam karta purakh nirbhau nirvair akal moorat ajooni saibhang gurprasad"
        )
        else -> setOf(displayText, name)
    }
    return PhraseRecognitionProfile(
        id = "practice:$practiceId",
        languageTag = if (languageTag.isBlank()) "pa-IN" else languageTag,
        acceptedPhrases = phrases
    )
}
