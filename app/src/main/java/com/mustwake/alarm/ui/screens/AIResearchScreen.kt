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
        val a = JSONObject(get("https://api.openrouter.com/v1/models", key)).optJSONArray("data") ?: JSONArray()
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
        val req = JSONObject().put("model", model).put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Reply with exactly: OpenRouter connection test successful.")))
        val j = JSONObject(get("https://api.openrouter.com/v1/responses", key, body = req.toString()))
        val out = j.optJSONArray("output") ?: JSONArray()
        return (0 until out.length()).mapNotNull { i ->
            val a = out.optJSONObject(i)?.optJSONArray("content") ?: return@mapNotNull null
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("text") }.joinToString("\n")
        }.joinToString("\n").ifBlank { error("No output text returned.") }
    }
    fun testGemini(key: String, model: String): String {
        val req = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "Reply with exactly: Gemini connection test successful.")))))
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
    var gptModel by remember { mutableStateOf("gpt-6.2-sol") }
    var gemModel by remember { mutableStateOf("gemini-3.8-flash") }
    var gptModels by remember { mutableStateOf(emptyList<String>()) }
    var gemModels by remember { mutableStateOf(emptyList<String>()) }
    var prompt by remember { mutableStateOf("Audit the MustWake repository for alarm reliability, recognition correctness, security, privacy, background execution, CI failures and regressions. Cite exact files and evidence.") }
    var status by remember { mutableStateOf(ResearchFiles.status(context)) }
    var busy by remember { mutableStateOf(false) }
    var reports by remember { mutableStateOf(ResearchFiles.reports(context)) }
    var md by remember { mutableStateOf("") }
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
            if (status.isNotBlank()) {
                Text(status, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
            when (tab) {
                0 -> LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Text("OPENROUTER GPT", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        OutlinedTextField(openAi, { openAi = it }, Modifier.fillMaxWidth(), label = { Text("OpenRouter API key (sk-or-…)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                        OutlinedTextField(gptModel, { gptModel = it }, Modifier.fillMaxWidth(), label = { Text("Model ID") }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy && openAi.isNotBlank(), onClick = { ResearchSecrets.put(context, "openrouter", openAi); launch { status = "Loading OpenRouter models…"; gptModels = withContext(Dispatchers.IO) { ResearchApi.openAiModels(openAi) }; if (gptModel !in gptModels) gptModel = gptModels.firstOrNull { it.contains("gpt") } ?: gptModels.firstOrNull().orEmpty(); status = "Loaded " + gptModels.size + " OpenRouter models." } }) { Text("Load models") }
                            Button(enabled = !busy && openAi.isNotBlank() && gptModel.isNotBlank(), onClick = { ResearchSecrets.put(context, "openrouter", openAi); launch { status = "Testing real GPT generation…"; val out = withContext(Dispatchers.IO) { ResearchApi.testOpenAi(openAi, gptModel) }; status = "GPT test passed: " + out.take(120) } }) { Text("Test generation") }
                        }
                        TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://platform.openrouter.com/api-keys"))) }) { Text("Create API key") }
                    }
                    item {
                        HorizontalDivider()
                        Text("GOOGLE GEMINI", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        OutlinedTextField(gemini, { gemini = it }, Modifier.fillMaxWidth(), label = { Text("Gemini API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                        OutlinedTextField(gemModel, { gemModel = it }, Modifier.fillMaxWidth(), label = { Text("Gemini model (default: gemini-3.8-flash)") }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy && gemini.isNotBlank(), onClick = { ResearchSecrets.put(context, "gemini", gemini); launch { status = "Loading models supporting generateContent…"; gemModels = withContext(Dispatchers.IO) { ResearchApi.geminiModels(gemini) }; if ("gemini-3.8-flash" in gemModels) gemModel = "gemini-3.8-flash" else if (gemModel !in gemModels) gemModel = gemModels.firstOrNull { it.contains("flash", true) } ?: gemModels.firstOrNull().orEmpty(); status = "Gemini model list loaded: " + gemModels.size + " models. Selected " + gemModel } }) { Text("Load models") }
                            Button(enabled = !busy && gemini.isNotBlank() && gemModel.isNotBlank(), onClick = { ResearchSecrets.put(context, "gemini", gemini); launch { status = "Testing real Gemini generation…"; val out = withContext(Dispatchers.IO) { ResearchApi.testGemini(gemini, gemModel) }; status = "Gemini test passed: " + out.take(120) } }) { Text("Test generation") }
                        }
                        Text("Default is gemini-3.8-flash. Model discovery lists only models supporting generateContent; generation test verifies real API access.", style = MaterialTheme.typography.bodySmall)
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
                    item { Text("Reads repository source, recent commits and workflow runs. If both APIs are configured, both models review independently and GPT cross-checks the results.", style = MaterialTheme.typography.bodySmall) }
                    item {
                        Button(enabled = !busy && github.isNotBlank() && (openAi.isNotBlank() || gemini.isNotBlank()), onClick = {
                            ResearchSecrets.put(context, "openrouter", openAi); ResearchSecrets.put(context, "gemini", gemini); ResearchSecrets.put(context, "github", github)
                            val input = workDataOf("owner" to owner, "repo" to repo, "prompt" to prompt, "openrouter_model" to gptModel, "gemini_model" to gemModel)
                            val request = OneTimeWorkRequestBuilder<AIResearchWorker>().setInputData(input).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
                            WorkManager.getInstance(context).enqueueUniqueWork("mustwake_repository_audit", ExistingWorkPolicy.KEEP, request)
                            status = "Queued. Research continues when you leave this screen."
                        }) { Icon(Icons.Default.PlayArrow, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Start background research") }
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
                    if (reports.isEmpty()) item { Text("No completed reports yet. Failed runs are not saved.") }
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
