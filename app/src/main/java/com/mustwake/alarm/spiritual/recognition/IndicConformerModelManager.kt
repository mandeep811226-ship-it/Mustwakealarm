package com.mustwake.alarm.spiritual.recognition

import android.content.Context
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Installs the Punjabi AI4Bharat IndicConformer INT8 model in private app storage. */
class IndicConformerModelManager(context: Context) {
    private val app = context.applicationContext
    private val dir = File(app.filesDir, "indicconformer-pa")
    private val model = File(dir, MODEL_NAME)
    private val tokens = File(dir, TOKENS_NAME)

    suspend fun isReady(): Boolean = withContext(Dispatchers.IO) {
        isInstalledModelUsable()
    }

    private fun isModelFileUsable(): Boolean =
        model.isFile && model.length() in MIN_MODEL_BYTES..MAX_MODEL_BYTES

    private fun areTokensUsable(): Boolean =
        tokens.isFile && tokens.length() in 1_000L..500_000L &&
            runCatching {
                tokens.readText(Charsets.UTF_8).lineSequence().count { it.isNotBlank() } > 100
            }.getOrDefault(false)

    private fun isInstalledModelUsable(): Boolean =
        isModelFileUsable() && areTokensUsable()

    suspend fun download(onProgress: (Long, Long?) -> Unit = { _, _ -> }) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (isInstalledModelUsable()) return@withLock
            dir.mkdirs()
            diagnostic("indicconformer_download_started", "language=pa;runtime=sherpa-onnx")
            if (!isModelFileUsable()) {
                downloadOne(MODEL_URL, File(dir, "$MODEL_NAME.part"), model, MIN_MODEL_BYTES, MAX_MODEL_BYTES, onProgress)
            }
            if (!areTokensUsable()) {
                downloadOne(TOKENS_URL, File(dir, "$TOKENS_NAME.part"), tokens, 1_000L, 500_000L) { _, _ -> }
            }
            val tokenText = tokens.readText(Charsets.UTF_8)
            check(tokenText.lineSequence().count { it.isNotBlank() } > 100) { "Punjabi model token table is invalid." }
            diagnostic("indicconformer_model_ready", "model_bytes=${model.length()};tokens_bytes=${tokens.length()}")
        }
    }

    fun modelPath(): String = model.absolutePath
    fun tokensPath(): String = tokens.absolutePath

    private suspend fun downloadOne(
        url: String, partial: File, target: File, minimum: Long, maximum: Long,
        progress: (Long, Long?) -> Unit
    ) {
        partial.delete()
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MustWake-Android")
        }
        try {
            connection.connect()
            check(connection.responseCode in 200..299) { "Model download failed (HTTP ${connection.responseCode})." }
            val total = connection.contentLengthLong.takeIf { it > 0L }
            var count = 0L
            val digest = MessageDigest.getInstance("SHA-256")
            connection.inputStream.use { input ->
                partial.outputStream().buffered().use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (n == 0) continue
                        count += n
                        check(count <= maximum) { "Downloaded model file exceeds its allowed size." }
                        output.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        progress(count, total)
                    }
                }
            }
            check(count in minimum..maximum) { "Downloaded model file has an invalid size: $count bytes." }
            check(total == null || total == count) { "Model download was incomplete." }
            // Record a digest for diagnostics. The upstream URL currently tracks the repository main branch; this is not a pinned checksum.
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            target.delete()
            check(partial.renameTo(target)) { "Could not finalize model file." }
            diagnostic("indicconformer_file_downloaded", "file=${target.name};bytes=$count;sha256=$sha")
        } catch (t: Throwable) {
            partial.delete()
            throw t
        } finally {
            connection.disconnect()
        }
    }

    private fun diagnostic(event: String, details: String) {
        MustWakeDiagnostics.record(app, category = "SPIRITUAL_RECOGNITION", event = event, details = details)
    }

    companion object {
        private val mutex = Mutex()
        const val MODEL_NAME = "indicconformer-pa.int8.onnx"
        const val TOKENS_NAME = "indicconformer-tokens.txt"
        // Punjabi graph: INT8 sherpa-onnx NeMo-CTC export. URLs currently track upstream main.
        const val MODEL_URL = "https://huggingface.co/Gowtham-Docglasses-AI/indic-conformer-600m-sherpa-onnx-int8/resolve/main/indicconformer-pa.int8.onnx"
        const val TOKENS_URL = "https://huggingface.co/Gowtham-Docglasses-AI/indic-conformer-600m-sherpa-onnx-int8/resolve/main/indicconformer-tokens.txt"
        private const val MIN_MODEL_BYTES = 50L * 1024L * 1024L
        private const val MAX_MODEL_BYTES = 800L * 1024L * 1024L
    }
}
