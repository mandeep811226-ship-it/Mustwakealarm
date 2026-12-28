package com.mustwake.alarm.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeProtectionPolicyTest {
    @Test
    fun activeSessionBlocksAlarmMutationWhenProtectionIsEnabled() {
        assertTrue(WakeProtectionPolicy.shouldBlockAlarmMutation(true, true))
    }

    @Test
    fun inactiveSessionDoesNotBlockAlarmMutation() {
        assertFalse(WakeProtectionPolicy.shouldBlockAlarmMutation(true, false))
    }

    @Test
    fun userCanDisableProtectionOutsideTheActiveSessionFlow() {
        assertFalse(WakeProtectionPolicy.shouldBlockAlarmMutation(false, true))
    }

    @Test
    fun disabledProtectionDoesNotBlockMutationWithoutSession() {
        assertFalse(WakeProtectionPolicy.shouldBlockAlarmMutation(false, false))
    }
}
