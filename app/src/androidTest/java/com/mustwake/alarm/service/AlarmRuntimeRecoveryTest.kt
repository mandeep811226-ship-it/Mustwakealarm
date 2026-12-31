package com.mustwake.alarm.service

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mustwake.alarm.data.AlarmEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlarmRuntimeRecoveryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun deviceProtectedMirrorStoresOnlyScheduleMetadataAndCanBeRemoved() {
        val id = 987_321
        val deviceContext = context.createDeviceProtectedStorageContext()
        val prefs = deviceContext.getSharedPreferences("mustwake_direct_boot_schedule", Context.MODE_PRIVATE)
        DirectBootScheduleStore.remove(context, id)

        val alarm = AlarmEntity(
            id = id,
            hour = 6,
            minute = 45,
            label = "Private label must not be mirrored",
            repeatDays = "2,3,4",
            customAudioUri = "content://private/audio",
            isEnabled = true
        )
        DirectBootScheduleStore.save(context, alarm, 1_900_000_000_000L)

        assertEquals(true, prefs.getBoolean("alarm_${id}_enabled", false))
        assertEquals(6, prefs.getInt("alarm_${id}_hour", -1))
        assertEquals(45, prefs.getInt("alarm_${id}_minute", -1))
        assertEquals("2,3,4", prefs.getString("alarm_${id}_days", null))
        assertEquals(1_900_000_000_000L, prefs.getLong("alarm_${id}_next", -1L))
        assertFalse(prefs.contains("alarm_${id}_label"))
        assertFalse(prefs.contains("alarm_${id}_customAudioUri"))

        DirectBootScheduleStore.remove(context, id)
        assertFalse(prefs.getStringSet("alarm_ids", emptySet()).orEmpty().contains(id.toString()))
        assertFalse(prefs.contains("alarm_${id}_next"))
        assertFalse(prefs.contains("alarm_${id}_fired_once"))
    }

    @Test
    fun directBootOneTimeFireIsRetainedForUnlockReconciliation() {
        val id = 987_324
        val prefs = context.createDeviceProtectedStorageContext().getSharedPreferences("mustwake_direct_boot_schedule", Context.MODE_PRIVATE)
        DirectBootScheduleStore.remove(context, id)
        DirectBootScheduleStore.save(context, AlarmEntity(id = id, hour = 7, minute = 15, repeatDays = "", isEnabled = true), System.currentTimeMillis() + 60_000L)
        DirectBootScheduleStore.advanceAfterFire(context, id)
        assertFalse(prefs.getStringSet("alarm_ids", emptySet()).orEmpty().contains(id.toString()))
        assertTrue(DirectBootScheduleStore.pendingOneTimeFiredIds(context).contains(id))

        // Acknowledge only after BootReceiver has persisted the Room-side disable.
        DirectBootScheduleStore.clearOneTimeFiredId(context, id)
        assertFalse(DirectBootScheduleStore.pendingOneTimeFiredIds(context).contains(id))
        DirectBootScheduleStore.remove(context, id)
    }

    @Test
    fun overlappingAlarmQueueIsFifoDeduplicatedAndCancellable() {
        val prefs = context.getSharedPreferences("mustwake_pending_alarm_queue", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val first = PendingAlarmQueue.Item(987_322, 1_900_000_000_001L, AlarmRingingService.ACTION_START_ALARM)
        val second = PendingAlarmQueue.Item(987_323, 1_900_000_000_002L, AlarmRingingService.ACTION_START_BACKUP_ALARM)
        val spiritual = PendingAlarmQueue.Item(987_324, 1_900_000_000_003L, AlarmRingingService.ACTION_START_ALARM)
        assertEquals(true, PendingAlarmQueue.enqueue(context, first))
        assertFalse(PendingAlarmQueue.enqueue(context, first))
        assertEquals(true, PendingAlarmQueue.enqueue(context, second))
        assertEquals(true, PendingAlarmQueue.enqueue(context, spiritual))
        PendingAlarmQueue.removeAlarm(context, first.alarmId)

        val next = PendingAlarmQueue.dequeue(context)
        assertNotNull(next)
        assertEquals(second, next)
        assertEquals(spiritual, PendingAlarmQueue.dequeue(context))
        assertNull(PendingAlarmQueue.dequeue(context))
        prefs.edit().clear().commit()
    }
}
