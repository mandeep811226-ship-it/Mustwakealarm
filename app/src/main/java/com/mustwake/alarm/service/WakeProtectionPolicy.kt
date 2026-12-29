package com.mustwake.alarm.service

/**
 * Pure policy shared by UI actions that can cancel an alarm configuration.
 * Android's uninstall flow is outside the app's control; this policy only
 * protects alarm edits, disable, and delete actions while a persisted wake session exists.
 */
internal object WakeProtectionPolicy {
    fun shouldBlockAlarmMutation(protectionEnabled: Boolean, verificationActive: Boolean): Boolean =
        protectionEnabled && verificationActive
}
