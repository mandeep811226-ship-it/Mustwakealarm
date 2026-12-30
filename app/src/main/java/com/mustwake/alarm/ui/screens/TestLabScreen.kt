package com.mustwake.alarm.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import com.mustwake.alarm.spiritual.recognition.ExactPhraseValidator
import com.mustwake.alarm.spiritual.recognition.PhraseRecognitionProfile
import com.mustwake.alarm.spiritual.recognition.PhraseRecognitionResult
import com.mustwake.alarm.spiritual.recognition.WhisperMicrophonePipeline
import com.mustwake.alarm.spiritual.recognition.VoiceTemplateStore
import com.mustwake.alarm.spiritual.recognition.VoiceTemplateMicrophonePipeline
import com.mustwake.alarm.spiritual.recognition.WhisperModelManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.mustwake.alarm.spiritual.recognition.WhisperAudioDiagnostic
import com.mustwake.alarm.spiritual.recognition.GroqSpeechToText
import com.mustwake.alarm.research.ResearchSecrets
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

private object TestLabBackgroundWork {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @Volatile var activeJob: Job? = null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TestLabScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = TestLabBackgroundWork.scope
    val lifecycleOwner = LocalLifecycleOwner.current
    val modelManager = remember { WhisperModelManager(context) }
    var microphoneGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    var modelReady by remember { mutableStateOf(false) }
    var modelProgress by remember { mutableStateOf<String?>(null) }
    var isRunning by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Ready to test. This lab does not start alarms or change Jaap counts.") }
    var transcript by remember { mutableStateOf("—") }
    var matchResult by remember { mutableStateOf("Waiting for a recognized phrase") }
    var liveLevel by remember { mutableStateOf("No audio level yet") }
    var expectedPhrase by remember { mutableStateOf("Waheguru") }
    var selectedEngine by remember { mutableStateOf("Groq") }
    var enrolledPracticeId by remember { mutableStateOf("builtin.waheguru") }
    var detectorCount by remember { mutableStateOf(0) }
    var detectorScore by remember { mutableStateOf("—") }
    var activeProvider by remember { mutableStateOf("Not started") }
    var fallbackDetail by remember { mutableStateOf("No fallback event") }
    var groqModel by remember { mutableStateOf(context.getSharedPreferences("mustwake_groq", android.content.Context.MODE_PRIVATE).getString("model", "whisper-large-v3-turbo") ?: "whisper-large-v3-turbo") }
    var languageTag by remember { mutableStateOf("pa-IN") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var testJob by remember { mutableStateOf(TestLabBackgroundWork.activeJob) }
    var diagnosticBusy by remember { mutableStateOf(false) }
    var recordingFile by remember { mutableStateOf<File?>(null) }
    var recordingSummary by remember { mutableStateOf("No WAV recording yet.") }
    var diagnosticStatus by remember { mutableStateOf("Record a clean 10-second sample, then transcribe that exact WAV file.") }
    val audioDiagnostic = remember { WhisperAudioDiagnostic(context) }

    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun log(event: String, details: String = "", level: String = "INFO") {
        MustWakeDiagnostics.record(
            context = context.applicationContext,
            level = level,
            category = "test_lab_voice",
            event = event,
            details = details
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        microphoneGranted = granted
        status = if (granted) "Microphone permission granted." else "Microphone permission denied."
        log("microphone_permission_result", "granted=$granted", if (granted) "INFO" else "WARN")
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                microphoneGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    fun stopTest() {
        testJob?.cancel()
        testJob = null
        TestLabBackgroundWork.activeJob = null
        isRunning = false
        status = "Test stopped."
        log("voice_test_stopped")
    }

    fun startTest() {
        if (!microphoneGranted) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (expectedPhrase.isBlank()) {
            errorText = "Enter the phrase you want to test."
            return
        }
        errorText = null
        transcript = "Listening…"
        matchResult = "Waiting for a recognized phrase"
        isRunning = true
        status = when (selectedEngine) {
            "Groq" -> "Preparing Groq primary recognition…"
            "Voice Detector" -> "Preparing enrolled on-device detector…"
            else -> "Preparing offline Whisper recognition…"
        }
        activeProvider = selectedEngine
        fallbackDetail = if (selectedEngine == "Voice Detector") "Local MFCC templates only · no transcript · no cloud · no session count changes." else if (selectedEngine == "Groq") "Whisper fallback initializes only if Groq fails." else "Cloud audio upload disabled for this test."
        log("voice_test_started", "language=$languageTag;expected_phrase_length=${expectedPhrase.length}")
        testJob = scope.launch {
            TestLabBackgroundWork.activeJob = kotlinx.coroutines.currentCoroutineContext()[Job]
            try {
                if (selectedEngine == "Voice Detector") {
                    val enrolled = withContext(Dispatchers.IO) {
                        VoiceTemplateStore(context).load(enrolledPracticeId.trim())
                    } ?: error("No trained voice profile found for this Practice ID. Train it in Spiritual Practices first.")
                    detectorCount = 0
                    VoiceTemplateMicrophonePipeline(context).listen(
                        profile = enrolled,
                        onLevel = { level -> mainHandler.post { liveLevel = "RMS ${"%.3f".format(java.util.Locale.ROOT, level)}" } },
                        onMatch = { match ->
                            mainHandler.post {
                                detectorCount += 1
                                detectorScore = "%.4f".format(java.util.Locale.ROOT, match.score)
                                matchResult = "MATCH #$detectorCount · template ${match.templateIndex} · score $detectorScore"
                            }
                            log("voice_template_match", "score=${match.score};template=${match.templateIndex};test_only=true")
                        }
                    )
                }
                val key = ResearchSecrets.get(context, "groq_api_key").trim()
                if (selectedEngine == "Groq") {
                    check(key.startsWith("gsk_")) { "Groq API key missing. Open Groq API Settings and save your key." }
                    val connectivity = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                    val network = connectivity.activeNetwork
                    val capabilities = network?.let { connectivity.getNetworkCapabilities(it) }
                    check(capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true) {
                        "Internet unavailable. Groq primary test cannot run; select Whisper to test offline."
                    }
                }
                val modelPath = if (selectedEngine == "Whisper") {
                    modelManager.modelPathOrNull() ?: error("Whisper model missing. Download and verify it to run the Whisper test.")
                } else modelManager.modelPathOrNull()
                if (modelPath != null) modelReady = true
                status = if (selectedEngine == "Groq") "Groq primary selected. Whisper initializes only if Groq fails." else "Whisper model ready. Microphone is starting."
                val profile = PhraseRecognitionProfile(
                    id = "test-lab-custom",
                    languageTag = languageTag,
                    acceptedPhrases = setOf(expectedPhrase)
                )
                val cloudTranscriber: (suspend (ShortArray) -> String?)? = if (selectedEngine == "Groq") {
                    { samples -> kotlinx.coroutines.withContext(Dispatchers.IO) { GroqSpeechToText.transcribe(key, groqModel, languageTag, samples) } }
                } else null
                WhisperMicrophonePipeline(context).listen(
                    modelPath = modelPath,
                    languageTag = languageTag,
                    cloudTranscriber = cloudTranscriber,
                    onListening = {
                        mainHandler.post { status = "Listening — speak the phrase now." }
                        log("audio_capture_listening")
                    },
                    onRecognitionState = { recognitionState ->
                        mainHandler.post {
                            status = recognitionState
                            when {
                                recognitionState.contains("Transcribed by Groq", true) -> activeProvider = "Groq ✓"
                                recognitionState.contains("Whisper:", true) || recognitionState.contains("Transcribed by Whisper", true) -> activeProvider = "Offline Whisper"
                                recognitionState.contains("falling back", true) -> { activeProvider = "Groq failed · Whisper fallback"; fallbackDetail = recognitionState }
                            }
                        }
                        log("recognition_state", "state=$recognitionState")
                    },
                    onAudioLevel = { rms, peak, voicedFrames, totalFrames ->
                        mainHandler.post {
                            liveLevel = "RMS ${"%.0f".format(java.util.Locale.ROOT, rms)} · Peak $peak · Speech-like frames $voicedFrames/$totalFrames"
                        }
                    },
                    onTranscript = { result ->
                        if (!result.isNullOrBlank()) {
                            val validation = ExactPhraseValidator.validate(result, profile)
                            mainHandler.post {
                            transcript = result
                            matchResult = when (validation) {
                                is PhraseRecognitionResult.Accepted -> "PASS · Exact phrase recognized"
                                PhraseRecognitionResult.NoMatch -> "NO MATCH · No usable speech detected"
                                PhraseRecognitionResult.Uncertain -> "UNCERTAIN · Transcript differs from the expected phrase"
                            }
                            log(
                                "phrase_validation_result",
                                "result=${validation::class.java.simpleName};transcript_length=${result.length}"
                            )
                            }
                        } else {
                            mainHandler.post { matchResult = "NO MATCH · No transcript returned" }
                        }
                    }
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                errorText = error.message ?: error.javaClass.simpleName
                status = "Voice test failed."
                log("voice_test_failed", "type=${error.javaClass.simpleName};message=${error.message ?: "none"}", "ERROR")
            } finally {
                isRunning = false
                testJob = null
                TestLabBackgroundWork.activeJob = null
            }
        }
    }

    fun recordDiagnosticAudio() {
        if (!microphoneGranted) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (isRunning || diagnosticBusy) return
        diagnosticBusy = true
        errorText = null
        diagnosticStatus = "Recording for 10 seconds. Speak the expected phrase clearly."
        log("wav_recording_started", "duration_ms=10000;sample_rate=16000;channels=1;format=PCM16")
        scope.launch {
            try {
                val recording = audioDiagnostic.recordToWav(10_000L)
                recordingFile = recording.file
                recordingSummary = "WAV verified · ${recording.durationMs} ms · ${recording.sampleCount} samples · RMS ${"%.4f".format(java.util.Locale.ROOT, recording.rms)} · peak ${recording.peak}"
                diagnosticStatus = "Recording saved locally. Now transcribe this exact WAV."
                log(
                    "wav_recording_completed",
                    "duration_ms=${recording.durationMs};samples=${recording.sampleCount};sample_rate=${recording.sampleRate};channels=1;bits=16;rms=${"%.5f".format(java.util.Locale.ROOT, recording.rms)};peak=${recording.peak};file_bytes=${recording.file.length()}"
                )
            } catch (error: Throwable) {
                errorText = error.message ?: error.javaClass.simpleName
                diagnosticStatus = "WAV recording failed."
                log("wav_recording_failed", "type=${error.javaClass.simpleName};message=${error.message ?: "none"}", "ERROR")
            } finally {
                diagnosticBusy = false
            }
        }
    }

    fun transcribeDiagnosticAudio() {
        val file = recordingFile ?: File(context.filesDir, "test-lab/audio/latest-recording.wav")
        if (!file.isFile) {
            errorText = "Record a WAV sample first."
            return
        }
        if (isRunning || diagnosticBusy) return
        diagnosticBusy = true
        errorText = null
        diagnosticStatus = "Validating WAV header and running offline Whisper inference…"
        log("wav_replay_transcription_started", "language=$languageTag;file_bytes=${file.length()}")
        scope.launch {
            try {
                val modelPath = modelManager.modelPathOrNull()
                    ?: error("Whisper model is not downloaded. Download and verify it above first.")
                modelReady = true
                val result = audioDiagnostic.transcribeWav(file, modelPath, languageTag)
                val text = result.text
                transcript = text?.takeIf { it.isNotBlank() } ?: "(No transcript returned)"
                val profile = PhraseRecognitionProfile(
                    id = "test-lab-custom",
                    languageTag = languageTag,
                    acceptedPhrases = setOf(expectedPhrase)
                )
                val validation = text?.takeIf { it.isNotBlank() }?.let {
                    ExactPhraseValidator.validate(it, profile)
                }
                matchResult = when (validation) {
                    is PhraseRecognitionResult.Accepted -> "PASS · Exact phrase recognized"
                    PhraseRecognitionResult.NoMatch -> "NO MATCH · Transcript did not match"
                    PhraseRecognitionResult.Uncertain -> "UNCERTAIN · Phrase could not be verified"
                    null -> "NO TRANSCRIPT · Whisper returned empty output"
                }
                diagnosticStatus = "WAV replay completed in ${result.inferenceDurationMs} ms for ${result.audioDurationMs} ms of audio."
                log(
                    "wav_replay_transcription_completed",
                    "audio_duration_ms=${result.audioDurationMs};samples=${result.sampleCount};inference_duration_ms=${result.inferenceDurationMs};transcript_present=${!text.isNullOrBlank()};transcript_length=${text?.length ?: 0};validation=${validation?.javaClass?.simpleName ?: "empty"}"
                )
            } catch (error: Throwable) {
                errorText = error.message ?: error.javaClass.simpleName
                diagnosticStatus = "WAV replay or Whisper inference failed."
                log("wav_replay_transcription_failed", "type=${error.javaClass.simpleName};message=${error.message ?: "none"}", "ERROR")
            } finally {
                diagnosticBusy = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Test Lab", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ISOLATED TEST ENVIRONMENT", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text("Tests run independently. They do not ring alarms, create practice sessions, or increment repetitions.", style = MaterialTheme.typography.bodyMedium)
                }
            }

            Text("VOICE RECOGNITION", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Run each recognition engine independently and inspect provider, transcript and exact-phrase result.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Choose which engine to test. Groq runs first only when selected; Whisper is tested separately.", style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { if (!isRunning) selectedEngine = "Groq" }, modifier = Modifier.weight(1f)) { Text(if (selectedEngine == "Groq") "✓ Groq primary" else "Groq primary") }
                OutlinedButton(onClick = { if (!isRunning) selectedEngine = "Whisper" }, modifier = Modifier.weight(1f)) { Text(if (selectedEngine == "Whisper") "✓ Whisper" else "Whisper") }
                OutlinedButton(onClick = { if (!isRunning) selectedEngine = "Voice Detector" }, modifier = Modifier.weight(1f)) { Text(if (selectedEngine == "Voice Detector") "✓ Detector" else "Detector") }
            }
            if (selectedEngine == "Voice Detector") {
                OutlinedTextField(
                    value = enrolledPracticeId,
                    onValueChange = { enrolledPracticeId = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Enrolled Practice ID") },
                    supportingText = { Text("Use the exact ID of a practice trained in Spiritual Practices.") },
                    singleLine = true
                )
                Text("Test-only matches: $detectorCount · Last DTW score: $detectorScore", style = MaterialTheme.typography.bodyMedium)
            }
            Text("Selected Groq model: $groqModel", style = MaterialTheme.typography.bodySmall)
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Microphone permission")
                        Text(if (microphoneGranted) "Granted" else "Not granted", color = if (microphoneGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    }
                    if (!microphoneGranted) {
                        OutlinedButton(onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Grant microphone permission")
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Whisper model")
                        Text(if (modelReady) "Verified" else "Not checked")
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                modelProgress = "Checking model integrity…"
                                runCatching {
                                    modelReady = modelManager.isModelReady()
                                    modelProgress = if (modelReady) "Whisper model verified" else "Model not installed — download required"
                                }.onFailure {
                                    modelReady = false
                                    modelProgress = "Model check failed: ${it.message}"
                                }
                            }
                        },
                        enabled = !diagnosticBusy && !isRunning,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Check model") }
                    Button(
                        onClick = {
                            scope.launch {
                                modelReady = false
                                modelProgress = "Downloading Whisper Tiny model…"
                                runCatching {
                                    val file = modelManager.download { downloaded, total ->
                                        val value = if (total != null && total > 0L) {
                                            "Downloading: ${(downloaded * 100L / total).coerceIn(0L, 100L)}% · ${downloaded / (1024L * 1024L)} / ${total / (1024L * 1024L)} MB"
                                        } else "${downloaded / (1024L * 1024L)} MB downloaded"
                                        mainHandler.post { modelProgress = value }
                                    }
                                    modelReady = modelManager.isModelReady()
                                    check(modelReady) { "Downloaded file did not pass SHA-256 verification." }
                                    modelProgress = "Whisper Tiny model verified · ${file.length() / (1024L * 1024L)} MB"
                                }.onFailure {
                                    modelReady = false
                                    modelProgress = "Download failed: ${it.message ?: "unknown error"}. Tap Download & verify to retry."
                                }
                            }
                        },
                        enabled = !diagnosticBusy && !isRunning,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (modelReady) "Download again / repair model" else "Download & verify Whisper model") }
                    modelProgress?.let { Text("MODEL DOWNLOAD / VERIFICATION: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
                }
            }

            OutlinedTextField(
                value = expectedPhrase,
                onValueChange = { expectedPhrase = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Expected phrase") },
                supportingText = { Text("Example: Waheguru, वाहेगुरु, or ਵਾਹਿਗੁਰੂ") },
                singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("pa-IN" to "Punjabi", "hi-IN" to "Hindi", "en-US" to "English").forEach { (tag, label) ->
                    OutlinedButton(onClick = { languageTag = tag }) {
                        Text(if (languageTag == tag) "✓ $label" else label)
                    }
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("RECORD & REPLAY DIAGNOSTIC", fontWeight = FontWeight.Bold)
                    Text(
                        "This records a 10-second WAV locally. Use the engine selector above for live Groq-primary or Whisper-only tests; this replay action remains an isolated Whisper diagnostic.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(recordingSummary, style = MaterialTheme.typography.bodySmall)
                    Text(diagnosticStatus, style = MaterialTheme.typography.bodyMedium)
                    Button(
                        onClick = { recordDiagnosticAudio() },
                        enabled = !diagnosticBusy && !isRunning && microphoneGranted,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null)
                        Text("Record 10-second WAV")
                    }
                    OutlinedButton(
                        onClick = { transcribeDiagnosticAudio() },
                        enabled = !diagnosticBusy && !isRunning && (recordingFile?.isFile == true || File(context.filesDir, "test-lab/audio/latest-recording.wav").isFile),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Transcribe saved WAV with Whisper")
                    }
                    if (diagnosticBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("LIVE TEST", fontWeight = FontWeight.Bold)
                    Text("EXPECTED PHRASE: $expectedPhrase", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                    Text("SELECTED ENGINE: $selectedEngine", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text("ACTUAL PROVIDER: $activeProvider", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text("FALLBACK / PRIVACY: $fallbackDetail", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    Text(status, style = MaterialTheme.typography.bodyMedium)
                    Text("Microphone level: $liveLevel", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    Text("Transcript", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                    Text(transcript, style = MaterialTheme.typography.bodyLarge)
                    Text(matchResult, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    errorText?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    if (isRunning && modelProgress?.contains("MB") == true) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (isRunning) {
                        Button(onClick = { stopTest() }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Stop, contentDescription = null)
                            Spacer(Modifier.height(2.dp))
                            Text("Stop test")
                        }
                    } else {
                        Button(onClick = { startTest() }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Mic, contentDescription = null)
                            Text("Start voice test")
                        }
                    }
                }
            }

            Text("VIDEO TESTING", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Not connected yet", fontWeight = FontWeight.SemiBold)
                    Text("A separate video test module will be added here for rendering, playback, and export checks.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
