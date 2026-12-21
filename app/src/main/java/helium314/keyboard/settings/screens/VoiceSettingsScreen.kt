// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import helium314.keyboard.voice.GeminiNanoPostProcessor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.voice.CloudPostProcessor
import helium314.keyboard.voice.ModelManager
import helium314.keyboard.voice.VoicePrefs

@Composable
fun VoiceSettingsScreen(onClickBack: () -> Unit, onClickDictionary: () -> Unit, onClickTutorial: () -> Unit) {
    val context = LocalContext.current
    val p = remember { VoicePrefs(context.prefs()) }
    SearchSettingsScreen(onClickBack = onClickBack, title = "Voice typing", settings = emptyList()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var engine by remember { mutableStateOf(p.engine) }
            OutlinedButton(onClick = onClickTutorial) { Text("Voice typing tutorial") }
            Header("Engine")
            Radio("On-device (sherpa-onnx streaming zipformer, English)", engine == "sherpa") { engine = "sherpa"; p.engine = "sherpa" }
            Radio("System speech recognizer", engine == "system") { engine = "system"; p.engine = "system" }
            ModelSection()

            Header("Hotwords")
            Text("Words the recognizer should prefer, and that heard near-misses are corrected to.", style = MaterialTheme.typography.bodySmall)
            var dict by remember { mutableStateOf(p.hotwordsDictionary) }
            Toggle("From the user dictionary", dict) { dict = it; p.hotwordsDictionary = it }
            var contacts by remember { mutableStateOf(p.hotwordsContacts) }
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                contacts = granted; p.hotwordsContacts = granted
            }
            Toggle("From contact names (asks for contacts permission)", contacts) {
                if (it) permission.launch(Manifest.permission.READ_CONTACTS) else { contacts = false; p.hotwordsContacts = false }
            }
            OutlinedButton(onClick = onClickDictionary) { Text("Edit user dictionary") }

            Header("Commands")
            var commands by remember { mutableStateOf(p.commands) }
            Toggle("Spoken punctuation and commands (comma, period, new line, scratch that, delete last word, go to start/end, bullet, make that a numbered list)", commands) {
                commands = it; p.commands = it
            }

            Header("Deterministic rules")
            Text("Always applied first, whichever backend is chosen below: removes filler words, fixes capitalization and \"i\", " +
                "and formats spoken currency (\"twenty ringgit\" becomes RM20).", style = MaterialTheme.typography.bodySmall)
            var period by remember { mutableStateOf(p.finalPeriod) }
            Toggle("Add a period after dictated text", period) { period = it; p.finalPeriod = it }

            Header("Post-processing")
            var post by remember { mutableStateOf(p.postProcessing) }
            Radio("Rules only (default, offline)", post == "rules") { post = "rules"; p.postProcessing = "rules" }
            Radio("Cloud, OpenAI-compatible endpoint (opt-in)", post == "cloud") { post = "cloud"; p.postProcessing = "cloud" }
            if (post == "cloud") {
                Text("Privacy: each dictated text segment is sent to the endpoint you enter below, together with your key. Nothing is sent when this is off. " +
                    "If the request fails or takes longer than 3 s, rules-only cleanup is used.", style = MaterialTheme.typography.bodySmall)
                var url by remember { mutableStateOf(p.cloudUrl) }
                OutlinedTextField(url, { url = it; p.cloudUrl = it }, Modifier.fillMaxWidth(), label = { Text("Base URL (…/v1)") }, singleLine = true)
                var key by remember { mutableStateOf(p.cloudKey) }
                OutlinedTextField(key, { key = it; p.cloudKey = it }, Modifier.fillMaxWidth(), label = { Text("API key") }, singleLine = true)
                var model by remember { mutableStateOf(p.cloudModel) }
                OutlinedTextField(model, { model = it; p.cloudModel = it }, Modifier.fillMaxWidth(), label = { Text("Model") }, singleLine = true)
            }
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                Radio("Gemini Nano, on-device via AICore (opt-in)", post == "llm") { post = "llm"; p.postProcessing = "llm" }
                if (post == "llm") NanoSection()
            }

            Header("System prompt")
            var showPrompt by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().clickable { showPrompt = true }) {
                Text("View cleanup prompt")
                Text("Read-only. Used by Gemini Nano and cloud.", style = MaterialTheme.typography.bodySmall)
            }
            if (showPrompt) AlertDialog(
                onDismissRequest = { showPrompt = false },
                confirmButton = { TextButton(onClick = { showPrompt = false }) { Text("Close") } },
                title = { Text("Cleanup prompt") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Cloud: sent as the system message; the rules-cleaned transcript segment is the user message.", style = MaterialTheme.typography.bodySmall)
                        Text("Gemini Nano: one prompt, the same text followed by \"\\n\\nTranscript:\\n\" and the rules-cleaned segment.", style = MaterialTheme.typography.bodySmall)
                        Text(CloudPostProcessor.PROMPT)
                    }
                },
            )
        }
    }
}

@Composable
private fun ModelSection() {
    val context = LocalContext.current
    var installed by remember { mutableStateOf(ModelManager.isInstalled(context)) }
    var progress by remember { mutableStateOf(if (ModelManager.downloading) 0f else -1f) }
    var error by remember { mutableStateOf<String?>(null) }
    Text(
        when {
            progress >= 0f -> "Downloading… ${(progress * 100).toInt()}%"
            installed -> "Model installed (about ${ModelManager.SIZE_MB} MB)"
            else -> "Model not installed. Download is about ${ModelManager.SIZE_MB} MB, use Wi-Fi."
        }
    )
    if (progress >= 0f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
    error?.let { Text("Download failed: $it", color = MaterialTheme.colorScheme.error) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!installed && progress < 0f) Button(onClick = {
            error = null; progress = 0f
            ModelManager.download(context.applicationContext, { progress = it }, { err ->
                progress = -1f; error = err; installed = ModelManager.isInstalled(context)
            })
        }) { Text("Download model") }
        if (installed) OutlinedButton(onClick = { ModelManager.delete(context); installed = false }) { Text("Delete model") }
    }
}

@Composable
private fun NanoSection() {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("checking") }
    var downloaded by remember { mutableStateOf(-1L) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { status = GeminiNanoPostProcessor.status() }
    Text("Runs entirely on this device; nothing is sent anywhere. Only works while the keyboard is showing. " +
        "If the model is missing or a request takes longer than 3 s, rules-only cleanup is used.", style = MaterialTheme.typography.bodySmall)
    Text(
        when {
            downloaded >= 0 -> "Downloading… ${downloaded / 1_000_000} MB"
            status == "available" -> "Gemini Nano is ready"
            status == "downloadable" -> "Gemini Nano is not downloaded yet, use Wi-Fi."
            status == "downloading" -> "Gemini Nano is downloading (managed by the system)…"
            status == "checking" -> "Checking Gemini Nano…"
            status == "unavailable" -> "Gemini Nano is not available on this device."
            else -> "Gemini Nano check failed: $status"
        }
    )
    error?.let { Text("Download failed: $it", color = MaterialTheme.colorScheme.error) }
    if (status == "downloadable" && downloaded < 0) Button(onClick = {
        error = null; downloaded = 0
        scope.launch {
            error = GeminiNanoPostProcessor.download { downloaded = it }
            downloaded = -1
            status = GeminiNanoPostProcessor.status()
        }
    }) { Text("Download Gemini Nano") }
}

@Composable
private fun Header(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))

@Composable
private fun Radio(label: String, selected: Boolean, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick)
        Text(label, Modifier.weight(1f))
    }

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
