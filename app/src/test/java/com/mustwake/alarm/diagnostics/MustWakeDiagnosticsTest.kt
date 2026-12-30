package com.mustwake.alarm.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MustWakeDiagnosticsTest {
    @Test
    fun redactsBearerTokensAndCredentialAssignments() {
        val result = MustWakeDiagnostics.sanitizeDetails(
            "Authorization: Bearer abc.def_token api_key=secret123 password: hunter2"
        )
        assertFalse(result.contains("abc.def_token"))
        assertFalse(result.contains("secret123"))
        assertFalse(result.contains("hunter2"))
        assertTrue(result.contains("[REDACTED]"))
    }

    @Test
    fun redactsContentUrisAndBoundsLength() {
        val result = MustWakeDiagnostics.sanitizeDetails(
            "Selected content://com.android.providers.downloads/document/123 and " + "x".repeat(1400)
        )
        assertFalse(result.contains("content://"))
        assertTrue(result.contains("[CONTENT_URI_REDACTED]"))
        assertTrue(result.length <= 1200)
    }

    @Test
    fun mapsExistingDiagnosticCategoriesToStableSchemaCategories() {
        assertTrue(MustWakeDiagnostics.normalizeCategory("simran_audio_capture") == "voice_recognition")
        assertTrue(MustWakeDiagnostics.normalizeCategory("VOICE_ENROLLMENT") == "voice_recognition")
        assertTrue(MustWakeDiagnostics.normalizeCategory("VOICE_TEST_LAB") == "voice_recognition")
        assertTrue(MustWakeDiagnostics.normalizeCategory("whisper_transcription") == "transcription")
        assertTrue(MustWakeDiagnostics.normalizeCategory("ALARM") == "alarm")
        assertTrue(MustWakeDiagnostics.normalizeCategory("wake_verification") == "verification")
        assertTrue(MustWakeDiagnostics.normalizeCategory("unknown_subsystem") == "lifecycle")
    }
}
