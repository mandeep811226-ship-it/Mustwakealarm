package com.mustwake.alarm.service

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.mustwake.alarm.AlarmRingingActivity
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics

/**
 * Persists and schedules post-wake verification independently of the ringing Activity.
 * State is stored per alarm ID so overlapping alarms cannot overwrite one another.
 */
object WakeVerificationStore {
    private const val PREFS = "mustwake_wake_verification"
    private const val TAG = "MustWakeVerification"
    private const val NOTIFICATION_CHANNEL_ID = "mustwake_wake_verification_audible"
    private const val LEGACY_KEY_ALARM_ID = "alarm_id"
    private const val LEGACY_KEY_STAGE = "stage"
    private const val LEGACY_KEY_DEADLINE = "deadline_at"
    private const val KEY_PREFIX = "alarm_"
    private const val KEY_STAGE_SUFFIX = "_stage"
    private const val KEY_DEADLINE_SUFFIX = "_deadline"
    private const val KEY_MODE_SUFFIX = "_mode"
    private const val KEY_MAX_ROUNDS_SUFFIX = "_max_rounds"
    private const val KEY_INTERVAL_SUFFIX = "_interval"
    private const val KEY_CONFIRM_SUFFIX = "_confirm"
    private const val KEY_COMPLETED_SUFFIX = "_completed"
    private const val KEY_MISSION_COMPLETED_AT_SUFFIX = "_mission_completed_at"

    data class Session(
        val alarmId: Int,
        val stage: String,
        val deadlineAtMillis: Long,
        val missionCompletedAtMillis: Long = 0L
    )

    @Synchronized
    fun save(
        context: Context,
        alarmId: Int,
        stage: String,
        deadlineAtMillis: Long,
        mode: String = "PERSISTENT",
        maxRounds: Int = 4,
        intervalMinutes: Int = 5,
        confirmationWindowSeconds: Int = 45,
        missionCompletedAtMillis: Long = System.currentTimeMillis()
    ) {
        if (alarmId < 0 || stage !in VALID_STAGES) return
        migrateLegacySession(context)
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(stageKey(alarmId), stage)
            .putLong(deadlineKey(alarmId), deadlineAtMillis)
            .putString(modeKey(alarmId), if (mode == "LIMITED") "LIMITED" else "PERSISTENT")
            .putInt(maxRoundsKey(alarmId), maxRounds.coerceIn(1, 10))
            .putInt(intervalKey(alarmId), intervalMinutes.coerceIn(1, 60))
            .putInt(confirmKey(alarmId), confirmationWindowSeconds.coerceIn(15, 120))
            .putInt(completedKey(alarmId), 0)
            .putLong(missionCompletedAtKey(alarmId), missionCompletedAtMillis)
            .commit()
        if (saved) MustWakeDiagnostics.record(context, category = "WAKE_CHECK", event = "session_saved", details = "stage=$stage mode=$mode maxRounds=$maxRounds intervalMinutes=$intervalMinutes confirmWindowSeconds=$confirmationWindowSeconds", alarmId = alarmId)
        if (saved && stage != STAGE_BACKUP) {
            schedule(context, alarmId, deadlineAtMillis, stage)
            showOngoingNotification(context, alarmId, stage)
        }
        if (stage == STAGE_BACKUP) {
            cancel(context, alarmId)
            cancelOngoingNotification(context, alarmId)
        }
    }

    @Synchronized
    fun load(context: Context, alarmId: Int): Session? {
        if (alarmId < 0) return null
        migrateLegacySession(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stage = prefs.getString(stageKey(alarmId), null) ?: return null
        if (stage !in VALID_STAGES) return null
        return Session(
            alarmId = alarmId,
            stage = stage,
            deadlineAtMillis = prefs.getLong(deadlineKey(alarmId), 0L),
            missionCompletedAtMillis = prefs.getLong(missionCompletedAtKey(alarmId), 0L)
        )
    }

    /** Claims one due transition for this alarm only. */
    @Synchronized
    fun advanceIfDue(context: Context, alarmId: Int, nowMillis: Long = System.currentTimeMillis()): Session? {
        val current = load(context, alarmId) ?: return null
        if (current.stage == STAGE_BACKUP || current.deadlineAtMillis > nowMillis) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        val transition = WakeVerificationTransition.next(
            stage = current.stage,
            deadlineAtMillis = current.deadlineAtMillis,
            nowMillis = nowMillis,
            confirmWindowMillis = prefs.getInt(confirmKey(alarmId), 45).coerceIn(15, 120) * 1000L
        ) ?: return null
        val next = Session(alarmId, transition.stage, transition.deadlineAtMillis)
        val saved = prefs.edit()
            .putString(stageKey(alarmId), next.stage)
            .putLong(deadlineKey(alarmId), next.deadlineAtMillis)
            .commit()
        if (!saved) return null

        MustWakeDiagnostics.record(context, category = "WAKE_CHECK", event = "stage_transition", details = "${current.stage} -> ${next.stage}", alarmId = alarmId)
        if (next.stage == STAGE_BACKUP) {
            cancel(context, alarmId)
            cancelOngoingNotification(context, alarmId)
        } else {
            schedule(context, alarmId, next.deadlineAtMillis, next.stage)
            showOngoingNotification(context, alarmId, next.stage)
        }
        return next
    }

    /** Called only after the complete backup mission is solved. */
    @Synchronized
    fun completeBackupRound(context: Context, alarmId: Int, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(stageKey(alarmId), null) != STAGE_BACKUP) return false
        val completed = prefs.getInt(completedKey(alarmId), 0) + 1
        val mode = prefs.getString(modeKey(alarmId), "PERSISTENT") ?: "PERSISTENT"
        val maxRounds = prefs.getInt(maxRoundsKey(alarmId), 4).coerceIn(1, 10)
        val intervalMinutes = prefs.getInt(intervalKey(alarmId), 5).coerceIn(1, 60)
        val decision = WakeVerificationRoundPolicy.afterCompletedRound(
            mode = mode,
            completedRounds = completed,
            maxRounds = maxRounds,
            intervalMinutes = intervalMinutes,
            nowMillis = nowMillis
        )
        MustWakeDiagnostics.record(context, category = "WAKE_CHECK", event = "backup_round_completed", details = "completed=$completed mode=$mode maxRounds=$maxRounds nextDeadline=${decision.nextDeadlineAtMillis}", alarmId = alarmId)
        if (decision.stopVerification) {
            clear(context, alarmId)
            return false
        }
        val deadline = decision.nextDeadlineAtMillis
        val saved = prefs.edit()
            .putInt(completedKey(alarmId), completed)
            .putString(stageKey(alarmId), STAGE_WAITING)
            .putLong(deadlineKey(alarmId), deadline)
            .putLong(missionCompletedAtKey(alarmId), nowMillis)
            .commit()
        if (!saved) return false
        schedule(context, alarmId, deadline, STAGE_WAITING)
        showOngoingNotification(context, alarmId, STAGE_WAITING)
        return true
    }

    @Synchronized
    fun clear(context: Context, alarmId: Int) {
        if (alarmId < 0) return
        migrateLegacySession(context)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(stageKey(alarmId))
            .remove(deadlineKey(alarmId))
            .remove(modeKey(alarmId))
            .remove(maxRoundsKey(alarmId))
            .remove(intervalKey(alarmId))
            .remove(confirmKey(alarmId))
            .remove(completedKey(alarmId))
            .remove(missionCompletedAtKey(alarmId))
            .commit()
        cancel(context, alarmId)
        // A backup transition may already be queued behind another active alarm.
        // Clearing this verification session must prevent that stale queued ring.
        PendingAlarmQueue.removeAlarm(context, alarmId)
        cancelOngoingNotification(context, alarmId)
        MustWakeDiagnostics.record(context, category = "WAKE_CHECK", event = "session_cleared", details = "Verification session cleared", alarmId = alarmId)
    }

    /** True while any post-wake stage is active for this alarm. */
    @Synchronized
    fun hasActiveSession(context: Context, alarmId: Int): Boolean = load(context, alarmId) != null

    /** Returns one active session ID so protection can route the user back to verification. */
    @Synchronized
    fun firstActiveSessionAlarmId(context: Context): Int? {
        migrateLegacySession(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.all.keys.asSequence()
            .filter { it.startsWith(KEY_PREFIX) && it.endsWith(KEY_STAGE_SUFFIX) }
            .mapNotNull { key ->
                val alarmId = key.removePrefix(KEY_PREFIX).removeSuffix(KEY_STAGE_SUFFIX).toIntOrNull()
                    ?: return@mapNotNull null
                alarmId.takeIf { prefs.getString(key, null) in VALID_STAGES }
            }
            .minOrNull()
    }

    /** True while at least one persisted wake-verification session remains active. */
    @Synchronized
    fun hasAnyActiveSession(context: Context): Boolean = firstActiveSessionAlarmId(context) != null

    /** Refreshes active notifications after the user's reminder preference changes. */
    @Synchronized
    fun refreshNotifications(context: Context) {
        migrateLegacySession(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.all.keys
            .asSequence()
            .filter { it.startsWith(KEY_PREFIX) && it.endsWith(KEY_STAGE_SUFFIX) }
            .forEach { key ->
                val alarmId = key.removePrefix(KEY_PREFIX).removeSuffix(KEY_STAGE_SUFFIX).toIntOrNull()
                    ?: return@forEach
                val stage = prefs.getString(key, null)
                if (stage == STAGE_WAITING || stage == STAGE_CONFIRM) {
                    showOngoingNotification(context, alarmId, stage)
                }
            }
    }

    /** Returns one pending backup alarm; callers can drain again if several exist. */
    @Synchronized
    fun pendingBackupAlarmId(context: Context): Int? {
        migrateLegacySession(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.all.keys
            .asSequence()
            .filter { it.startsWith(KEY_PREFIX) && it.endsWith(KEY_STAGE_SUFFIX) }
            .mapNotNull { key ->
                val id = key.removePrefix(KEY_PREFIX).removeSuffix(KEY_STAGE_SUFFIX).toIntOrNull()
                    ?: return@mapNotNull null
                id.takeIf { prefs.getString(key, null) == STAGE_BACKUP }
            }
            .minOrNull()
    }

    @Synchronized
    fun reschedule(context: Context) {
        migrateLegacySession(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.all.keys
            .asSequence()
            .filter { it.startsWith(KEY_PREFIX) && it.endsWith(KEY_STAGE_SUFFIX) }
            .forEach { key ->
                val alarmId = key.removePrefix(KEY_PREFIX).removeSuffix(KEY_STAGE_SUFFIX).toIntOrNull()
                    ?: return@forEach
                val stage = prefs.getString(key, null)
                val deadline = prefs.getLong(deadlineKey(alarmId), 0L)
                if (stage == STAGE_WAITING || stage == STAGE_CONFIRM) {
                    schedule(context, alarmId, deadline, stage)
                    showOngoingNotification(context, alarmId, stage)
                } else if (stage == STAGE_BACKUP) {
                    // Never start a mediaPlayback FGS directly from BOOT_COMPLETED
                    // on Android 15+ targets. Arm an exact broadcast, then let the
                    // alarm-delivery receiver launch the backup service.
                    val retryAt = System.currentTimeMillis() + BACKUP_BOOT_RECOVERY_DELAY_MILLIS
                    schedule(context, alarmId, retryAt, STAGE_BACKUP)
                    showOngoingNotification(context, alarmId, STAGE_BACKUP)
                }
            }
    }

    /** One-time migration from the previous single-session preference layout. */
    private fun migrateLegacySession(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val legacyAlarmId = prefs.getInt(LEGACY_KEY_ALARM_ID, -1)
        if (legacyAlarmId < 0) return
        val legacyStage = prefs.getString(LEGACY_KEY_STAGE, null)
        val legacyDeadline = prefs.getLong(LEGACY_KEY_DEADLINE, 0L)
        val editor = prefs.edit()
            .remove(LEGACY_KEY_ALARM_ID)
            .remove(LEGACY_KEY_STAGE)
            .remove(LEGACY_KEY_DEADLINE)
        if (legacyStage != null && legacyStage in VALID_STAGES) {
            editor.putString(stageKey(legacyAlarmId), legacyStage)
                .putLong(deadlineKey(legacyAlarmId), legacyDeadline)
        }
        editor.commit()
        if (legacyStage == STAGE_WAITING || legacyStage == STAGE_CONFIRM) {
            schedule(context, legacyAlarmId, legacyDeadline, legacyStage!!)
        } else if (legacyStage == STAGE_BACKUP) {
            cancel(context, legacyAlarmId)
        }
    }

    @SuppressLint("MissingPermission")
    private fun showOngoingNotification(context: Context, alarmId: Int, stage: String) {
        ensureNotificationChannel(context)
        val activityIntent = Intent(context, AlarmRingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmRingingService.EXTRA_IS_BACKUP_MISSION, stage == STAGE_BACKUP)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_REQUEST_BASE + alarmId,
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val deadline = prefs.getLong(deadlineKey(alarmId), 0L)
        val remindersEnabled = context.getSharedPreferences("mustwake_preferences", Context.MODE_PRIVATE)
            .getBoolean("uninstall_reminders", true)
        val reminderSuffix = if (remindersEnabled) " Keep MustWake installed until verification is complete." else ""
        val message = when (stage) {
            STAGE_CONFIRM -> "Confirm you're awake before the response window ends. Backup mission follows if missed.$reminderSuffix"
            STAGE_BACKUP -> "Your backup wake-up mission is ready. Tap to open MustWake.$reminderSuffix"
            else -> "Next wake verification is scheduled. Tap to open your session.$reminderSuffix"
        }
        val notificationBuilder = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(
                when (stage) {
                    STAGE_CONFIRM -> "MustWake • Confirm you're awake"
                    STAGE_BACKUP -> "MustWake • Backup mission ready"
                    else -> "MustWake • Wake-up check active"
                }
            )
            .setContentText(message)
            .setCategory(if (stage == STAGE_BACKUP) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
            .setPriority(if (stage == STAGE_BACKUP) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
        if ((stage == STAGE_WAITING || stage == STAGE_CONFIRM) && deadline > 0L) {
            // Android renders this as a live countdown in the notification shade for both waiting and confirmation deadlines.
            notificationBuilder
                .setWhen(deadline)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
        } else {
            notificationBuilder.setUsesChronometer(false)
        }
        val notification = notificationBuilder.build()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_REQUEST_BASE + alarmId, notification)
        }
    }

    /**
     * Wake-verification reminders must not reuse the alarm playback channel, which is
     * intentionally silent because Media3 owns alarm audio. A dedicated channel lets
     * Android deliver an audible reminder without changing the ringing channel.
     */
    private fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            "Wake verification reminders",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Audible reminders while MustWake is verifying that you stayed awake."
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            enableVibration(true)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    private fun cancelOngoingNotification(context: Context, alarmId: Int) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_REQUEST_BASE + alarmId)
    }

    private fun stageKey(alarmId: Int) = "$KEY_PREFIX${alarmId}$KEY_STAGE_SUFFIX"
    private fun deadlineKey(alarmId: Int) = "$KEY_PREFIX${alarmId}$KEY_DEADLINE_SUFFIX"
    private fun modeKey(alarmId: Int) = "$KEY_PREFIX${alarmId}$KEY_MODE_SUFFIX"
    private fun maxRoundsKey(alarmId: Int) = "$KEY_PREFIX${alarmId}$KEY_MAX_ROUNDS_SUFFIX"
    private fun intervalKey(alarmId: Int) = "$KEY_PREFIX${alarmId}$KEY_INTERVAL_SUFFIX"
    private fun confirmKey(alarmId: Int) = "$KEY_PREFIX${alarmId}$KEY_CONFIRM_SUFFIX"
    private fun completedKey(alarmId: Int) = "$KEY_PREFIX${alarmId}$KEY_COMPLETED_SUFFIX"
    private fun missionCompletedAtKey(alarmId: Int) = "$KEY_PREFIX${alarmId}$KEY_MISSION_COMPLETED_AT_SUFFIX"

    private fun schedule(context: Context, alarmId: Int, deadlineAtMillis: Long, stage: String) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = if (stage == STAGE_CONFIRM) backupServicePendingIntent(context, alarmId)
            else receiverPendingIntent(context, alarmId)
        val triggerAt = deadlineAtMillis.coerceAtLeast(System.currentTimeMillis())
        try {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
            MustWakeDiagnostics.record(
                context,
                category = "verification",
                event = "verification_deadline_scheduled",
                details = "stage=$stage;trigger_at_ms=$triggerAt;precision=exact",
                alarmId = alarmId
            )
        } catch (error: SecurityException) {
            android.util.Log.e(TAG, "Exact wake-verification alarm denied for alarm $alarmId; backup cannot be guaranteed", error)
            MustWakeDiagnostics.record(context, level = "ERROR", category = "PERMISSION", event = "wake_verification_exact_alarm_denied", details = "stage=$stage; $error", alarmId = alarmId)
            // WAITING is a non-critical reminder and may use an inexact fallback.
            // CONFIRM is the critical response deadline and is never silently downgraded.
            if (stage == STAGE_WAITING) {
                try {
                    manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                    MustWakeDiagnostics.record(context, level = "WARN", category = "verification", event = "verification_deadline_scheduled", details = "stage=$stage;trigger_at_ms=$triggerAt;precision=inexact_fallback", alarmId = alarmId)
                    MustWakeDiagnostics.record(context, level = "WARN", category = "SCHEDULING", event = "wake_check_inexact_fallback_scheduled", details = "Reminder may be delayed by Android", alarmId = alarmId)
                } catch (fallbackError: RuntimeException) {
                    MustWakeDiagnostics.record(context, level = "ERROR", category = "SCHEDULING", event = "wake_check_fallback_failed", details = fallbackError.toString(), alarmId = alarmId)
                }
            }
        } catch (error: RuntimeException) {
            MustWakeDiagnostics.record(context, level = "ERROR", category = "SCHEDULING", event = "wake_check_schedule_failed", details = "stage=$stage; $error", alarmId = alarmId)
        }
    }

    private fun cancel(context: Context, alarmId: Int) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val receiver = receiverPendingIntent(context, alarmId)
        val service = backupServicePendingIntent(context, alarmId)
        manager.cancel(receiver)
        manager.cancel(service)
        receiver.cancel()
        service.cancel()
    }

    private fun receiverPendingIntent(context: Context, alarmId: Int): PendingIntent {
        val intent = Intent(context, WakeVerificationReceiver::class.java).apply {
            action = ACTION_WAKE_VERIFICATION
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(context, alarmId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun backupServicePendingIntent(context: Context, alarmId: Int): PendingIntent {
        val intent = Intent(context, AlarmRingingService::class.java).apply {
            action = AlarmRingingService.ACTION_TRIGGER_BACKUP_IF_DUE
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getForegroundService(context, alarmId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    const val ACTION_WAKE_VERIFICATION = "com.mustwake.alarm.ACTION_WAKE_VERIFICATION"
    const val EXTRA_ALARM_ID = "com.mustwake.alarm.EXTRA_WAKE_VERIFICATION_ID"
    const val STAGE_WAITING = "waiting"
    const val STAGE_CONFIRM = "confirm"
    const val STAGE_BACKUP = "backup"

    private const val NOTIFICATION_REQUEST_BASE = 11000
    private const val BACKUP_BOOT_RECOVERY_DELAY_MILLIS = 1_500L
    private val VALID_STAGES = setOf(STAGE_WAITING, STAGE_CONFIRM, STAGE_BACKUP)
}
