package app.shilex.android.sync

import org.json.JSONArray
import org.json.JSONObject
import javax.crypto.spec.SecretKeySpec

/** No internet or no server: not an error for anything else on the phone. */
class SyncOffline(message: String) : Exception(message)

/** The server answered, but said no (wrong token, bad request). */
class SyncRefused(message: String) : Exception(message)

interface SyncTransport {
    /** POST /sync. Throws [SyncOffline] or [SyncRefused]. */
    fun sync(since: Long, changes: List<SyncItem>): SyncAnswer
}

class SyncAnswer(val rejected: List<SyncItem>, val changes: List<SyncItem>, val cursor: Long, val more: Boolean)

/** What this device shares. [owned] are the kinds it holds; [apply] must leave the device holding exactly what the effects say. */
interface SyncAdapter {
    val owned: Set<String>
    fun snapshot(): List<Local>
    fun apply(effects: List<Effect>)
}

interface SyncStateStore {
    fun load(): SyncState
    fun save(state: SyncState)
}

object SyncJson {
    fun items(a: JSONArray?): List<SyncItem> = (0 until (a?.length() ?: 0)).mapNotNull { i ->
        a!!.optJSONObject(i)?.let { o -> SyncItem(o.optString("id"), o.optString("kind"), o.optLong("ts"), o.optString("dev"), o.optBoolean("del"), o.optString("blob")) }?.takeIf { it.id.isNotEmpty() && it.ts > 0 }
    }

    fun toJson(i: SyncItem): JSONObject = JSONObject().put("id", i.id).put("kind", i.kind).put("ts", i.ts).put("dev", i.dev).put("del", i.del).apply { if (!i.del) put("blob", i.blob) }

    fun stateToJson(s: SyncState): String = JSONObject().put("cursor", s.cursor).put(
        "items",
        JSONObject().also { o -> s.items.forEach { (id, m) -> o.put(id, JSONObject().put("k", m.kind).put("ts", m.ts).put("d", m.dev).put("x", m.del).put("h", m.hash)) } },
    ).toString()

    fun stateFromJson(json: String?): SyncState = runCatching {
        val o = JSONObject(json ?: return SyncState())
        val items = o.optJSONObject("items") ?: JSONObject()
        SyncState(o.optLong("cursor"), items.keys().asSequence().associateWith { id -> items.getJSONObject(id).let { Meta(it.optString("k"), it.optLong("ts"), it.optString("d"), it.optBoolean("x"), it.optString("h")) } })
    }.getOrDefault(SyncState())
}

/**
 * One round of sync: find what changed here, send it, take what the server returns, apply it, remember the result.
 * The state is saved only after the server answered, so a lost connection loses nothing and the same changes are simply sent next time.
 */
class SyncEngine(
    private val adapter: SyncAdapter,
    private val transport: SyncTransport,
    private val store: SyncStateStore,
    private val key: SecretKeySpec,
    private val device: String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    class Result(val sent: Int, val received: Int) { override fun toString() = "synced: sent $sent, received $received" }

    fun syncOnce(): Result {
        var state = store.load()
        val (changes0, afterLocal) = SyncRules.localChanges(adapter.snapshot(), state, adapter.owned, device, clock()) { SyncCrypto.seal(key, it.id, it.kind, it.payload) }
        state = afterLocal
        var changes = changes0
        val sent = changes.size
        var received = 0
        var cursor = state.cursor
        repeat(MAX_PAGES) {
            val answer = transport.sync(cursor, changes)
            val effects = ArrayList<Effect>()
            val remotes = answer.rejected + answer.changes
            for (r in remotes) {
                val effect = SyncRules.remoteEffect(r, state, adapter.owned) { SyncCrypto.open(key, it.id, it.kind, it.blob) } ?: continue
                effects += effect
                // Remember the version now; the hash is filled in below from what the device really holds.
                state = state.copy(items = state.items + (r.id to Meta(r.kind, r.ts, r.dev, r.del, state.items[r.id]?.hash.orEmpty())))
            }
            if (effects.isNotEmpty()) {
                adapter.apply(effects)
                val now = adapter.snapshot().associateBy { it.id }
                state = state.copy(items = state.items.mapValues { (id, m) -> if (effects.any { (it as? Effect.Put)?.id == id } && now[id] != null) m.copy(hash = SyncRules.hash(now[id]!!.payload)) else m })
                received += effects.size
            }
            cursor = answer.cursor
            changes = emptyList()
            if (!answer.more) return finish(state, cursor, sent, received)
        }
        return finish(state, cursor, sent, received)
    }

    private fun finish(state: SyncState, cursor: Long, sent: Int, received: Int): Result {
        store.save(state.copy(cursor = cursor))
        return Result(sent, received)
    }

    /** Never throws: the phone works the same with or without this. */
    fun trySync(): String = try {
        syncOnce().toString()
    } catch (e: SyncOffline) {
        "offline: will sync when the server can be reached"
    } catch (e: SyncRefused) {
        "the sync server refused this phone (${e.message}); check the device name and token"
    } catch (e: Exception) {
        "sync error: ${e.javaClass.simpleName}"
    }

    private companion object { const val MAX_PAGES = 6 }
}
