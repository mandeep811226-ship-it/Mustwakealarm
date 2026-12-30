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
import androidx.compose.foundation.layout.weight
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
    var positiveSamples by remember { mutableStateOf<List<List<FloatArray>>>(emptyList()) }
    
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Record at least 6 samples of your own voice saying the complete phrase. Second-speaker samples are not required.") }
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
        val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBytes, rate * 2))
        check(recorder.state == AudioRecord.STATE_INITIALIZED) { recorder.release(); "Microphone initialization failed." }
        val pcm = ShortArray(rate * 3)
        try {
            recorder.startRecording()
            var offset = 0
            while (offset < pcm.size) {
                val read = recorder.read(pcm, offset, pcm.size - offset)
                check(read > 0) { "Microphone capture failed ($read)." }
                offset += read
            }
            pcm
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
    }

    fun recordSample() {
        if (!permissionGranted) { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO); return }
        if (busy || positiveSamples.size >= 20) return
        busy = true
        error = null
        status = "Say the complete target phrase once, clearly. Keep the phone at a consistent distance."
        scope.launch {
            try {
                val pcm = capture()
                val rms = sqrt(pcm.sumOf { it.toDouble() * it.toDouble() } / pcm.size) / 32768.0
                check(rms in 0.003..0.35) { "Sample is too quiet or clipped. Adjust distance and retry." }
                val features = withContext(Dispatchers.Default) { VoiceMfcc.extract(pcm) }
                check(features.size in 8..400) { "No stable speech features found. Record again." }
                positiveSamples = positiveSamples + listOf(features)
                status = "Voice sample ${positiveSamples.size} recorded."
            } catch (e: Throwable) {
                error = e.message ?: "Recording failed."
                status = "Recording failed. Retry."
            } finally { busy = false }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Train voice · $practiceName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("On-device enrollment. Raw recordings are discarded; only derived MFCC features are saved locally.", style = MaterialTheme.typography.bodySmall)
                Text("Your voice: ${positiveSamples.size}/20 (minimum 6)", style = MaterialTheme.typography.titleSmall)
                LinearProgressIndicator(progress = { (positiveSamples.size / 20f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { recordSample() }, modifier = Modifier.weight(1f), enabled = !busy && positiveSamples.size < 20) { Text("Record my phrase") }
                    OutlinedButton(onClick = { positiveSamples = positiveSamples.dropLast(1) }, enabled = !busy && positiveSamples.isNotEmpty()) { Text("Undo") }
                }
                Text("Only your voice samples are required. If recognition is inconsistent, record a fresh profile in a quiet room.", style = MaterialTheme.typography.bodySmall)
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(status, style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(enabled = !busy && positiveSamples.size >= 6, onClick = {
                busy = true
                error = null
                scope.launch {
                    try {
                        val positiveThreshold = withContext(Dispatchers.Default) {
                            var worst = 0.0
                            for (i in positiveSamples.indices) {
                                val others = positiveSamples.filterIndexed { index, _ -> index != i }
                                val score = SubsequenceDtwMatcher(others, threshold = 2.0).score(positiveSamples[i]).score
                                worst = maxOf(worst, score)
                            }
                            run { check(worst.isFinite()) { "Samples are inconsistent. Record them again in a quiet room, speaking the full phrase each time." }; (worst * 1.35).coerceAtLeast(0.015) }
                        }
                        store.save(VoiceTemplateStore.Profile(practiceId, positiveThreshold, positiveSamples, positiveThreshold * 2.0, emptyList()))
                        status = "Your voice profile saved."
                        onSaved()
                    } catch (e: Throwable) {
                        error = e.message ?: "Could not save voice profile."
                    } finally { busy = false }
                }
            }) { Text("Validate and save my voice") }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } }
    )
}
