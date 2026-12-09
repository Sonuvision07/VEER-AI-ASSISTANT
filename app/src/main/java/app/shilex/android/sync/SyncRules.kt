package app.shilex.android.sync

import org.json.JSONObject
import java.security.MessageDigest

/** One synced thing as the server stores it. [blob] is ciphertext (empty for a delete). */
data class SyncItem(val id: String, val kind: String, val ts: Long, val dev: String, val del: Boolean, val blob: String = "")

/** What this device last knew about an item, so a local change can be told from "nothing happened". */
data class Meta(val kind: String, val ts: Long, val dev: String, val del: Boolean, val hash: String)

data class SyncState(val cursor: Long = 0, val items: Map<String, Meta> = emptyMap())

/** A local item in the form that is shared. [payload] must be built the same way every time (same keys, same order). */
class Local(val id: String, val kind: String, val payload: JSONObject)

sealed interface Effect {
    data class Put(val id: String, val kind: String, val payload: JSONObject) : Effect
    data class Delete(val id: String, val kind: String) : Effect
}

/**
 * The rules every VEER platform shares (phone, PC, server; checked against the same test vectors).
 * Items are encrypted on the device; the merge works on (time, device) only, so the server never needs to read anything.
 */
object SyncRules {
    /** The higher time wins, then the higher device name. The identical version is not a win (keep what is stored). */
    fun wins(a: Meta, b: Meta?): Boolean = b == null || if (a.ts != b.ts) a.ts > b.ts else a.dev > b.dev

    fun itemId(kind: String, vararg parts: String): String =
        MessageDigest.getInstance("SHA-256").digest((listOf(kind) + parts).joinToString("\n").toByteArray()).joinToString("") { "%02x".format(it) }.take(32)

    fun noteId(project: String, text: String) = itemId("note", project, text)
    fun knowledgeId(project: String, title: String) = itemId("knowledge", project, title)

    /** "name: Sonu" is one fact per key (a new value replaces it); other facts are identified by their text. */
    fun profileId(fact: String): String {
        val i = fact.indexOf(':')
        val key = if (i in 2..30) fact.substring(0, i).trim().lowercase().takeIf { it.isNotEmpty() } else null
        return if (key != null) itemId("profile", key) else itemId("profile", fact.trim().lowercase())
    }

    fun routineId(name: String) = itemId("routine", name.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim())

    fun hash(payload: JSONObject): String = MessageDigest.getInstance("SHA-256").digest(payload.toString().toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

    /**
     * What changed here since the last sync, found by comparing with the remembered state (so it needs no network and can wait offline).
     * [seal] encrypts a payload for its id and kind. Only items of [owned] kinds are considered, so kinds this device doesn't hold are never deleted.
     */
    fun localChanges(snapshot: List<Local>, state: SyncState, owned: Set<String>, dev: String, now: Long, seal: (Local) -> String): Pair<List<SyncItem>, SyncState> {
        val items = state.items.toMutableMap()
        val out = ArrayList<SyncItem>()
        val seen = HashSet<String>()
        for (l in snapshot) {
            seen += l.id
            val h = hash(l.payload)
            val st = items[l.id]
            if (st == null || st.del || st.hash != h) {
                val ts = maxOf(now, (st?.ts ?: -1) + 1)
                items[l.id] = Meta(l.kind, ts, dev, false, h)
                out += SyncItem(l.id, l.kind, ts, dev, false, seal(l))
            }
        }
        for ((id, st) in state.items) {
            if (st.kind in owned && !st.del && id !in seen) {
                val ts = maxOf(now, st.ts + 1)
                items[id] = Meta(st.kind, ts, dev, true, st.hash)
                out += SyncItem(id, st.kind, ts, dev, true)
            }
        }
        return out to state.copy(items = items)
    }

    /** The effect of a remote item on this device, or null when it changes nothing here. The new state is NOT returned: the caller rehashes from what it now holds. */
    fun remoteEffect(remote: SyncItem, state: SyncState, owned: Set<String>, open: (SyncItem) -> JSONObject?): Effect? {
        if (remote.kind !in owned) return null
        val mine = state.items[remote.id]
        if (mine != null && mine.ts == remote.ts && mine.dev == remote.dev) return null
        if (!wins(Meta(remote.kind, remote.ts, remote.dev, remote.del, ""), mine)) return null
        if (remote.del) return Effect.Delete(remote.id, remote.kind)
        val payload = open(remote) ?: return null // wrong passphrase or tampered: never applied
        return Effect.Put(remote.id, remote.kind, payload)
    }
}
