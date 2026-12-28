package com.mustwake.alarm.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UninstallEventMatcherTest {
    @Test
    fun detectsUninstallTextFromUnknownOemInstallerPackage() {
        assertTrue(UninstallEventMatcher.matches("com.vivo.appmanager", "Uninstall MustWake?"))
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
    fun detectsHomeScreenUninstallDialogFromLauncherPackage() {
        assertTrue(
            UninstallEventMatcher.matches(
                "com.bbk.launcher2",
                "Uninstall MustWake? This app and its data will be deleted."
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
    fun ignoresLauncherEventsWithoutUninstallText() {
        assertFalse(
            UninstallEventMatcher.matches(
                "com.bbk.launcher2",
                "Home screen settings"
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
