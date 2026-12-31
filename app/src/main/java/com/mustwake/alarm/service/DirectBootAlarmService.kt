package com.mustwake.alarm.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.mustwake.alarm.R

/**
 * Minimal alarm playback for the pre-unlock window. It never opens Room or reads
 * credential-protected preferences. Full mission UI becomes available after unlock.
 */
class DirectBootAlarmService : Service() {
    private var ringtone: Ringtone? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = createDeviceProtectedStorageContext()
            .getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
        if (intent?.action == ACTION_STOP) {
            prefs.edit().clear().commit()
            ringtone?.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent == null) {
            val savedAlarmId = prefs.getInt(STATE_ALARM_ID, -1)
            if (savedAlarmId <= 0) {
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
            val recoveryIntent = Intent(this, DirectBootAlarmService::class.java).apply {
                action = ACTION_START
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, savedAlarmId)
                putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, prefs.getLong(STATE_SCHEDULED_AT, 0L))
            }
            return onStartCommand(recoveryIntent, flags, startId)
        }
        val alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        val scheduledAtMillis = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L)
        if (alarmId <= 0) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!prefs.edit()
                .putInt(STATE_ALARM_ID, alarmId)
                .putLong(STATE_SCHEDULED_AT, scheduledAtMillis)
                .commit()
        ) {
            // Still ring this delivery, but leave a diagnostic-quality warning:
            // an OS restart cannot recover an alarm whose device-protected state failed.
            android.util.Log.e(TAG, "Could not persist active direct-boot alarm $alarmId")
        }
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification(alarmId, scheduledAtMillis))
        if (ringtone?.isPlaying != true) {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(this, uri)?.apply { play() }
        }
        return START_STICKY
    }

    private fun buildNotification(alarmId: Int, scheduledAtMillis: Long): Notification {
        val stopIntent = Intent(this, DirectBootAlarmService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this, STOP_REQUEST, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openActivity = Intent(this, com.mustwake.alarm.AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, scheduledAtMillis)
            putExtra(EXTRA_DIRECT_BOOT_HANDOFF, true)
        }
        val openIntent = PendingIntent.getActivity(
            this, OPEN_REQUEST_BASE + alarmId, openActivity,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("MustWake alarm")
            .setContentText("Unlock your phone to complete the wake-up mission.")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "Stop alarm", stopPending)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Direct Boot alarm", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    override fun onDestroy() {
        ringtone?.stop()
        ringtone = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.mustwake.alarm.DIRECT_BOOT_START"
        const val ACTION_STOP = "com.mustwake.alarm.DIRECT_BOOT_STOP"
        private const val STATE_PREFS = "mustwake_direct_boot_active_alarm"
        private const val STATE_ALARM_ID = "alarm_id"
        private const val STATE_SCHEDULED_AT = "scheduled_at"
        private const val TAG = "MustWakeDirectBoot"
        fun stopForHandoff(context: Context) {
            context.createDeviceProtectedStorageContext()
                .getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
                .edit().clear().commit()
            context.stopService(Intent(context, DirectBootAlarmService::class.java))
        }
        private const val CHANNEL_ID = "mustwake_direct_boot_alarm"
        private const val NOTIFICATION_ID = 9101
        private const val STOP_REQUEST = 9102
        private const val OPEN_REQUEST_BASE = 9103
        const val EXTRA_DIRECT_BOOT_HANDOFF = "com.mustwake.alarm.EXTRA_DIRECT_BOOT_HANDOFF"
    }
}
