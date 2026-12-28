package com.mustwake.alarm.service

import android.content.Context

/**
 * Persists the post-wake verification phase and its wall-clock deadline.
 * This allows a recreated ringing Activity to resume the check instead of
 * restarting the full delay. It is not a substitute for an independent
 * AlarmManager receiver; process-death delivery is still a release blocker.
 */
object WakeVerificationStore {
    private const val PREFS = "mustwake_wake_verification"
    private const val KEY_ALARM_ID = "alarm_id"
    private const val KEY_STAGE = "stage"
    private const val KEY_DEADLINE = "deadline_at"

    data class Session(val alarmId: Int, val stage: String, val deadlineAtMillis: Long)

    fun save(context: Context, alarmId: Int, stage: String, deadlineAtMillis: Long) {
        if (alarmId < 0) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_ALARM_ID, alarmId)
            .putString(KEY_STAGE, stage)
            .putLong(KEY_DEADLINE, deadlineAtMillis)
            .apply()
    }

    fun load(context: Context, alarmId: Int): Session? {
        if (alarmId < 0) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_ALARM_ID, -1) != alarmId) return null
        val stage = prefs.getString(KEY_STAGE, null) ?: return null
        if (stage !in setOf(STAGE_WAITING, STAGE_CONFIRM, STAGE_BACKUP)) return null
        return Session(alarmId, stage, prefs.getLong(KEY_DEADLINE, 0L))
    }

    fun clear(context: Context, alarmId: Int) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt(KEY_ALARM_ID, -1) == alarmId) prefs.edit().clear().apply()
    }

    const val STAGE_WAITING = "waiting"
    const val STAGE_CONFIRM = "confirm"
    const val STAGE_BACKUP = "backup"
}
