package app.shilex.android.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.shilex.android.coding.CodeRules
import app.shilex.android.coding.CodingStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings for "Jarvis writes apps": the GitHub repo and a restricted token for it. */
@Composable
fun CodingSection() {
    val context = LocalContext.current
    val store = remember { CodingStore(context) }
    val scope = rememberCoroutineScope()
    var repo by remember { mutableStateOf(store.repo) }
    var hasToken by remember { mutableStateOf(store.token != null) }
    var tokenText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }

    Section("Coding (apps)") {
        InfoRow(
            "Jarvis writes small apps",
            "Make an empty private repo on GitHub, then a fine-grained token for only that repo with Contents, Actions " +
                "and Workflows: read and write. Jarvis saves the code there and GitHub builds the APK.",
        )
        OutlinedTextField(
            value = repo,
            onValueChange = { repo = it; store.repo = it },
            label = { Text("Repository (owner/name)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (!hasToken) {
            OutlinedTextField(
                value = tokenText,
                onValueChange = { tokenText = it },
                label = { Text("GitHub token") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = {
                if (tokenText.trim().length < 20) {
                    status = "That doesn't look like a token."
                } else {
                    store.token = tokenText
                    tokenText = ""
                    hasToken = true
                    status = "Token saved."
                }
            }) { Text("Save token") }
        } else {
            InfoRow("Token", "Saved, encrypted on this phone.") {
                TextButton(onClick = { store.token = null; hasToken = false }) { Text("Remove") }
            }
            TextButton(onClick = {
                scope.launch {
                    status = "Checking..."
                    status = withContext(Dispatchers.IO) {
                        runCatching {
                            val api = store.api()
                            api.defaultBranch()
                            if (api.file(CodeRules.WORKFLOW_PATH) == null) api.put(CodeRules.WORKFLOW_PATH, CodeRules.WORKFLOW, "Add the app build workflow")
                            "Connected. Now say: \"Jarvis, ek notes app banao\"."
                        }.getOrElse { it.message ?: "Couldn't connect." }
                    }
                }
            }) { Text("Connect and set up") }
        }
        if (status.isNotBlank()) Text(status, modifier = Modifier.padding(top = 4.dp))
    }
}
