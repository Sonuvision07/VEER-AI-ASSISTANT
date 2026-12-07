package app.shilex.android.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.shilex.android.telegram.Chat
import app.shilex.android.telegram.QueuedPost
import app.shilex.android.telegram.TelegramDaily
import app.shilex.android.telegram.TelegramException
import app.shilex.android.telegram.TelegramRules
import app.shilex.android.telegram.TelegramStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings for the user's own Telegram bot: token, group, daily time, queue and source chats. */
@Composable
fun TelegramSection() {
    val context = LocalContext.current
    val store = remember { TelegramStore(context) }
    val daily = remember { TelegramDaily(context) }
    val scope = rememberCoroutineScope()

    var hasToken by remember { mutableStateOf(store.token != null) }
    var tokenText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var chats by remember { mutableStateOf(store.chats) }
    var targets by remember { mutableStateOf(store.targets) }
    var sources by remember { mutableStateOf(store.sources) }
    var on by remember { mutableStateOf(store.on) }
    var hour by remember { mutableStateOf(store.hour) }
    var queue by remember { mutableStateOf(store.queue) }
    var draft by remember { mutableStateOf("") }
    var pickedVideo by remember { mutableStateOf<String?>(null) }
    var topic by remember { mutableStateOf(store.topic) }
    var language by remember { mutableStateOf(store.language) }
    var auto by remember { mutableStateOf(store.auto) }
    var manage by remember { mutableStateOf(store.manage) }
    var welcome by remember { mutableStateOf(store.welcome) }
    var faq by remember { mutableStateOf(store.faq) }
    var ring by remember { mutableStateOf(store.ring) }
    var ringCode by remember { mutableStateOf(store.ringCode) }
    var ringOwner by remember { mutableStateOf(store.ringOwner) }
    var crash by remember { mutableStateOf(store.crashReport) }

    fun <T> work(block: () -> T, done: (T) -> Unit) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(block) }
            result.onSuccess(done).onFailure { status = (it as? TelegramException)?.message ?: "Something went wrong" }
        }
    }

    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            pickedVideo = uri.toString()
        }
    }

    Section("Telegram") {
        InfoRow(
            "Your own bot",
            "Make a bot with @BotFather in Telegram (/newbot), paste its token here, then add the bot to your group as an admin. " +
                "The token stays encrypted on this phone.",
        )
        if (!hasToken) {
            OutlinedTextField(
                value = tokenText,
                onValueChange = { tokenText = it },
                label = { Text("Bot token") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = {
                val t = tokenText.trim()
                if (!TelegramRules.validToken(t)) {
                    status = "That doesn't look like a bot token (123456789:AA...)."
                } else {
                    work({ TelegramBot2.check(t) }) { name ->
                        store.token = t
                        tokenText = ""
                        hasToken = true
                        status = "Connected to @$name."
                    }
                }
            }) { Text("Save token") }
        } else {
            InfoRow("Bot connected", "Token saved.") {
                TextButton(onClick = {
                    store.token = null
                    hasToken = false
                    daily.configure(false)
                    on = false
                }) { Text("Remove") }
            }
            InfoRow(
                "Groups",
                if (chats.isEmpty()) "Add the bot to your group, send any message there, then tap Find." else "Choose every group to post to (you can pick several), and where to copy from.",
            ) {
                TextButton(onClick = {
                    work({ daily.findChats() }) {
                        chats = it
                        status = if (it.isEmpty()) "No group yet. Send a message in the group first." else "Found ${it.size} chat(s)."
                    }
                }) { Text("Find") }
            }
            chats.forEach { chat -> ChatRow(chat, chat.id in targets, chat.id in sources,
                onPost = {
                    targets = if (chat.id in targets) targets - chat.id else targets + chat.id
                    store.targets = targets
                },
                onCopy = {
                    sources = if (chat.id in sources) sources - chat.id else sources + chat.id
                    store.sources = sources
                },
            ) }

            SwitchRow(
                "Daily posting reminder",
                "At $hour:00 VEER reminds you that a post is queued. Nothing is sent automatically; open this screen and tap Post next now to review and publish. Copying from source chats also happens only when you tap Copy now.",
                on,
            ) {
                on = it
                daily.configure(it, hour)
            }
            InfoRow("Posting time", "$hour:00") {
                TextButton(onClick = {
                    hour = if (hour >= 23) 0 else hour + 1
                    daily.configure(on, hour)
                }) { Text("Change") }
            }


            InfoRow("Content", "What the groups are about and in which language. Jarvis writes posts from this.")
            OutlinedTextField(value = topic, onValueChange = { topic = it; store.topic = it }, label = { Text("Topic (e.g. cricket news, fitness tips)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = language, onValueChange = { language = it; store.language = it }, label = { Text("Language (Hindi, Hinglish, English)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            SwitchRow(
                "Write posts by itself",
                "When the queue is empty, Gemini writes 7 new posts about your topic. You can still add your own.",
                auto,
            ) { auto = it; store.auto = it }
            TextButton(onClick = {
                work({ daily.writePosts(5) }) { n -> status = "Wrote $n post(s)."; queue = store.queue }
            }) { Text("Write 5 posts now") }

            SwitchRow(
                "Group manager",
                "Every ~10 minutes: welcome new members, delete links sent by non-admins, and answer questions from the FAQ when someone writes @yourbot. " +
                    "The bot must be an admin who can delete messages. Android may delay this when the phone sleeps.",
                manage,
            ) { manage = it; store.manage = it; daily.schedulePoll() }
            OutlinedTextField(value = welcome, onValueChange = { welcome = it; store.welcome = it }, label = { Text("Welcome message ({name} = member)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = faq, onValueChange = { faq = it; store.faq = it }, label = { Text("FAQ: what the bot may answer from") }, modifier = Modifier.fillMaxWidth())

            SwitchRow(
                "Phone dhoondho (/ring)",
                "Telegram me apne bot ko private message bhejo: /ring to phone full volume pe bajega, /stopring se band. " +
                    "Pehle pair karo: neeche ka code bot ko /pair CODE likh ke bhejo. Phone ko har ~3 minute me check hota hai, aur sleep me thoda der ho sakti hai.",
                ring,
            ) {
                ring = it
                store.ring = it
                if (it && store.ringOwner == 0L && store.ringCode.isBlank()) {
                    store.ringCode = app.shilex.android.telegram.FindRules.newCode()
                }
                ringCode = store.ringCode
                daily.schedulePoll()
            }
            if (ring) {
                InfoRow(
                    "Pair status",
                    if (ringOwner != 0L) "Pair ho chuka hai." else "Bot ko private me bhejo: /pair $ringCode",
                ) {
                    TextButton(onClick = {
                        store.ringOwner = 0L
                        store.ringCode = app.shilex.android.telegram.FindRules.newCode()
                        ringOwner = 0L
                        ringCode = store.ringCode
                    }) { Text("Naya code") }
                }
            }

            SwitchRow(
                "Crash report Telegram pe",
                "App crash ho to agli baar khulne par ek chhota report aapke bot ke private chat me aata hai: kaunsi jagah toota, build, phone ka model aur aakhri kuch log lines. " +
                    "Koi message ya baat nahi jaati. Isse pehle upar \"Phone dhoondho\" ka /pair karna zaroori hai (wahi chat use hota hai).",
                crash,
            ) { crash = it; store.crashReport = it }

            InfoRow("Queue", "${queue.size} waiting" + if (store.last.isNotBlank()) ". Last: ${store.last}" else "")
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                label = { Text("Caption or message") },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { pickVideo.launch(arrayOf("video/*")) }) { Text(if (pickedVideo == null) "Pick video" else "Video chosen") }
                TextButton(onClick = {
                    val next = TelegramRules.push(queue, QueuedPost(draft.trim(), pickedVideo))
                    if (next == null) {
                        status = "Write something or pick a video first."
                    } else {
                        queue = next
                        store.queue = next
                        draft = ""
                        pickedVideo = null
                        status = "Added to the queue."
                    }
                }) { Text("Add to queue") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    work({ daily.postNext() }) { line -> status = line; queue = store.queue }
                }) { Text("Post next now") }
                TextButton(onClick = {
                    work({ daily.process() }) { note -> status = note.ifEmpty { "Nothing new to copy." } }
                }) { Text("Copy now") }
            }
        }
        if (status.isNotBlank()) Text(status, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun ChatRow(chat: Chat, isTarget: Boolean, isSource: Boolean, onPost: () -> Unit, onCopy: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(chat.title.ifBlank { chat.id.toString() }, Modifier.weight(1f))
        TextButton(onClick = onPost) { Text(if (isTarget) "Posting ✓" else "Post here") }
        TextButton(onClick = onCopy) { Text(if (isSource) "Copying ✓" else "Copy from") }
    }
}

private object TelegramBot2 {
    fun check(token: String): String = app.shilex.android.telegram.TelegramBot(token).me()
}
