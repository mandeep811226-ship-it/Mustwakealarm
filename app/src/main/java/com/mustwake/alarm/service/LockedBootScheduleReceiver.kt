package com.mustwake.alarm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Runs before the first unlock. It reads only the device-encrypted schedule mirror
 * and installs alarm-clock PendingIntents; it never touches Room or credential data.
 */
class LockedBootScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED) return
        DirectBootScheduleStore.scheduleMirroredAlarms(context)
    }
}
