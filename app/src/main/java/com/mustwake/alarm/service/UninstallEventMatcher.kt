package com.mustwake.alarm.service

/**
 * Narrow uninstall-dialog detector for the optional active-session friction layer.
 *
 * Accessibility events are global while the service is enabled, so matching the
 * word "uninstall" in arbitrary app content is too broad. Require both uninstall
 * language and a source package plausibly responsible for package management or
 * a launcher uninstall surface. OEM package names are intentionally matched by
 * stable package-name fragments rather than a brittle exact allowlist.
 */
internal object UninstallEventMatcher {
    private val ignoredPackageMarkers = listOf(
        "systemui",
        "settings",
        "mustwake"
    )

    private val uninstallSurfaceMarkers = listOf(
        "packageinstaller",
        "permissioncontroller",
        "installer",
        "appmanager",
        "packageinstaller",
        "launcher",
        "home",
        "securitycenter",
        "securitycenter",
        "applicationmanager",
        "appmanagement"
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
        if (uninstallSurfaceMarkers.none(packageName::contains)) return false

        val normalizedText = eventText.lowercase()
        return uninstallPhrases.any(normalizedText::contains)
    }
}
