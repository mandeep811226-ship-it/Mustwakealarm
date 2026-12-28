package com.mustwake.alarm.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * Persists and schedules post-wake verification independently of the ringing Activity.
 * The receiver and UI use the same synchronized transition so a deadline can only
 * advance once within the app process.
 */
object WakeVerificationStore {
    private const val PREFS = "mustwake_wake_verification"
    private const val KEY_ALARM_ID = "alarm_id"
    private const val KEY_STAGE = "stage"
    private const val KEY_DEADLINE = "deadline_at"
    private const val CONFIRM_WINDOW_MS = 45_000L

    data class Session(val alarmId: Int, val stage: String, val deadlineAtMillis: Long)

    @Synchronized
    fun save(context: Context, alarmId: Int, stage: String, deadlineAtMillis: Long) {
        if (alarmId < 0 || stage !in VALID_STAGES) return
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_ALARM_ID, alarmId)
            .putString(KEY_STAGE, stage)
            .putLong(KEY_DEADLINE, deadlineAtMillis)
            .commit()
        if (saved && stage != STAGE_BACKUP) schedule(context, alarmId, deadlineAtMillis)
        if (stage == STAGE_BACKUP) cancel(context, alarmId)
    }

    @Synchronized
    fun load(context: Context, alarmId: Int): Session? {
        if (alarmId < 0) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_ALARM_ID, -1) != alarmId) return null
        val stage = prefs.getString(KEY_STAGE, null) ?: return null
        if (stage !in VALID_STAGES) return null
        return Session(alarmId, stage, prefs.getLong(KEY_DEADLINE, 0L))
    }

    /**
     * Claims one due transition. A null result means there was no matching due
     * session (already handled, cleared, or deadline not reached).
     */
    @Synchronized
    fun advanceIfDue(context: Context, alarmId: Int, nowMillis: Long = System.currentTimeMillis()): Session? {
        val current = load(context, alarmId) ?: return null
        if (current.stage == STAGE_BACKUP || current.deadlineAtMillis > nowMillis) return null

        val transition = WakeVerificationTransition.next(
            stage = current.stage,
            deadlineAtMillis = current.deadlineAtMillis,
            nowMillis = nowMillis,
            confirmWindowMillis = CONFIRM_WINDOW_MS
        ) ?: return null
        val next = Session(alarmId, transition.stage, transition.deadlineAtMillis)
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_ALARM_ID, next.alarmId)
            .putString(KEY_STAGE, next.stage)
            .putLong(KEY_DEADLINE, next.deadlineAtMillis)
            .commit()
        if (!saved) return null

        if (next.stage == STAGE_BACKUP) cancel(context, alarmId)
        else schedule(context, alarmId, next.deadlineAtMillis)
        return next
    }

    @Synchronized
    fun clear(context: Context, alarmId: Int) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_ALARM_ID, -1) == alarmId) {
            prefs.edit().clear().commit()
            cancel(context, alarmId)
        }
    }

    /** Returns a persisted backup stage that still needs its foreground service started. */
    @Synchronized
    fun pendingBackupAlarmId(context: Context): Int? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val alarmId = prefs.getInt(KEY_ALARM_ID, -1)
        return alarmId.takeIf {
            it >= 0 && prefs.getString(KEY_STAGE, null) == STAGE_BACKUP
        }
    }

    @Synchronized
    fun reschedule(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val alarmId = prefs.getInt(KEY_ALARM_ID, -1)
        val stage = prefs.getString(KEY_STAGE, null)
        val deadline = prefs.getLong(KEY_DEADLINE, 0L)
        if (alarmId >= 0 && (stage == STAGE_WAITING || stage == STAGE_CONFIRM)) {
            schedule(context, alarmId, deadline)
        }
    }

    private fun schedule(context: Context, alarmId: Int, deadlineAtMillis: Long) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = pendingIntent(context, alarmId)
        val triggerAt = deadlineAtMillis.coerceAtLeast(System.currentTimeMillis())
        try {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        } catch (_: SecurityException) {
            // Keep a best-effort inexact fallback if exact-alarm access was revoked.
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        }
    }

    private fun cancel(context: Context, alarmId: Int) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = pendingIntent(context, alarmId)
        manager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    private fun pendingIntent(context: Context, alarmId: Int): PendingIntent {
        val intent = Intent(context, WakeVerificationReceiver::class.java).apply {
            action = ACTION_WAKE_VERIFICATION
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(
            context,
            alarmId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    const val ACTION_WAKE_VERIFICATION = "com.mustwake.alarm.ACTION_WAKE_VERIFICATION"
    const val EXTRA_ALARM_ID = "com.mustwake.alarm.EXTRA_WAKE_VERIFICATION_ID"
    const val STAGE_WAITING = "waiting"
    const val STAGE_CONFIRM = "confirm"
    const val STAGE_BACKUP = "backup"

    private val VALID_STAGES = setOf(STAGE_WAITING, STAGE_CONFIRM, STAGE_BACKUP)
}
