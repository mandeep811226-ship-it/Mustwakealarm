package com.mustwake.alarm.ui.screens

import android.content.Intent
import android.net.Uri
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.work.*
import com.mustwake.alarm.research.ResearchSecrets
import com.mustwake.alarm.research.ResearchFiles
import com.mustwake.alarm.research.AIResearchWorker
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.io.File
import java.util.Date
import java.util.concurrent.TimeUnit

private object ResearchApi {
    private fun get(url: String, key: String, header: String = "Authorization", body: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = if (body == null) "GET" else "POST"
            c.connectTimeout = 20000; c.readTimeout = 45000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty(header, if (header == "Authorization") "Bearer " + key else key)
            if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray()) } }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error("HTTP " + code + ": " + text.take(500))
            return text
        } finally { c.disconnect() }
    }
    fun openAiModels(key: String): List<String> {
        val a = JSONObject(get("https://openrouter.ai/api/v1/models", key)).optJSONArray("data") ?: JSONArray()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("id")?.takeIf { id -> id.isNotBlank() } }.sorted()
    }
    fun geminiModels(key: String): List<String> {
        val a = JSONObject(get("https://generativelanguage.googleapis.com/v1beta/models", key, "x-goog-api-key")).optJSONArray("models") ?: JSONArray()
        return (0 until a.length()).mapNotNull { i ->
            val m = a.optJSONObject(i) ?: return@mapNotNull null
            val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
            if ((0 until methods.length()).any { methods.optString(it) == "generateContent" }) m.optString("name").removePrefix("models/") else null
        }.sorted()
    }
    fun testOpenAi(key: String, model: String): String {
        val req = JSONObject().put("model", model).put("max_tokens", 64).put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Reply with exactly: OpenRouter connection test successful.")))
        val j = JSONObject(get("https://openrouter.ai/api/v1/chat/completions", key, body = req.toString()))
        return j.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")?.takeIf { it.isNotBlank() }
            ?: error("OpenRouter returned no output text.")
    }
    fun testGemini(key: String, model: String): String {
        val req = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "Reply with exactly: OK"))))).put("generationConfig", JSONObject().put("maxOutputTokens", 32))
        val j = JSONObject(get("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent", key, "x-goog-api-key", req.toString()))
        val a = j.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("text") }.joinToString("\n").ifBlank { error("No output text returned.") }
    }
    fun testGithub(token: String, owner: String, repo: String): String {
        val c = URL("https://api.github.com/repos/" + owner + "/" + repo).openConnection() as HttpURLConnection
        try {
            c.setRequestProperty("Authorization", "Bearer " + token); c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error("GitHub HTTP " + code + ": " + text.take(400))
            val j = JSONObject(text)
            return "Connected: " + j.optString("full_name") + " · " + j.optString("default_branch")
        } finally { c.disconnect() }
    }
}

private fun exportPdf(file: File, output: java.io.OutputStream) {
    val doc = PdfDocument()
    val paint = Paint().apply { textSize = 10f; isAntiAlias = true }
    var pageNo = 1
    var page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
    var y = 44f
    file.readText().lines().forEach { line ->
        line.chunked(90).forEach { part ->
            if (y > 800f) {
                doc.finishPage(page); pageNo++
                page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create()); y = 44f
            }
            page.canvas.drawText(part.replace("**", "").replace("`", ""), 42f, y, paint); y += 14f
        }
    }
    doc.finishPage(page); doc.writeTo(output); doc.close()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AIResearchScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var openAi by remember { mutableStateOf(ResearchSecrets.get(context, "openrouter")) }
    var gemini by remember { mutableStateOf(ResearchSecrets.get(context, "gemini")) }
    var github by remember { mutableStateOf(ResearchSecrets.get(context, "github")) }
    val owner = "mandeep811226-ship-it"
    val repo = "Mustwakealarm"
    val gptModel = "nvidia/nemotron-3.5-lightning:free"
    val gemModel = "gemini-3.5-flash-lite"
    var providerStatus by remember { mutableStateOf(context.getSharedPreferences("mustwake_research_ui", android.content.Context.MODE_PRIVATE).getString("provider_status", "Providers not tested yet") ?: "Providers not tested yet") }
    var prompt by remember { mutableStateOf("VOICE RECOGNITION ONLY. Audit the speech/audio recognition pipeline using attached session diagnostics and relevant source files. Focus on microphone capture lifecycle, PCM framing and segmentation, VAD, Whisper model loading/inference, language tags, exact-phrase validation, false accepts/rejects, silence handling, latency, resource use, cancellation, lifecycle interruptions and privacy. Correlate event timestamps and state transitions. Use exact file paths and event IDs. Ignore unrelated app features. Never request or infer raw audio or transcript content. Return at most 8 prioritized evidence-backed findings and a minimal test plan.") }
    var status by remember { mutableStateOf(ResearchFiles.status(context)) }
    var busy by remember { mutableStateOf(false) }
    var reports by remember { mutableStateOf(ResearchFiles.reports(context)) }
    var md by remember { mutableStateOf("") }
    val sessionPrefs = remember { context.getSharedPreferences("mustwake_voice_audit", android.content.Context.MODE_PRIVATE) }
    var sessionStart by remember { mutableStateOf(sessionPrefs.getLong("started_at", 0L)) }
    var sessionActive by remember { mutableStateOf(sessionStart > 0L) }
    var pdf by remember { mutableStateOf<File?>(null) }
    val mdLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) runCatching { context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(md) } }
    }
    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null && pdf != null) runCatching { context.contentResolver.openOutputStream(uri)?.use { exportPdf(pdf!!, it) } }
    }
    LaunchedEffect(Unit) {
        while (true) { status = ResearchFiles.status(context); reports = ResearchFiles.reports(context); delay(1500) }
    }
    fun launch(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch { try { block() } catch (e: Exception) { status = "Error: " + (e.message ?: "Request failed") } finally { busy = false } }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("AI Research", fontWeight = FontWeight.SemiBold) }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") } }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = tab) {
                listOf("Providers", "GitHub", "Research", "Reports").forEachIndexed { i, title -> Tab(tab == i, { tab = i }, text = { Text(title) }) }
            }
            if (busy || status.contains("Running", true) || status.startsWith("Queued", true)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Provider: " + providerStatus, style = MaterialTheme.typography.bodySmall)
                if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
            }
            when (tab) {
                0 -> LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Text("OPENROUTER", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        OutlinedTextField(openAi, { openAi = it }, Modifier.fillMaxWidth(), label = { Text("OpenRouter API key (sk-or-…)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                        Text("Fixed free model: $gptModel · no model loading or separate test.", style = MaterialTheme.typography.bodySmall)
                        Button(enabled = !busy && openAi.isNotBlank(), onClick = {
                            ResearchSecrets.put(context, "openrouter", openAi)
                            launch {
                                status = "Checking OpenRouter connection…"
                                withContext(Dispatchers.IO) { ResearchApi.testOpenAi(openAi, gptModel) }
                                providerStatus = "OpenRouter connected · $gptModel"
                                context.getSharedPreferences("mustwake_research_ui", android.content.Context.MODE_PRIVATE).edit().putString("provider_status", providerStatus).apply()
                                ResearchFiles.status(context, providerStatus); status = providerStatus
                            }
                        }) { Text("Save & connect") }
                        TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://openrouter.ai/keys"))) }) { Text("Create API key") }
                    }
                    item {
                        HorizontalDivider()
                        Text("GOOGLE GEMINI", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        OutlinedTextField(gemini, { gemini = it }, Modifier.fillMaxWidth(), label = { Text("Gemini API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                        Text("Fixed free model: $gemModel · no model loading or separate test.", style = MaterialTheme.typography.bodySmall)
                        Button(enabled = !busy && gemini.isNotBlank(), onClick = {
                            ResearchSecrets.put(context, "gemini", gemini)
                            launch {
                                status = "Checking Gemini connection…"
                                withContext(Dispatchers.IO) { ResearchApi.testGemini(gemini, gemModel) }
                                providerStatus = "Gemini connected · $gemModel"
                                context.getSharedPreferences("mustwake_research_ui", android.content.Context.MODE_PRIVATE).edit().putString("provider_status", providerStatus).apply()
                                ResearchFiles.status(context, providerStatus); status = providerStatus
                            }
                        }) { Text("Save & connect") }
                        TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/app/apikey"))) }) { Text("Create Gemini key") }
                    }
                    item { Text("Keys are encrypted with Android Keystore. Client-side keys are not fully secret against a determined attacker.", style = MaterialTheme.typography.bodySmall) }
                }
                1 -> LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item { Text("CONNECT MUSTWAKE REPOSITORY", fontWeight = FontWeight.Bold) }
                    item { OutlinedTextField(github, { github = it }, Modifier.fillMaxWidth(), label = { Text("Fine-grained GitHub token (PAT)") }, singleLine = true, visualTransformation = PasswordVisualTransformation()) }
                    item { Text("Repository is pre-connected: github.com/mandeep811226-ship-it/Mustwakealarm", style = MaterialTheme.typography.bodySmall) }
                    item { Text("Token permissions: read-only Metadata, Contents and Actions for this repository. This is separate from ChatGPT's GitHub connection.", style = MaterialTheme.typography.bodySmall) }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy && github.isNotBlank(), onClick = { ResearchSecrets.put(context, "github", github); launch { status = "Running GitHub connection test…"; val result = withContext(Dispatchers.IO) { ResearchApi.testGithub(github, owner, repo) }; status = "✓ GitHub connected successfully · " + result } }) { Text("Save token & test connection") }
                            TextButton(onClick = { github = ""; ResearchSecrets.put(context, "github", "") }) { Text("Remove") }
                        }
                        TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/settings/personal-access-tokens/new"))) }) { Text("Create GitHub token") }
                    }
                }
                2 -> LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item { Text("EVIDENCE-BASED AUDIT", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) }
                    item { OutlinedTextField(prompt, { prompt = it }, Modifier.fillMaxWidth(), label = { Text("Research instructions") }, minLines = 5) }
                    item { Text("Reads a bounded source sample and recent CI evidence. Configured providers review independently; research is kept concise to reduce wait time.", style = MaterialTheme.typography.bodySmall) }
                    item {
                        Text("VOICE RECOGNITION TEST SESSION", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        Text(if (sessionActive) "Recording diagnostic events since " + Date(sessionStart).toString() else "Start a session, then test alarms and Test Lab. Events are saved locally while you navigate.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy && !sessionActive, onClick = {
                                val now = System.currentTimeMillis()
                                sessionPrefs.edit().putLong("started_at", now).apply()
                                sessionStart = now; sessionActive = true
                                MustWakeDiagnostics.record(context, category = "voice_audit", event = "voice_audit_session_started", details = "Speech recognition audit session started")
                                status = "Voice audit recording. Test alarms and Test Lab, then return here."
                            }) { Text("Start voice audit") }
                            Button(enabled = !busy && sessionActive && github.isNotBlank() && (openAi.isNotBlank() || gemini.isNotBlank()), onClick = {
                                val started = sessionStart
                                sessionPrefs.edit().putBoolean("finish_requested", true).putLong("finish_requested_at", System.currentTimeMillis()).apply()
                                sessionActive = false
                                MustWakeDiagnostics.record(context, category = "voice_audit", event = "voice_audit_session_finished", details = "Analysis requested; local session retained until reports are safely written")
                                ResearchSecrets.put(context, "openrouter", openAi); ResearchSecrets.put(context, "gemini", gemini); ResearchSecrets.put(context, "github", github)
                                val input = workDataOf("owner" to owner, "repo" to repo, "prompt" to prompt, "openrouter_model" to gptModel, "gemini_model" to gemModel, "voice_session_start" to started)
                                val request = OneTimeWorkRequestBuilder<AIResearchWorker>().setInputData(input).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
                                WorkManager.getInstance(context).enqueueUniqueWork("mustwake_voice_audit_" + started, ExistingWorkPolicy.KEEP, request)
                                status = "Session retained locally. Analysis queued; you can safely leave the app."
                            }) { Text("Finish & analyse") }
                        }
                    }
                    item { Text("Status: " + status) }
                }
                else -> LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("REPORT HISTORY", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            IconButton(onClick = { reports = ResearchFiles.reports(context) }) { Icon(Icons.Default.Refresh, contentDescription = "Refresh") }
                        }
                        Text(status, style = MaterialTheme.typography.bodySmall)
                    }
                    if (reports.isEmpty()) item { Text("No reports yet. Active or interrupted voice sessions remain saved and can be recovered by reopening Research.") }
                    items(reports, key = { it.name }) { file ->
                        Card {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(file.nameWithoutExtension, fontWeight = FontWeight.SemiBold)
                                Text(Date(file.lastModified()).toString(), style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(onClick = { md = file.readText() }) { Text("Preview") }
                                    TextButton(onClick = { md = file.readText(); mdLauncher.launch(file.name) }) { Icon(Icons.Default.Download, contentDescription = null); Text("MD") }
                                    TextButton(onClick = { pdf = file; pdfLauncher.launch(file.nameWithoutExtension + ".pdf") }) { Text("PDF") }
                                }
                            }
                        }
                    }
                    if (md.isNotBlank()) item { HorizontalDivider(); Text(md) }
                }
            }
        }
    }
}
