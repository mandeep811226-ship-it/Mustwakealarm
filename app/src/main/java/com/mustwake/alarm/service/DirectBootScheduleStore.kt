package com.mustwake.alarm.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.mustwake.alarm.data.AlarmEntity
import java.util.Calendar
import java.util.TimeZone

/**
 * Minimal device-encrypted mirror used only before the first unlock after reboot.
 * It deliberately stores schedule metadata only, never labels, custom audio URIs,
 * mission content, or spiritual-practice data.
 */
object DirectBootScheduleStore {
    private const val PREFS = "mustwake_direct_boot_schedule"
    private const val IDS = "alarm_ids"
    private const val FIRED_ONE_TIME_IDS = "fired_one_time_ids"
    private const val PREFIX = "alarm_"
    private const val ACTION_FIRE = "com.mustwake.alarm.DIRECT_BOOT_FIRE"
    private const val REQUEST_BASE = 710_000

    fun save(context: Context, alarm: AlarmEntity, triggerAtMillis: Long) {
        if (alarm.id <= 0) return
        val prefs = context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(IDS, emptySet()).orEmpty().toMutableSet()
        ids.add(alarm.id.toString())
        prefs.edit()
            .putStringSet(IDS, ids)
            .putBoolean(key(alarm.id, "enabled"), alarm.isEnabled)
            .putInt(key(alarm.id, "hour"), alarm.hour)
            .putInt(key(alarm.id, "minute"), alarm.minute)
            .putString(key(alarm.id, "days"), alarm.repeatDays)
            .putLong(key(alarm.id, "next"), triggerAtMillis)
            .commit()
    }

    fun remove(context: Context, alarmId: Int) {
        if (alarmId <= 0) return
        val prefs = context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(IDS, emptySet()).orEmpty().toMutableSet()
        ids.remove(alarmId.toString())
        val firedOneTimeIds = prefs.getStringSet(FIRED_ONE_TIME_IDS, emptySet()).orEmpty().toMutableSet()
        firedOneTimeIds.remove(alarmId.toString())
        prefs.edit().putStringSet(IDS, ids)
            .putStringSet(FIRED_ONE_TIME_IDS, firedOneTimeIds)
            .remove(key(alarmId, "enabled")).remove(key(alarmId, "hour"))
            .remove(key(alarmId, "minute")).remove(key(alarmId, "days"))
            .remove(key(alarmId, "next")).commit()
        cancelDirectBootAlarm(context, alarmId)
    }

    /**
     * One-time alarms that fire before the first unlock cannot update Room.
     * Record their IDs in device-protected storage so BootReceiver can disable
     * the credential-protected rows after unlock instead of scheduling them again.
     */
    @Synchronized
    fun pendingOneTimeFiredIds(context: Context): Set<Int> {
        val prefs = context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(FIRED_ONE_TIME_IDS, emptySet()).orEmpty()
            .mapNotNull { it.toIntOrNull() }
            .toSet()
        return ids
    }

    @Synchronized
    fun clearOneTimeFiredId(context: Context, alarmId: Int) {
        val prefs = context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(FIRED_ONE_TIME_IDS, emptySet()).orEmpty().toMutableSet()
        if (ids.remove(alarmId.toString())) {
            prefs.edit().putStringSet(FIRED_ONE_TIME_IDS, ids).commit()
        }
    }

    fun cancelPendingDelivery(context: Context, alarmId: Int) {
        cancelDirectBootAlarm(context, alarmId)
    }

    fun scheduleMirroredAlarms(context: Context) {
        val safeContext = context.createDeviceProtectedStorageContext()
        val prefs = safeContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getStringSet(IDS, emptySet()).orEmpty().toList().forEach { rawId ->
            val id = rawId.toIntOrNull() ?: return@forEach
            if (!prefs.getBoolean(key(id, "enabled"), false)) {
                cancelDirectBootAlarm(context, id)
                return@forEach
            }
            val next = prefs.getLong(key(id, "next"), 0L)
            val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !manager.canScheduleExactAlarms()) {
                cancelDirectBootAlarm(context, id)
                return@forEach
            }
            if (next > 0L) {
                val intent = Intent(context, DirectBootAlarmReceiver::class.java).apply {
                    action = ACTION_FIRE
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, id)
                }
                val pending = PendingIntent.getBroadcast(
                    context, REQUEST_BASE + id, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                runCatching {
                    manager.setAlarmClock(AlarmManager.AlarmClockInfo(next, null), pending)
                }
            }
        }
    }

    fun currentTriggerAtMillis(context: Context, alarmId: Int): Long {
        val prefs = context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getLong(key(alarmId, "next"), 0L)
    }

    fun advanceAfterFire(context: Context, alarmId: Int) {
        val safeContext = context.createDeviceProtectedStorageContext()
        val prefs = safeContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val days = prefs.getString(key(alarmId, "days"), "").orEmpty()
            .split(",").mapNotNull { it.trim().toIntOrNull() }
            .filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.distinct()
        if (days.isEmpty()) {
            // Remove the one-time mirror first, then leave a durable hand-off
            // marker for BootReceiver to reconcile the Room alarm after unlock.
            remove(context, alarmId)
            val firedIds = prefs.getStringSet(FIRED_ONE_TIME_IDS, emptySet()).orEmpty().toMutableSet()
            firedIds.add(alarmId.toString())
            prefs.edit().putStringSet(FIRED_ONE_TIME_IDS, firedIds).commit()
            return
        }
        val hour = prefs.getInt(key(alarmId, "hour"), 7)
        val minute = prefs.getInt(key(alarmId, "minute"), 0)
        val now = System.currentTimeMillis()
        val next = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            for (offset in 0..7) {
                val candidate = (clone() as Calendar).apply {
                    add(Calendar.DAY_OF_YEAR, offset)
                    set(Calendar.HOUR_OF_DAY, hour)
                    set(Calendar.MINUTE, minute)
                }
                if (candidate.timeInMillis > now && candidate.get(Calendar.DAY_OF_WEEK) in days) {
                    timeInMillis = candidate.timeInMillis
                    break
                }
            }
        }.timeInMillis
        prefs.edit().putLong(key(alarmId, "next"), next).commit()
        scheduleMirroredAlarms(context)
    }

    private fun cancelDirectBootAlarm(context: Context, alarmId: Int) {
        val intent = Intent(context, DirectBootAlarmReceiver::class.java).apply { action = ACTION_FIRE }
        val pending = PendingIntent.getBroadcast(
            context, REQUEST_BASE + alarmId, intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
        pending.cancel()
    }

    private fun key(id: Int, field: String) = PREFIX + id + "_" + field
}
