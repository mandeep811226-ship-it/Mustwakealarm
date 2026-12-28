package com.mustwake.alarm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mustwake.alarm.data.AlarmDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val supportedActions = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
        )
        if (intent.action !in supportedActions) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = AlarmDatabase.getDatabase(context).alarmDao()
                dao.getEnabledAlarms().forEach { alarm ->
                    AlarmScheduler.scheduleAlarm(context, alarm)
                }
                WakeVerificationStore.reschedule(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
