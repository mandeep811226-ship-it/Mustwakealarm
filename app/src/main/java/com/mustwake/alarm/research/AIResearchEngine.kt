package com.mustwake.alarm.research

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Date
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object ResearchSecrets {
    private const val ALIAS = "mustwake_research_secrets_v2"
    private fun secret(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return gen.generateKey()
    }
    fun put(c: Context, name: String, value: String) {
        val prefs = c.getSharedPreferences("mustwake_research_secrets", Context.MODE_PRIVATE)
        if (value.isBlank()) { prefs.edit().remove(name).apply(); return }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, secret())
        prefs.edit().putString(name, Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)).apply()
    }
    fun get(c: Context, name: String): String {
        val raw = c.getSharedPreferences("mustwake_research_secrets", Context.MODE_PRIVATE).getString(name, null) ?: return ""
        return runCatching {
            val bytes = Base64.decode(raw, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)))
        }.getOrDefault("")
    }
}

object ResearchFiles {
    fun root(c: Context) = File(c.filesDir, "ai-research").apply { mkdirs() }
    fun status(c: Context, value: String) { File(root(c), "status.txt").writeText(value) }
    fun status(c: Context): String = runCatching { File(root(c), "status.txt").readText() }.getOrDefault("Idle")
    fun save(c: Context, markdown: String): File = saveNamed(c, "audit_" + System.currentTimeMillis(), markdown)
    fun saveNamed(c: Context, name: String, content: String): File {
        val safe = name.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
        val dir = root(c)
        val target = File(dir, safe + ".md")
        val temp = File(dir, safe + ".md.tmp")
        temp.writeText(content, Charsets.UTF_8)
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) { temp.copyTo(target, overwrite = true); temp.delete() }
        return target
    }
    fun saveTextNamed(c: Context, name: String, content: String): File {
        val safe = name.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
        val target = File(root(c), safe + ".jsonl")
        val temp = File(root(c), safe + ".jsonl.tmp")
        temp.writeText(content, Charsets.UTF_8)
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) { temp.copyTo(target, overwrite = true); temp.delete() }
        return target
    }
    fun reports(c: Context): List<File> = root(c).listFiles()?.filter { it.extension == "md" }?.sortedByDescending { it.lastModified() } ?: emptyList()
}

private object ResearchHttp {
    fun jobLogs(url: String, token: String): String {
        val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        try {
            connection.connectTimeout = 20000
            connection.readTimeout = 45000
            connection.setRequestProperty("Authorization", "Bearer " + token)
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            val code = connection.responseCode
            if (code !in 200..299) error("GitHub log download HTTP " + code)
            val zip = java.util.zip.ZipInputStream(connection.inputStream)
            val output = StringBuilder()
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    val bytes = zip.readBytes()
                    output.append("\\n--- ").append(entry.name).append(" ---\\n")
                    output.append(String(bytes).take(10000)).append("\\n")
                }
                zip.closeEntry()
                if (output.length > 18000) break
            }
            zip.close()
            return output.toString()
        } finally { connection.disconnect() }
    }
    fun call(url: String, key: String = "", method: String = "GET", body: String? = null, header: String = "Authorization", github: Boolean = false): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method; c.connectTimeout = 25000; c.readTimeout = 100000
            c.setRequestProperty("Accept", "application/json")
            if (github) c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            if (key.isNotBlank()) c.setRequestProperty(header, if (header == "Authorization") "Bearer " + key else key)
            if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray()) } }
            val code = c.responseCode
            val response = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error("HTTP " + code + ": " + response.take(700))
            return response
        } finally { c.disconnect() }
    }
    fun openRouterModels(key: String): List<String> {
        val a = JSONObject(call("https://openrouter.ai/api/v1/models", key)).optJSONArray("data") ?: JSONArray()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("id")?.takeIf { id -> id.isNotBlank() } }.sorted()
    }
    fun geminiModels(key: String): List<String> {
        val a = JSONObject(call("https://generativelanguage.googleapis.com/v1beta/models", key, header = "x-goog-api-key")).optJSONArray("models") ?: JSONArray()
        return (0 until a.length()).mapNotNull { i ->
            val m = a.optJSONObject(i) ?: return@mapNotNull null
            val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
            if ((0 until methods.length()).any { methods.optString(it) == "generateContent" }) m.optString("name").removePrefix("models/") else null
        }.sorted()
    }
    fun openRouter(key: String, model: String, prompt: String): String {
        val req = JSONObject().put("model", model).put("max_tokens", 1400).put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt.take(42000))))
        val out = JSONObject(call("https://openrouter.ai/api/v1/chat/completions", key, "POST", req.toString()))
        return out.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")?.takeIf { it.isNotBlank() }
            ?: error("OpenRouter returned no output text.")
    }
    fun gemini(key: String, model: String, prompt: String): String {
        val req = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt.take(42000)))))).put("generationConfig", JSONObject().put("maxOutputTokens", 1400).put("temperature", 0.2))
        val out = JSONObject(call("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent", key, "POST", req.toString(), "x-goog-api-key"))
        val parts = out.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
        return (0 until parts.length()).mapNotNull { parts.optJSONObject(it)?.optString("text") }.joinToString("\n").ifBlank { error("Gemini returned no generation text.") }
    }
}

private object GitHubEvidence {
    fun collect(owner: String, repo: String, token: String, progress: (String) -> Unit): String {
        val base = "https://api.github.com/repos/" + owner + "/" + repo
        val info = JSONObject(ResearchHttp.call(base, token, github = true))
        val branch = info.optString("default_branch").ifBlank { "main" }
        progress("Collecting repository tree…")
        val branchJson = JSONObject(ResearchHttp.call(base + "/branches/" + branch, token, github = true))
        val treeSha = branchJson.getJSONObject("commit").getJSONObject("commit").getJSONObject("tree").getString("sha")
        val tree = JSONObject(ResearchHttp.call(base + "/git/trees/" + treeSha + "?recursive=1", token, github = true)).optJSONArray("tree") ?: JSONArray()
        val commits = ResearchHttp.call(base + "/commits?per_page=20", token, github = true)
        val runs = ResearchHttp.call(base + "/actions/runs?per_page=10", token, github = true)
        val out = StringBuilder("REPOSITORY: " + owner + "/" + repo + "\nBRANCH: " + branch + "\nTREE ITEMS: " + tree.length() + "\n\nRECENT COMMITS:\n" + commits.take(14000) + "\n\nRECENT ACTION RUNS:\n" + runs.take(14000))
        val runItems = JSONObject(runs).optJSONArray("workflow_runs") ?: JSONArray()
        for (runIndex in 0 until minOf(3, runItems.length())) {
            val run = runItems.optJSONObject(runIndex) ?: continue
            val runId = run.optLong("id")
            out.append("\\n\\nWORKFLOW RUN ").append(runId).append(" conclusion=").append(run.optString("conclusion")).append("\\n")
            runCatching {
                val jobsJson = JSONObject(ResearchHttp.call(base + "/actions/runs/" + runId + "/jobs?per_page=15", token, github = true))
                val jobs = jobsJson.optJSONArray("jobs") ?: JSONArray()
                for (jobIndex in 0 until jobs.length()) {
                    val job = jobs.optJSONObject(jobIndex) ?: continue
                    out.append("JOB ").append(job.optString("name")).append(" conclusion=").append(job.optString("conclusion")).append("\\n")
                    runCatching {
                        out.append("STEP SUMMARY ONLY; detailed logs skipped to keep research fast.\\n")
                    }.onFailure { out.append("LOG UNAVAILABLE: ").append(it.message).append("\\n") }
                    if (out.length > 65000) break
                }
            }.onFailure { out.append("JOBS UNAVAILABLE: ").append(it.message).append("\\n") }
            if (out.length > 65000) break
        }
        val paths = mutableListOf<String>()
        for (i in 0 until tree.length()) {
            val item = tree.optJSONObject(i) ?: continue
            val path = item.optString("path")
            if (item.optString("type") == "blob" && (path.endsWith(".kt") || path.endsWith(".kts") || path.endsWith(".xml") || path.endsWith(".md") || path.endsWith(".yml") || path.endsWith(".yaml")) && !path.contains("/build/")) paths.add(path)
        }
        val ordered = paths.sortedBy { path ->
            when {
                path.contains("Whisper") || path.contains("recognition") || path.contains("Recognition") || path.contains("Microphone") || path.contains("spiritual") -> 0
                path.contains("test") -> 1
                path.contains("AndroidManifest") || path.contains("build.gradle") -> 2
                path.contains("AlarmScheduler") || path.contains("AlarmReceiver") || path.contains("RingingService") -> 3
                else -> 4
            }
        }.take(24)
        ordered.forEachIndexed { index, path ->
            progress("Reading source " + (index + 1) + "/" + ordered.size + ": " + path)
            runCatching {
                val file = JSONObject(ResearchHttp.call(base + "/contents/" + path + "?ref=" + branch, token, github = true))
                val bytes = Base64.decode(file.getString("content").replace("\n", ""), Base64.DEFAULT)
                out.append("\n--- FILE: ").append(path).append(" ---\n").append(String(bytes).take(3500)).append("\n")
            }.onFailure { out.append("\n--- FILE FAILED: ").append(path).append(" : ").append(it.message).append(" ---\n") }
        }
        return out.toString().take(170000)
    }
}

class AIResearchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel("ai_research", "AI Research", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(applicationContext, "ai_research")
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("MustWake AI Research")
            .setContentText("Auditing repository in background").setOngoing(true).build()
        return ForegroundInfo(7301, notification)
    }
    override suspend fun doWork(): Result = try {
        setForeground(getForegroundInfo())
        val c = applicationContext
        val owner = inputData.getString("owner") ?: return Result.failure()
        val repo = inputData.getString("repo") ?: return Result.failure()
        val request = inputData.getString("prompt") ?: "Audit this repository."
        val gptKey = ResearchSecrets.get(c, "openrouter")
        val gemKey = ResearchSecrets.get(c, "gemini")
        val ghKey = ResearchSecrets.get(c, "github")
        val gptModel = inputData.getString("openrouter_model") ?: "nvidia/nemotron-3.5-lightning:free"
        val gemModel = inputData.getString("gemini_model") ?: "gemini-3.5-flash-lite"
        ResearchFiles.status(c, "Collecting GitHub repository evidence…")
        
        val evidence = withContext(Dispatchers.IO) { GitHubEvidence.collect(owner, repo, ghKey) { ResearchFiles.status(c, it) } }
        val seed = runCatching { c.assets.open("initial_mustwake_research.md").bufferedReader().use { it.readText() } }.getOrDefault("No initial research seed supplied.")
        val contextPrompt = "Audit actual repository " + owner + "/" + repo + ". Use only supplied evidence for implementation claims. Cite exact paths, commit SHAs and workflow run IDs. Separate verified facts, assumptions and unknowns. Do not recommend risky alarm changes without validating Android API contracts.\n\nUSER REQUEST:\n" + request + "\n\nUSER INITIAL RESEARCH (hypotheses to verify, not facts):\n" + seed + "\n\nREPOSITORY EVIDENCE:\n" + evidence
        val voiceSessionStart = inputData.getLong("voice_session_start", 0L)
        val voiceDiagnostics = if (voiceSessionStart > 0L) withContext(Dispatchers.IO) {
            kotlinx.coroutines.delay(700)
            MustWakeDiagnostics.exportJsonLinesSince(c, voiceSessionStart).take(18000)
        } else ""
        if (voiceSessionStart > 0L && voiceDiagnostics.isBlank()) error("No diagnostic events were captured in this voice audit session.")
        val sessionId = if (voiceSessionStart > 0L) "voice_session_" + voiceSessionStart else "research_" + System.currentTimeMillis()
        if (voiceSessionStart > 0L) {
            val appReport = "# Normal App Report\\n\\nSession: " + sessionId + "\\nStarted: " + Date(voiceSessionStart) + "\\nDiagnostic events: " + voiceDiagnostics.lineSequence().count { it.isNotBlank() } + "\\nPrivacy: no raw audio or transcript text included.\\n\\n## Captured diagnostic events\\n\\n\`\`\`jsonl\\n" + voiceDiagnostics + "\\n\`\`\`\\n"
            ResearchFiles.saveNamed(c, sessionId + "_normal_app_report", appReport)
            ResearchFiles.saveTextNamed(c, sessionId + "_diagnostics", voiceDiagnostics)
            ResearchFiles.status(c, "Session data saved locally. AI analysis running…")
        }
        val focusedPrompt = if (voiceSessionStart > 0L) "VOICE RECOGNITION ONLY. Analyse session diagnostics first; correlate them with the relevant source evidence. Do not audit unrelated features. No raw audio or transcript content is included.\\n\\nSESSION DIAGNOSTICS:\\n" + voiceDiagnostics + "\\n\\nRELEVANT SOURCE EVIDENCE:\\n" + evidence.take(18000) else contextPrompt
        val reviews = mutableListOf<Pair<String, String>>()
        if (gptKey.isNotBlank()) {
            ResearchFiles.status(c, "OpenRouter voice recognition review…")
            val answer = withContext(Dispatchers.IO) { ResearchHttp.openRouter(gptKey, gptModel, focusedPrompt + "\n\nAnalyse ONLY speech/audio recognition. Correlate session events with source code. Return at most 8 findings with severity, exact evidence IDs/paths, root-cause confidence and minimal reproducible tests. Ignore unrelated areas.") }
            reviews.add("OpenRouter" to answer)
            if (voiceSessionStart > 0L) ResearchFiles.saveNamed(c, sessionId + "_openrouter_report", "# OpenRouter Report\\n\\n" + answer)
        }
        if (gemKey.isNotBlank()) {
            ResearchFiles.status(c, "Gemini voice recognition review…")
            val answer = withContext(Dispatchers.IO) { ResearchHttp.gemini(gemKey, gemModel, focusedPrompt + "\n\nAnalyse ONLY speech/audio recognition. Correlate session events with source code. Return at most 8 findings with severity, exact evidence IDs/paths, root-cause confidence and minimal reproducible tests. Ignore unrelated areas.") }
            reviews.add("Google Gemini" to answer)
            if (voiceSessionStart > 0L) ResearchFiles.saveNamed(c, sessionId + "_gemini_report", "# Gemini Report\\n\\n" + answer)
        }
        if (reviews.isEmpty()) error("Configure at least one AI provider.")
        var cross = ""
        if (reviews.size == 2) {
            ResearchFiles.status(c, "Cross-checking independent findings…")
            val compare = "Cross-check ONLY speech recognition findings. Remove unsupported claims, correlate evidence and list disagreements. Return at most 5 concise conclusions.\nOpenRouter:\n" + reviews[0].second + "\nGEMINI:\n" + reviews[1].second + "\nSESSION DIAGNOSTICS:\n" + voiceDiagnostics.take(18000)
            cross = withContext(Dispatchers.IO) { ResearchHttp.openRouter(gptKey, gptModel, compare) }
        }
        val report = buildString {
            append("# MustWake Voice Recognition Audit\n\n")
            append("- Repository: ").append(owner).append("/").append(repo).append("\n- Date: ").append(Date()).append("\n")
            append("- Evidence: bounded source sample, recent CI evidence and selected voice-session diagnostics.\n\n")
            reviews.forEach { append("## Independent review: ").append(it.first).append("\n\n").append(it.second).append("\n\n") }
            if (cross.isNotBlank()) append("## Cross-check and disagreements\n\n").append(cross).append("\n\n")
            append("## Collection limitations\n\nNot every file, historical workflow log, or artifact was downloaded. Verify cited references in GitHub before changing production alarm behavior.\n")
        }
        if (voiceSessionStart > 0L) {
            ResearchFiles.saveNamed(c, sessionId + "_combined_report", report)
            c.getSharedPreferences("mustwake_voice_audit", Context.MODE_PRIVATE).edit()
                .remove("started_at").remove("finish_requested").remove("active_session_id").apply()
            ResearchFiles.status(c, "Completed. Normal App, Gemini and OpenRouter reports saved locally.")
        } else {
            ResearchFiles.save(c, report)
            ResearchFiles.status(c, "Completed. Report saved locally.")
        }
        Result.success()
    } catch (e: Exception) {
        ResearchFiles.status(applicationContext, "Analysis failed; local session data retained for recovery: " + (e.message ?: e.javaClass.simpleName))
        if (runAttemptCount < 4) Result.retry() else Result.failure()
    }
}
