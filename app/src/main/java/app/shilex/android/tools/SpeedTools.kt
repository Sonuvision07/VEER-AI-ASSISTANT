package app.shilex.android.tools

import app.shilex.android.brain.local.LocalRules
import app.shilex.android.brain.router.BrainRouter
import app.shilex.android.memory.MemoryRules
import app.shilex.android.memory.MemoryStore
import app.shilex.android.speed.HardwareRules
import app.shilex.android.speed.Op
import app.shilex.android.speed.Perf
import org.json.JSONObject

/** How fast VEER really is on this phone: measured timings against the targets, and a short on-device test. */
object SpeedTools {
    fun all(): List<PhoneTool> = listOf(Report)

    private object Report : PhoneTool {
        override val name = "speed_report"

        override fun declaration() = Schema.function(
            name,
            "Speed of VEER on this phone. report: real timings (P50, P95) of commands, memory lookups, first streamed words and local answers against the targets " +
                "(commands 0.5 s, memory 0.5 s, first words 2 s, local answer 5 s, reasoning 15 s; multi-step is judged by completion). measure: a quick test of memory lookup and routing on this phone. " +
                "hardware: the phone's tier and which models fit a server GPU. The targets are goals, not promises; say plainly when one is not met.",
            Schema.string("action", "report, measure or hardware.", required = true),
            Schema.integer("vram_gb", "For hardware: the server GPU memory in GB, to suggest models."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject = when (args.text("action").lowercase()) {
            "report" -> Results.done(Perf.meter.report())
            "measure" -> Results.done(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { measure(host) })
            "hardware" -> {
                val am = host.context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                val info = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
                val ramMb = info.totalMem / 1_000_000
                val cores = Runtime.getRuntime().availableProcessors()
                val tier = HardwareRules.tier(ramMb, cores)
                val gpu = args.optInt("vram_gb", 0).takeIf { it > 0 }?.let { v -> LocalRules.recommend(v).let { " For a server GPU with $v GB: fast ${it.first}, reasoning ${it.second}, embeddings ${it.third}." } }.orEmpty()
                Results.done("This phone: ${tier.label}, $ramMb MB RAM, $cores cores; calls to the local brain use up to ${tier.numCtx} tokens of context and at most ${tier.maxParallel} reads run together.$gpu")
            }
            else -> Results.failed("bad_action", "Use report, measure or hardware.")
        }

        private fun measure(host: ToolHost): String {
            val notes = MemoryStore(host.context).let { it.notes() }
            if (notes.isEmpty()) return "No notes saved, so there is nothing to time. Save a few notes and try again."
            val queries = notes.take(20).map { it.text.split(" ").take(3).joinToString(" ") }.ifEmpty { listOf("note") }
            val store = MemoryStore(host.context)
            fun lookups(): Long {
                val t0 = System.nanoTime()
                queries.forEach { MemoryRules.find(it, store.notes(), 5) }
                return (System.nanoTime() - t0) / 1_000_000
            }
            MemoryStore.invalidate()
            val cold = lookups() // the first one has to read and decode the stored notes
            val warm = lookups()
            val t0 = System.nanoTime()
            repeat(200) { BrainRouter.route("kal subah 7 baje meeting yaad dilana aur 25 * 4 kitna hota hai") }
            val route = (System.nanoTime() - t0) / 1_000_000.0 / 200
            Perf.record(Op.MemoryRetrieval, warm / queries.size)
            return "${notes.size} notes, ${queries.size} word lookups: first run (reads from storage) $cold ms in total, next run (cached) $warm ms in total, " +
                "about ${warm / queries.size} ms each. Routing a request takes about ${"%.2f".format(route)} ms. Meaning-search adds a network call and is not included here."
        }
    }
}
