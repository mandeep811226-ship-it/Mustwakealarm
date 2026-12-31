package com.mustwake.alarm.service

import android.app.*
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.media3.common.AudioAttributes as Media3AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.mustwake.alarm.AlarmRingingActivity
import com.mustwake.alarm.R
import com.mustwake.alarm.data.AlarmDatabase
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import com.mustwake.alarm.service.AlarmPreviewStore
import com.mustwake.alarm.data.AlarmEntity
import com.mustwake.alarm.spiritual.session.PracticeSessionManager
import kotlinx.coroutines.*
import kotlin.math.roundToInt

class AlarmRingingService : Service() {

    companion object {
        const val ACTION_START_ALARM = "com.mustwake.alarm.ACTION_START_ALARM"
        const val ACTION_START_BACKUP_ALARM = "com.mustwake.alarm.ACTION_START_BACKUP_ALARM"
        const val ACTION_TRIGGER_BACKUP_IF_DUE = "com.mustwake.alarm.ACTION_TRIGGER_BACKUP_IF_DUE"
        const val ACTION_STOP_ALARM = "com.mustwake.alarm.ACTION_STOP_ALARM"
        const val ACTION_PAUSE_FOR_SOLVING = "com.mustwake.alarm.ACTION_PAUSE_FOR_SOLVING"
        const val ACTION_RESUME_RINGING = "com.mustwake.alarm.ACTION_RESUME_RINGING"
        const val ACTION_SPIRITUAL_NO_DETECTION_RERING = "com.mustwake.alarm.ACTION_SPIRITUAL_NO_DETECTION_RERING"
        const val ACTION_SPIRITUAL_LISTENING_STARTED = "com.mustwake.alarm.ACTION_SPIRITUAL_LISTENING_STARTED"
        const val ACTION_SPIRITUAL_RESTORE_RINGING = "com.mustwake.alarm.ACTION_SPIRITUAL_RESTORE_RINGING"
        const val ACTION_SPIRITUAL_DETECTION_RESUMED = "com.mustwake.alarm.ACTION_SPIRITUAL_DETECTION_RESUMED"
        const val ACTION_SPIRITUAL_MICROPHONE_STOP_REQUEST = "com.mustwake.alarm.ACTION_SPIRITUAL_MICROPHONE_STOP_REQUEST"
        const val ACTION_SPIRITUAL_MICROPHONE_STOPPED_ACK = "com.mustwake.alarm.ACTION_SPIRITUAL_MICROPHONE_STOPPED_ACK"
        const val ACTION_SPIRITUAL_ALARM_SILENCED_ACK = "com.mustwake.alarm.ACTION_SPIRITUAL_ALARM_SILENCED_ACK"
        const val EXTRA_ACK_SUCCESS = "spiritual_ack_success"
        const val EXTRA_IS_BACKUP_MISSION = "EXTRA_IS_BACKUP_MISSION"
        const val CHANNEL_ID = "mustwake_alarm_ringing_channel"
        const val NOTIFICATION_ID = 9001
        const val EXTRA_RECOVERED_RESTART = "com.mustwake.alarm.EXTRA_RECOVERED_RESTART"
        private const val ACTIVE_STATE_PREFS = "mustwake_active_alarm_service"
        private const val ACTIVE_ALARM_ID_KEY = "alarm_id"
        private const val ACTIVE_ACTION_KEY = "action"
        private const val ACTIVE_SESSION_ID_KEY = "practice_session_id"
        private const val ACTIVE_SCHEDULED_AT_KEY = "scheduled_at"

        @Volatile
        var currentRingingAlarmId: Int = -1
            private set

        @Volatile
        var isBackupMissionActive: Boolean = false
            private set

        @Volatile
        var isVolumeLocked: Boolean = true
            private set

        @Volatile
        var isPausedForSolving: Boolean = false
            private set
    }

    private var exoPlayer: ExoPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val serviceScope = CoroutineScope(
        Dispatchers.Main + SupervisorJob() + CoroutineExceptionHandler { _, error ->
            MustWakeDiagnostics.record(
                this,
                level = "ERROR",
                category = "SERVICE",
                event = "uncaught_service_coroutine_failure",
                details = error.toString(),
                alarmId = currentRingingAlarmId.takeIf { it >= 0 }
            )
        }
    )
    private var volumeGuardJob: Job? = null
    private var targetStreamVolume: Int = 7
    // Restore the user's pre-alarm volume when the ringing session ends.
    private var originalAlarmStreamVolume: Int? = null
    private var shouldVibrate: Boolean = true
    private var pendingMicrophoneStopSessionId: String? = null
    private var pendingMicrophoneStopAck: CompletableDeferred<Boolean>? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android may recreate a sticky foreground service with a null Intent
        // after reclaiming the app process. Rebuild the last active alarm command
        // from durable local state instead of silently abandoning the ringing alarm.
        if (intent == null) {
            val prefs = getSharedPreferences(ACTIVE_STATE_PREFS, Context.MODE_PRIVATE)
            val savedAlarmId = prefs.getInt(ACTIVE_ALARM_ID_KEY, Int.MIN_VALUE)
            val savedAction = prefs.getString(ACTIVE_ACTION_KEY, null)
            val savedSessionId = prefs.getString(ACTIVE_SESSION_ID_KEY, null)
            val savedScheduledAt = prefs.getLong(ACTIVE_SCHEDULED_AT_KEY, 0L)
            val validAlarmId = savedAlarmId > 0 || savedAlarmId == AlarmPreviewStore.PREVIEW_ALARM_ID
            val validAction = savedAction == ACTION_START_ALARM ||
                savedAction == ACTION_START_BACKUP_ALARM ||
                savedAction == ACTION_SPIRITUAL_NO_DETECTION_RERING
            val backupStillDue = savedAction != ACTION_START_BACKUP_ALARM ||
                WakeVerificationStore.load(this, savedAlarmId)?.stage == WakeVerificationStore.STAGE_BACKUP
            if (validAlarmId && validAction && backupStillDue) {
                MustWakeDiagnostics.record(
                    this,
                    level = "WARN",
                    category = "SERVICE",
                    event = "active_alarm_service_recovery_started",
                    details = "Recovered active command=$savedAction",
                    alarmId = savedAlarmId
                )
                val recoveredIntent = Intent(this, AlarmRingingService::class.java).apply {
                    action = savedAction
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, savedAlarmId)
                    putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, savedScheduledAt)
                    putExtra(EXTRA_RECOVERED_RESTART, true)
                    if (!savedSessionId.isNullOrBlank()) {
                        putExtra(PracticeSessionManager.EXTRA_SESSION_ID, savedSessionId)
                    }
                }
                return onStartCommand(recoveredIntent, flags, startId)
            }
            clearPersistedActiveAlarm()
            // If the active alarm was stopped just before process death, finish
            // any durable overlapping-alarm hand-off that was queued behind it.
            val queued = PendingAlarmQueue.dequeue(this)
            if (queued != null) {
                val queuedIntent = Intent(this, AlarmRingingService::class.java).apply {
                    action = queued.action
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, queued.alarmId)
                    putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, queued.scheduledAtMillis)
                }
                return onStartCommand(queuedIntent, flags, startId)
            }
            MustWakeDiagnostics.record(
                this,
                level = "WARN",
                category = "SERVICE",
                event = "service_restart_without_active_alarm",
                details = "No recoverable active alarm command was persisted"
            )
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val commandAlarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        val commandName = when (intent.action) {
            ACTION_START_ALARM -> "start_main"
            ACTION_START_BACKUP_ALARM -> "start_backup"
            ACTION_TRIGGER_BACKUP_IF_DUE -> "trigger_backup_if_due"
            ACTION_STOP_ALARM -> "stop"
            ACTION_PAUSE_FOR_SOLVING -> "pause_for_solving"
            ACTION_RESUME_RINGING -> "resume_ringing"
            ACTION_SPIRITUAL_LISTENING_STARTED -> "practice_listening_started"
            ACTION_SPIRITUAL_RESTORE_RINGING -> "practice_alarm_restore_after_ack_failure"
            ACTION_SPIRITUAL_DETECTION_RESUMED -> "practice_detection_resumed"
            ACTION_SPIRITUAL_NO_DETECTION_RERING -> "practice_no_detection_rering"
            ACTION_SPIRITUAL_MICROPHONE_STOPPED_ACK -> "practice_microphone_stopped_ack"
            else -> "other"
        }
        MustWakeDiagnostics.record(
            this,
            category = "alarm",
            event = "ringing_service_command_received",
            details = "command=$commandName;start_id=$startId",
            alarmId = commandAlarmId.takeIf { it >= 0 }
        )
        when (intent.action) {
            ACTION_STOP_ALARM -> {
                val requestedAlarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, Int.MIN_VALUE)
                if (requestedAlarmId != currentRingingAlarmId) {
                    if (currentRingingAlarmId == -1) stopSelfResult(startId)
                    MustWakeDiagnostics.record(
                        this,
                        level = "WARN",
                        category = "SERVICE",
                        event = "stale_alarm_stop_ignored",
                        details = "Stop for alarm $requestedAlarmId ignored; active alarm is $currentRingingAlarmId",
                        alarmId = requestedAlarmId
                    )
                    return currentStartResult()
                }
                if (currentRingingAlarmId != -1) MustWakeDiagnostics.record(this, category = "ALARM", event = "ringing_service_stopped", details = "Stop action received; backupActive=$isBackupMissionActive", alarmId = currentRingingAlarmId)
                val queued = PendingAlarmQueue.dequeue(this)
                stopAlarmAndShutdown(stopService = queued == null)
                if (queued != null) {
                    val nextIntent = Intent(this, AlarmRingingService::class.java).apply {
                        action = queued.action
                        putExtra(AlarmScheduler.EXTRA_ALARM_ID, queued.alarmId)
                        putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, queued.scheduledAtMillis)
                    }
                    try {
                        startForegroundService(nextIntent)
                    } catch (error: RuntimeException) {
                        PendingAlarmQueue.enqueue(this, queued)
                        MustWakeDiagnostics.record(this, level = "ERROR", category = "SERVICE", event = "queued_alarm_start_failed", details = error.toString(), alarmId = queued.alarmId)
                        stopSelf()
                    }
                }
                return START_NOT_STICKY
            }
            ACTION_PAUSE_FOR_SOLVING -> {
                val requestedAlarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, Int.MIN_VALUE)
                if (requestedAlarmId == currentRingingAlarmId && currentRingingAlarmId != -1 && !isPausedForSolving) {
                    isPausedForSolving = true
                    exoPlayer?.pause()
                    vibrator?.cancel()
                }
            }
            ACTION_RESUME_RINGING -> {
                val requestedAlarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, Int.MIN_VALUE)
                if (requestedAlarmId == currentRingingAlarmId && currentRingingAlarmId != -1 && isPausedForSolving) {
                    isPausedForSolving = false
                    exoPlayer?.volume = 1.0f
                    exoPlayer?.play()
                    if (shouldVibrate) startVibration()
                }
            }
            ACTION_SPIRITUAL_LISTENING_STARTED -> {
                val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
                val success = alarmId == currentRingingAlarmId && !isBackupMissionActive && currentRingingAlarmId != -1
                if (success) {
                    isPausedForSolving = true
                    exoPlayer?.pause()
                    vibrator?.cancel()
                    MustWakeDiagnostics.record(this, category = "SPIRITUAL", event = "practice_listening_alarm_silenced",
                        details = "microphone_start_waits_for_ack=true", alarmId = alarmId)
                } else {
                    MustWakeDiagnostics.record(this, level = "WARN", category = "SPIRITUAL", event = "practice_listening_silence_ignored",
                        details = "No matching active main alarm owns this listening request", alarmId = alarmId.takeIf { it >= 0 })
                }
                sendAlarmSilenceAcknowledgement(intent, alarmId, success)
            }
            ACTION_SPIRITUAL_RESTORE_RINGING -> {
                val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
                if (alarmId == currentRingingAlarmId && !isBackupMissionActive && isPausedForSolving) {
                    isPausedForSolving = false
                    exoPlayer?.volume = 1.0f
                    exoPlayer?.play()
                    if (shouldVibrate) startVibration()
                    MustWakeDiagnostics.record(this, category = "SPIRITUAL",
                        event = "practice_alarm_restored_after_silence_ack_failure",
                        details = "microphone_start_not_authorized=true", alarmId = alarmId)
                } else {
                    MustWakeDiagnostics.record(this, level = "WARN", category = "SPIRITUAL",
                        event = "practice_alarm_restore_ignored",
                        details = "restore_requires_matching_paused_main_alarm=true", alarmId = alarmId.takeIf { it >= 0 })
                }
            }
            ACTION_SPIRITUAL_DETECTION_RESUMED -> {
                val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
                if (alarmId == currentRingingAlarmId && !isBackupMissionActive) {
                    isPausedForSolving = true
                    exoPlayer?.pause()
                    vibrator?.cancel()
                    MustWakeDiagnostics.record(
                        this, category = "SPIRITUAL",
                        event = "valid_practice_phrase_alarm_silenced",
                        details = "A valid full phrase was accepted; next no-detection deadline reset",
                        alarmId = alarmId
                    )
                }
            }
            ACTION_SPIRITUAL_MICROPHONE_STOPPED_ACK -> {
                val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
                val sessionId = intent.getStringExtra(PracticeSessionManager.EXTRA_SESSION_ID)
                val pending = pendingMicrophoneStopAck
                if (alarmId == currentRingingAlarmId &&
                    !sessionId.isNullOrBlank() &&
                    sessionId == pendingMicrophoneStopSessionId &&
                    pending != null
                ) {
                    pending.complete(intent.getBooleanExtra(EXTRA_ACK_SUCCESS, false))
                } else {
                    MustWakeDiagnostics.record(
                        this,
                        level = "WARN",
                        category = "SPIRITUAL",
                        event = "stale_microphone_stop_ack_ignored",
                        details = "Acknowledgement did not match the pending alarm/session",
                        alarmId = alarmId.takeIf { it >= 0 }
                    )
                }
            }
            ACTION_SPIRITUAL_NO_DETECTION_RERING -> {
                val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
                if (alarmId > 0 && (currentRingingAlarmId == -1 || currentRingingAlarmId == alarmId)) {
                    currentRingingAlarmId = alarmId
                    isBackupMissionActive = false
                    isPausedForSolving = false
                    persistActiveAlarm(
                        alarmId = alarmId,
                        action = ACTION_SPIRITUAL_NO_DETECTION_RERING,
                        sessionId = intent.getStringExtra(PracticeSessionManager.EXTRA_SESSION_ID)
                    )
                    startForegroundWithLockscreenIntent(alarmId, "No Jaap detected — continue your practice", false)
                    acquireScreenWakeLock()
                    serviceScope.launch {
                        val sessionId = intent.getStringExtra(PracticeSessionManager.EXTRA_SESSION_ID)
                        var microphoneStopped = false
                        if (!sessionId.isNullOrBlank()) {
                            val acknowledgement = CompletableDeferred<Boolean>()
                            pendingMicrophoneStopSessionId = sessionId
                            pendingMicrophoneStopAck = acknowledgement
                            sendBroadcast(
                                Intent(ACTION_SPIRITUAL_MICROPHONE_STOP_REQUEST).apply {
                                    setPackage(packageName)
                                    putExtra(PracticeSessionManager.EXTRA_SESSION_ID, sessionId)
                                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                                }
                            )
                            microphoneStopped = withTimeoutOrNull(2_000L) {
                                acknowledgement.await()
                            } ?: false
                            if (pendingMicrophoneStopAck === acknowledgement) {
                                pendingMicrophoneStopAck = null
                                pendingMicrophoneStopSessionId = null
                            }
                            MustWakeDiagnostics.record(
                                this@AlarmRingingService,
                                level = if (microphoneStopped) "INFO" else "WARN",
                                category = "SPIRITUAL",
                                event = if (microphoneStopped) "microphone_stop_ack_received" else "microphone_stop_ack_timeout",
                                details = "alarm_rering_continues=true;session_id_present=true",
                                alarmId = alarmId
                            )
                        } else {
                            MustWakeDiagnostics.record(
                                this@AlarmRingingService,
                                level = "WARN",
                                category = "SPIRITUAL",
                                event = "microphone_stop_session_missing",
                                details = "Alarm rering continues without an explicit microphone-stop acknowledgement",
                                alarmId = alarmId
                            )
                        }
                        val alarm = withContext(Dispatchers.IO) {
                            AlarmDatabase.getDatabase(applicationContext).alarmDao().getAlarmById(alarmId)
                        }
                        if (alarm != null) {
                            isVolumeLocked = alarm.lockVolumeButtons
                            shouldVibrate = alarm.vibrate
                            startAudioAndVolumeLock(alarm)
                            if (alarm.vibrate) startVibration()
                            launchRingingActivity(alarmId, false)
                            MustWakeDiagnostics.record(
                                this@AlarmRingingService,
                                category = "SPIRITUAL",
                                event = "no_detection_alarm_rering_started",
                                details = "Session progress preserved;microphone_stopped=$microphoneStopped",
                                alarmId = alarmId
                            )
                        } else {
                            MustWakeDiagnostics.record(
                                this@AlarmRingingService,
                                level = "ERROR",
                                category = "SPIRITUAL",
                                event = "no_detection_rering_alarm_configuration_missing",
                                details = "The alarm record no longer exists; foreground playback service is being stopped",
                                alarmId = alarmId
                            )
                            if (currentRingingAlarmId == alarmId) {
                                stopAlarmAndShutdown()
                            }
                        }
                    }
                } else {
                    MustWakeDiagnostics.record(this, level = "WARN", category = "SPIRITUAL", event = "no_detection_rering_conflict_ignored", details = "Another alarm session is active", alarmId = alarmId.takeIf { it > 0 })
                }
            }
            ACTION_START_ALARM, ACTION_START_BACKUP_ALARM, ACTION_TRIGGER_BACKUP_IF_DUE -> {
                val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
                if (intent.action == ACTION_START_BACKUP_ALARM &&
                    currentRingingAlarmId == alarmId && isBackupMissionActive
                ) {
                    MustWakeDiagnostics.record(
                        this,
                        category = "WAKE_CHECK",
                        event = "duplicate_backup_service_start_ignored",
                        details = "Backup ringing already active",
                        alarmId = alarmId
                    )
                    return currentStartResult()
                }
                val isDeadlineTrigger = intent.action == ACTION_TRIGGER_BACKUP_IF_DUE
                if (isDeadlineTrigger) {
                    // The exact AlarmManager PendingIntent starts this service directly,
                    // preserving Android's exact-alarm foreground-service exemption.
                    MustWakeDiagnostics.record(this, category = "WAKE_CHECK", event = "deadline_service_triggered", alarmId = alarmId)
                    val claimedTransition = WakeVerificationStore.advanceIfDue(this, alarmId)
                    // Only the service invocation that atomically moved CONFIRM -> BACKUP
                    // may start the backup ring. A duplicate PendingIntent delivery must
                    // never restart audio over an already-running backup mission.
                    if (claimedTransition?.stage != WakeVerificationStore.STAGE_BACKUP) {
                        MustWakeDiagnostics.record(this, level = "WARN", category = "WAKE_CHECK", event = "duplicate_or_not_due_deadline_ignored", details = "No new CONFIRM -> BACKUP transition was claimed", alarmId = alarmId)
                        // Do not stop an already-running service for this alarm:
                        // it may be playing either the main alarm or backup audio.
                        // Keep the service alive when another alarm currently owns it.
                        // stopSelf(startId) here can terminate the active alarm because
                        // this ignored delivery has the newest startId.
                        if (currentRingingAlarmId == -1) stopSelfResult(startId)
                        return currentStartResult()
                    }
                }
                val asBackup = intent.action == ACTION_START_BACKUP_ALARM || isDeadlineTrigger
                if (alarmId != -1) {
                    if (currentRingingAlarmId != -1 && currentRingingAlarmId != alarmId) {
                        val queuedAction = if (isDeadlineTrigger) ACTION_START_BACKUP_ALARM else (intent.action ?: ACTION_START_ALARM)
                        val scheduledAt = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, System.currentTimeMillis())
                        val queued = PendingAlarmQueue.enqueue(
                            this,
                            PendingAlarmQueue.Item(alarmId, scheduledAt, queuedAction)
                        )
                        MustWakeDiagnostics.record(
                            this,
                            level = if (queued) "WARN" else "ERROR",
                            category = "SERVICE",
                            event = if (queued) "overlapping_alarm_queued" else "overlapping_alarm_queue_failed",
                            details = "Active alarm $currentRingingAlarmId retains playback; incoming alarm $alarmId was " + (if (queued) "queued." else "not queued."),
                            alarmId = alarmId
                        )
                        return currentStartResult()
                    }
                    currentRingingAlarmId = alarmId
                    isBackupMissionActive = asBackup
                    isPausedForSolving = false
                    persistActiveAlarm(
                        alarmId = alarmId,
                        action = if (asBackup) ACTION_START_BACKUP_ALARM else ACTION_START_ALARM,
                        scheduledAtMillis = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L)
                    )
                    val initialTitle = if (asBackup) "Backup Check Missed — Wake Up!" else "Wake Up!"
                    startForegroundWithLockscreenIntent(alarmId, initialTitle, asBackup)
                    acquireScreenWakeLock()

                    serviceScope.launch {
                        val alarm = if (alarmId == AlarmPreviewStore.PREVIEW_ALARM_ID) {
                            AlarmPreviewStore.load(applicationContext)
                        } else {
                            withContext(Dispatchers.IO) {
                                AlarmDatabase.getDatabase(applicationContext).alarmDao().getAlarmById(alarmId)
                            }
                        }
                        if (alarm != null) {
                            isVolumeLocked = alarm.lockVolumeButtons
                            shouldVibrate = alarm.vibrate
                            val displayLabel = if (asBackup) {
                                "${alarm.label} (Backup Check)"
                            } else {
                                alarm.label
                            }
                            startForegroundWithLockscreenIntent(alarmId, displayLabel, asBackup)
                            MustWakeDiagnostics.record(this@AlarmRingingService, category = "ALARM", event = if (asBackup) "backup_ringing_started" else "main_ringing_started", alarmId = alarmId)
                            startAudioAndVolumeLock(alarm)
                            if (alarm.vibrate) startVibration()
                            launchRingingActivity(alarmId, asBackup)
                        } else if (intent.getBooleanExtra(EXTRA_RECOVERED_RESTART, false)) {
                            MustWakeDiagnostics.record(
                                this@AlarmRingingService,
                                level = "ERROR",
                                category = "SERVICE",
                                event = "recovered_active_alarm_configuration_missing",
                                details = "The alarm was deleted; recovered foreground service is stopping",
                                alarmId = alarmId
                            )
                            stopAlarmAndShutdown()
                        } else {
                            isVolumeLocked = true
                            shouldVibrate = true
                            startFallbackAudio()
                            launchRingingActivity(alarmId, asBackup)
                        }
                    }
                }
            }
        }
        // Control broadcasts can arrive after the alarm has already ended and
        // start this Service from a stopped state. Keep legitimate active rings
        // sticky; stale/no-op commands must not leave an idle Service alive.
        if (currentRingingAlarmId == -1) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun persistActiveAlarm(
        alarmId: Int,
        action: String,
        sessionId: String? = null,
        scheduledAtMillis: Long = 0L
    ) {
        val editor = getSharedPreferences(ACTIVE_STATE_PREFS, Context.MODE_PRIVATE).edit()
            .putInt(ACTIVE_ALARM_ID_KEY, alarmId)
            .putString(ACTIVE_ACTION_KEY, action)
            .putLong(ACTIVE_SCHEDULED_AT_KEY, scheduledAtMillis)
        if (sessionId.isNullOrBlank()) editor.remove(ACTIVE_SESSION_ID_KEY)
        else editor.putString(ACTIVE_SESSION_ID_KEY, sessionId)
        if (!editor.commit()) {
            MustWakeDiagnostics.record(
                this,
                level = "ERROR",
                category = "SERVICE",
                event = "active_alarm_state_persist_failed",
                details = "The active alarm may not recover after process death",
                alarmId = alarmId
            )
        }
    }

    private fun clearPersistedActiveAlarm() {
        getSharedPreferences(ACTIVE_STATE_PREFS, Context.MODE_PRIVATE).edit()
            .remove(ACTIVE_ALARM_ID_KEY)
            .remove(ACTIVE_ACTION_KEY)
            .remove(ACTIVE_SESSION_ID_KEY)
            .remove(ACTIVE_SCHEDULED_AT_KEY)
            .commit()
    }

    private fun currentStartResult(): Int =
        if (currentRingingAlarmId != -1) START_STICKY else START_NOT_STICKY

    private fun sendAlarmSilenceAcknowledgement(request: Intent, alarmId: Int, success: Boolean) {
        val sessionId = request.getStringExtra(PracticeSessionManager.EXTRA_SESSION_ID)
        if (sessionId.isNullOrBlank()) {
            MustWakeDiagnostics.record(this, level = "WARN", category = "SPIRITUAL",
                event = "practice_alarm_silence_ack_missing_session", details = "ack_not_sent=true",
                alarmId = alarmId.takeIf { it >= 0 })
            return
        }
        sendBroadcast(Intent(ACTION_SPIRITUAL_ALARM_SILENCED_ACK).apply {
            setPackage(packageName)
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(PracticeSessionManager.EXTRA_SESSION_ID, sessionId)
            putExtra(EXTRA_ACK_SUCCESS, success)
        })
        MustWakeDiagnostics.record(this, level = if (success) "INFO" else "WARN", category = "SPIRITUAL",
            event = if (success) "practice_alarm_silence_ack_sent" else "practice_alarm_silence_rejected",
            details = "session_id_present=true;alarm_silenced=" + success, alarmId = alarmId.takeIf { it >= 0 })
    }
    private fun startAudioAndVolumeLock(alarm: AlarmEntity) {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        if (originalAlarmStreamVolume == null) {
            originalAlarmStreamVolume = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
        }
        targetStreamVolume = ((alarm.targetVolumePercent / 100f) * maxVol)
            .roundToInt()
            .coerceIn(1, maxVol)

        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, targetStreamVolume, 0)

        volumeGuardJob?.cancel()
        volumeGuardJob = serviceScope.launch {
            while (isActive) {
                if (alarm.lockVolumeButtons) {
                    val current = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
                    if (current != targetStreamVolume) {
                        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, targetStreamVolume, 0)
                    }
                }
                delay(250L)
            }
        }

        releasePlayer()
        val media3AudioAttrs = Media3AudioAttributes.Builder()
            .setUsage(C.USAGE_ALARM)
            .setContentType(C.AUDIO_CONTENT_TYPE_SONIFICATION)
            .build()

        val player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(media3AudioAttrs, false)
            repeatMode = Player.REPEAT_MODE_ONE
        }

        val audioUri = resolveAudioUri(alarm.customAudioUri)
        player.setMediaItem(MediaItem.fromUri(audioUri))
        // Publish the player before prepare/play. A pause or microphone-silence
        // command can now reach it even during startup.
        exoPlayer = player
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val stateName = when (playbackState) {
                    Player.STATE_IDLE -> "idle"
                    Player.STATE_BUFFERING -> "buffering"
                    Player.STATE_READY -> "ready"
                    Player.STATE_ENDED -> "ended"
                    else -> "unknown"
                }
                MustWakeDiagnostics.record(
                    this@AlarmRingingService,
                    category = "audio_capture",
                    event = "alarm_playback_state_changed",
                    details = "state=$stateName",
                    alarmId = currentRingingAlarmId.takeIf { it >= 0 }
                )
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                MustWakeDiagnostics.record(
                    this@AlarmRingingService,
                    category = "performance",
                    event = if (isPlaying) "alarm_audio_playing" else "alarm_audio_not_playing",
                    details = "player_state=${player.playbackState}",
                    alarmId = currentRingingAlarmId.takeIf { it >= 0 }
                )
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                MustWakeDiagnostics.record(
                    this@AlarmRingingService,
                    level = "ERROR",
                    category = "audio_capture",
                    event = "alarm_audio_playback_failed",
                    details = "error_code=${error.errorCode};type=${error.javaClass.simpleName};fallback_attempted=true",
                    alarmId = currentRingingAlarmId.takeIf { it >= 0 }
                )
                val fallbackUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                player.setMediaItem(MediaItem.fromUri(fallbackUri))
                player.prepare()
                if (!isPausedForSolving) player.play()
            }
        })

        val fadeSeconds = alarm.gradualFadeInSeconds
        if (fadeSeconds > 0) {
            player.volume = 0.15f
            player.prepare()
            if (isPausedForSolving) player.pause() else player.play()
            serviceScope.launch {
                val steps = fadeSeconds * 4
                for (i in 1..steps) {
                    delay(250L)
                    if (isPausedForSolving) break
                    val fraction = 0.15f + (0.85f * (i.toFloat() / steps))
                    player.volume = fraction.coerceIn(0.15f, 1.0f)
                }
                if (!isPausedForSolving) player.volume = 1.0f
            }
        } else {
            player.volume = 1.0f
            player.prepare()
            if (isPausedForSolving) player.pause() else player.play()
        }

    }

    private fun startFallbackAudio() {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        if (originalAlarmStreamVolume == null) {
            originalAlarmStreamVolume = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
        }
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)

        releasePlayer()
        val attrs = Media3AudioAttributes.Builder()
            .setUsage(C.USAGE_ALARM)
            .setContentType(C.AUDIO_CONTENT_TYPE_SONIFICATION)
            .build()

        val fallbackUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

        exoPlayer = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(attrs, false)
            repeatMode = Player.REPEAT_MODE_ONE
            setMediaItem(MediaItem.fromUri(fallbackUri))
            prepare()
            play()
        }
    }

    private fun resolveAudioUri(customUriString: String?): Uri {
        if (!customUriString.isNullOrBlank()) {
            return Uri.parse(customUriString)
        }
        return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
    }

    private fun startVibration() {
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }

        val pattern = longArrayOf(0, 600, 400, 600, 400)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .build()
        vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0), audioAttrs)
    }

    private fun canUseFullScreenIntent(): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        val notificationManager = getSystemService(NotificationManager::class.java)
        return notificationManager.canUseFullScreenIntent()
    }

    private fun launchRingingActivity(alarmId: Int, isBackup: Boolean) {
        // Android 14+ may deny full-screen intent access. In that case keep the
        // foreground alarm notification visible and let the user open it explicitly.
        if (!canUseFullScreenIntent()) return
        val fullScreenIntent = Intent(this, AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_IS_BACKUP_MISSION, isBackup)
        }
        startActivity(fullScreenIntent)
    }

    private fun startForegroundWithLockscreenIntent(alarmId: Int, label: String, isBackup: Boolean) {
        val fullScreenIntent = Intent(this, AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_IS_BACKUP_MISSION, isBackup)
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            alarmId,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("MustWake Alarm")
            .setContentText(label.ifBlank { "Complete your wake-up mission to stop" })
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(
                if (canUseFullScreenIntent()) fullScreenPendingIntent else null,
                true
            )
            .build()

        startForeground(NOTIFICATION_ID, notification)
    }

    private fun acquireScreenWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        @Suppress("DEPRECATION")
        wakeLock = pm.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "MustWakeAlarm::RingingScreenLock"
        ).apply {
            acquire(15 * 60 * 1000L)
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.alarm_service_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = getString(R.string.alarm_service_channel_desc)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    private fun releasePlayer() {
        exoPlayer?.stop()
        exoPlayer?.release()
        exoPlayer = null
    }

    private fun restoreAlarmStreamVolume() {
        val original = originalAlarmStreamVolume ?: return
        originalAlarmStreamVolume = null
        runCatching {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, original.coerceIn(0, max), 0)
        }.onFailure { error ->
            MustWakeDiagnostics.record(
                this,
                level = "WARN",
                category = "AUDIO",
                event = "alarm_volume_restore_failed",
                details = error.toString(),
                alarmId = currentRingingAlarmId.takeIf { it >= 0 }
            )
        }
    }

    private fun stopAlarmAndShutdown(stopService: Boolean = true) {
        clearPersistedActiveAlarm()
        pendingMicrophoneStopAck?.cancel()
        pendingMicrophoneStopAck = null
        pendingMicrophoneStopSessionId = null
        if (currentRingingAlarmId == AlarmPreviewStore.PREVIEW_ALARM_ID) {
            AlarmPreviewStore.clear(applicationContext)
        }
        currentRingingAlarmId = -1
        isBackupMissionActive = false
        isPausedForSolving = false
        volumeGuardJob?.cancel()
        restoreAlarmStreamVolume()
        releasePlayer()
        vibrator?.cancel()
        if (wakeLock?.isHeld == true) {
            wakeLock?.release()
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (stopService) stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val activeId = currentRingingAlarmId
        val backupFlag = isBackupMissionActive
        if (activeId != -1) {
            startForegroundWithLockscreenIntent(activeId, "Complete mission to stop alarm", backupFlag)
            launchRingingActivity(activeId, backupFlag)
            serviceScope.launch {
                delay(500L)
                if (currentRingingAlarmId == activeId) {
                    launchRingingActivity(activeId, backupFlag)
                }
            }
        }
    }

    override fun onDestroy() {
        if (currentRingingAlarmId == AlarmPreviewStore.PREVIEW_ALARM_ID) {
            AlarmPreviewStore.clear(applicationContext)
        }
        currentRingingAlarmId = -1
        isBackupMissionActive = false
        isPausedForSolving = false
        volumeGuardJob?.cancel()
        restoreAlarmStreamVolume()
        releasePlayer()
        vibrator?.cancel()
        if (wakeLock?.isHeld == true) {
            wakeLock?.release()
        }
        pendingMicrophoneStopAck?.cancel()
        pendingMicrophoneStopAck = null
        pendingMicrophoneStopSessionId = null
        serviceScope.cancel()
        super.onDestroy()
    }
}
