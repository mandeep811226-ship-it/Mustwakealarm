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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import com.mustwake.alarm.spiritual.recognition.IndicConformerMicrophonePipeline
import com.mustwake.alarm.spiritual.recognition.IndicConformerModelManager
import com.mustwake.alarm.spiritual.recognition.ExactPhraseValidator
import com.mustwake.alarm.spiritual.recognition.PhraseRecognitionProfile
import com.mustwake.alarm.spiritual.recognition.PhraseRecognitionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TestLabScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var permissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("AI4Bharat IndicConformer Punjabi · offline test") }
    var progress by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
        status = if (granted) "Microphone permission granted. Tap Start test." else "Microphone permission is required."
    }

    fun startTest() {
        if (!permissionGranted) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (running) return
        running = true
        status = "Preparing Punjabi offline model…"
        job = scope.launch {
            try {
                val manager = IndicConformerModelManager(context)
                if (!manager.isReady()) {
                    manager.download { downloaded, total ->
                        progress = if (total != null && total > 0L) {
                            "Model download · ${downloaded / 1_048_576L} / ${total / 1_048_576L} MB"
                        } else "Model download · ${downloaded / 1_048_576L} MB"
                    }
                }
                progress = null
                status = "Model ready. Speak Waheguru once, then pause."
                val profile = PhraseRecognitionProfile(
                    id = "builtin.waheguru.pa",
                    languageTag = "pa-IN",
                    acceptedPhrases = setOf("ਵਾਹਿਗੁਰੂ", "ਵਾਹੇਗੁਰੂ", "ਵਾਹਿਗੁਰੂ ਜੀ", "waheguru", "wahe guru", "waheguru ji")
                )
                IndicConformerMicrophonePipeline(context).listen(
                    modelPath = manager.modelPath(),
                    tokensPath = manager.tokensPath(),
                    onStarted = { status = "Listening · Punjabi offline speech recognition" },
                    onTranscript = { transcript ->
                        val result = ExactPhraseValidator.validate(transcript, profile)
                        status = when (result) {
                            is PhraseRecognitionResult.Accepted -> "PASS · Waheguru phrase recognized"
                            PhraseRecognitionResult.NoMatch -> "No speech detected · try again"
                            PhraseRecognitionResult.Uncertain -> "Speech detected, but it did not match Waheguru"
                        }
                        MustWakeDiagnostics.record(
                            context = context,
                            category = "VOICE_TEST_LAB",
                            event = "indicconformer_test_phrase_validated",
                            details = "accepted=${result is PhraseRecognitionResult.Accepted};transcript_present=${!transcript.isNullOrBlank()};transcript_length=${transcript?.length ?: 0}"
                        )
                    },
                    onStopped = { running = false }
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                progress = null
                running = false
                status = "Test failed: " + (failure.message ?: failure.javaClass.simpleName)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { job?.cancel() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Punjabi Recognition Test Lab") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") } }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("AI4Bharat IndicConformer", style = MaterialTheme.typography.titleLarge)
                    Text("Punjabi (pa) · Sherpa-ONNX · 16 kHz mono · on-device CPU", style = MaterialTheme.typography.bodyMedium)
                    Text("No personal voice enrollment. Audio is processed locally and is not saved.", style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(status, style = MaterialTheme.typography.bodyLarge)
            progress?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { startTest() }, enabled = !running) {
                    Icon(Icons.Default.Mic, contentDescription = null)
                    Text(" Start test")
                }
                OutlinedButton(onClick = { job?.cancel(); running = false; status = "Test stopped." }, enabled = running) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Text(" Stop")
                }
            }
        }
    }
}
