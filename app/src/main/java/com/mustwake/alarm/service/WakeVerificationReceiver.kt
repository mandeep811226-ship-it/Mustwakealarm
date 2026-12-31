package com.mustwake.alarm.service

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.mustwake.alarm.AlarmRingingActivity
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics

/**
 * Delivers post-wake verification deadlines even when the ringing Activity is gone.
 * The persisted session is the source of truth; the Activity is only a presentation.
 */
class WakeVerificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WakeVerificationStore.ACTION_WAKE_VERIFICATION) return
        val alarmId = intent.getIntExtra(WakeVerificationStore.EXTRA_ALARM_ID, -1)
        if (alarmId < 0) return

        MustWakeDiagnostics.record(
            context,
            category = "verification",
            event = "verification_deadline_delivered",
            details = "source=exact_alarm_receiver",
            alarmId = alarmId
        )
        // A backup stage restored at boot is already persisted as BACKUP.
        // Its recovery exact alarm is a broadcast (not a BOOT_COMPLETED FGS
        // launch); start playback only when that exact alarm is delivered.
        val current = WakeVerificationStore.load(context, alarmId)
        if (current?.stage == WakeVerificationStore.STAGE_BACKUP) {
            val backupIntent = Intent(context, AlarmRingingService::class.java).apply {
                action = AlarmRingingService.ACTION_START_BACKUP_ALARM
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            }
            try {
                context.startForegroundService(backupIntent)
            } catch (error: RuntimeException) {
                MustWakeDiagnostics.record(
                    context,
                    level = "ERROR",
                    category = "verification",
                    event = "boot_backup_exact_alarm_service_start_failed",
                    details = "type=${error.javaClass.simpleName}",
                    alarmId = alarmId
                )
                showVerificationNotification(context, alarmId, isBackup = true)
            }
            return
        }

        val next = WakeVerificationStore.advanceIfDue(context, alarmId)
        if (next == null) {
            MustWakeDiagnostics.record(
                context,
                category = "verification",
                event = "verification_deadline_ignored",
                details = "reason=not_due_or_already_claimed",
                alarmId = alarmId
            )
            return
        }
        MustWakeDiagnostics.record(
            context,
            category = "verification",
            event = "verification_deadline_transitioned",
            details = "next_stage=${next.stage}",
            alarmId = alarmId
        )
        when (next.stage) {
            WakeVerificationStore.STAGE_CONFIRM -> {
                // The Activity may have been left or destroyed. Notify the user at the
                // confirmation deadline; the second exact alarm remains scheduled.
                showVerificationNotification(context, alarmId, isBackup = false)
            }
            WakeVerificationStore.STAGE_BACKUP -> {
                val serviceIntent = Intent(context, AlarmRingingService::class.java).apply {
                    action = AlarmRingingService.ACTION_START_BACKUP_ALARM
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                }
                try {
                    context.startForegroundService(serviceIntent)
                } catch (error: RuntimeException) {
                    MustWakeDiagnostics.record(
                        context,
                        level = "ERROR",
                        category = "verification",
                        event = "backup_foreground_service_start_failed",
                        details = "type=${error.javaClass.simpleName}",
                        alarmId = alarmId
                    )
                    // Keep a visible recovery path if Android/OEM policy blocks the FGS start.
                    showVerificationNotification(context, alarmId, isBackup = true)
                }
            }
        }
    }

    private fun showVerificationNotification(context: Context, alarmId: Int, isBackup: Boolean) {
        val activityIntent = Intent(context, AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmRingingService.EXTRA_IS_BACKUP_MISSION, isBackup)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_REQUEST_BASE + alarmId,
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (isBackup) "Backup alarm needs attention" else "Post-wake-up check"
        val message = if (isBackup) {
            "Your backup wake-up mission is ready. Tap to open MustWake."
        } else {
            "Are you still awake? Confirm within your selected time or the backup alarm will ring."
        }
        val notification = NotificationCompat.Builder(context, AlarmRingingService.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(message)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(isBackup)
            .setAutoCancel(!isBackup)
            .setContentIntent(pendingIntent)
            .build()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_REQUEST_BASE + alarmId, notification)
        }
    }

    private companion object {
        const val NOTIFICATION_REQUEST_BASE = 12000
    }
}
