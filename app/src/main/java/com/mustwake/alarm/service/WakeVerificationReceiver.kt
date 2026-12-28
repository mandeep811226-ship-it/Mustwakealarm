package com.mustwake.alarm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Delivers post-wake verification deadlines even when the ringing Activity is gone.
 */
class WakeVerificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WakeVerificationStore.ACTION_WAKE_VERIFICATION) return
        val alarmId = intent.getIntExtra(WakeVerificationStore.EXTRA_ALARM_ID, -1)
        if (alarmId < 0) return

        val next = WakeVerificationStore.advanceIfDue(context, alarmId) ?: return
        if (next.stage == WakeVerificationStore.STAGE_BACKUP) {
            val serviceIntent = Intent(context, AlarmRingingService::class.java).apply {
                action = AlarmRingingService.ACTION_START_BACKUP_ALARM
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            }
            context.startForegroundService(serviceIntent)
        }
    }
}
