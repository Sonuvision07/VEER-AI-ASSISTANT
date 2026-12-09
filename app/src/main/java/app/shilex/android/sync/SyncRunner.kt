package app.shilex.android.sync

import android.content.Context
import app.shilex.android.brain.local.LocalRules
import app.shilex.android.control.LockedUse
import app.shilex.android.data.KeyVault
import app.shilex.android.data.SealedPrefs
import app.shilex.android.memory.Knowledge
import app.shilex.android.memory.MemoryRules
import app.shilex.android.memory.MemoryStore
import app.shilex.android.memory.ProfileFacts
import app.shilex.android.memory.ProfileStore
import app.shilex.android.memory.Routine
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.crypto.spec.SecretKeySpec

/** The phone's notes, knowledge, profile facts and routines as shared items. */
class MemoryAdapter(context: Context) : SyncAdapter {
    private val c = context.applicationContext
    override val owned = setOf("note", "knowledge", "profile", "routine")

    override fun snapshot(): List<Local> {
        val store = MemoryStore(c)
        val out = ArrayList<Local>()
        store.notes().forEach { out += Local(SyncRules.noteId(it.project, it.text), "note", JSONObject().put("text", it.text).put("project", it.project).put("at", it.atMillis)) }
        store.knowledge().forEach { out += Local(SyncRules.knowledgeId(it.project, it.title), "knowledge", JSONObject().put("title", it.title).put("text", it.text).put("project", it.project).put("at", it.atMillis)) }
        ProfileStore.get(c).facts().forEach { out += Local(SyncRules.profileId(it), "profile", JSONObject().put("text", it)) }
        store.savedRoutines().forEach { out += Local(SyncRules.routineId(it.name), "routine", JSONObject().put("name", it.name).put("steps", JSONArray(it.steps))) }
        return out.distinctBy { it.id }
    }

    override fun apply(effects: List<Effect>) {
        val store = MemoryStore(c)
        val profile = ProfileStore.get(c)
        // Deleting needs the current text of the item, which is found again by its id.
        val now = snapshot().associateBy { it.id }
        for (e in effects) when (e) {
            is Effect.Put -> {
                val p = e.payload
                when (e.kind) {
                    "note" -> p.optString("text").takeIf { it.isNotBlank() && !MemoryRules.looksSecret(it) }?.let { store.putNoteRaw(it.take(MemoryRules.MAX_LENGTH), p.optString("project"), p.optLong("at")) }
                    "knowledge" -> p.optString("title").takeIf { it.isNotBlank() && !MemoryRules.looksSecret(it + p.optString("text")) }
                        ?.let { store.putKnowledgeRaw(Knowledge(it.take(80), p.optString("text").take(MemoryRules.MAX_KNOWLEDGE_TEXT), p.optLong("at").takeIf { t -> t > 0 } ?: System.currentTimeMillis(), null, p.optString("project"))) }
                    "profile" -> p.optString("text").takeIf { it.isNotBlank() }?.let { profile.add(it, "sync") }
                    "routine" -> {
                        val steps = p.optJSONArray("steps")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { s -> s.isNotBlank() && !MemoryRules.looksSecret(s) } }.orEmpty()
                        val name = p.optString("name")
                        if (name.isNotBlank() && steps.isNotEmpty() && steps.size <= MemoryRules.MAX_STEPS) store.saveRoutine(Routine(name.take(40), steps))
                    }
                }
            }
            is Effect.Delete -> {
                val p = now[e.id]?.payload ?: continue
                when (e.kind) {
                    "note" -> store.removeNoteRaw(p.optString("text"), p.optString("project"))
                    "knowledge" -> store.removeKnowledgeRaw(p.optString("title"), p.optString("project"))
                    "profile" -> profile.removeExact(p.optString("text"))
                    "routine" -> store.deleteRoutine(p.optString("name"))
                }
            }
        }
    }
}

class PrefsStateStore(context: Context) : SyncStateStore {
    private val prefs = SealedPrefs(context.applicationContext, "sync")
    override fun load() = SyncJson.stateFromJson(prefs.getString("state", null))
    override fun save(state: SyncState) { prefs.edit().putString("state", SyncJson.stateToJson(state)).apply() }
}

/** HTTPS to your own sync server, with this device's token. Only encrypted items leave the phone. */
class HttpTransport(private val base: String, private val token: String, private val client: OkHttpClient = CLIENT) : SyncTransport {
    fun call(method: String, path: String, body: JSONObject?): JSONObject {
        val req = Request.Builder().url(base + path).header("Authorization", "Bearer $token")
            .method(method, body?.toString()?.toRequestBody("application/json".toMediaType())).build()
        try {
            client.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw SyncRefused("server said ${r.code}")
                return JSONObject(text.ifEmpty { "{}" })
            }
        } catch (e: IOException) {
            throw SyncOffline(e.message.orEmpty())
        } catch (e: org.json.JSONException) {
            throw SyncRefused("the server's answer was not understood")
        }
    }

    override fun sync(since: Long, changes: List<SyncItem>): SyncAnswer {
        val a = call("POST", "/sync", JSONObject().put("since", since).put("changes", JSONArray(changes.map { SyncJson.toJson(it) })))
        return SyncAnswer(SyncJson.items(a.optJSONArray("rejected")), SyncJson.items(a.optJSONArray("changes")), a.optLong("cursor", since), a.optBoolean("more"))
    }

    companion object {
        val CLIENT: OkHttpClient = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).callTimeout(40, TimeUnit.SECONDS).build()
    }
}

/** Settings and entry points of the sync. Everything here is optional: with no server set up, or no internet, the phone works exactly as before. */
object SyncRunner {
    const val URL = "sync_url"
    const val TOKEN = "sync_token"
    const val DEVICE = "sync_device"
    const val ACCOUNT = "sync_account"
    const val PASS = "sync_pass"
    val DEVICE_NAME = Regex("^[A-Za-z0-9_-]{2,32}$")

    fun url(v: KeyVault): String? = v.read(URL)?.takeIf { it.isNotBlank() }?.let { LocalRules.cleanUrl(it, cloud = false) }

    fun configured(v: KeyVault): Boolean =
        url(v) != null && !v.read(TOKEN).isNullOrBlank() && !v.read(PASS).isNullOrBlank() && v.read(DEVICE)?.let { DEVICE_NAME.matches(it) } == true

    fun key(v: KeyVault): SecretKeySpec = SyncCrypto.deriveKey((v.read(PASS) ?: "").toCharArray(), v.read(ACCOUNT)?.takeIf { it.isNotBlank() } ?: "me")

    fun transport(v: KeyVault) = HttpTransport(url(v)!!, v.read(TOKEN)!!)

    /** Blocking (PBKDF2 and the network): call off the main thread. Never throws. */
    fun syncNow(context: Context): String {
        val v = KeyVault(context)
        if (!configured(v)) return "Sync is not set up (Settings, Sync)."
        if (app.shilex.android.security.EmergencyStop.frozen(context)) return "Emergency stop is on, so nothing is synced."
        if (LockedUse.locked(context)) return "The phone is locked, so nothing is synced."
        return runCatching {
            SyncEngine(MemoryAdapter(context), transport(v), PrefsStateStore(context), key(v), v.read(DEVICE)!!).trySync()
        }.getOrElse { "sync error: ${it.javaClass.simpleName}" }
    }

    fun status(context: Context): String {
        val v = KeyVault(context)
        if (!configured(v)) return "Sync is not set up. Without it the phone works on its own."
        val s = PrefsStateStore(context).load()
        return "Sync is set up for this phone (${v.read(DEVICE)}). ${s.items.count { !it.value.del }} items are shared; the cursor is at ${s.cursor}."
    }

    /** Sends a small task to another device of yours (the PC). Both the task and its result are encrypted. */
    fun sendTask(context: Context, to: String, kind: String, text: String): String {
        val v = KeyVault(context)
        if (!configured(v)) return "Sync is not set up."
        return try {
            val r = transport(v).call("POST", "/tasks", JSONObject().put("to", to).put("kind", kind).put("blob", SyncCrypto.seal(key(v), SyncCrypto.TASK_AAD, kind, JSONObject().put("text", text))))
            "Task sent to $to (id ${r.optString("id")}). The PC picks it up within a minute if it is on."
        } catch (e: SyncOffline) {
            "Offline: the task was not sent. Try again when the internet is back."
        } catch (e: SyncRefused) {
            "The server refused: ${e.message}"
        }
    }

    fun taskResult(context: Context, id: String): String {
        val v = KeyVault(context)
        if (!configured(v)) return "Sync is not set up."
        return try {
            val r = transport(v).call("GET", "/tasks/$id", null)
            if (r.optString("state") != "done") "Not done yet: the PC has not picked it up."
            else (SyncCrypto.open(key(v), SyncCrypto.RESULT_AAD, "result", r.optString("result"))?.optString("text") ?: "The result could not be read (different passphrase?)").let { (if (r.optBoolean("ok")) "Done: " else "Failed: ") + it }
        } catch (e: SyncOffline) {
            "Offline: can't check right now."
        } catch (e: SyncRefused) {
            "The server refused: ${e.message}"
        }
    }

    /** Uploads the same encrypted backup as the file backup, protected by the sync passphrase. */
    fun uploadBackup(context: Context): String {
        val v = KeyVault(context)
        if (!configured(v)) return "Sync is not set up."
        return try {
            val bytes = app.shilex.android.health.Backup.snapshot(context, (v.read(PASS) ?: "").toCharArray())
            val r = transport(v).call("PUT", "/backup", JSONObject().put("blob", java.util.Base64.getEncoder().encodeToString(bytes)))
            "Backup uploaded (${r.optInt("versions")} versions kept on your server, encrypted)."
        } catch (e: SyncOffline) {
            "Offline: the backup was not uploaded."
        } catch (e: SyncRefused) {
            "The server refused: ${e.message}"
        } catch (e: Exception) {
            "The backup failed: ${e.javaClass.simpleName}"
        }
    }

    /** Replaces the phone's personal data with the newest cloud backup. Only from the Settings button, never by voice. */
    fun restoreBackup(context: Context): String {
        val v = KeyVault(context)
        if (!configured(v)) return "Sync is not set up."
        return try {
            val r = transport(v).call("GET", "/backup/latest", null)
            val bytes = java.util.Base64.getDecoder().decode(r.optString("blob"))
            val n = app.shilex.android.health.Backup.restore(context, bytes, (v.read(PASS) ?: "").toCharArray())
            if (n == null) "The backup could not be opened (different passphrase?)." else "Restored $n groups of data from the cloud backup."
        } catch (e: SyncOffline) {
            "Offline: nothing was restored."
        } catch (e: SyncRefused) {
            "The server refused or has no backup yet (${e.message})."
        } catch (e: Exception) {
            "The restore failed: ${e.javaClass.simpleName}"
        }
    }
}
