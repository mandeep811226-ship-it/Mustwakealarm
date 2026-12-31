package com.mustwake.alarm.spiritual.session

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import com.mustwake.alarm.data.AlarmDatabase
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import com.mustwake.alarm.service.AlarmScheduler
import com.mustwake.alarm.spiritual.data.PracticeSessionEntity
import com.mustwake.alarm.spiritual.domain.NoDetectionTimeoutPolicy
import java.util.UUID

/**
 * Coordinates durable practice sessions and exact no-detection deadlines.
 * A valid utterance advances progress and replaces only the timeout; accepted
 * repetitions are never cleared by a re-ring.
 */
class PracticeSessionManager(private val context: Context) {
    private val appContext = context.applicationContext
    private val dao get() = AlarmDatabase.getDatabase(appContext).spiritualPracticeDao()

    suspend fun startSession(
        alarmId: Int,
        practiceId: String,
        occurrenceId: String?,
        timeoutSeconds: Int = 15,
        nowMillis: Long = System.currentTimeMillis()
    ): PracticeSessionEntity {
        require(timeoutSeconds in setOf(10, 15, 20, 25))
        val session = PracticeSessionEntity(
            sessionId = UUID.randomUUID().toString(),
            alarmId = alarmId,
            occurrenceId = occurrenceId,
            practiceId = practiceId,
            // Keep the alarm ringing until the user explicitly starts Jaap.
            state = "CREATED",
            sessionStartedAtMillis = nowMillis,
            noDetectionDeadlineAtMillis = null,
            updatedAtMillis = nowMillis
        )
        dao.saveSession(session)
        MustWakeDiagnostics.record(
            context = appContext,
            category = "verification",
            event = "practice_session_started",
            details = "practice_id_present=${practiceId.isNotBlank()};timeout_seconds=$timeoutSeconds",
            alarmId = alarmId,
            occurrenceId = occurrenceId
        )
        return session
    }

    /**
     * User-initiated transition into voice practice. The conditional DB update
     * prevents duplicate taps or stale UI from silencing an unrelated alarm.
     */
    suspend fun beginListening(sessionId: String, timeoutSeconds: Int = 15, nowMillis: Long = System.currentTimeMillis()): Boolean {
        require(timeoutSeconds in setOf(10, 15, 20, 25))
        val session = dao.getSession(sessionId) ?: return false
        val deadline = nowMillis + timeoutSeconds * 1_000L
        val changed = dao.beginListeningSession(sessionId, deadline, nowMillis)
        if (changed != 1) return false
        cancelDeadline(sessionId, session.alarmId)
        val alarmSilenced = try {
            requestAlarmSilence(session.alarmId, sessionId)
        } catch (cancelled: CancellationException) {
            dao.rollbackBeginListening(
                sessionId = sessionId,
                previousState = session.state,
                acceptedRepetitions = session.acceptedRepetitions,
                previousDeadlineAtMillis = session.noDetectionDeadlineAtMillis,
                previousAlarmRingingForNoDetection = session.alarmRingingForNoDetection,
                startedAtMillis = nowMillis,
                rollbackAtMillis = System.currentTimeMillis()
            )
            throw cancelled
        }
        if (!alarmSilenced) {
            val rolledBack = dao.rollbackBeginListening(
                sessionId = sessionId,
                previousState = session.state,
                acceptedRepetitions = session.acceptedRepetitions,
                previousDeadlineAtMillis = session.noDetectionDeadlineAtMillis,
                previousAlarmRingingForNoDetection = session.alarmRingingForNoDetection,
                startedAtMillis = nowMillis,
                rollbackAtMillis = System.currentTimeMillis()
            ) == 1
            MustWakeDiagnostics.record(
                context = appContext, level = "ERROR", category = "verification",
                event = "practice_listening_alarm_silence_failed",
                details = "microphone_start_allowed=false;session_rollback=" + rolledBack,
                alarmId = session.alarmId, occurrenceId = session.occurrenceId
            )
            return false
        }
        scheduleDeadline(sessionId, session.alarmId, deadline)
        MustWakeDiagnostics.record(
            context = appContext, category = "verification",
            event = "practice_listening_started_by_user",
            details = "timeout_seconds=" + timeoutSeconds + ";alarm_silence_acknowledged=true;accepted_repetitions_preserved=true",
            alarmId = session.alarmId, occurrenceId = session.occurrenceId
        )
        return true
    }

    suspend fun recordValidUtterance(sessionId: String, timeoutSeconds: Int = 15, nowMillis: Long = System.currentTimeMillis(), repetitionCount: Int = 1): Boolean {
        require(timeoutSeconds in setOf(10, 15, 20, 25))
        require(repetitionCount in 1..12)
        val session = dao.getSession(sessionId) ?: return false
        if (session.state != "LISTENING") return false
        val deadline = nowMillis + timeoutSeconds * 1_000L
        // A single segmented utterance must never be accepted twice because of a
        // duplicated callback or a rapid duplicate event. Normal repeated Jaap
        // utterances are naturally spaced beyond this short guard window.
        val updated = dao.acceptDetectedRepetition(
            sessionId, repetitionCount, nowMillis, deadline, nowMillis - MIN_ACCEPTED_UTTERANCE_GAP_MILLIS
        )
        if (updated == 1) {
            cancelDeadline(sessionId, session.alarmId)
            scheduleDeadline(sessionId, session.alarmId, deadline)
            // Every accepted phrase silences the alarm, the first one included.
            // It rings again if the next phrase misses the deadline.
            notifyReringSilenced(session.alarmId)
            MustWakeDiagnostics.record(
                context = appContext,
                category = "phrase_validation",
                event = "valid_practice_utterance_accepted",
                details = "timeout_seconds=$timeoutSeconds",
                alarmId = session.alarmId,
                occurrenceId = session.occurrenceId
            )
            return true
        }
        MustWakeDiagnostics.record(
            context = appContext,
            level = "WARN",
            category = "phrase_validation",
            event = "practice_utterance_not_accepted",
            details = "reason=state_or_duplicate_guard",
            alarmId = session.alarmId,
            occurrenceId = session.occurrenceId
        )
        return false
    }

    /**
     * Raw microphone activity is deliberately not allowed to move the
     * no-detection deadline. Only recordValidUtterance() may do that.
     *
     * Kept as a compatibility shim for older callers; it intentionally does
     * nothing so background noise, breathing, or alarm playback cannot keep a
     * practice session alive.
     */
    @Deprecated("Use recordValidUtterance() after an exact accepted phrase.")
    suspend fun recordVoiceActivity(
        sessionId: String,
        timeoutSeconds: Int = 15,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean = false

    /**
     * Releases a claimed no-detection re-ring only when the system could not
     * dispatch its foreground service. A short new deadline retries delivery;
     * repetition progress and the active session remain untouched.
     */
    suspend fun retryNoDetectionReringAfterDispatchFailure(
        sessionId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val session = dao.getSession(sessionId) ?: return false
        val retryAt = nowMillis + RERING_DISPATCH_RETRY_DELAY_MILLIS
        val released = dao.releaseNoDetectionReringForRetry(sessionId, retryAt, nowMillis)
        if (released != 1) return false
        scheduleDeadline(sessionId, session.alarmId, retryAt)
        MustWakeDiagnostics.record(
            context = appContext,
            level = "WARN",
            category = "alarm",
            event = "practice_no_detection_rering_retry_scheduled",
            details = "retry_delay_ms=$RERING_DISPATCH_RETRY_DELAY_MILLIS;accepted_repetitions_preserved=true",
            alarmId = session.alarmId,
            occurrenceId = session.occurrenceId
        )
        return true
    }

    suspend fun markNoDetectionRering(sessionId: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val session = dao.getSession(sessionId) ?: return false
        val claimed = dao.claimNoDetectionRering(sessionId, nowMillis)
        if (claimed == 1) {
            MustWakeDiagnostics.record(
                context = appContext,
                level = "WARN",
                category = "alarm",
                event = "practice_no_detection_rering_claimed",
                details = "accepted_repetitions_preserved=true",
                alarmId = session.alarmId,
                occurrenceId = session.occurrenceId
            )
        }
        return claimed == 1
    }

    /**
     * Ends the practice timeout lifecycle when the target is complete, while
     * preserving repetition and elapsed-time progress for awake confirmation.
     */
    suspend fun completeAwaitingAwakeConfirmation(
        sessionId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val session = dao.getSession(sessionId) ?: return false
        if (session.state !in setOf("LISTENING", "PAUSED", "TARGET_COMPLETED")) return false
        val updated = dao.setSessionState(sessionId, "AWAITING_AWAKE_CONFIRMATION", nowMillis)
        if (updated == 1) {
            cancelDeadline(sessionId, session.alarmId)
            MustWakeDiagnostics.record(
                context = appContext,
                category = "verification",
                event = "practice_completed_awaiting_awake_confirmation",
                details = "accepted_repetitions=${session.acceptedRepetitions}",
                alarmId = session.alarmId,
                occurrenceId = session.occurrenceId
            )
            return true
        }
        return false
    }

    suspend fun pause(sessionId: String, nowMillis: Long = System.currentTimeMillis()) {
        val session = dao.getSession(sessionId) ?: return
        // Pause is a short break, not an unlimited snooze. Keep a durable
        // deadline so the alarm re-rings if the user leaves the practice paused.
        val deadline = nowMillis + MAX_PAUSE_MILLIS
        dao.resumeSession(sessionId, "PAUSED", deadline, nowMillis)
        cancelDeadline(sessionId, session.alarmId)
        scheduleDeadline(sessionId, session.alarmId, deadline)
    }

    suspend fun resume(sessionId: String, timeoutSeconds: Int = 15, nowMillis: Long = System.currentTimeMillis()) {
        require(timeoutSeconds in setOf(10, 15, 20, 25))
        beginListening(sessionId, timeoutSeconds, nowMillis)
    }

    suspend fun recoverDeadlines() {
        dao.getRecoverableSessions()
            .filter { it.state in setOf("LISTENING", "PAUSED") && it.noDetectionDeadlineAtMillis != null }
            .forEach { session ->
                scheduleDeadline(session.sessionId, session.alarmId, session.noDetectionDeadlineAtMillis!!)
            }
    }

    private fun scheduleDeadline(sessionId: String, alarmId: Int, deadline: Long) {
        val manager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = deadlineIntent(sessionId, alarmId)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadline, pending)
            } else {
                manager.setExact(AlarmManager.RTC_WAKEUP, deadline, pending)
            }
        } catch (_: SecurityException) {
            // Preserve the timeout even if exact-alarm access is unavailable.
            // Android may deliver this fallback later than the selected interval.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadline, pending)
            } else {
                manager.set(AlarmManager.RTC_WAKEUP, deadline, pending)
            }
        }
    }

    private fun cancelDeadline(sessionId: String, alarmId: Int) {
        val manager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        manager.cancel(deadlineIntent(sessionId, alarmId))
    }

    private fun deadlineIntent(sessionId: String, alarmId: Int): PendingIntent {
        val intent = Intent(appContext, PracticeNoDetectionReceiver::class.java).apply {
            action = ACTION_NO_DETECTION_DEADLINE
            putExtra(EXTRA_SESSION_ID, sessionId)
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(
            appContext,
            sessionId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private suspend fun requestAlarmSilence(alarmId: Int, sessionId: String): Boolean {
        val acknowledgement = CompletableDeferred<Boolean>()
        val action = com.mustwake.alarm.service.AlarmRingingService.ACTION_SPIRITUAL_ALARM_SILENCED_ACK
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1) == alarmId &&
                    intent.getStringExtra(EXTRA_SESSION_ID) == sessionId) {
                    acknowledgement.complete(intent.getBooleanExtra(
                        com.mustwake.alarm.service.AlarmRingingService.EXTRA_ACK_SUCCESS, false
                    ))
                }
            }
        }
        return try {
            ContextCompat.registerReceiver(appContext, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
            appContext.startService(Intent(appContext, com.mustwake.alarm.service.AlarmRingingService::class.java).apply {
                this.action = com.mustwake.alarm.service.AlarmRingingService.ACTION_SPIRITUAL_LISTENING_STARTED
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                putExtra(EXTRA_SESSION_ID, sessionId)
            })
            val acknowledged = withTimeoutOrNull(ALARM_SILENCE_ACK_TIMEOUT_MILLIS) { acknowledgement.await() } == true
            if (!acknowledged) {
                // The pause command may have reached the service just before the
                // acknowledgement timed out. Queue a scoped compensation command
                // so a late pause cannot leave the alarm silent with no mic session.
                runCatching {
                    appContext.startService(Intent(appContext, com.mustwake.alarm.service.AlarmRingingService::class.java).apply {
                        this.action = com.mustwake.alarm.service.AlarmRingingService.ACTION_SPIRITUAL_RESTORE_RINGING
                        putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                    })
                }
                MustWakeDiagnostics.record(
                    context = appContext, level = "WARN", category = "verification",
                    event = "practice_alarm_silence_timeout_compensated",
                    details = "scoped_restore_command_queued=true", alarmId = alarmId
                )
            }
            acknowledged
        } catch (error: Throwable) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            MustWakeDiagnostics.record(
                context = appContext, level = "ERROR", category = "verification",
                event = "practice_alarm_silence_request_failed",
                details = "error_type=" + error.javaClass.simpleName, alarmId = alarmId
            )
            false
        } finally {
            runCatching { appContext.unregisterReceiver(receiver) }
        }
    }
    private fun notifyReringSilenced(alarmId: Int) {
        val intent = Intent(appContext, com.mustwake.alarm.service.AlarmRingingService::class.java).apply {
            action = com.mustwake.alarm.service.AlarmRingingService.ACTION_SPIRITUAL_DETECTION_RESUMED
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
        }
        runCatching { appContext.startService(intent) }
    }

    companion object {
        private const val MAX_PAUSE_MILLIS = 60_000L
        private const val RERING_DISPATCH_RETRY_DELAY_MILLIS = 5_000L
        private const val ALARM_SILENCE_ACK_TIMEOUT_MILLIS = 2_500L
        private const val MIN_ACCEPTED_UTTERANCE_GAP_MILLIS = 150L
        const val ACTION_NO_DETECTION_DEADLINE = "com.mustwake.alarm.spiritual.NO_DETECTION_DEADLINE"
        const val EXTRA_SESSION_ID = "spiritual_session_id"
    }
}
