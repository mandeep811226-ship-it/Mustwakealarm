package com.mustwake.alarm.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Date
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private object AIKeys {
    private const val alias = "mustwake_ai_keys_v1"
    private fun secret(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return gen.generateKey()
    }
    fun put(c: Context, name: String, value: String) {
        val prefs = c.getSharedPreferences("ai_provider_keys", Context.MODE_PRIVATE)
        if (value.isBlank()) { prefs.edit().remove(name).apply(); return }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret())
        val bytes = cipher.iv + cipher.doFinal(value.toByteArray())
        prefs.edit().putString(name, Base64.encodeToString(bytes, Base64.NO_WRAP)).apply()
    }
    fun get(c: Context, name: String): String {
        val raw = c.getSharedPreferences("ai_provider_keys", Context.MODE_PRIVATE).getString(name, null) ?: return ""
        return runCatching {
            val bytes = Base64.decode(raw, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)))
        }.getOrDefault("")
    }
}

private object AIRequests {
    private fun call(url: String, method: String, key: String, body: String? = null, header: String = "Authorization"): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method; c.connectTimeout = 20000; c.readTimeout = 90000
            c.setRequestProperty("Accept", "application/json")
            if (key.isNotBlank()) c.setRequestProperty(header, if (header == "Authorization") "Bearer " + key else key)
            if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray()) } }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error("HTTP " + code + ": " + text.take(500))
            return text
        } finally { c.disconnect() }
    }
    fun geminiModels(key: String): List<String> {
        val a = JSONObject(call("https://generativelanguage.googleapis.com/v1beta/models", "GET", key, header = "x-goog-api-key")).optJSONArray("models") ?: JSONArray()
        return (0 until a.length()).mapNotNull { i ->
            val m = a.optJSONObject(i) ?: return@mapNotNull null
            val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
            if ((0 until methods.length()).any { methods.optString(it) == "generateContent" }) m.optString("name").removePrefix("models/") else null
        }.sorted()
    }
    fun zenModels(key: String): List<String> {
        val j = JSONObject(call("https://opencode.ai/zen/v1/models", "GET", key))
        val a = j.optJSONArray("data") ?: j.optJSONArray("models") ?: JSONArray()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("id")?.takeIf(String::isNotBlank) }.sorted()
    }
    fun gemini(key: String, model: String, prompt: String): String {
        val payload = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
        val j = JSONObject(call("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent", "POST", key, payload.toString(), "x-goog-api-key"))
        val parts = j.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
        return (0 until parts.length()).mapNotNull { parts.optJSONObject(it)?.optString("text") }.joinToString("\n").ifBlank { "No text returned." }
    }
    fun zen(key: String, model: String, prompt: String): String {
        val payload = JSONObject().put("model", model).put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        val j = JSONObject(call("https://opencode.ai/zen/v1/chat/completions", "POST", key, payload.toString()))
        return j.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content") ?: "No text returned."
    }
}

private data class SavedReport(val name: String, val provider: String, val model: String, val date: Long, val text: String)
private object AIReports {
    private fun dir(c: Context) = java.io.File(c.filesDir, "ai-research-reports").apply { mkdirs() }
    fun save(c: Context, provider: String, model: String, text: String) {
        val file = java.io.File(dir(c), "research_" + System.currentTimeMillis() + ".md")
        file.writeText("# MustWake AI Research\n\nProvider: " + provider + "\nModel: " + model + "\nDate: " + Date() + "\n\n" + text)
    }
    fun list(c: Context): List<SavedReport> = dir(c).listFiles()?.filter { it.extension == "md" }?.sortedByDescending { it.lastModified() }?.map {
        val text = it.readText()
        SavedReport(it.name, Regex("Provider: (.+)").find(text)?.groupValues?.get(1) ?: "Unknown",
            Regex("Model: (.+)").find(text)?.groupValues?.get(1) ?: "Unknown", it.lastModified(), text)
    } ?: emptyList()
    fun read(c: Context, r: SavedReport) = java.io.File(dir(c), r.name).readText()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AIResearchScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var page by remember { mutableIntStateOf(0) }
    var geminiKey by remember { mutableStateOf(AIKeys.get(context, "gemini")) }
    var zenKey by remember { mutableStateOf(AIKeys.get(context, "zen")) }
    var geminiModels by remember { mutableStateOf(emptyList<String>()) }
    var zenModels by remember { mutableStateOf(emptyList<String>()) }
    var geminiModel by remember { mutableStateOf("gemini-2.5-flash") }
    var zenModel by remember { mutableStateOf("") }
    var provider by remember { mutableStateOf("Gemini") }
    var prompt by remember { mutableStateOf("Review the MustWake Android app for concrete bugs, reliability risks, privacy/security issues, and prioritized fixes. Separate verified observations from assumptions.") }
    var status by remember { mutableStateOf("Save a provider key and test its connection.") }
    var busy by remember { mutableStateOf(false) }
    var reports by remember { mutableStateOf(AIReports.list(context)) }
    var exportBody by remember { mutableStateOf("") }
    val saveDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) runCatching { context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(exportBody) } }
            .onFailure { status = "Download failed: " + it.message }
    }
    fun launchWork(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { work() } catch (e: Exception) { status = "Error: " + (e.message ?: "Request failed") }
            finally { busy = false }
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text("AI Research", fontWeight = FontWeight.SemiBold) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") } })
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            TabRow(selectedTabIndex = page) {
                listOf("Providers", "Research", "Reports").forEachIndexed { i, label -> Tab(page == i, { page = i }, text = { Text(label) }) }
            }
            when (page) {
                0 -> LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Text("API PROVIDERS", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        Text("Keys are encrypted using Android Keystore and stored locally. A determined attacker can still extract keys from a client app; a server proxy is safer for production.")
                    }
                    item {
                        Card {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Google Gemini", fontWeight = FontWeight.Bold)
                                OutlinedTextField(geminiKey, { geminiKey = it }, Modifier.fillMaxWidth(), label = { Text("Gemini API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(enabled = !busy && geminiKey.isNotBlank(), onClick = {
                                        AIKeys.put(context, "gemini", geminiKey)
                                        launchWork { status = "Checking Gemini…"; geminiModels = withContext(Dispatchers.IO) { AIRequests.geminiModels(geminiKey) }; status = "Gemini connected. " + geminiModels.size + " generation models loaded." }
                                    }) { Text("Save & test") }
                                    TextButton(onClick = { geminiKey = ""; AIKeys.put(context, "gemini", "") }) { Text("Remove") }
                                }
                                Text("Models loaded: " + geminiModels.size)
                                TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/app/apikey"))) }) { Text("Get Gemini API key") }
                            }
                        }
                    }
                    item {
                        Card {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("OpenCode Zen", fontWeight = FontWeight.Bold)
                                OutlinedTextField(zenKey, { zenKey = it }, Modifier.fillMaxWidth(), label = { Text("OpenCode Zen API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(enabled = !busy && zenKey.isNotBlank(), onClick = {
                                        AIKeys.put(context, "zen", zenKey)
                                        launchWork { status = "Checking OpenCode Zen…"; zenModels = withContext(Dispatchers.IO) { AIRequests.zenModels(zenKey) }; if (zenModel.isBlank()) zenModel = zenModels.firstOrNull().orEmpty(); status = "OpenCode Zen connected. " + zenModels.size + " models loaded." }
                                    }) { Text("Save & test") }
                                    TextButton(onClick = { zenKey = ""; AIKeys.put(context, "zen", "") }) { Text("Remove") }
                                }
                                Text("Models loaded: " + zenModels.size)
                                TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://opencode.ai/auth"))) }) { Text("Get OpenCode Zen key") }
                            }
                        }
                    }
                    item { Text(status, color = MaterialTheme.colorScheme.secondary) }
                }
                1 -> LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Text("RESEARCH RUNNER", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        OutlinedTextField(prompt, { prompt = it }, Modifier.fillMaxWidth(), label = { Text("Research instructions") }, minLines = 5)
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { provider = "Gemini" }, enabled = !busy) { Text(if (provider == "Gemini") "✓ Gemini" else "Gemini") }
                            Button(onClick = { provider = "OpenCode Zen" }, enabled = !busy) { Text(if (provider == "OpenCode Zen") "✓ OpenCode" else "OpenCode") }
                        }
                        OutlinedTextField(if (provider == "Gemini") geminiModel else zenModel,
                            { if (provider == "Gemini") geminiModel = it else zenModel = it },
                            Modifier.fillMaxWidth(), label = { Text("Model ID") }, singleLine = true)
                        Text("Refresh the model list in Providers first. Zen supports different protocols by model; this client currently calls its Chat Completions endpoint, so some catalog models may not work.", style = MaterialTheme.typography.bodySmall)
                    }
                    item {
                        Button(enabled = !busy && prompt.isNotBlank(), onClick = {
                            launchWork {
                                status = "Research running…"
                                val output = withContext(Dispatchers.IO) {
                                    if (provider == "Gemini") {
                                        require(geminiKey.isNotBlank()) { "Add Gemini key in Providers." }
                                        AIRequests.gemini(geminiKey, geminiModel, prompt)
                                    } else {
                                        require(zenKey.isNotBlank()) { "Add OpenCode Zen key in Providers." }
                                        AIRequests.zen(zenKey, zenModel, prompt)
                                    }
                                }
                                withContext(Dispatchers.IO) { AIReports.save(context, provider, if (provider == "Gemini") geminiModel else zenModel, output) }
                                reports = withContext(Dispatchers.IO) { AIReports.list(context) }
                                status = "Research completed and saved locally."
                                page = 2
                            }
                        }) {
                            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(8.dp)); Text(if (busy) "Working…" else "Start research")
                        }
                    }
                    item { Text(status, color = MaterialTheme.colorScheme.secondary) }
                }
                else -> LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("SAVED REPORTS", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            IconButton(onClick = { reports = AIReports.list(context) }) { Icon(Icons.Default.Refresh, contentDescription = "Refresh") }
                        }
                    }
                    if (reports.isEmpty()) item { Text("No completed reports yet.") }
                    items(reports, key = { it.name }) { report ->
                        Card {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(report.provider + " · " + report.model, fontWeight = FontWeight.SemiBold)
                                Text(Date(report.date).toString(), style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { exportBody = AIReports.read(context, report); saveDocument.launch(report.name) }) {
                                    Icon(Icons.Default.Download, contentDescription = null); Spacer(Modifier.width(6.dp)); Text("Download Markdown")
                                }
                            }
                        }
                    }
                    item { Text(status, color = MaterialTheme.colorScheme.secondary) }
                }
            }
        }
    }
}
