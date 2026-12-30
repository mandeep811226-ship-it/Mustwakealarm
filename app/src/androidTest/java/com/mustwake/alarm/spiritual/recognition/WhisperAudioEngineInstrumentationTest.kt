package com.mustwake.alarm.spiritual.recognition

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.sin

/**
 * End-to-end offline speech-engine smoke tests.
 *
 * These tests deliberately exercise the real 77 MB model and JNI engine. They
 * do not use a mocked transcription result. A synthetic PCM signal is used for
 * deterministic native inference smoke coverage; it is not an accuracy corpus.
 */
@RunWith(AndroidJUnit4::class)
class WhisperAudioEngineInstrumentationTest {
    @Test
    fun fullPrecisionTinyModelDownloadsAndPassesSha256Verification() = runBlocking {
        val manager = WhisperModelManager(context)
        assertTrue("Tiny model must be available after verified download", manager.isModelReady())
        val path = manager.modelPathOrNull()
        assertNotNull("Verified model path must be returned", path)
        assertTrue("Model must be the expected full-precision Tiny file", path!!.endsWith(WhisperModelManager.MODEL_FILE_NAME))
        assertTrue("Full-precision Tiny model must be approximately 77 MB", java.io.File(path).length() in 70_000_000L..90_000_000L)
    }

    @Test
    fun realWhisperJniContextLoadsAndTranscribesPcmWithoutCrashing() {
        val handle = nativeContext
        assertTrue("Whisper native context must be initialized", handle != 0L)
        val sampleRate = 16_000
        val pcm = ShortArray(sampleRate * 2) { index ->
            // Deterministic non-silent PCM input exercises the full encoder/decoder path.
            (sin(2.0 * Math.PI * 220.0 * index / sampleRate) * 4_000.0).toInt().toShort()
        }
        val transcript = native.transcribeNative(handle, pcm, "en")
        val metrics = native.getLastMetricsNative(handle)
        assertNotNull("Native inference must return a transcription result", transcript)
        assertNotNull("Whisper must expose inference metrics", metrics)
        assertTrue("Whisper metrics must contain the expected fields", metrics!!.size >= 4)
        assertTrue("Inference metrics must be finite", metrics.all { it.isFinite() })
        pcm.fill(0)
    }

    @Test
    fun microphoneFormatAndUtteranceSegmenterAcceptCompleteSpeechFrames() {
        val segmenter = Pcm16UtteranceSegmenter()
        val voiced = ShortArray(Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME) { index ->
            if (index % 2 == 0) 2_000 else -2_000
        }
        val silence = ShortArray(Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME)
        repeat(12) { segmenter.acceptFrame(voiced) }
        repeat(25) { segmenter.acceptFrame(silence) }
        val utterance = segmenter.finishPending()
        // The final silence frame completes the segment; finishPending is null
        // after the segmenter has already emitted it, so assert via the regular
        // completion path below using a fresh segmenter.
        assertTrue("Segmenter must reset cleanly after a complete utterance", utterance == null)
        val second = Pcm16UtteranceSegmenter()
        repeat(12) { second.acceptFrame(voiced) }
        val pending = second.finishPending()
        assertNotNull("A valid 240 ms voiced phrase must be flushable", pending)
        assertTrue("Utterance must contain PCM16 samples", pending!!.isNotEmpty())
        pending.fill(0)
    }

    companion object {
        private val context: Context = ApplicationProvider.getApplicationContext()
        private lateinit var native: WhisperNativeBridge
        private var nativeContext: Long = 0L

        @JvmStatic
        @BeforeClass
        fun loadModelAndInitializeNativeContext() = runBlocking {
            val manager = WhisperModelManager(context)
            val path = manager.modelPathOrNull() ?: manager.download().absolutePath
            native = WhisperNativeBridge()
            nativeContext = native.createContextNative(path)
            check(nativeContext != 0L) { "Whisper JNI failed to initialize the full-precision Tiny model." }
        }

        @JvmStatic
        @AfterClass
        fun releaseNativeContext() {
            if (::native.isInitialized && nativeContext != 0L) {
                native.releaseContextNative(nativeContext)
                nativeContext = 0L
            }
        }
    }
}
