package com.mustwake.alarm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AlarmOccurrenceEntityTest {
    @Test
    fun duplicateDeliveryUsesSameStableOccurrenceId() {
        val first = AlarmOccurrenceEntity.stableId(12, 1_798_452_000_000L)
        val duplicate = AlarmOccurrenceEntity.stableId(12, 1_798_452_000_000L)
        assertEquals(first, duplicate)
    }

    @Test
    fun separateScheduledOccurrencesUseDifferentIds() {
        val first = AlarmOccurrenceEntity.stableId(12, 1_798_452_000_000L)
        val next = AlarmOccurrenceEntity.stableId(12, 1_798_538_400_000L)
        assertNotEquals(first, next)
    }

    @Test
    fun differentAlarmsAtSameTimeUseDifferentIds() {
        val first = AlarmOccurrenceEntity.stableId(12, 1_798_452_000_000L)
        val second = AlarmOccurrenceEntity.stableId(13, 1_798_452_000_000L)
        assertNotEquals(first, second)
    }
}
