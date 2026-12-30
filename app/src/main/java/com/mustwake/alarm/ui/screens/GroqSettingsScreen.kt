package com.mustwake.alarm.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.mustwake.alarm.research.ResearchSecrets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

private val GroqModels = listOf("whisper-large-v3-turbo", "whisper-large-v3")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroqSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var apiKey by remember { mutableStateOf(ResearchSecrets.get(context, "groq_api_key")) }
    var selectedModel by remember {
        mutableStateOf(
            context.getSharedPreferences("mustwake_groq", android.content.Context.MODE_PRIVATE)
                .getString("model", GroqModels.first()) ?: GroqModels.first()
        )
    }
    var keyVisible by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(if (apiKey.isBlank()) "API key not configured" else "Saved key found on this device") }
    var busy by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Groq Speech-to-Text") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("API configuration", style = MaterialTheme.typography.titleLarge)
            Text(
                "Your API key is encrypted with Android Keystore and stored on this device. Do not share screenshots containing the key.",
                style = MaterialTheme.typography.bodyMedium
            )
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it.trim() },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Groq API key (gsk_…)") },
                singleLine = true,
                visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { keyVisible = !keyVisible }) {
                        Icon(if (keyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = if (keyVisible) "Hide key" else "Show key")
                    }
                }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = apiKey.startsWith("gsk_") && !busy,
                    onClick = {
                        ResearchSecrets.put(context, "groq_api_key", apiKey)
                        status = "API key encrypted and saved on this device"
                    }
                ) { Text("Save key") }
                TextButton(
                    enabled = !busy,
                    onClick = {
                        ResearchSecrets.put(context, "groq_api_key", "")
                        apiKey = ""
                        status = "API key removed from this device"
                    }
                ) { Text("Remove") }
            }
            Text("Speech model", style = MaterialTheme.typography.titleMedium)
            androidx.compose.material3.OutlinedButton(
                onClick = { modelMenu = true },
                modifier = Modifier.fillMaxWidth()
            ) { Text(selectedModel) }
            DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                GroqModels.forEach { model ->
                    DropdownMenuItem(
                        text = { Text(model) },
                        onClick = {
                            selectedModel = model
                            context.getSharedPreferences("mustwake_groq", android.content.Context.MODE_PRIVATE)
                                .edit().putString("model", model).apply()
                            modelMenu = false
                        }
                    )
                }
            }
            Button(
                enabled = apiKey.startsWith("gsk_") && !busy,
                onClick = {
                    ResearchSecrets.put(context, "groq_api_key", apiKey)
                    context.getSharedPreferences("mustwake_groq", android.content.Context.MODE_PRIVATE)
                        .edit().putString("model", selectedModel).apply()
                    busy = true
                    status = "Checking Groq API…"
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val connection = (URL("https://api.groq.com/openai/v1/models").openConnection() as HttpURLConnection)
                                try {
                                    connection.requestMethod = "GET"
                                    connection.connectTimeout = 12000
                                    connection.readTimeout = 15000
                                    connection.setRequestProperty("Authorization", "Bearer " + apiKey)
                                    connection.setRequestProperty("Accept", "application/json")
                                    val code = connection.responseCode
                                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                                    val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                                    if (code !in 200..299) error("Groq returned HTTP $code")
                                    val data = JSONObject(body).optJSONArray("data") ?: error("Invalid models response")
                                    val available = (0 until data.length()).mapNotNull { data.optJSONObject(it)?.optString("id") }
                                    if (selectedModel !in available) error("Selected model is not available for this API key")
                                    "Connected. $selectedModel is available."
                                } finally { connection.disconnect() }
                            }.getOrElse { "Connection failed: " + (it.message ?: it.javaClass.simpleName) }
                        }
                        status = result
                        busy = false
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Testing…" else "Test Connection") }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Connection status", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Text(status, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text(
                "Privacy: Test Connection sends your API key to Groq for authentication. Speech audio will be sent to Groq only when cloud recognition is enabled in the recognition flow. Offline Whisper remains on-device.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
