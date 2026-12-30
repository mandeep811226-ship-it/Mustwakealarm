package com.mustwake.alarm.spiritual.recognition

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Downloads the pinned multilingual Whisper.cpp model into private app storage.
 *
 * The download is never considered ready until the full SHA-256 matches.
 * Partial files are kept separate from the final model and are deleted on
 * failure/cancellation, so inference can never open a truncated model.
 */
class WhisperModelManager(context: Context) {
    private val appContext = context.applicationContext
    private val modelDirectory = File(appContext.filesDir, "whisper")

    private fun diagnostic(level: String = "INFO", event: String, details: String = "") {
        com.mustwake.alarm.diagnostics.MustWakeDiagnostics.record(
            context = appContext,
            level = level,
            category = "SPIRITUAL_RECOGNITION",
            event = event,
            details = details
        )
    }
    private val modelFile = File(modelDirectory, MODEL_FILE_NAME)
    private val partialFile = File(modelDirectory, "$MODEL_FILE_NAME.part")
    private val legacyQuantizedModelFile = File(modelDirectory, LEGACY_QUANTIZED_MODEL_FILE_NAME)

    suspend fun isModelReady(): Boolean = withContext(Dispatchers.IO) {
        isModelReadyBlocking()
    }

    suspend fun modelPathOrNull(): String? = withContext(Dispatchers.IO) {
        modelFile.takeIf { isModelReadyBlocking() }?.absolutePath
    }

    suspend fun download(
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        downloadMutex.withLock {
        if (isModelReadyBlocking()) {
            diagnostic("INFO", "whisper_model_download_skipped", "reason=verified_model_already_present;size_bytes=${modelFile.length()}")
            legacyQuantizedModelFile.delete()
            return@withLock modelFile
        }
        diagnostic("INFO", "whisper_model_download_started", "model=$MODEL_FILE_NAME;expected_sha256=$MODEL_SHA256")
        modelDirectory.mkdirs()
        partialFile.delete()

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "MustWake-Android")
            }
            connection.connect()
            check(connection.responseCode in 200..299) {
                diagnostic("ERROR", "whisper_model_download_http_error", "status_code=${connection.responseCode}")
                "Whisper model download failed: HTTP ${connection.responseCode}"
            }
            val expectedLength = connection.contentLengthLong.takeIf { it > 0L }
            var downloaded = 0L
            val digest = MessageDigest.getInstance("SHA-256")
            connection.inputStream.use { input ->
                partialFile.outputStream().buffered().use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        downloaded += count
                        check(downloaded <= MAX_MODEL_BYTES) { "Whisper model exceeds the allowed size." }
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        onProgress(downloaded, expectedLength)
                    }
                }
            }
            check(downloaded > 0L) { "Whisper model download was empty." }
            check(expectedLength == null || downloaded == expectedLength) {
                "Whisper model download was incomplete."
            }
            val actualSha = digest.digest().toHex()
            if (!actualSha.equals(MODEL_SHA256, ignoreCase = true)) {
                diagnostic("ERROR", "whisper_model_checksum_mismatch", "downloaded_bytes=$downloaded;expected_sha256=$MODEL_SHA256;actual_sha256=$actualSha")
                error("Whisper model checksum verification failed.")
            }
            diagnostic("INFO", "whisper_model_checksum_verified", "downloaded_bytes=$downloaded;sha256=$actualSha")
            if (modelFile.exists()) modelFile.delete()
            check(partialFile.renameTo(modelFile)) { "Could not finalize Whisper model file." }
            diagnostic("INFO", "whisper_model_download_completed", "model=$MODEL_FILE_NAME;size_bytes=${modelFile.length()};sha256_verified=true")
            // Remove the previous Q8 model only after the full-precision model is verified.
            legacyQuantizedModelFile.delete()
            modelFile
        } catch (error: Throwable) {
            partialFile.delete()
            diagnostic("ERROR", "whisper_model_download_failed", "type=${error.javaClass.simpleName};message=${error.message?.take(240) ?: "none"}")
            throw error
        } finally {
            connection?.disconnect()
        }
        }
    }

    private fun isModelReadyBlocking(): Boolean = modelFile.isFile && verifySha256(modelFile)

    private fun verifySha256(file: File): Boolean = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        digest.digest().toHex().equals(MODEL_SHA256, ignoreCase = true)
    }.getOrDefault(false)

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    companion object {
        private val downloadMutex = Mutex()
        const val MODEL_FILE_NAME = "ggml-tiny.bin"
        const val MODEL_SHA256 = "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21"
        const val MODEL_URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/0b364b566045a405be7225ee1e415a073e04da77/ggml-tiny.bin"
        private const val LEGACY_QUANTIZED_MODEL_FILE_NAME = "ggml-tiny-q8_0.bin"
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val BUFFER_SIZE = 64 * 1024
        private const val MAX_MODEL_BYTES = 96L * 1024L * 1024L
    }
}
