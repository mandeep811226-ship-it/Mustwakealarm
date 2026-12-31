package com.mustwake.alarm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import com.mustwake.alarm.data.AlarmDatabase
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import com.mustwake.alarm.data.AlarmOccurrenceEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        if (alarmId <= 0) return

        val now = System.currentTimeMillis()
        MustWakeDiagnostics.record(context, category = "ALARM", event = "delivery_received", details = "Alarm broadcast received", alarmId = alarmId)
        // Legacy PendingIntents created before EXTRA_SCHEDULED_AT existed are grouped
        // by minute, which still makes duplicate deliveries in that firing window stable.
        val scheduledAt = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L)
            .takeIf { it > 0L }
            ?: (now / 60_000L) * 60_000L
        val occurrenceId = AlarmOccurrenceEntity.stableId(alarmId, scheduledAt)
        val pendingResult = goAsync()
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "MustWakeAlarm::AlarmReceiverWakeLock"
        )

        CoroutineScope(Dispatchers.IO).launch {
            var serviceDispatched = false
            try {
                wakeLock.acquire(30_000L)
                val database = AlarmDatabase.getDatabase(context)
                val alarmDao = database.alarmDao()
                val configuredAlarm = alarmDao.getAlarmById(alarmId)
                if (configuredAlarm == null || !configuredAlarm.isEnabled) {
                    MustWakeDiagnostics.record(
                        context,
                        level = "WARN",
                        category = "ALARM",
                        event = "stale_alarm_delivery_ignored",
                        details = if (configuredAlarm == null) "reason=alarm_deleted" else "reason=alarm_disabled",
                        alarmId = alarmId,
                        occurrenceId = occurrenceId
                    )
                    return@launch
                }
                val occurrenceDao = database.occurrenceDao()
                val claimed = occurrenceDao.claimOccurrence(
                    AlarmOccurrenceEntity(
                        occurrenceId = occurrenceId,
                        alarmId = alarmId,
                        scheduledAtMillis = scheduledAt,
                        state = AlarmOccurrenceEntity.STATE_STARTING,
                        createdAtMillis = now,
                        updatedAtMillis = now
                    )
                )
                if (!claimed) {
                    Log.i(TAG, "Ignoring duplicate delivery for occurrence $occurrenceId")
                    return@launch
                }

                val serviceIntent = Intent(context, AlarmRingingService::class.java).apply {
                    action = AlarmRingingService.ACTION_START_ALARM
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                    putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, scheduledAt)
                }
                try {
                    context.startForegroundService(serviceIntent)
                    serviceDispatched = true
                    occurrenceDao.setState(
                        occurrenceId,
                        AlarmOccurrenceEntity.STATE_RINGING,
                        System.currentTimeMillis()
                    )
                } catch (error: RuntimeException) {
                    occurrenceDao.setState(
                        occurrenceId,
                        AlarmOccurrenceEntity.STATE_FAILED,
                        System.currentTimeMillis()
                    )
                    Log.e(TAG, "Unable to start ringing service for alarm $alarmId", error)
                    MustWakeDiagnostics.record(context, level = "ERROR", category = "ALARM", event = "ringing_service_start_failed", details = error.toString(), alarmId = alarmId, occurrenceId = occurrenceId)
                    MustWakeDiagnostics.record(context, level = "ERROR", category = "ALARM", event = "alarm_occurrence_missed", details = "Foreground ringing service could not start", alarmId = alarmId, occurrenceId = occurrenceId)
                    // Preserve the next occurrence for repeating alarms even when this
                    // delivery cannot start the ringing service. One-time alarms are
                    // disabled after their missed occurrence rather than silently replayed.
                    val failedAlarm = database.alarmDao().getAlarmById(alarmId)
                    if (failedAlarm != null) {
                        val repeatDays = failedAlarm.getRepeatDaysList()
                            .filter { it in java.util.Calendar.SUNDAY..java.util.Calendar.SATURDAY }
                            .distinct()
                        if (repeatDays.isEmpty()) {
                            database.alarmDao().updateAlarm(failedAlarm.copy(isEnabled = false))
                            AlarmScheduler.cancelAlarm(context, alarmId)
                        } else if (!AlarmScheduler.scheduleAlarm(context, failedAlarm)) {
                            MustWakeDiagnostics.record(context, level = "ERROR", category = "SCHEDULING", event = "repeat_after_missed_delivery_failed", alarmId = alarmId)
                        }
                    }
                    return@launch
                }

                val alarmDao = database.alarmDao()
                val alarm = alarmDao.getAlarmById(alarmId)
                if (alarm != null) {
                    val validRepeatDays = alarm.getRepeatDaysList()
                        .filter { it in java.util.Calendar.SUNDAY..java.util.Calendar.SATURDAY }
                        .distinct()
                    if (validRepeatDays.isEmpty()) {
                        alarmDao.updateAlarm(alarm.copy(isEnabled = false))
                        // The normal alarm was consumed. Remove its separate
                        // device-protected mirror so a future locked boot cannot
                        // replay this one-time alarm.
                        AlarmScheduler.cancelAlarm(context, alarmId)
                    } else {
                        val scheduled = AlarmScheduler.scheduleAlarm(context, alarm)
                        if (!scheduled) {
                            Log.w(TAG, "Could not schedule next occurrence for repeating alarm $alarmId")
                            MustWakeDiagnostics.record(context, level = "ERROR", category = "SCHEDULING", event = "next_repeat_occurrence_schedule_failed", details = "Current occurrence fired but next repeat could not be scheduled", alarmId = alarmId, occurrenceId = occurrenceId)
                        }
                    }
                }

                MustWakeDiagnostics.record(context, category = "ALARM", event = "alarm_fired", details = "Occurrence claimed; foreground ringing service dispatched", alarmId = alarmId, occurrenceId = occurrenceId)
                MustWakeDiagnostics.record(context, category = "ALARM", event = "ringing_service_started", details = "Occurrence claimed and service dispatched", alarmId = alarmId, occurrenceId = occurrenceId)
                // Keep occurrence history bounded; mission state remains available for recent sessions.
                occurrenceDao.deleteOlderThan(System.currentTimeMillis() - RETENTION_MS)
            } catch (error: Exception) {
                Log.e(TAG, "Failed to process fired alarm $alarmId", error)
                MustWakeDiagnostics.record(context, level = "ERROR", category = "ALARM", event = "receiver_processing_failed", details = error.toString(), alarmId = alarmId, occurrenceId = occurrenceId)
                if (!serviceDispatched) {
                    // Never leave a claimed occurrence permanently STARTING when
                    // dispatch itself failed. Do not label it missed if the service
                    // already started and only later bookkeeping/rescheduling failed.
                    runCatching {
                        AlarmDatabase.getDatabase(context).occurrenceDao().setState(
                            occurrenceId,
                            AlarmOccurrenceEntity.STATE_MISSED,
                            System.currentTimeMillis()
                        )
                    }.onFailure { stateError ->
                        MustWakeDiagnostics.record(context, level = "ERROR", category = "DATABASE", event = "missed_occurrence_state_write_failed", details = stateError.toString(), alarmId = alarmId, occurrenceId = occurrenceId)
                    }
                    MustWakeDiagnostics.record(context, level = "ERROR", category = "ALARM", event = "alarm_occurrence_missed", details = "Receiver processing aborted before successful ringing dispatch", alarmId = alarmId, occurrenceId = occurrenceId)
                } else {
                    MustWakeDiagnostics.record(context, level = "ERROR", category = "ALARM", event = "post_dispatch_processing_failed", details = "Ringing service was dispatched; subsequent receiver bookkeeping failed: $error", alarmId = alarmId, occurrenceId = occurrenceId)
                }
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "MustWakeAlarmReceiver"
        const val RETENTION_MS = 30L * 24L * 60L * 60L * 1000L
    }
}
