package com.mustwake.alarm.spiritual.recognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCalibrationNoiseEstimateTest {
    @Test
    fun earlySpeechBurstDoesNotBecomeTheRoomNoiseFloor() {
        val levels = MutableList(25) { 0.001 }
        for (index in 0 until 16) levels[index] = 0.035

        val estimate = estimateVoiceCalibrationNoise(levels)

        assertTrue("Lower percentile should ignore a short early speech burst", estimate.floorRms < 0.002)
        assertTrue(estimate.medianRms > estimate.floorRms)
        assertEquals(0.035, estimate.peakRms, 0.000001)
    }

    @Test
    fun moderateSteadyRoomNoiseIsMeasuredWithoutFalseRejectionThreshold() {
        val levels = List(25) { 0.014 }

        val estimate = estimateVoiceCalibrationNoise(levels)

        assertEquals(0.014, estimate.floorRms, 0.000001)
        assertEquals(0.014, estimate.medianRms, 0.000001)
    }

    @Test
    fun ignoresNonFiniteCalibrationWindows() {
        val estimate = estimateVoiceCalibrationNoise(
            listOf(Double.NaN, 0.001, Double.POSITIVE_INFINITY, 0.002, 0.003)
        )

        assertTrue(estimate.floorRms in 0.001..0.003)
        assertEquals(0.002, estimate.medianRms, 0.000001)
    }

    @Test
    fun speechContaminatingCalibrationUsesConservativeFallback() {
        val estimate = VoiceCalibrationNoiseEstimate(
            floorRms = 0.030,
            medianRms = 0.040,
            peakRms = 0.090
        )

        assertEquals(0.004, resolveVoiceCalibrationNoiseFloor(estimate)!!, 0.000001)
    }

    @Test
    fun steadyHighRoomNoiseIsRejectedForEnrollment() {
        val estimate = VoiceCalibrationNoiseEstimate(
            floorRms = 0.030,
            medianRms = 0.031,
            peakRms = 0.040
        )

        assertEquals(null, resolveVoiceCalibrationNoiseFloor(estimate))
    }
}
