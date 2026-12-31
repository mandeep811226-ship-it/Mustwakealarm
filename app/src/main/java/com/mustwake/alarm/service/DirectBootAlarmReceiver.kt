package com.mustwake.alarm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/** Direct-Boot-safe receiver: accesses only device-protected schedule metadata. */
class DirectBootAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        if (alarmId <= 0) return
        val scheduledAtMillis = DirectBootScheduleStore.currentTriggerAtMillis(context, alarmId)
            .takeIf { it > 0L } ?: System.currentTimeMillis()
        DirectBootScheduleStore.advanceAfterFire(context, alarmId)
        val serviceIntent = Intent(context, DirectBootAlarmService::class.java).apply {
            action = DirectBootAlarmService.ACTION_START
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, scheduledAtMillis)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(serviceIntent)
            else context.startService(serviceIntent)
        } catch (error: RuntimeException) {
            Log.e(TAG, "Unable to start Direct Boot alarm playback", error)
        }
    }

    companion object {
        const val ACTION_FIRE = "com.mustwake.alarm.DIRECT_BOOT_FIRE"
        private const val TAG = "MustWakeDirectBoot"
    }
}
