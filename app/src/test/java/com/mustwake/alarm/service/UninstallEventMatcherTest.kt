package com.mustwake.alarm.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UninstallEventMatcherTest {
    @Test
    fun detectsUninstallTextFromUnknownOemInstallerPackage() {
        assertTrue(
            UninstallEventMatcher.matches(
                "com.vivo.appmanager",
                "Uninstall MustWake?"
            )
        )
    }

    @Test
    fun detectsStandardAndroidInstallerText() {
        assertTrue(
            UninstallEventMatcher.matches(
                "com.google.android.packageinstaller",
                "Do you want to uninstall this app?"
            )
        )
    }

    @Test
    fun ignoresNotificationShadeAndSystemUiEvenIfTextContainsUninstall() {
        assertFalse(
            UninstallEventMatcher.matches(
                "com.android.systemui",
                "Uninstall MustWake"
            )
        )
    }

    @Test
    fun ignoresLauncherEvenIfTextContainsUninstall() {
        assertFalse(
            UninstallEventMatcher.matches(
                "com.vivo.launcher",
                "Uninstall MustWake"
            )
        )
    }

    @Test
    fun ignoresUnrelatedText() {
        assertFalse(
            UninstallEventMatcher.matches(
                "com.vivo.appmanager",
                "Battery usage details"
            )
        )
    }

    @Test
    fun ignoresMissingPackageName() {
        assertFalse(UninstallEventMatcher.matches(null, "Uninstall MustWake"))
    }
}
