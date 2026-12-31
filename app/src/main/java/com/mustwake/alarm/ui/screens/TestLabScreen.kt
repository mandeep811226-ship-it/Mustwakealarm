package com.mustwake.alarm.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import com.mustwake.alarm.spiritual.recognition.IndicConformerCaptureMetrics
import com.mustwake.alarm.spiritual.recognition.IndicConformerMicrophonePipeline
import com.mustwake.alarm.spiritual.recognition.IndicConformerModelManager
import com.mustwake.alarm.spiritual.recognition.ExactPhraseValidator
import com.mustwake.alarm.spiritual.recognition.PhraseRecognitionProfile
import com.mustwake.alarm.spiritual.recognition.PhraseRecognitionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TestLabScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var permissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    var running by remember { mutableStateOf(false) }
    var captureActive by remember { mutableStateOf(false) }
    var modelReady by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Ready to check the Punjabi offline engine.") }
    var stage by remember { mutableStateOf("IDLE") }
    var progress by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var captureMetrics by remember { mutableStateOf<IndicConformerCaptureMetrics?>(null) }
    var utteranceCount by remember { mutableIntStateOf(0) }
    var passCount by remember { mutableIntStateOf(0) }
    var missCount by remember { mutableIntStateOf(0) }
    var lastUtteranceMillis by remember { mutableLongStateOf(0L) }
    var lastUtteranceRms by remember { mutableStateOf(0.0) }
    var lastUtterancePeak by remember { mutableIntStateOf(0) }
    var lastInferenceMillis by remember { mutableLongStateOf(0L) }
    var lastInferenceAudioMillis by remember { mutableLongStateOf(0L) }
    var lastTranscript by remember { mutableStateOf("No utterance decoded yet.") }
    var lastResult by remember { mutableStateOf("No phrase check yet.") }
    var targetPhrase by remember { mutableStateOf("ਵਾਹਿਗੁਰੂ") }
    val events = remember { mutableStateListOf<String>() }

    fun addEvent(message: String) {
        val time = java.text.SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(java.util.Date())
        events.add(0, "$time  $message")
        while (events.size > 8) events.removeAt(events.lastIndex)
    }

    fun onMain(action: () -> Unit) {
        scope.launch(Dispatchers.Main.immediate) { action() }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
        status = if (granted) "Microphone permission granted. Tap Start test." else "Microphone permission is required."
        addEvent(if (granted) "Microphone permission granted" else "Microphone permission denied")
    }

    fun downloadPunjabiModel() {
        if (running) return
        running = true
        modelReady = false
        stage = "MODEL_DOWNLOAD"
        status = "Downloading the Punjabi AI4Bharat model and token table…"
        progress = "Preparing download…"
        addEvent("Manual Punjabi model download requested")
        job = scope.launch {
            try {
                val manager = IndicConformerModelManager(context)
                var lastProgressUpdateAt = 0L
                manager.download { downloaded, total ->
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastProgressUpdateAt >= 250L || total == downloaded) {
                        lastProgressUpdateAt = now
                        onMain {
                            progress = if (total != null && total > 0L) {
                                "Model download · ${downloaded / 1_048_576L} / ${total / 1_048_576L} MB"
                            } else "Model download · ${downloaded / 1_048_576L} MB received"
                        }
                    }
                }
                modelReady = manager.isReady()
                check(modelReady) { "Punjabi model installation did not pass file validation. Retry the download." }
                stage = "MODEL_READY"
                status = "Punjabi model downloaded and verified. You can start the live test now."
                progress = null
                addEvent("Punjabi model download and verification completed")
            } catch (cancelled: CancellationException) {
                stage = "STOPPED"
                status = "Model download cancelled."
                progress = null
                addEvent("Model download cancelled")
                throw cancelled
            } catch (failure: Throwable) {
                stage = "ERROR"
                status = "Model download failed: " + (failure.message ?: failure.javaClass.simpleName)
                addEvent("DOWNLOAD ERROR · ${failure.message ?: failure.javaClass.simpleName}")
            } finally {
                running = false
            }
        }
    }

    fun startTest() {
        permissionGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!permissionGranted) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (running) return

        running = true
        captureActive = false
        modelReady = false
        stage = "MODEL_CHECK"
        status = "Checking the local Punjabi model files…"
        progress = null
        captureMetrics = null
        utteranceCount = 0
        passCount = 0
        missCount = 0
        lastUtteranceMillis = 0L
        lastInferenceMillis = 0L
        lastInferenceAudioMillis = 0L
        lastTranscript = "No utterance decoded yet."
        lastResult = "No phrase check yet."
        events.clear()
        addEvent("Test started")

        job = scope.launch {
            try {
                val manager = IndicConformerModelManager(context)
                modelReady = manager.isReady()
                check(modelReady) {
                    "Punjabi model is not installed. Tap Download Punjabi model first; live test will not download it automatically."
                }
                progress = null
                stage = "MODEL_READY"
                status = "Model ready. Initializing microphone and speech recognizer…"
                addEvent("Model and token table verified locally")

                val configuredTarget = targetPhrase.trim()
                check(configuredTarget.isNotEmpty()) { "Enter a target word or phrase before starting the test." }
                val profile = PhraseRecognitionProfile(
                    id = "test_lab.custom_target",
                    languageTag = "pa-IN",
                    acceptedPhrases = setOf(configuredTarget)
                )
                IndicConformerMicrophonePipeline(context).listen(
                    modelPath = manager.modelPath(),
                    tokensPath = manager.tokensPath(),
                    captureContext = "test_lab",
                    onStarted = {
                        onMain {
                            captureActive = true
                            stage = "CAPTURING"
                            status = "Microphone is active. Speak the target word/phrase ‘${targetPhrase.trim()}’, then pause. Other speech will be transcribed and marked NO MATCH."
                            addEvent("AudioRecord started · 16 kHz mono PCM16")
                        }
                    },
                    onCaptureMetrics = { metrics ->
                        onMain { captureMetrics = metrics }
                    },
                    onUtteranceCaptured = { durationMillis, rms, peak ->
                        onMain {
                            utteranceCount++
                            lastUtteranceMillis = durationMillis
                            lastUtteranceRms = rms
                            lastUtterancePeak = peak
                            stage = "DECODING"
                            status = "Utterance captured. Sending the in-memory audio segment to IndicConformer…"
                            addEvent("Utterance #$utteranceCount captured · ${durationMillis} ms")
                        }
                    },
                    onInferenceCompleted = { audioMillis, inferenceMillis, transcriptLength ->
                        onMain {
                            lastInferenceAudioMillis = audioMillis
                            lastInferenceMillis = inferenceMillis
                            addEvent("Inference completed · ${inferenceMillis} ms · transcript length $transcriptLength")
                        }
                    },
                    onTranscript = { transcript ->
                        val result = ExactPhraseValidator.validate(transcript, profile)
                        onMain {
                            lastTranscript = transcript?.takeIf { it.isNotBlank() } ?: "(empty transcript)"
                            lastResult = when (result) {
                                is PhraseRecognitionResult.Accepted -> {
                                    passCount++
                                    "PASS · exact phrase accepted · ${result.repetitionCount} repetition(s)"
                                }
                                PhraseRecognitionResult.NoMatch -> {
                                    missCount++
                                    "NO SPEECH · recognizer returned no usable text"
                                }
                                PhraseRecognitionResult.Uncertain -> {
                                    missCount++
                                    "NO MATCH · speech was decoded, but it did not match the configured full phrase"
                                }
                            }
                            stage = "CAPTURING"
                            status = "Ready for the next phrase. Speak, then pause to finish the utterance."
                            addEvent(lastResult)
                        }
                        MustWakeDiagnostics.record(
                            context = context,
                            category = "VOICE_TEST_LAB",
                            event = "indicconformer_test_phrase_validated",
                            details = "accepted=${result is PhraseRecognitionResult.Accepted};transcript_present=${!transcript.isNullOrBlank()};transcript_length=${transcript?.length ?: 0}"
                        )
                    },
                    onStopped = {
                        onMain {
                            captureActive = false
                            addEvent("Microphone capture stopped and released")
                        }
                    }
                )
            } catch (cancelled: CancellationException) {
                stage = "STOPPED"
                status = "Test stopped. Any active audio buffers were cleared."
                addEvent("Test cancelled by user or screen exit")
                throw cancelled
            } catch (failure: Throwable) {
                stage = "ERROR"
                status = "Test failed: " + (failure.message ?: failure.javaClass.simpleName)
                addEvent("ERROR · ${failure.javaClass.simpleName}: ${failure.message ?: "no details"}")
            } finally {
                running = false
                captureActive = false
                if (stage == "CAPTURING" || stage == "DECODING") {
                    stage = "STOPPED"
                    status = "Recognition stopped."
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        modelReady = IndicConformerModelManager(context).isReady()
        if (modelReady) {
            stage = "MODEL_READY"
            status = "Punjabi model is already installed. Ready for live testing."
        } else {
            stage = "MODEL_NOT_INSTALLED"
            status = "Download the Punjabi model once before starting a live test."
        }
    }

    DisposableEffect(Unit) {
        onDispose { job?.cancel() }
    }

    val metrics = captureMetrics
    val rmsProgress = ((metrics?.frameRms ?: 0.0) * 8.0).coerceIn(0.0, 1.0).toFloat()
    val sampleLabel = NumberFormat.getIntegerInstance(Locale.US).format(metrics?.totalSamples ?: 0L)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Punjabi Recognition Test Lab") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") } }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 14.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("AI4Bharat IndicConformer", style = MaterialTheme.typography.titleLarge)
                    Text("Punjabi (pa) · Sherpa-ONNX · 16 kHz mono · on-device CPU", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Model: ${if (modelReady) "READY · local" else "not verified in this test"}   |   Mic permission: ${if (permissionGranted) "GRANTED" else "NOT GRANTED"}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("Audio is processed on-device. The live transcript below is shown only on this screen and is not saved to diagnostics.", style = MaterialTheme.typography.bodySmall)
                }
            }

            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("CURRENT STATUS · $stage", style = MaterialTheme.typography.labelLarge)
                    Text(status, style = MaterialTheme.typography.bodyLarge)
                    progress?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                    Text(
                        when {
                            captureActive -> "MICROPHONE: CAPTURING"
                            running && stage.startsWith("MODEL") -> "MICROPHONE: NOT STARTED YET"
                            else -> "MICROPHONE: INACTIVE"
                        },
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("LIVE AUDIO CAPTURE", style = MaterialTheme.typography.titleMedium)
                    Text("Audio samples received: $sampleLabel")
                    Text("Capture time: ${(metrics?.elapsedMillis ?: 0L) / 1000.0} s")
                    Text("Current input level (RMS): " + String.format(Locale.ROOT, "%.5f", metrics?.frameRms ?: 0.0))
                    Box(Modifier.fillMaxWidth().height(10.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))) {
                        Box(Modifier.fillMaxWidth(rmsProgress).height(10.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)))
                    }
                    Text("Peak amplitude: ${metrics?.peakAmplitude ?: 0} / 32768")
                    Text("Voice activity: ${if (metrics?.speechDetected == true) "SPEECH DETECTED" else if (captureActive) "QUIET / WAITING FOR SPEECH" else "NOT CAPTURING"}")
                    Text("Current utterance buffer: ${metrics?.utteranceBufferMillis ?: 0L} ms")
                    Text("Adaptive noise floor: " + String.format(Locale.ROOT, "%.5f", metrics?.noiseFloorRms ?: 0.0))
                    Text("Input format: 16,000 samples/sec · mono · PCM16", style = MaterialTheme.typography.bodySmall)
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("SPEECH RECOGNITION", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = targetPhrase,
                        onValueChange = { targetPhrase = it },
                        enabled = !running,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Target word / phrase") },
                        supportingText = { Text("Enter one exact word or phrase. Other spoken sentences remain visible as transcripts but will not pass validation.") },
                        singleLine = true
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Utterances", style = MaterialTheme.typography.labelSmall)
                            Text("$utteranceCount", style = MaterialTheme.typography.headlineSmall)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Passed", style = MaterialTheme.typography.labelSmall)
                            Text("$passCount", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("No match", style = MaterialTheme.typography.labelSmall)
                            Text("$missCount", style = MaterialTheme.typography.headlineSmall)
                        }
                    }
                    Text("Last captured segment: ${lastUtteranceMillis} ms")
                    Text("Segment RMS: " + String.format(Locale.ROOT, "%.5f", lastUtteranceRms) + " · peak: $lastUtterancePeak")
                    Text("Last inference: ${lastInferenceMillis} ms for ${lastInferenceAudioMillis} ms of audio")
                    Text("Last result: $lastResult", style = MaterialTheme.typography.bodyMedium)
                    Text("WHAT THE MODEL HEARD", style = MaterialTheme.typography.labelLarge)
                    Text(lastTranscript, style = MaterialTheme.typography.bodyLarge)
                    Text("The transcript is temporary screen state only. It is not written to logs or saved as a recording.", style = MaterialTheme.typography.bodySmall)
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("RECENT EVENTS", style = MaterialTheme.typography.titleMedium)
                    if (events.isEmpty()) {
                        Text("No events yet. Tap Start test.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        events.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }

            Button(
                onClick = { downloadPunjabiModel() },
                enabled = !running && !modelReady,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (modelReady) "Punjabi model downloaded" else "Download Punjabi model")
            }
            Text(
                if (modelReady) "Model files are stored locally. Live test will use these files and will not download again."
                else "Download the large Punjabi model and its token table here first. This is a one-time on-device download.",
                style = MaterialTheme.typography.bodySmall
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { startTest() }, enabled = !running && modelReady, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Mic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (modelReady) "Start again" else "Start test")
                }
                OutlinedButton(
                    onClick = {
                        stage = "STOPPING"
                        status = "Stopping microphone and releasing audio buffers…"
                        addEvent("Stop requested")
                        job?.cancel()
                    },
                    enabled = running,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Stop")
                }
            }
        }
    }
}
