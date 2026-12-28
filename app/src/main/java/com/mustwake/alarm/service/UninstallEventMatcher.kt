package com.mustwake.alarm.service

/**
 * Matches uninstall confirmation UI across stock Android and OEM installer packages.
 * Only event text is examined; callers must already have verified an active session
 * and filtered event types.
 */
internal object UninstallEventMatcher {
    private val ignoredPackageMarkers = listOf(
        "systemui",
        "notification",
        "launcher",
        "quickstep"
    )

    private val uninstallPhrases = listOf(
        "uninstall",
        "remove app",
        "remove application",
        "uninstall updates",
        "अनइंस्टॉल",
        "ऐप हटाएं",
        "ऐप हटाएँ",
        "ऐप अनइंस्टॉल"
    )

    fun matches(sourcePackage: String?, eventText: String): Boolean {
        val packageName = sourcePackage?.lowercase()?.trim().orEmpty()
        if (packageName.isEmpty()) return false
        if (ignoredPackageMarkers.any(packageName::contains)) return false

        val normalizedText = eventText.lowercase()
        return uninstallPhrases.any(normalizedText::contains)
    }
}
