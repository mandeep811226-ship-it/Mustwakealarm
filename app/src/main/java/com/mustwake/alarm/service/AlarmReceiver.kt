package com.mustwake.alarm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import com.mustwake.alarm.data.AlarmDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        if (alarmId == -1) return

        val pendingResult = goAsync()
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "MustWakeAlarm::AlarmReceiverWakeLock"
        )

        var serviceStarted = false
        try {
            wakeLock.acquire(10_000L)
            val serviceIntent = Intent(context, AlarmRingingService::class.java).apply {
                action = AlarmRingingService.ACTION_START_ALARM
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            }
            context.startForegroundService(serviceIntent)
            serviceStarted = true
        } catch (error: RuntimeException) {
            // Background-start restrictions or a revoked platform capability must not
            // crash the receiver or silently mark a one-time alarm as consumed.
            Log.e(TAG, "Unable to start ringing service for alarm $alarmId", error)
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (!serviceStarted) return@launch

                val dao = AlarmDatabase.getDatabase(context).alarmDao()
                val alarm = dao.getAlarmById(alarmId)
                if (alarm != null) {
                    if (alarm.getRepeatDaysList().isEmpty()) {
                        dao.updateAlarm(alarm.copy(isEnabled = false))
                    } else {
                        val scheduled = AlarmScheduler.scheduleAlarm(context, alarm)
                        if (!scheduled) {
                            Log.w(TAG, "Could not schedule next occurrence for repeating alarm $alarmId")
                        }
                    }
                }
            } catch (error: Exception) {
                Log.e(TAG, "Failed to process fired alarm $alarmId", error)
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "MustWakeAlarmReceiver"
    }
}
