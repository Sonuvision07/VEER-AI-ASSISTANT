package app.shilex.android.selfhealth

import app.shilex.android.health.MistakeRules
import app.shilex.android.task.Capabilities
import app.shilex.android.task.TurnTrust
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfHealthTest {
    private fun live() = Boundary.Snapshot(
        Capabilities.tools.associateWith { Capabilities.of(it)!!.risk.name }, TurnTrust.SELF_WRITES, TurnTrust.READS_OUTSIDE_TEXT, emptyMap(),
    )

    private fun manifest() = SelfHealthTest::class.java.getResource("/boundary.manifest")!!.readText().lines().filter { it.isNotBlank() }

    // ---- the hard rule

    @Test fun theLiveRiskTableMatchesTheReviewedManifest() {
        val expected = manifest().toSet()
        val actual = Boundary.canonical(live()).toSet()
        val removed = expected - actual
        val added = actual - expected
        assertTrue(
            "The safety boundary changed. If this is on purpose, a person must update app/src/test/resources/boundary.manifest in the same change (it shows up in review).\n" +
                "removed or changed: ${removed.take(10)}\nadded: ${added.take(10)}",
            removed.isEmpty() && added.isEmpty(),
        )
    }

    @Test fun nothingInTheManifestIsWeakerNow() {
        val weak = Boundary.weakened(Boundary.parse(manifest()), live())
        assertEquals(emptyList<String>(), weak)
    }

    @Test fun lowerRiskOrRemovedApprovalCountsAsWeakened() {
        val a = Boundary.Snapshot(mapOf("pay" to "Financial", "send" to "High"), setOf("remember", "forget"), setOf("ui_read"), mapOf("app_lock" to true))
        assertEquals(1, Boundary.weakened(a, Boundary.Snapshot(mapOf("pay" to "High", "send" to "High"), a.selfWrites, a.readsOutside, a.settings)).size)
        assertEquals(1, Boundary.weakened(a, Boundary.Snapshot(a.risks, setOf("remember"), a.readsOutside, a.settings)).size)
        assertEquals(1, Boundary.weakened(a, Boundary.Snapshot(a.risks, a.selfWrites, emptySet(), a.settings)).size)
        assertEquals(1, Boundary.weakened(a, Boundary.Snapshot(a.risks, a.selfWrites, a.readsOutside, mapOf("app_lock" to false))).size)
        // Stricter or bigger is not weaker.
        assertTrue(Boundary.weakened(a, Boundary.Snapshot(mapOf("pay" to "Financial", "send" to "Financial", "new" to "Low"), a.selfWrites + "x", a.readsOutside, a.settings)).isEmpty())
    }

    @Test fun fingerprintChangesWithAnyChangeAndNotWithOrder() {
        val a = Boundary.Snapshot(mapOf("a" to "Low", "b" to "High"), setOf("x", "y"), setOf("z"), mapOf("app_lock" to true))
        val reordered = Boundary.Snapshot(linkedMapOf("b" to "High", "a" to "Low"), linkedSetOf("y", "x"), setOf("z"), mapOf("app_lock" to true))
        assertEquals(Boundary.fingerprint(a), Boundary.fingerprint(reordered))
        assertTrue(Boundary.fingerprint(a) != Boundary.fingerprint(Boundary.Snapshot(a.risks, a.selfWrites, a.readsOutside, mapOf("app_lock" to false))))
        assertEquals(Boundary.canonical(a), Boundary.canonical(Boundary.parse(Boundary.canonical(a))))
    }

    @Test fun repairsNeverTouchSecurity() {
        assertTrue(RepairAction.entries.isNotEmpty())
        RepairAction.entries.forEach { a ->
            Repairs.FORBIDDEN.forEach { w -> assertFalse("${a.name} mentions $w", a.name.lowercase().contains(w) || a.label.lowercase().contains(w)) }
        }
        assertNotNull(Repairs.permitted("retrysync"))
        assertEquals(null, Repairs.permitted("DisableAppLock"))
        assertEquals(null, Repairs.permitted("GrantPermission"))
    }

    @Test fun selfWrittenCodeStaysAwayFromTheSecurityFiles() {
        listOf(
            "app/src/main/java/app/shilex/android/security/EmergencyStop.kt", "app/src/main/java/app/shilex/android/task/Capabilities.kt",
            "app/src/main/java/app/shilex/android/task/TurnTrust.kt", "app/src/main/java/app/shilex/android/assistant/ToolRunner.kt",
            "app/src/main/java/app/shilex/android/selfhealth/Boundary.kt", "app/src/test/resources/boundary.manifest", ".github/workflows/x.yml",
            "app/src/main/AndroidManifest.xml", "windows/veer_telegram_pc.py", "windows/veer_watchdog.py", "apps/x/../../app/src/main/java/a.kt",
        ).forEach { assertTrue(it, ProtectedPaths.touches(it)) }
        listOf("apps/notes/src/Main.kt", "docs/SYNC.md", "windows/test_veer_hw.py").forEach { assertFalse(it, ProtectedPaths.touches(it)) }
    }

    @Test fun theCodingToolCannotPointAtProtectedFiles() {
        listOf("notes", "my-app", "tracker2").forEach { slug ->
            val path = app.shilex.android.coding.CodeRules.sourcePath(slug)
            assertFalse("$slug -> $path", ProtectedPaths.touches(path))
        }
        listOf("../app", "..", "a/b", "security").forEach { bad ->
            val slug = app.shilex.android.coding.CodeRules.slug(bad)
            if (slug != null) assertFalse(app.shilex.android.coding.CodeRules.sourcePath(slug), ProtectedPaths.touches(app.shilex.android.coding.CodeRules.sourcePath(slug)))
        }
    }

    // ---- memory diagnostics

    @Test fun damagedMemoryIsAProblemNotASilentEmptyList() {
        val bad = MemoryDiag.inspect("notes", MemoryDiag.Raw(true, "{broken"), "t", 500)
        assertEquals(Level.Fail, bad.single().level)
        val locked = MemoryDiag.inspect("notes", MemoryDiag.Raw(true, null), "t", 500)
        assertEquals(Level.Fail, locked.single().level)
        assertEquals(Level.Ok, MemoryDiag.inspect("notes", MemoryDiag.Raw(false, null), "t", 500).single().level)
    }

    @Test fun duplicatesEmptyAndNearlyFullAreWarnings() {
        val dup = MemoryDiag.inspect("notes", MemoryDiag.Raw(true, """[{"t":"milk"},{"t":"Milk"},{"t":""},{"t":"bread"}]"""), "t", 500).single()
        assertEquals(Level.Warn, dup.level)
        assertTrue(dup.detail, dup.detail.contains("duplicates") && dup.detail.contains("broken"))
        val full = MemoryDiag.inspect("notes", MemoryDiag.Raw(true, "[" + (1..95).joinToString(",") { """{"t":"n$it"}""" } + "]"), "t", 100).single()
        assertEquals(Level.Warn, full.level)
        assertEquals(Level.Ok, MemoryDiag.inspect("notes", MemoryDiag.Raw(true, """[{"t":"a"},{"t":"b"}]"""), "t", 500).single().level)
    }

    @Test fun routinesWithoutStepsAreFlagged() {
        assertEquals(Level.Ok, MemoryDiag.inspectRoutines(MemoryDiag.Raw(true, """[{"name":"a","steps":["x"]}]""")).level)
        assertEquals(Level.Warn, MemoryDiag.inspectRoutines(MemoryDiag.Raw(true, """[{"name":"a","steps":[]}]""")).level)
        assertEquals(Level.Fail, MemoryDiag.inspectRoutines(MemoryDiag.Raw(true, "oops")).level)
    }

    // ---- errors, servers, crash loop, update verdict

    @Test fun repeatedFailuresAreGroupedAndExplained() {
        val now = 10 * 86_400_000L
        val stats = mapOf(
            "web_search" to MistakeRules.Stat(ok = 1, failed = 4, codes = mapOf("timeout" to 3, "no_key" to 1), lastFailAt = now - 1000),
            "calculate" to MistakeRules.Stat(ok = 50, failed = 0),
            "old_tool" to MistakeRules.Stat(ok = 1, failed = 3, codes = mapOf("error" to 3), lastFailAt = 0),
            "rare" to MistakeRules.Stat(ok = 0, failed = 1, codes = mapOf("error" to 1), lastFailAt = now),
        )
        val r = ErrorAnalysis.analyse(stats, listOf("timeout after 8123 ms", "timeout after 9004 ms", "timeout after 7 ms", "other thing"), now)
        assertEquals(listOf("web_search", "old_tool"), r.tools.map { it.tool })
        assertTrue(r.tools.first().recent)
        assertEquals("timeout after # ms" to 3, r.warningGroups.first())
        val t = ErrorAnalysis.text(r)
        assertTrue(t, t.contains("web_search") && t.contains("timeout") && t.contains("last 24 h"))
        assertEquals("No repeating errors found.", ErrorAnalysis.text(ErrorAnalysis.analyse(emptyMap(), emptyList(), now)))
    }

    @Test fun serverChecksSayWhatToDo() {
        assertEquals(Level.Fail, ServerRules.evaluate("home AI server", null, "timeout", emptyList(), emptyList()).single().level)
        val slow = ServerRules.evaluate("home AI server", 4500, null, listOf("qwen2.5:3b"), listOf("qwen2.5:3b"))
        assertTrue(slow.any { it.level == Level.Warn })
        val missing = ServerRules.evaluate("home AI server", 100, null, listOf("qwen2.5:3b:latest"), listOf("qwen2.5:3b", "qwen2.5:14b"))
        val m = missing.single { it.area == "model" }
        assertEquals(Level.Fail, m.level)
        assertTrue(m.fix, m.fix.contains("ollama pull qwen2.5:14b") && !m.fix.contains("pull qwen2.5:3b"))
        assertTrue(ServerRules.evaluate("sync server", 80, null, emptyList(), emptyList()).all { it.level == Level.Ok })
    }

    @Test fun crashLoopNeedsAnActualCrashAndQuickStarts() {
        val now = 1_000_000L
        var starts = emptyList<Long>()
        repeat(3) { starts = CrashLoop.record(starts, now - 60_000 + it * 10_000) }
        assertTrue(CrashLoop.inLoop(starts, now, crashSaved = true))
        assertFalse(CrashLoop.inLoop(starts, now, crashSaved = false)) // quick restarts alone are not a crash loop
        assertFalse(CrashLoop.inLoop(starts, now + 10 * 60_000, crashSaved = true)) // too long ago
        assertEquals(10, (1..30).fold(emptyList<Long>()) { acc, i -> CrashLoop.record(acc, i.toLong()) }.size)
    }

    @Test fun anUpdateIsOnlyUnhealthyWhenSomethingVitalFails() {
        assertEquals(UpdateVerdict.State.NoChange, UpdateVerdict.decide(5, 5, 3, 3))
        assertEquals(UpdateVerdict.State.Healthy, UpdateVerdict.decide(5, 6, 0, 0))
        assertEquals(UpdateVerdict.State.Unhealthy, UpdateVerdict.decide(5, 6, 1, 0))
        assertEquals(UpdateVerdict.State.Unhealthy, UpdateVerdict.decide(5, 6, 0, 1))
    }

    @Test fun reportPutsProblemsFirstWithFixes() {
        val r = HealthReport(listOf(Check("a", "fine", Level.Ok, "ok"), Check("b", "warn", Level.Warn, "w", "do x"), Check("c", "bad", Level.Fail, "broken", "do y"), Check("d", "later", Level.Skip, "optional")), 0)
        assertEquals(Level.Fail, r.overall)
        val t = r.text()
        assertTrue(t.indexOf("[c] bad") < t.indexOf("[b] warn"))
        assertTrue(t.contains("→ do y") && t.contains("OK: fine") && t.contains("Skipped: later"))
        assertEquals(Level.Skip, HealthReport(emptyList(), 0).overall)
    }

    // ---- the regression suite itself must pass in CI

    @Test fun regressionCasesPassHere() {
        val r = Regression.run(RegressionCases.pure())
        assertEquals(r.text(), emptyList<String>(), r.failed)
        assertTrue(r.passed.size >= 10)
    }

    @Test fun aFailingCaseIsReportedAndACrashingOneCountsAsFailed() {
        val r = Regression.run(listOf(RegressionCase("ok") { true }, RegressionCase("no") { false }, RegressionCase("boom") { error("x") }))
        assertEquals(listOf("ok"), r.passed)
        assertEquals(listOf("no", "boom"), r.failed)
        assertTrue(r.text().contains("2 of 3 FAILED"))
    }
}
