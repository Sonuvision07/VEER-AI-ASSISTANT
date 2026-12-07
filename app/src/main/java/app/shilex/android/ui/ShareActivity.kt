package app.shilex.android.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.shilex.android.briefing.BriefSpeaker
import app.shilex.android.data.KeyVault
import app.shilex.android.telegram.GeminiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Share to Jarvis": a PDF, audio, video, picture, text or code file shared from any app is read by
 * Gemini (with the user's own key) and explained in Hinglish; the user can then ask more about it.
 * Nothing is saved; the file is sent only to Gemini and only while this screen is used.
 */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val shared = SharedItem.from(this, intent)
        setContent { ShilexTheme { ShareScreen(shared, onClose = { finish() }) } }
    }
}

/** What was shared: a file from a content link, or plain shared text. */
private class SharedItem(val name: String, val mime: String?, val uri: Uri?, val text: String?, val size: Long) {
    companion object {
        fun from(context: Context, intent: Intent): SharedItem {
            val uri = if (android.os.Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            if (uri == null) {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                return SharedItem("shared text", "text/plain", null, text, text.length.toLong())
            }
            var name = uri.lastPathSegment.orEmpty()
            var size = -1L
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        c.getString(0)?.let { name = it }
                        size = c.getLong(1)
                    }
                }
            }
            return SharedItem(name.ifEmpty { "file" }, intent.type ?: context.contentResolver.getType(uri), uri, null, size)
        }
    }
}

@Composable
private fun ShareScreen(item: SharedItem, onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val kind = ShareRules.kind(item.mime, item.name)
    var question by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }

    fun ask() {
        if (busy) return
        busy = true
        answer = ""
        saved = false
        scope.launch {
            answer = withContext(Dispatchers.IO) { explain(context, item, kind, question) }
            busy = false
        }
    }
    LaunchedEffect(Unit) { if (kind != ShareRules.Kind.Unsupported) ask() }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Jarvis: ${item.name}", style = MaterialTheme.typography.titleMedium)
        Text(
            when {
                kind == ShareRules.Kind.Unsupported -> "Ye file type main abhi nahi padh sakta. PDF, audio, video, tasveer, text ya code bhejo."
                busy -> "Padh raha hoon..."
                else -> answer
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        if (kind != ShareRules.Kind.Unsupported) {
            OutlinedTextField(
                value = question, onValueChange = { question = it }, modifier = Modifier.fillMaxWidth(),
                label = { Text("Is file ke baare me kuch puchho") }, enabled = !busy,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { ask() }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Puchho") }
                OutlinedButton(
                    onClick = { scope.launch(Dispatchers.IO) { BriefSpeaker.speakBest(context, answer) } },
                    enabled = !busy && answer.isNotBlank(), modifier = Modifier.weight(1f),
                ) { Text("Sunao") }
                OutlinedButton(
                    onClick = { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Jarvis", answer)) },
                    enabled = !busy && answer.isNotBlank(), modifier = Modifier.weight(1f),
                ) { Text("Copy") }
            }
        }
        if (kind != ShareRules.Kind.Unsupported) {
            OutlinedButton(
                onClick = {
                    if (!app.shilex.android.memory.MemoryRules.looksSecret(answer)) {
                        app.shilex.android.memory.MemoryStore(context).addKnowledge(
                            app.shilex.android.memory.Knowledge(item.name.take(60), ("[from a file] " + answer).take(app.shilex.android.memory.MemoryRules.MAX_KNOWLEDGE_TEXT), System.currentTimeMillis()),
                        )
                        saved = true
                    }
                },
                enabled = !busy && answer.isNotBlank() && !saved, modifier = Modifier.fillMaxWidth(),
            ) { Text(if (saved) "Yaad rakh liya" else "Ise yaad rakho (knowledge base me)") }
        }
        OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Band karo") }
    }
}

/** The answer text, or a short reason in Hinglish. Blocking: call off the main thread. */
private fun explain(context: Context, item: SharedItem, kind: ShareRules.Kind, question: String): String {
    val ai = GeminiText(KeyVault(context))
    if (!ai.available) return "Pehle Settings me Gemini key daalo."
    if (item.size > 0 && kind != ShareRules.Kind.Text && ShareRules.tooBig(item.size)) {
        return "Ye file bahut badi hai (${item.size / 1_000_000} MB). 14 MB tak ki file samajh sakta hoon; chhota hissa bhejo."
    }
    return try {
        when (kind) {
            ShareRules.Kind.Text -> {
                val text = item.text ?: item.uri?.let { u ->
                    context.contentResolver.openInputStream(u)?.use { it.readNBytes(ShareRules.MAX_TEXT_CHARS * 3).toString(Charsets.UTF_8) }
                } ?: return "File khul nahi payi."
                ai.ask(ShareRules.prompt(kind, question, item.name, text))
            }
            else -> {
                val uri = item.uri ?: return "File khul nahi payi."
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readNBytes((ShareRules.MAX_BYTES + 1).toInt()) } ?: return "File khul nahi payi."
                if (ShareRules.tooBig(bytes.size.toLong())) return "Ye file bahut badi hai. 14 MB tak ki file samajh sakta hoon."
                ai.ask(ShareRules.prompt(kind, question, item.name), ShareRules.inlineMime(kind, item.mime, item.name) to bytes)
            }
        }.trim().ifEmpty { "Kuch samajh nahi aaya." }
    } catch (e: Exception) {
        "Abhi nahi ho paya: ${e.message ?: "koi dikkat"}"
    }
}
