package app.shilex.android.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.shilex.android.brain.local.BrainConfig
import app.shilex.android.brain.local.BrainMode
import app.shilex.android.brain.local.LocalBrain
import app.shilex.android.brain.local.LocalBrainException
import app.shilex.android.brain.local.LocalRules
import app.shilex.android.data.KeyVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings, AI Brain: mode, the server address and the models of the independent brain. */
@Composable
fun BrainRows(context: android.content.Context) {
    val vault = remember { KeyVault(context) }
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(BrainConfig.mode(vault)) }
    var lan by remember { mutableStateOf(vault.read(BrainConfig.LAN).orEmpty()) }
    var cloud by remember { mutableStateOf(vault.read(BrainConfig.CLOUD).orEmpty()) }
    var token by remember { mutableStateOf(vault.read(BrainConfig.TOKEN).orEmpty()) }
    var fast by remember { mutableStateOf(vault.read(BrainConfig.FAST).orEmpty()) }
    var reason by remember { mutableStateOf(vault.read(BrainConfig.REASON).orEmpty()) }
    var code by remember { mutableStateOf(vault.read(BrainConfig.CODE).orEmpty()) }
    var note by remember { mutableStateOf("") }
    InfoRow(
        "AI Brain (apna dimaag)",
        "Offline: sirf apna server (Ollama), koi external AI nahi. Hybrid: pehle apna server, zarurat par Gemini. Own cloud: apna server HTTPS par. Server set na ho to app pehle jaisa Gemini se chalta hai.",
    )
    Row(Modifier.fillMaxWidth()) {
        BrainMode.entries.forEach { m ->
            val label = when (m) { BrainMode.Offline -> "Offline"; BrainMode.Hybrid -> "Hybrid"; BrainMode.Cloud -> "Own cloud" }
            if (m == mode) Button(onClick = { mode = m }) { Text(label) } else OutlinedButton(onClick = { mode = m }) { Text(label) }
        }
    }
    OutlinedTextField(lan, { lan = it }, singleLine = true, label = { Text("Home server (http://192.168.1.20:11434)") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(cloud, { cloud = it }, singleLine = true, label = { Text("Own cloud server (https://...)") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(
        token, { token = it }, singleLine = true, label = { Text("Server token (optional)") },
        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(fast, { fast = it }, singleLine = true, label = { Text("Fast model (${LocalRules.DEFAULT_FAST})") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(reason, { reason = it }, singleLine = true, label = { Text("Reasoning model (${LocalRules.DEFAULT_REASON})") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(code, { code = it }, singleLine = true, label = { Text("Coding model (${LocalRules.DEFAULT_CODE})") }, modifier = Modifier.fillMaxWidth())
    TextButton(onClick = {
        val lanClean = if (lan.isBlank()) "" else LocalRules.cleanUrl(lan, cloud = false)
        val cloudClean = if (cloud.isBlank()) "" else LocalRules.cleanUrl(cloud, cloud = true)
        when {
            lanClean == null -> note = "Home server ka address galat hai (http://192.168.x.x:11434 jaisa, sirf ghar ke network par)."
            cloudClean == null -> note = "Cloud address https:// se shuru hona chahiye."
            else -> {
                fun save(key: String, value: String) { if (value.isBlank()) vault.remove(key) else vault.write(key, value) }
                save(BrainConfig.LAN, lanClean); save(BrainConfig.CLOUD, cloudClean); save(BrainConfig.TOKEN, token.trim())
                save(BrainConfig.FAST, fast.trim()); save(BrainConfig.REASON, reason.trim()); save(BrainConfig.CODE, code.trim()); vault.write(BrainConfig.MODE, mode.name)
                if (!LocalBrain.configured(vault)) { note = "Saved. Is mode ka server address khali hai, to app Gemini se chalega."; return@TextButton }
                note = "Saved. Server check ho raha hai..."
                scope.launch {
                    note = try {
                        val models = withContext(Dispatchers.IO) { LocalBrain.client(vault)!!.models() }
                        val missing = listOf(BrainConfig.fastModel(vault), BrainConfig.reasonModel(vault), BrainConfig.codeModel(vault), BrainConfig.embedModel(vault)).filterNot { LocalRules.installed(it, models) }
                        if (missing.isEmpty()) "Server chal raha hai aur teeno models installed hain." else "Server chal raha hai, par ye models install nahi hain: ${missing.joinToString()} (ollama pull)."
                    } catch (e: LocalBrainException) { "Server nahi mila: ${e.message}." }
                }
            }
        }
    }) { Text("Save aur check") }
    if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall)
}
