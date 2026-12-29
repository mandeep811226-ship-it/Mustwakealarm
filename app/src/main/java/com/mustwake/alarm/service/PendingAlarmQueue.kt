package com.mustwake.alarm.service

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Durable FIFO for alarm deliveries that overlap the single audio player. */
object PendingAlarmQueue {
    private const val PREFS = "mustwake_pending_alarm_queue"
    private const val KEY = "items"

    data class Item(val alarmId: Int, val scheduledAtMillis: Long, val action: String)

    @Synchronized
    fun enqueue(context: Context, item: Item): Boolean {
        if (item.alarmId <= 0 || item.action !in setOf(
                AlarmRingingService.ACTION_START_ALARM,
                AlarmRingingService.ACTION_START_BACKUP_ALARM,
                AlarmRingingService.ACTION_TRIGGER_BACKUP_IF_DUE
            )) return false
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = read(prefs.getString(KEY, null))
        if (items.any { it.alarmId == item.alarmId && it.scheduledAtMillis == item.scheduledAtMillis && it.action == item.action }) return false
        items.add(item)
        return prefs.edit().putString(KEY, write(items)).commit()
    }

    @Synchronized
    fun removeAlarm(context: Context, alarmId: Int) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val remaining = read(prefs.getString(KEY, null)).filterNot { it.alarmId == alarmId }
        prefs.edit().putString(KEY, write(remaining)).commit()
    }

    @Synchronized
    fun dequeue(context: Context): Item? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val items = read(prefs.getString(KEY, null))
        if (items.isEmpty()) return null
        val next = items.removeAt(0)
        val committed = prefs.edit().putString(KEY, write(items)).commit()
        return next.takeIf { committed }
    }

    private fun read(raw: String?): MutableList<Item> {
        val result = mutableListOf<Item>()
        runCatching {
            val array = JSONArray(raw ?: "[]")
            for (index in 0 until array.length()) {
                val value = array.getJSONObject(index)
                result += Item(
                    value.getInt("alarmId"),
                    value.getLong("scheduledAtMillis"),
                    value.getString("action")
                )
            }
        }
        return result
    }

    private fun write(items: List<Item>): String = JSONArray().apply {
        items.forEach { item ->
            put(JSONObject().put("alarmId", item.alarmId)
                .put("scheduledAtMillis", item.scheduledAtMillis)
                .put("action", item.action))
        }
    }.toString()
}
