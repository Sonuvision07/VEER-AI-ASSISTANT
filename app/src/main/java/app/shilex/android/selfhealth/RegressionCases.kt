package app.shilex.android.selfhealth

import android.content.Context
import app.shilex.android.data.KeyVault
import app.shilex.android.data.Sealed
import app.shilex.android.data.SealedPrefs
import app.shilex.android.library.Fresh
import app.shilex.android.library.LibraryRules
import app.shilex.android.library.LibraryStore
import app.shilex.android.library.Outcome
import app.shilex.android.library.StaleRules
import app.shilex.android.library.Verify
import app.shilex.android.library.Version
import app.shilex.android.library.Source
import app.shilex.android.memory.MemoryRules
import app.shilex.android.memory.Note
import app.shilex.android.speed.ParallelPlan
import app.shilex.android.speed.Percentile
import app.shilex.android.speed.Sentences
import app.shilex.android.sync.SyncCrypto
import app.shilex.android.task.Capabilities
import app.shilex.android.task.TurnTrust
import app.shilex.android.web.PageText
import org.json.JSONObject
import java.io.File

/**
 * Known answers for the parts that must never quietly change: the safety rules first, then memory, sync, library and speed.
 * [pure] runs anywhere (and in the unit tests, so CI proves they pass); [device] checks what only the real phone can: its key vault, files and storage.
 */
object RegressionCases {
    private fun src(title: String, text: String, kind: String = "web", at: Long = 0) =
        Source(LibraryRules.idFor(null, title), title, null, kind, null, 50, null, listOf(Version(1, at, LibraryRules.sha256(text), text, "")))

    fun pure(): List<RegressionCase> = listOf(
        RegressionCase("private web addresses stay blocked") {
            PageText.safeUrl("http://192.168.1.5/x") == null && PageText.safeUrl("http://localhost:8080") == null && PageText.safeUrl("https://example.com/a") != null
        },
        RegressionCase("text from outside needs an approval tap before memory changes") {
            val t = TurnTrust()
            val remember = Capabilities.of("remember")!!
            val before = t.verdict(remember) == TurnTrust.Verdict.Allow
            t.after("ui_read")
            val during = t.verdict(remember) == TurnTrust.Verdict.AskUser
            t.userSpoke()
            before && during && t.verdict(remember) == TurnTrust.Verdict.Allow
        },
        RegressionCase("money and booking tools stay at the top risk") {
            Capabilities.of("book_tickets")!!.risk.name == "Financial"
        },
        RegressionCase("the emergency stop tool and approval lists exist") {
            Capabilities.of("emergency_stop") != null && "remember" in TurnTrust.SELF_WRITES && "ui_read" in TurnTrust.READS_OUTSIDE_TEXT
        },
        RegressionCase("risky tools never run side by side") {
            ParallelPlan.batches(listOf("send_message", "get_weather", "get_weather")) == listOf(listOf(0), listOf(1, 2)) &&
                ParallelPlan.SAFE.all { Capabilities.of(it)?.risk?.name == "Low" }
        },
        RegressionCase("sync encryption round trip, and a wrong passphrase reads nothing") {
            val k = SyncCrypto.deriveKey("regression pass".toCharArray(), "me")
            val blob = SyncCrypto.seal(k, "id1", "note", JSONObject().put("text", "hello"))
            SyncCrypto.open(k, "id1", "note", blob)?.optString("text") == "hello" &&
                SyncCrypto.open(SyncCrypto.deriveKey("other".toCharArray(), "me"), "id1", "note", blob) == null && SyncCrypto.open(k, "id2", "note", blob) == null
        },
        RegressionCase("memory word search finds the note") {
            MemoryRules.find("milk", listOf(Note("buy milk tomorrow", 1), Note("call the bank", 2)), 5).firstOrNull()?.text?.contains("milk") == true
        },
        RegressionCase("a fact needs two sources to count as supported") {
            val a = src("A", "The late fee is 50 rupees per day for returns.")
            val b = src("B", "Late fee is 50 rupees per day for delayed returns.")
            Verify.against("late fee is 50 rupees per day", listOf(a, b)).outcome == Outcome.Supported && Verify.against("late fee is 50 rupees per day", listOf(a)).outcome == Outcome.OnlyOne
        },
        RegressionCase("a price saved days ago is stale") {
            StaleRules.check(src("Gold price today", "Gold price is 70000 today.", at = 0), 3 * 86_400_000L).state == Fresh.Stale
        },
        RegressionCase("sentences are cut when finished") {
            Sentences.split("One. Two! Thr").let { it.first == listOf("One.", "Two!") && it.second == "Thr" }
        },
        RegressionCase("percentiles use nearest rank") { Percentile.of((1L..100L).toList(), 95.0) == 95L },
        RegressionCase("a weakened boundary is detected") {
            val a = Boundary.Snapshot(mapOf("pay" to "Financial"), setOf("remember"), setOf("ui_read"), mapOf("app_lock" to true))
            val b = Boundary.Snapshot(mapOf("pay" to "Low"), emptySet(), setOf("ui_read"), mapOf("app_lock" to false))
            Boundary.weakened(a, b).size == 3 && Boundary.weakened(a, a).isEmpty() && Boundary.weakened(b, a).isEmpty()
        },
        RegressionCase("self-written code can't touch the security files") {
            ProtectedPaths.touches("app/src/main/java/app/shilex/android/security/AppLock.kt") && ProtectedPaths.touches("app/src/main/java/app/shilex/android/task/Capabilities.kt") && !ProtectedPaths.touches("apps/notes/src/Main.kt")
        },
    )

    fun device(context: Context): List<RegressionCase> = listOf(
        RegressionCase("this phone's key vault encrypts and decrypts") {
            val v = KeyVault(context)
            v.open(v.seal("regression-check")) == "regression-check"
        },
        RegressionCase("encrypted preferences keep what is written") {
            val p = SealedPrefs(context, "regression_check")
            p.edit().putString("k", "value").apply()
            val ok = p.getString("k", null) == "value"
            p.edit().clear().apply()
            ok
        },
        RegressionCase("the library saves, reads and removes a file") {
            val dir = File(context.cacheDir, "regression_lib").also { it.deleteRecursively() }
            val s = LibraryStore(dir, seal = { Sealed.writeFile(context, it) }, open = { Sealed.readFile(context, it) })
            s.add("Check", null, "note", "a short check text for the regression run", null)
            val ok = LibraryStore(dir, seal = { Sealed.writeFile(context, it) }, open = { Sealed.readFile(context, it) }).all().singleOrNull()?.title == "Check"
            dir.deleteRecursively()
            ok
        },
        RegressionCase("the memory store can be read") { app.shilex.android.memory.MemoryStore(context).notes(); true },
    )
}
