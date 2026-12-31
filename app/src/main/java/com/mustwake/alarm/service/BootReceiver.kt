package com.mustwake.alarm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.mustwake.alarm.data.AlarmDatabase
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import com.mustwake.alarm.spiritual.session.PracticeSessionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in SUPPORTED_ACTIONS) return

        MustWakeDiagnostics.record(context, category = "RECOVERY", event = "reconciliation_started", details = "System action: ${intent.action}")
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = AlarmDatabase.getDatabase(context).alarmDao()

                // A one-time alarm may have fired while the device was still
                // locked. The direct-boot receiver cannot open Room, so reconcile
                // its durable hand-off marker now before scheduling enabled alarms.
                DirectBootScheduleStore.pendingOneTimeFiredIds(context).forEach { alarmId ->
                    val firedAlarm = dao.getAlarmById(alarmId)
                    if (firedAlarm != null && firedAlarm.getRepeatDaysList()
                            .none { it in java.util.Calendar.SUNDAY..java.util.Calendar.SATURDAY }
                    ) {
                        if (firedAlarm.isEnabled) {
                            dao.updateAlarm(firedAlarm.copy(isEnabled = false))
                        }
                        AlarmScheduler.cancelAlarm(context, alarmId)
                        MustWakeDiagnostics.record(
                            context,
                            category = "RECOVERY",
                            event = "direct_boot_one_time_alarm_reconciled",
                            details = "one_time_alarm_disabled_after_locked_boot_delivery=true",
                            alarmId = alarmId
                        )
                    }
                    // Acknowledge only after the durable Room update/cancellation
                    // above succeeds; a failure leaves this marker for the next
                    // reconciliation event instead of losing the hand-off.
                    DirectBootScheduleStore.clearOneTimeFiredId(context, alarmId)
                }

                dao.getEnabledAlarms().forEach { alarm ->
                    try {
                        if (!AlarmScheduler.scheduleAlarm(context, alarm)) {
                            MustWakeDiagnostics.record(context, level = "WARN", category = "RECOVERY", event = "alarm_restore_not_scheduled", details = "Exact alarm access unavailable", alarmId = alarm.id)
                            Log.w(TAG, "Exact alarm access unavailable while restoring alarm ${alarm.id}")
                        }
                    } catch (error: RuntimeException) {
                        Log.e(TAG, "Failed to restore alarm ${alarm.id}", error)
                        MustWakeDiagnostics.record(context, level = "ERROR", category = "RECOVERY", event = "alarm_restore_failed", details = error.toString(), alarmId = alarm.id)
                    }
                }
                try {
                    PracticeSessionManager(context).recoverDeadlines()
                    WakeVerificationStore.reschedule(context)
                    // A reboot can occur while a backup mission is already due.
                    // Restore that persisted stage instead of waiting for a manual app launch.
                    WakeVerificationStore.pendingBackupAlarmId(context)?.let { alarmId ->
                        val backupIntent = Intent(context, AlarmRingingService::class.java).apply {
                            action = AlarmRingingService.ACTION_START_BACKUP_ALARM
                            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                        }
                        context.startForegroundService(backupIntent)
                    }
                    MustWakeDiagnostics.record(context, category = "RECOVERY", event = "wake_verification_rescheduled", details = "Persisted verification deadlines and due backup stage restored")
                } catch (error: RuntimeException) {
                    Log.e(TAG, "Failed to restore wake-verification deadline", error)
                    MustWakeDiagnostics.record(context, level = "ERROR", category = "RECOVERY", event = "wake_verification_restore_failed", details = error.toString())
                }
            } catch (error: Exception) {
                Log.e(TAG, "Alarm reconciliation failed after system event", error)
                MustWakeDiagnostics.record(context, level = "ERROR", category = "RECOVERY", event = "reconciliation_failed", details = error.toString())
            } finally {
                MustWakeDiagnostics.record(context, category = "RECOVERY", event = "reconciliation_finished", details = "System action: ${intent.action}")
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "MustWakeBootReceiver"
        val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
        )
    }
}
