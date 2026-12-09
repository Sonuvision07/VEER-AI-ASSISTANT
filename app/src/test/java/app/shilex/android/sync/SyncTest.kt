package app.shilex.android.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun vectors(): JSONObject = JSONObject(SyncTest::class.java.getResource("/sync-vectors.json")!!.readText())

/** What a device holds, plus the same adapter contract the real phone code follows. */
private class FakeAdapter : SyncAdapter {
    override val owned = setOf("note", "knowledge", "profile", "routine")
    val data = linkedMapOf<String, Local>()
    fun note(text: String, project: String = "", at: Long = 1L) { data[SyncRules.noteId(project, text)] = Local(SyncRules.noteId(project, text), "note", JSONObject().put("text", text).put("project", project).put("at", at)) }
    fun knowledge(title: String, text: String) { data[SyncRules.knowledgeId("", title)] = Local(SyncRules.knowledgeId("", title), "knowledge", JSONObject().put("title", title).put("text", text).put("project", "").put("at", 1L)) }
    fun removeNote(text: String) { data.remove(SyncRules.noteId("", text)) }
    override fun snapshot() = data.values.toList()
    override fun apply(effects: List<Effect>) {
        for (e in effects) when (e) {
            is Effect.Put -> data[e.id] = Local(e.id, e.kind, e.payload)
            is Effect.Delete -> data.remove(e.id)
        }
    }
}

/** The same rule as cloud/store.js: one stored version per id, the winner by (time, device), a cursor that grows. */
private class FakeServer(val offline: Boolean = false) {
    val items = linkedMapOf<String, Pair<SyncItem, Long>>()
    var seq = 0L
    fun transport() = object : SyncTransport {
        override fun sync(since: Long, changes: List<SyncItem>): SyncAnswer {
            if (offline) throw SyncOffline("no route")
            val rejected = ArrayList<SyncItem>()
            for (c in changes) {
                val cur = items[c.id]?.first
                if (cur != null && cur.ts == c.ts && cur.dev == c.dev) continue
                if (SyncRules.wins(Meta(c.kind, c.ts, c.dev, c.del, ""), cur?.let { Meta(it.kind, it.ts, it.dev, it.del, "") })) items[c.id] = c to ++seq else rejected += cur!!
            }
            val out = items.values.filter { it.second > since }.sortedBy { it.second }.map { it.first }
            return SyncAnswer(rejected, out, seq, false)
        }
    }
}

private class MemState : SyncStateStore {
    var state = SyncState()
    override fun load() = state
    override fun save(state: SyncState) { this.state = state }
}

class SyncTest {
    private val key = SyncCrypto.deriveKey("correct horse battery".toCharArray(), "sonu")

    private fun engine(a: FakeAdapter, s: FakeServer, st: MemState, dev: String, k: javax.crypto.spec.SecretKeySpec = key, clock: () -> Long) =
        SyncEngine(a, s.transport(), st, k, dev, clock)

    @Test fun mergeVectorsMatchTheOtherPlatforms() {
        val rows = vectors().getJSONArray("merge")
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            fun meta(o: JSONObject) = Meta("note", o.getLong("ts"), o.getString("dev"), o.getBoolean("del"), "")
            assertEquals(r.getString("name"), r.getBoolean("aWins"), SyncRules.wins(meta(r.getJSONObject("a")), if (r.isNull("b")) null else meta(r.getJSONObject("b"))))
        }
    }

    @Test fun idsMatchTheOtherPlatforms() {
        val rows: JSONArray = vectors().getJSONArray("ids")
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val got = when (r.getString("kind")) {
                "note" -> SyncRules.noteId(r.getString("project"), r.getString("text"))
                "knowledge" -> SyncRules.knowledgeId(r.getString("project"), r.getString("title"))
                "profile" -> SyncRules.profileId(r.getString("text"))
                else -> SyncRules.routineId(r.getString("name"))
            }
            assertEquals(r.toString(), r.getString("id"), got)
        }
    }

    @Test fun keyAndBlobMatchTheOtherPlatforms() {
        val v = vectors()
        val k = v.getJSONObject("key")
        val derived = SyncCrypto.deriveKey(k.getString("passphrase").toCharArray(), k.getString("account"))
        assertEquals(k.getString("keyHex"), derived.encoded.joinToString("") { "%02x".format(it) })
        val c = v.getJSONObject("cipher")
        val opened = SyncCrypto.open(derived, c.getString("id"), c.getString("kind"), c.getString("blob"))
        assertNotNull(opened)
        assertEquals(JSONObject(c.getString("plain")).toString(), opened.toString())
        // Other platforms may order JSON keys differently, so the bytes of a fresh blob can differ; what must hold is that each side opens the other's.
        assertEquals(opened.toString(), SyncCrypto.open(derived, c.getString("id"), c.getString("kind"), SyncCrypto.seal(derived, c.getString("id"), c.getString("kind"), opened!!))!!.toString())
    }

    @Test fun aBlobCannotBeMovedToAnotherItemOrOpenedWithAnotherPassphrase() {
        val blob = SyncCrypto.seal(key, "a", "note", JSONObject().put("text", "x"))
        assertNull(SyncCrypto.open(key, "b", "note", blob))
        assertNull(SyncCrypto.open(key, "a", "knowledge", blob))
        assertNull(SyncCrypto.open(SyncCrypto.deriveKey("wrong".toCharArray(), "sonu"), "a", "note", blob))
    }

    @Test fun twoDevicesConvergeIncludingDeletes() {
        val server = FakeServer()
        val phone = FakeAdapter(); val pc = FakeAdapter()
        val ps = MemState(); val cs = MemState()
        var t = 1000L
        val clock = { t++ }
        phone.note("Doodh lana"); phone.knowledge("GST steps", "file by the 20th")
        engine(phone, server, ps, "phone", clock = clock).syncOnce()
        engine(pc, server, cs, "pc", clock = clock).syncOnce()
        assertEquals(phone.data.keys, pc.data.keys)
        assertEquals(2, pc.data.size)

        pc.removeNote("Doodh lana")
        engine(pc, server, cs, "pc", clock = clock).syncOnce()
        engine(phone, server, ps, "phone", clock = clock).syncOnce()
        assertEquals(setOf(SyncRules.knowledgeId("", "GST steps")), phone.data.keys)
        assertEquals(phone.data.keys, pc.data.keys)
    }

    @Test fun theNewerEditWinsOnBothDevices() {
        val server = FakeServer()
        val phone = FakeAdapter(); val pc = FakeAdapter()
        val ps = MemState(); val cs = MemState()
        var t = 1000L
        val clock = { t++ }
        phone.knowledge("Plan", "v1")
        engine(phone, server, ps, "phone", clock = clock).syncOnce()
        engine(pc, server, cs, "pc", clock = clock).syncOnce()
        phone.knowledge("Plan", "phone edit")
        t = 5000; engine(phone, server, ps, "phone", clock = clock).syncOnce()
        pc.knowledge("Plan", "pc edit later")
        t = 9000; engine(pc, server, cs, "pc", clock = clock).syncOnce()
        engine(phone, server, ps, "phone", clock = clock).syncOnce()
        val id = SyncRules.knowledgeId("", "Plan")
        assertEquals("pc edit later", phone.data[id]!!.payload.getString("text"))
        assertEquals("pc edit later", pc.data[id]!!.payload.getString("text"))
    }

    @Test fun anOlderOfflineEditLosesWithoutBreakingAnything() {
        val server = FakeServer()
        val phone = FakeAdapter(); val pc = FakeAdapter()
        val ps = MemState(); val cs = MemState()
        phone.knowledge("Plan", "v1")
        engine(phone, server, ps, "phone") { 100 }.syncOnce()
        engine(pc, server, cs, "pc") { 200 }.syncOnce()
        pc.knowledge("Plan", "pc newer")
        engine(pc, server, cs, "pc") { 900 }.syncOnce()
        phone.knowledge("Plan", "phone older, made offline")
        engine(phone, server, ps, "phone") { 300 }.syncOnce()
        assertEquals("pc newer", phone.data[SyncRules.knowledgeId("", "Plan")]!!.payload.getString("text"))
    }

    @Test fun offlineChangesNothingAndTheWorkIsSentLater() {
        val phone = FakeAdapter(); val st = MemState()
        phone.note("kal doctor")
        val before = st.state
        val msg = SyncEngine(phone, FakeServer(offline = true).transport(), st, key, "phone") { 10 }.trySync()
        assertTrue(msg, msg.startsWith("offline"))
        assertEquals(before, st.state)
        assertEquals(1, phone.data.size)
        // Back online: the note goes out.
        val server = FakeServer()
        val r = engine(phone, server, st, "phone") { 20 }.syncOnce()
        assertEquals(1, r.sent)
        assertEquals(1, server.items.size)
    }

    @Test fun aServerRefusalIsReportedNotThrown() {
        val t = object : SyncTransport { override fun sync(since: Long, changes: List<SyncItem>): SyncAnswer = throw SyncRefused("server said 401") }
        val msg = SyncEngine(FakeAdapter(), t, MemState(), key, "phone") { 1 }.trySync()
        assertTrue(msg, msg.contains("refused"))
    }

    @Test fun aDeviceWithTheWrongPassphraseNeverAppliesTheData() {
        val server = FakeServer()
        val phone = FakeAdapter(); val other = FakeAdapter()
        phone.note("secret plan")
        engine(phone, server, MemState(), "phone") { 100 }.syncOnce()
        val wrong = SyncCrypto.deriveKey("not the passphrase".toCharArray(), "sonu")
        engine(other, server, MemState(), "pc", wrong) { 200 }.syncOnce()
        assertTrue(other.data.isEmpty())
        assertFalse(server.items.values.any { it.first.blob.contains("secret") })
    }

    @Test fun theServerOnlyEverHoldsCiphertext() {
        val server = FakeServer()
        val phone = FakeAdapter()
        phone.note("Mera bank PIN yaad rakhna 4821")
        engine(phone, server, MemState(), "phone") { 100 }.syncOnce()
        server.items.values.forEach { assertFalse(it.first.blob.contains("PIN")); assertFalse(it.first.blob.contains("4821")) }
    }

    @Test fun syncingTwiceSendsNothingNew() {
        val server = FakeServer(); val phone = FakeAdapter(); val st = MemState()
        phone.note("a"); phone.note("b")
        assertEquals(2, engine(phone, server, st, "phone") { 100 }.syncOnce().sent)
        assertEquals(0, engine(phone, server, st, "phone") { 200 }.syncOnce().sent)
    }
}
