package app.shilex.android.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.shilex.android.video.CaptionMode
import app.shilex.android.video.EditOptions
import app.shilex.android.video.EditRules
import app.shilex.android.video.VideoEdits
import app.shilex.android.video.VideoJobs
import kotlinx.coroutines.launch

/** Edit a video from the gallery: trim, speed, 9:16, a hook line or auto captions. */
@Composable
fun VideoEditorSection() {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var source by remember { mutableStateOf<Uri?>(null) }
    var start by remember { mutableStateOf("") }
    var end by remember { mutableStateOf("") }
    var speed by remember { mutableStateOf(1f) }
    var vertical by remember { mutableStateOf(true) }
    var mode by remember { mutableStateOf(CaptionMode.Auto) }
    var hook by remember { mutableStateOf("") }
    var queue by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            source = uri
            status = "Video chosen."
        }
    }

    Section("Video editor") {
        InfoRow(
            "Edit your own video",
            "Trim, speed, crop to 9:16 for Reels and Shorts, a big hook line, or auto captions. " +
                "Auto captions send only the sound to Gemini. No music is added.",
        ) { TextButton(onClick = { pick.launch(arrayOf("video/*")) }) { Text(if (source == null) "Pick video" else "Change") } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(value = start, onValueChange = { start = it }, label = { Text("Start (sec)") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = end, onValueChange = { end = it }, label = { Text("End (sec)") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        InfoRow("Speed", "")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            EditRules.SPEEDS.forEach { s ->
                FilterChip(selected = speed == s, onClick = { speed = s }, label = { Text("${s}x") })
            }
        }
        SwitchRow("Crop to 9:16", "Fills a phone screen the way Reels and Shorts do. The sides are cut.", vertical) { vertical = it }
        InfoRow("Text on the video", "")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CaptionMode.values().forEach { m ->
                FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.label) })
            }
        }
        if (mode == CaptionMode.Hook) {
            OutlinedTextField(value = hook, onValueChange = { hook = it }, label = { Text("Hook line (first 3 seconds)") }, modifier = Modifier.fillMaxWidth())
        }
        SwitchRow("Add to the Telegram queue", "The finished video goes in the queue for your groups.", queue) { queue = it }
        TextButton(onClick = {
            val uri = source
            if (uri == null) {
                status = "Pick a video first."
            } else if (!VideoJobs.busy.compareAndSet(false, true)) {
                status = "Another video is being made. Wait for its notification."
            } else {
                val options = EditOptions(uri, start.trim().toDoubleOrNull(), end.trim().toDoubleOrNull(), speed, vertical, mode, hook.trim())
                val app = context.applicationContext
                VideoJobs.scope.launch { VideoEdits.run(app, options, queue) }
                status = "Started. A notification tells you when it is ready in Movies/VEER. Keep the app open."
            }
        }) { Text("Make the video") }
        if (status.isNotBlank()) Text(status, modifier = Modifier.padding(top = 4.dp))
    }
}
