package com.mustwake.alarm.service

import com.mustwake.alarm.data.AlarmEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AlarmSchedulerTest {

    private val utc = TimeZone.getTimeZone("UTC")

    private fun instant(day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance(utc).apply {
            set(2026, Calendar.JANUARY, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun oneTimeAlarmBeforeTargetUsesToday() {
        val alarm = AlarmEntity(hour = 7, minute = 30, repeatDays = "")
        assertEquals(
            instant(12, 7, 30),
            AlarmScheduler.calculateNextTriggerTime(alarm, instant(12, 6, 0), utc)
        )
    }

    @Test
    fun oneTimeAlarmAfterTargetMovesToTomorrow() {
        val alarm = AlarmEntity(hour = 7, minute = 30, repeatDays = "")
        assertEquals(
            instant(13, 7, 30),
            AlarmScheduler.calculateNextTriggerTime(alarm, instant(12, 8, 0), utc)
        )
    }

    @Test
    fun repeatingAlarmUsesTodayWhenTargetHasNotPassed() {
        val alarm = AlarmEntity(
            hour = 7,
            minute = 30,
            repeatDays = Calendar.MONDAY.toString()
        )
        assertEquals(
            instant(12, 7, 30),
            AlarmScheduler.calculateNextTriggerTime(alarm, instant(12, 6, 0), utc)
        )
    }

    @Test
    fun repeatingAlarmMovesToNextMatchingWeekdayAfterTarget() {
        val alarm = AlarmEntity(
            hour = 7,
            minute = 30,
            repeatDays = Calendar.MONDAY.toString()
        )
        assertEquals(
            instant(19, 7, 30),
            AlarmScheduler.calculateNextTriggerTime(alarm, instant(12, 8, 0), utc)
        )
    }
    @Test
    fun oneTimeAlarmAtExactTargetMinuteMovesToTomorrow() {
        val alarm = AlarmEntity(hour = 7, minute = 30, repeatDays = "")
        assertEquals(
            instant(13, 7, 30),
            AlarmScheduler.calculateNextTriggerTime(alarm, instant(12, 7, 30), utc)
        )
    }

    @Test
    fun invalidRepeatDaysFallBackToNextOneTimeOccurrence() {
        val alarm = AlarmEntity(hour = 7, minute = 30, repeatDays = "0,8,99")
        assertEquals(
            instant(13, 7, 30),
            AlarmScheduler.calculateNextTriggerTime(alarm, instant(12, 8, 0), utc)
        )
    }

    @Test
    fun repeatedReconciliationAtSameClockTimeProducesSameOccurrence() {
        val alarm = AlarmEntity(
            hour = 7,
            minute = 30,
            repeatDays = Calendar.MONDAY.toString()
        )
        val now = instant(12, 6, 0)
        val first = AlarmScheduler.calculateNextTriggerTime(alarm, now, utc)
        val second = AlarmScheduler.calculateNextTriggerTime(alarm, now, utc)
        assertEquals(first, second)
    }

    @Test
    fun daylightSavingGapNormalizesToFirstValidLocalTime() {
        val newYork = TimeZone.getTimeZone("America/New_York")
        val alarm = AlarmEntity(hour = 2, minute = 30, repeatDays = "")
        val now = Calendar.getInstance(newYork).apply {
            set(2026, Calendar.MARCH, 8, 0, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val next = Calendar.getInstance(newYork).apply {
            timeInMillis = AlarmScheduler.calculateNextTriggerTime(alarm, now, newYork)
        }
        assertEquals(Calendar.MARCH, next.get(Calendar.MONTH))
        assertEquals(8, next.get(Calendar.DAY_OF_MONTH))
        assertEquals(3, next.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, next.get(Calendar.MINUTE))
    }

    @Test
    fun repeatingAlarmAtExactTargetMinuteMovesToNextMatchingWeek() {
        val alarm = AlarmEntity(
            hour = 7,
            minute = 30,
            repeatDays = Calendar.MONDAY.toString()
        )
        assertEquals(
            instant(19, 7, 30),
            AlarmScheduler.calculateNextTriggerTime(alarm, instant(12, 7, 30), utc)
        )
    }

}
