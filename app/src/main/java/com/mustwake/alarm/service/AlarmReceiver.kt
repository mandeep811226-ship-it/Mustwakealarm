package com.mustwake.alarm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import com.mustwake.alarm.data.AlarmDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        if (alarmId == -1) return

        // Acquire a temporary WakeLock so CPU doesn't sleep before ForegroundService starts
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "MustWakeAlarm::AlarmReceiverWakeLock"
        )
        wakeLock.acquire(10_000L)

        // Start the volume-locked foreground service immediately
        val serviceIntent = Intent(context, AlarmRingingService::class.java).apply {
            action = AlarmRingingService.ACTION_START_ALARM
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent)
        } else {
            context.startService(serviceIntent)
        }

        // Update database state for one-time vs repeating alarms
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = AlarmDatabase.getDatabase(context).alarmDao()
                val alarm = dao.getAlarmById(alarmId)
                if (alarm != null) {
                    if (alarm.getRepeatDaysList().isEmpty()) {
                        // Disable one-time alarm after it fires
                        dao.updateAlarm(alarm.copy(isEnabled = false))
                    } else {
                        // Schedule next occurrence for repeating alarm
                        AlarmScheduler.scheduleAlarm(context, alarm)
                    }
                }
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
                pendingResult.finish()
            }
        }
    }
}
