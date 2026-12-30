package com.mustwake.alarm.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.mustwake.alarm.spiritual.recognition.SubsequenceDtwMatcher
import com.mustwake.alarm.spiritual.recognition.VoiceMfcc
import com.mustwake.alarm.spiritual.recognition.VoiceTemplateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

@Composable
fun VoiceEnrollmentDialog(
    practiceId: String,
    practiceName: String,
    onSaved: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { VoiceTemplateStore(context) }
    var samples by remember { mutableStateOf<List<List<FloatArray>>>(emptyList()) }
    var negative by remember { mutableStateOf<List<FloatArray>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Record 6–20 clear repetitions. Use your normal voice and vary pace slightly.") }
    var error by remember { mutableStateOf<String?>(null) }
    var permissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionGranted = it
        if (!it) error = "Microphone permission is required for enrollment."
    }

    suspend fun capture(): ShortArray = withContext(Dispatchers.IO) {
        val rate = VoiceMfcc.SAMPLE_RATE
        val minBytes = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minBytes > 0) { "Microphone is unavailable." }
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBytes, rate * 2)
        )
        check(recorder.state == AudioRecord.STATE_INITIALIZED) { recorder.release(); "Microphone initialization failed." }
        val pcm = ShortArray(rate * 3)
        try {
            recorder.startRecording()
            var offset = 0
            while (offset < pcm.size) {
                val read = recorder.read(pcm, offset, pcm.size - offset)
                check(read > 0) { "Microphone capture failed." }
                offset += read
            }
            pcm
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
    }

    fun recordSample(isNegative: Boolean) {
        if (!permissionGranted) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (busy) return
        busy = true
        error = null
        status = if (isNegative) "Record other speech or silence…" else "Say the complete practice phrase once, clearly…"
        scope.launch {
            try {
                val pcm = capture()
                val rms = sqrt(pcm.sumOf { it.toDouble() * it.toDouble() } / pcm.size) / 32768.0
                check(rms in 0.003..0.35) { "Sample level is too quiet or clipped. Adjust distance and retry." }
                val features = VoiceMfcc.extract(pcm)
                check(features.size in 8..260) { "Phrase was too short or unclear. Record again." }
                if (isNegative) {
                    negative = features
                    status = "Negative sample recorded. This is used to reject other speech."
                } else {
                    check(samples.size < 20) { "Maximum 20 samples reached." }
                    samples = samples + listOf(features)
                    status = "Sample ${samples.size} recorded."
                }
            } catch (e: Throwable) {
                error = e.message ?: "Recording failed."
                status = "Recording failed. Retry."
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Train voice · $practiceName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Voice templates are stored only on this device. Raw recordings are discarded after feature extraction.", style = MaterialTheme.typography.bodySmall)
                Text("Positive samples: ${samples.size}/20 (minimum 6)", style = MaterialTheme.typography.titleSmall)
                LinearProgressIndicator(progress = { samples.size / 20f }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { recordSample(false) }, enabled = !busy && samples.size < 20) { Text("Record phrase") }
                    OutlinedButton(onClick = { samples = samples.dropLast(1) }, enabled = !busy && samples.isNotEmpty()) { Text("Undo sample") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { recordSample(true) }, enabled = !busy) { Text(if (negative == null) "Record other speech" else "Redo negative sample") }
                    Text(if (negative == null) "Required" else "Captured", style = MaterialTheme.typography.labelSmall)
                }
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(status, style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(enabled = !busy && samples.size >= 6 && negative != null, onClick = {
                busy = true
                scope.launch {
                    try {
                        val maxPositive = withContext(Dispatchers.Default) {
                            var worst = 0.0
                            for (i in samples.indices) {
                                val others = samples.filterIndexed { index, _ -> index != i }
                                val score = SubsequenceDtwMatcher(others, threshold = 2.0).score(samples[i]).score
                                if (score > worst) worst = score
                            }
                            worst
                        }
                        val candidate = (maxPositive * 1.35).coerceAtLeast(0.015)
                        val negativeScore = withContext(Dispatchers.Default) {
                            SubsequenceDtwMatcher(samples, threshold = 2.0).score(negative!!).score
                        }
                        check(negativeScore > candidate * 1.5) {
                            "Enrollment is not distinct enough from other speech. Record cleaner samples and retry."
                        }
                        store.save(VoiceTemplateStore.Profile(practiceId, candidate, samples))
                        status = "Voice profile saved."
                        onSaved()
                    } catch (e: Throwable) {
                        error = e.message ?: "Could not save voice profile."
                    } finally {
                        busy = false
                    }
                }
            }) { Text("Save voice profile") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        }
    )
}
