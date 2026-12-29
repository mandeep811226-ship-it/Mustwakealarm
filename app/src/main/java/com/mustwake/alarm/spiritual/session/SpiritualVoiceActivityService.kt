package com.mustwake.alarm.spiritual.session

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.IBinder
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import com.mustwake.alarm.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlin.math.sqrt

/**
 * Short-window voice-activity monitor. It stores no audio and never increments
 * Jaap repetitions. Only validated phrase recognition may increment the count.
 */
class SpiritualVoiceActivityService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START_MONITOR) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID) ?: run {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val alarmId = intent.getIntExtra(EXTRA_ALARM_ID, -1)
        val timeoutSeconds = intent.getIntExtra(EXTRA_TIMEOUT_SECONDS, 15).coerceIn(10, 20)
        createNotificationChannel()
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("MustWake spiritual practice")
            .setContentText("Listening for voice activity. Audio is not recorded or saved.")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            monitor(sessionId, alarmId, timeoutSeconds)
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private suspend fun monitor(sessionId: String, alarmId: Int, timeoutSeconds: Int) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            markSessionInterrupted(sessionId)
            stopSelf()
            return
        }
        val sampleRate = 16_000
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) {
            markSessionInterrupted(sessionId)
            return
        }
        val buffer = ShortArray(maxOf(minBuffer / 2, 1))
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer, sampleRate / 2)
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            markSessionInterrupted(sessionId)
            return
        }
        audioRecord = recorder
        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
        }
        if (NoiseSuppressor.isAvailable()) {
            noiseSuppressor = NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
        }
        try {
            recorder.startRecording()
            var lastActivityCallbackAt = 0L
            while (currentCoroutineContext().isActive && recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read > 0) {
                    var energy = 0.0
                    for (i in 0 until read) {
                        val value = buffer[i].toDouble() / Short.MAX_VALUE.toDouble()
                        energy += value * value
                    }
                    val rms = sqrt(energy / read)
                    val now = System.currentTimeMillis()
                    // Conservative VAD gate; echo cancellation and a 1.2s debounce
                    // reduce playback-triggered callbacks. This is not Jaap recognition.
                    if (rms >= VOICE_RMS_THRESHOLD && now - lastActivityCallbackAt >= CALLBACK_DEBOUNCE_MS) {
                        lastActivityCallbackAt = now
                        PracticeSessionManager(applicationContext)
                            .recordVoiceActivity(sessionId, timeoutSeconds, now)
                    }
                } else {
                    delay(40L)
                }
            }
        } catch (_: SecurityException) {
            // Permission can be revoked while the service is active.
            markSessionInterrupted(sessionId)
        } catch (_: IllegalStateException) {
            // The microphone can become unavailable after an audio-route or focus change.
            markSessionInterrupted(sessionId)
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
            if (audioRecord === recorder) audioRecord = null
            echoCanceler?.release()
            echoCanceler = null
            noiseSuppressor?.release()
            noiseSuppressor = null
            if (alarmId > 0) {
                com.mustwake.alarm.diagnostics.MustWakeDiagnostics.record(
                    this,
                    category = "SPIRITUAL",
                    event = "voice_activity_monitor_stopped",
                    alarmId = alarmId
                )
            }
        }
    }

    private suspend fun markSessionInterrupted(sessionId: String) {
        runCatching {
            com.mustwake.alarm.data.AlarmDatabase.getDatabase(applicationContext)
                .spiritualPracticeDao()
                .setSessionState(sessionId, "INTERRUPTED", System.currentTimeMillis())
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Spiritual practice listening", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        runCatching { audioRecord?.stop() }
        audioRecord?.release()
        audioRecord = null
        echoCanceler?.release()
        noiseSuppressor?.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_MONITOR = "com.mustwake.alarm.spiritual.START_VOICE_MONITOR"
        const val EXTRA_SESSION_ID = "spiritual_session_id"
        const val EXTRA_ALARM_ID = "spiritual_alarm_id"
        const val EXTRA_TIMEOUT_SECONDS = "spiritual_timeout_seconds"
        private const val CHANNEL_ID = "mustwake_spiritual_listening"
        private const val NOTIFICATION_ID = 9012
        private const val VOICE_RMS_THRESHOLD = 0.018
        private const val CALLBACK_DEBOUNCE_MS = 5_000L
    }
}
