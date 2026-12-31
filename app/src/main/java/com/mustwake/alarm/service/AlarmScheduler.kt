package com.mustwake.alarm.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.mustwake.alarm.MainActivity
import com.mustwake.alarm.data.AlarmEntity
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import java.util.Calendar
import java.util.TimeZone

object AlarmScheduler {

    const val EXTRA_ALARM_ID = "EXTRA_ALARM_ID"
    const val EXTRA_SCHEDULED_AT = "EXTRA_SCHEDULED_AT"

    fun scheduleAlarm(context: Context, alarm: AlarmEntity): Boolean {
        if (!alarm.isEnabled) {
            cancelAlarm(context, alarm.id)
            return true
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            // A previously registered exact alarm may no longer be valid after
            // permission revocation or an attempted edit. Remove both scheduled
            // and direct-boot copies so an obsolete trigger cannot fire later.
            cancelAlarm(context, alarm.id)
            MustWakeDiagnostics.record(context, level = "ERROR", category = "PERMISSION", event = "exact_alarm_permission_missing", details = "Alarm could not be scheduled; stale scheduled copies were cancelled", alarmId = alarm.id)
            return false
        }

        DirectBootScheduleStore.cancelPendingDelivery(context, alarm.id)
        val triggerTimeMillis = calculateNextTriggerTime(alarm)
        DirectBootScheduleStore.save(context, alarm, triggerTimeMillis)
        val alarmIntent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(EXTRA_ALARM_ID, alarm.id)
            putExtra(EXTRA_SCHEDULED_AT, triggerTimeMillis)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            alarm.id,
            alarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val showIntent = PendingIntent.getActivity(
            context,
            alarm.id,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarmClockInfo = AlarmManager.AlarmClockInfo(triggerTimeMillis, showIntent)
        return try {
            alarmManager.setAlarmClock(alarmClockInfo, pendingIntent)
            MustWakeDiagnostics.record(context, category = "SCHEDULING", event = "alarm_scheduled", details = "triggerAtMillis=$triggerTimeMillis", alarmId = alarm.id)
            true
        } catch (error: RuntimeException) {
            // Do not leave a stale AlarmManager PendingIntent or direct-boot
            // mirror behind when the replacement schedule could not be installed.
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
            DirectBootScheduleStore.remove(context, alarm.id)
            MustWakeDiagnostics.record(context, level = "ERROR", category = "SCHEDULING", event = "alarm_schedule_failed", details = error.toString(), alarmId = alarm.id)
            false
        }
    }

    fun cancelAlarm(context: Context, alarmId: Int) {
        PendingAlarmQueue.removeAlarm(context, alarmId)
        DirectBootScheduleStore.remove(context, alarmId)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            alarmId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
        MustWakeDiagnostics.record(context, category = "SCHEDULING", event = "alarm_cancelled", alarmId = alarmId)
    }

    /**
     * Calculates the next wall-clock occurrence. Clock and timezone are injectable so
     * repeat-day and midnight boundary behaviour can be covered by deterministic tests.
     */
    fun calculateNextTriggerTime(
        alarm: AlarmEntity,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val now = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        val candidate = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, alarm.hour)
            set(Calendar.MINUTE, alarm.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        // Ignore malformed persisted day values. If no valid Calendar day remains,
        // treat the schedule as a one-time alarm instead of returning a past trigger.
        val repeatDays = alarm.getRepeatDaysList()
            .filter { it in Calendar.SUNDAY..Calendar.SATURDAY }
            .distinct()
        if (repeatDays.isEmpty()) {
            if (candidate.timeInMillis <= now.timeInMillis) {
                candidate.add(Calendar.DAY_OF_YEAR, 1)
            }
            return candidate.timeInMillis
        }

        for (daysAhead in 0..7) {
            val checkCal = (candidate.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, daysAhead)
            }
            val dayOfWeek = checkCal.get(Calendar.DAY_OF_WEEK)
            if (repeatDays.contains(dayOfWeek) && checkCal.timeInMillis > now.timeInMillis) {
                return checkCal.timeInMillis
            }
        }

        // A valid repeat-day set should always match within seven days.
        return candidate.timeInMillis
    }

    fun getTimeUntilNextAlarmText(alarms: List<AlarmEntity>): String {
        val enabledAlarms = alarms.filter { it.isEnabled }
        if (enabledAlarms.isEmpty()) return "No active alarms"

        val nextMillis = enabledAlarms.minOf { calculateNextTriggerTime(it) }
        val diffMillis = (nextMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        val totalMinutes = diffMillis / (1000 * 60)
        val days = totalMinutes / (60 * 24)
        val hours = (totalMinutes % (60 * 24)) / 60
        val minutes = totalMinutes % 60

        return when {
            days > 0 -> "Next alarm in ${days}d ${hours}h ${minutes}m"
            hours > 0 -> "Next alarm in ${hours}h ${minutes}m"
            minutes > 0 -> "Next alarm in ${minutes}m"
            else -> "Next alarm in less than 1 minute"
        }
    }
}
