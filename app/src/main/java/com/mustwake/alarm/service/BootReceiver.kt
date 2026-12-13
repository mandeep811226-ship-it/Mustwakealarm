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
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val dao = AlarmDatabase.getDatabase(context).alarmDao()
                    val enabledAlarms = dao.getEnabledAlarms()
                    enabledAlarms.forEach { alarm ->
                        AlarmScheduler.scheduleAlarm(context, alarm)
                    }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}
