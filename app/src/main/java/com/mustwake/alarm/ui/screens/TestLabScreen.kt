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
import com.mustwake.alarm.spiritual.recognition.VoiceTemplateMicrophonePipeline
import com.mustwake.alarm.spiritual.recognition.VoiceTemplateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TestLabScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var practiceId by remember { mutableStateOf("builtin.waheguru") }
    var microphoneGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    var running by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var status by remember { mutableStateOf("Enter a trained Practice ID and start the on-device detector.") }
    var count by remember { mutableIntStateOf(0) }
    var lastScore by remember { mutableStateOf("—") }
    var lastNegativeScore by remember { mutableStateOf("—") }
    var error by remember { mutableStateOf<String?>(null) }
    val store = remember { VoiceTemplateStore(context) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        microphoneGranted = granted
        if (!granted) error = "Microphone permission is required."
    }

    fun stop() {
        job?.cancel()
        job = null
        running = false
        status = "Detector stopped. Test matches never modify alarm session progress."
    }

    DisposableEffect(Unit) { onDispose { job?.cancel() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Voice Detector Test Lab") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") } }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Offline DTW validation", style = MaterialTheme.typography.headlineSmall)
            Text(
                "This screen tests the same offline voice-template detector used by Spiritual Practice alarms. It is isolated from session counting and cannot dismiss or change an alarm.",
                style = MaterialTheme.typography.bodyMedium
            )
            OutlinedTextField(
                value = practiceId,
                onValueChange = { if (!running) practiceId = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Practice ID") },
                supportingText = { Text("Example: builtin.waheguru · Train the profile in Spiritual Practices first.") },
                singleLine = true
            )
            val profileReady = remember(practiceId) { store.isTrained(practiceId.trim()) }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enrollment profile", style = MaterialTheme.typography.titleMedium)
                    Text(if (profileReady) "Your voice profile is ready" else "Profile missing or needs re-enrollment")
                    Text("Minimum enrollment: 6 samples of your voice. Second-speaker samples are not required.", style = MaterialTheme.typography.bodySmall)
                    Text("This profile is trained from your voice. Other speakers are not guaranteed to match reliably.", style = MaterialTheme.typography.bodySmall)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Microphone: ${if (microphoneGranted) "Granted" else "Not granted"}", modifier = Modifier.weight(1f))
                if (!microphoneGranted) OutlinedButton(onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Grant") }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Live DTW results", style = MaterialTheme.typography.titleMedium)
                    Text("Test matches: $count", style = MaterialTheme.typography.headlineMedium)
                    Text("Voice-match score: $lastScore")
                    if (lastNegativeScore != "—") Text("Optional rejection score: $lastNegativeScore")
                    Text(status)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (running) {
                        Button(onClick = { stop() }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Stop, contentDescription = null)
                            Text("Stop detector")
                        }
                    } else {
                        Button(
                            onClick = {
                                if (!microphoneGranted) {
                                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    return@Button
                                }
                                error = null
                                count = 0
                                lastScore = "—"
                                lastNegativeScore = "—"
                                running = true
                                status = "Loading local profile…"
                                job = scope.launch {
                                    try {
                                        val profile = withContext(Dispatchers.IO) { store.load(practiceId.trim()) }
                                            ?: throw IllegalStateException("No valid voice profile. Record at least 6 samples in Spiritual Practices.")
                                        status = "Listening with local DTW. Speak only the enrolled phrase."
                                        VoiceTemplateMicrophonePipeline(context).listen(
                                            profile = profile,
                                            onMatch = { match ->
                                                scope.launch(Dispatchers.Main.immediate) {
                                                    count += 1
                                                    lastScore = "%.4f".format(java.util.Locale.ROOT, match.score)
                                                    lastNegativeScore = if (match.negativeScore.isFinite()) "%.4f".format(java.util.Locale.ROOT, match.negativeScore) else "Not used (single-speaker profile)"
                                                    status = "Your enrolled voice pattern matched the phrase."
                                                }
                                            }
                                        )
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Throwable) {
                                        error = failure.message ?: "Detector failed."
                                        status = "Detector stopped with an error."
                                    } finally {
                                        running = false
                                        job = null
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = null)
                            Text("Start DTW test")
                        }
                    }
                }
            }
        }
    }
}
