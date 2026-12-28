package com.mustwake.alarm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.mustwake.alarm.data.AlarmDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in SUPPORTED_ACTIONS) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = AlarmDatabase.getDatabase(context).alarmDao()
                dao.getEnabledAlarms().forEach { alarm ->
                    try {
                        if (!AlarmScheduler.scheduleAlarm(context, alarm)) {
                            Log.w(TAG, "Exact alarm access unavailable while restoring alarm ${alarm.id}")
                        }
                    } catch (error: RuntimeException) {
                        Log.e(TAG, "Failed to restore alarm ${alarm.id}", error)
                    }
                }
                try {
                    WakeVerificationStore.reschedule(context)
                } catch (error: RuntimeException) {
                    Log.e(TAG, "Failed to restore wake-verification deadline", error)
                }
            } catch (error: Exception) {
                Log.e(TAG, "Alarm reconciliation failed after system event", error)
            } finally {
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
