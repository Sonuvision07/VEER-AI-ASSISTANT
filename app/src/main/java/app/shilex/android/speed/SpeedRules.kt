package app.shilex.android.speed

/** The things VEER promises to be quick at, with the targets from the plan. Targets, not claims: [Meter] shows what really happened. */
enum class Op(val label: String, val targetMs: Long?) {
    SimpleCommand("Simple command", 500),
    MemoryRetrieval("Local memory retrieval", 500),
    FirstToken("First streamed AI response", 2_000),
    LocalAnswer("Normal local answer", 5_000),
    Reasoning("Complex reasoning", 15_000),
    MultiStep("Multi-step task", null),
}

class Stat(val op: Op, val n: Int, val p50: Long, val p95: Long, val max: Long) {
    /** Null when the op has no time target (multi-step tasks are judged by completion, not by a clock). */
    val met: Boolean? get() = op.targetMs?.let { p95 <= it }

    fun line(): String {
        val t = op.targetMs?.let { "target P95 ${fmt(it)}" } ?: "target: task completion"
        val verdict = when (met) { true -> "met"; false -> "NOT met"; null -> "-" }
        return "${op.label}: P50 ${fmt(p50)}, P95 ${fmt(p95)}, max ${fmt(max)} over $n runs ($t, $verdict)"
    }

    private fun fmt(ms: Long) = if (ms >= 1000) "%.1f s".format(ms / 1000.0) else "$ms ms"
}

object Percentile {
    /** Nearest-rank percentile (q in 0..100); null with no samples. */
    fun of(samples: List<Long>, q: Double): Long? {
        if (samples.isEmpty()) return null
        val s = samples.sorted()
        val rank = Math.ceil(q / 100.0 * s.size).toInt().coerceIn(1, s.size)
        return s[rank - 1]
    }
}

/** Keeps the latest [window] timings per operation. Thread-safe. */
class Meter(private val window: Int = 200) {
    private val data = HashMap<Op, ArrayDeque<Long>>()

    @Synchronized fun record(op: Op, ms: Long) {
        val d = data.getOrPut(op) { ArrayDeque() }
        d.addLast(ms.coerceAtLeast(0))
        while (d.size > window) d.removeFirst()
    }

    @Synchronized fun stat(op: Op): Stat? {
        val s = data[op]?.toList().orEmpty()
        if (s.isEmpty()) return null
        return Stat(op, s.size, Percentile.of(s, 50.0)!!, Percentile.of(s, 95.0)!!, s.max())
    }

    fun report(): String = Op.entries.mapNotNull { stat(it)?.line() }.ifEmpty { listOf("No timings yet. They appear as you use VEER.") }.joinToString("\n")
}

/** The process-wide meter. Timings are kept in memory only and start again when the app restarts. */
object Perf {
    val meter = Meter()

    inline fun <T> time(op: Op, block: () -> T): T {
        val t0 = System.nanoTime()
        try {
            return block()
        } finally {
            meter.record(op, (System.nanoTime() - t0) / 1_000_000)
        }
    }

    fun record(op: Op, ms: Long) = meter.record(op, ms)
}

/** A small cache that forgets old entries by time and by count. Used for memory so repeat lookups cost nothing. */
class TtlCache<K : Any, V : Any>(private val max: Int, private val ttlMs: Long, private val clock: () -> Long = System::currentTimeMillis) {
    private class Entry<V>(val value: V, val at: Long)
    private val map = object : LinkedHashMap<K, Entry<V>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Entry<V>>) = size > max
    }

    @Synchronized fun get(key: K): V? {
        val e = map[key] ?: return null
        if (clock() - e.at > ttlMs) { map.remove(key); return null }
        return e.value
    }

    @Synchronized fun put(key: K, value: V) { map[key] = Entry(value, clock()) }
    @Synchronized fun clear() = map.clear()
    @Synchronized fun size() = map.size
}

/** Cuts a growing text into whole sentences so the first one can be spoken while the rest is still being written. */
object Sentences {
    private val END = Regex("""(?<=[.!?।])\s+|\n+""")

    /** (finished sentences, the unfinished tail). */
    fun split(buffer: String): Pair<List<String>, String> {
        val parts = buffer.split(END)
        if (parts.size <= 1) return emptyList<String>() to buffer
        return parts.dropLast(1).map { it.trim() }.filter { it.isNotEmpty() } to parts.last()
    }
}

/** Ollama streams one JSON object per line. */
object StreamLines {
    class Piece(val text: String, val done: Boolean)

    fun parse(line: String): Piece? = runCatching {
        if (line.isBlank()) return null
        val o = org.json.JSONObject(line)
        Piece(o.optJSONObject("message")?.optString("content").orEmpty(), o.optBoolean("done"))
    }.getOrNull()
}

/** Which tool calls may run side by side: only plain reads that touch no screen, no files and no other tool's result. */
object ParallelPlan {
    val SAFE = setOf("get_current_datetime", "get_weather", "recall", "calculate", "memory_info", "brain_route", "brain_status", "brain_ask", "sync_status", "list_documents", "library_search", "library_check")

    /** Groups call indexes: neighbouring safe calls share a batch (run together); every other call is a batch alone, in order. */
    fun batches(names: List<String>, safe: Set<String> = SAFE): List<List<Int>> {
        val out = ArrayList<MutableList<Int>>()
        var lastSafe = false
        names.forEachIndexed { i, n ->
            val s = n in safe
            if (s && lastSafe) out.last().add(i) else out.add(mutableListOf(i))
            lastSafe = s
        }
        return out
    }
}

/** What this phone can comfortably do. Small phones keep the context short so the server answers sooner. */
enum class Tier(val numCtx: Int, val maxParallel: Int, val label: String) {
    Small(2048, 2, "small phone (under 4 GB RAM)"),
    Medium(3072, 3, "medium phone"),
    Large(4096, 4, "large phone (8 GB RAM or more)");
}

object HardwareRules {
    fun tier(ramMb: Long, cores: Int): Tier = when {
        ramMb < 4_000 || cores < 4 -> Tier.Small
        ramMb >= 7_500 && cores >= 8 -> Tier.Large
        else -> Tier.Medium
    }

    /**
     * Context size for the server call. A short question needs no long context, and a smaller one is measurably faster to start.
     * [historyChars] is what will be sent besides the question.
     */
    fun numCtx(tier: Tier, historyChars: Int): Int {
        val needed = 600 + historyChars / 3 // room for the prompt and for the answer
        return listOf(1024, 2048, 3072, 4096).firstOrNull { it >= needed }.let { it ?: 4096 }.coerceAtMost(tier.numCtx)
    }
}
