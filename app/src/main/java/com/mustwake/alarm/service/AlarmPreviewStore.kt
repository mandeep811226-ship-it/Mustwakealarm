package com.mustwake.alarm.service

import android.content.Context
import com.mustwake.alarm.data.AlarmEntity
import com.mustwake.alarm.data.Difficulty
import com.mustwake.alarm.data.MissionType

/**
 * Holds one transient alarm-editor preview. Preview data is intentionally kept outside
 * Room so testing a sound/mission can never create or modify a scheduled alarm.
 */
object AlarmPreviewStore {
    const val PREVIEW_ALARM_ID = -2
    private const val PREFS = "mustwake_alarm_preview"

    fun save(context: Context, alarm: AlarmEntity) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("present", true)
            .putInt("hour", alarm.hour)
            .putInt("minute", alarm.minute)
            .putString("label", alarm.label)
            .putString("customAudioUri", alarm.customAudioUri)
            .putString("customAudioName", alarm.customAudioName)
            .putInt("targetVolumePercent", alarm.targetVolumePercent)
            .putInt("gradualFadeInSeconds", alarm.gradualFadeInSeconds)
            .putBoolean("lockVolumeButtons", alarm.lockVolumeButtons)
            .putBoolean("vibrate", alarm.vibrate)
            .putString("missionType", alarm.missionType.name)
            .putString("difficulty", alarm.difficulty.name)
            .putInt("missionCount", alarm.missionCount)
            .putInt("backupCheckMinutes", alarm.backupCheckMinutes)
            .putInt("backupMissionCount", alarm.backupMissionCount)
            .commit()
    }

    fun load(context: Context): AlarmEntity? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("present", false)) return null
        val missionType = runCatching {
            MissionType.valueOf(prefs.getString("missionType", MissionType.MATH.name)!!)
        }.getOrDefault(MissionType.MATH)
        val difficulty = runCatching {
            Difficulty.valueOf(prefs.getString("difficulty", Difficulty.MEDIUM.name)!!)
        }.getOrDefault(Difficulty.MEDIUM)

        return AlarmEntity(
            id = PREVIEW_ALARM_ID,
            hour = prefs.getInt("hour", 7),
            minute = prefs.getInt("minute", 0),
            label = prefs.getString("label", "Preview") ?: "Preview",
            isEnabled = false,
            customAudioUri = prefs.getString("customAudioUri", null),
            customAudioName = prefs.getString("customAudioName", "Default Alarm Sound")
                ?: "Default Alarm Sound",
            targetVolumePercent = prefs.getInt("targetVolumePercent", 100),
            gradualFadeInSeconds = prefs.getInt("gradualFadeInSeconds", 0),
            lockVolumeButtons = prefs.getBoolean("lockVolumeButtons", false),
            vibrate = prefs.getBoolean("vibrate", true),
            missionType = missionType,
            difficulty = difficulty,
            missionCount = prefs.getInt("missionCount", 3),
            backupCheckMinutes = prefs.getInt("backupCheckMinutes", 0),
            backupMissionCount = prefs.getInt("backupMissionCount", 10)
        )
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
