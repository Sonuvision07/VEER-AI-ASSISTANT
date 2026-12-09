package app.shilex.android.brain.local

import android.content.Context
import app.shilex.android.brain.router.BrainRouter
import app.shilex.android.brain.router.Route
import app.shilex.android.data.KeyVault
import app.shilex.android.memory.MemorySearch
import app.shilex.android.memory.ProfileStore

/** The five layers of the independent brain on top of one Ollama server. Blocking: call off the main thread. */
object LocalBrain {
    fun configured(v: KeyVault) = BrainConfig.configured(v)

    fun client(v: KeyVault): OllamaClient? = BrainConfig.url(v)?.let { OllamaClient(it, v.read(BrainConfig.TOKEN)) }

    /** Fast or Reasoning brain, chosen from the prompt unless [deep]. Used by everything that used to call Gemini for text. */
    fun ask(v: KeyVault, prompt: String, deep: Boolean, system: String? = null): String {
        val c = client(v) ?: throw LocalBrainException("No local brain is set up")
        val big = LocalRules.deepFor(prompt, deep)
        // Code questions go to the coding model unless the job is already a big one.
        if (!big && BrainRouter.route(prompt) == Route.Coding) return c.chat(BrainConfig.codeModel(v), system, prompt)
        return c.chat(BrainConfig.modelFor(v, if (big) Layer.Reasoning else Layer.Fast), system, prompt)
    }

    /** One named layer. [context] is needed for the two retrieval layers (memory, knowledge). */
    fun layer(context: Context, v: KeyVault, layer: Layer, question: String): String {
        val c = client(v) ?: throw LocalBrainException("No local brain is set up")
        val model = BrainConfig.modelFor(v, layer)
        return when (layer) {
            Layer.Fast, Layer.Reasoning -> c.chat(model, LocalRules.systemPrompt(emptyList()), question)
            Layer.Planning -> c.chat(model, null, LocalRules.planPrompt(question))
            Layer.Memory -> {
                val hits = kotlinx.coroutines.runBlocking { MemorySearch.search(context, question, 6) }.map { it.text }
                if (hits.isEmpty()) "Mujhe iske baare me kuch yaad nahi hai." else c.chat(model, null, LocalRules.memoryPrompt(question, hits))
            }
            Layer.Knowledge -> {
                val found = kotlinx.coroutines.runBlocking { MemorySearch.search(context, question, 12) }.map { (it.title?.let { t -> "$t: " } ?: "") + it.text }
                if (found.isEmpty()) return LocalRules.NOT_IN_KNOWLEDGE
                // Meaning-search on the home server: the question and the candidates are embedded there, nothing is stored.
                val vectors = c.embed(BrainConfig.embedModel(v), listOf(question) + found)
                val passages = if (vectors != null) LocalRules.rerank(found, vectors) else found.take(5)
                c.chat(model, null, LocalRules.knowledgePrompt(question, passages))
            }
        }
    }

    /** What a spoken question gets in the local-only modes: the profile and memory are added, the layer is picked from the words. */
    fun chat(context: Context, v: KeyVault, text: String, history: List<Pair<String, String>>): String {
        val c = client(v) ?: throw LocalBrainException("No local brain is set up")
        val route = BrainRouter.route(text)
        val layer = when (route) {
            Route.Memory -> Layer.Memory
            Route.Knowledge -> Layer.Knowledge
            Route.Planning -> Layer.Planning
            Route.Reasoning, Route.Research -> Layer.Reasoning
            else -> Layer.Fast
        }
        if (layer == Layer.Memory || layer == Layer.Knowledge || layer == Layer.Planning) return layer(context, v, layer, text)
        val facts = runCatching { ProfileStore.get(context).facts() }.getOrDefault(emptyList())
        val model = if (route == Route.Coding) BrainConfig.codeModel(v) else BrainConfig.modelFor(v, layer)
        val answer = c.chat(model, LocalRules.systemPrompt(facts), text, history.takeLast(6))
        return if (route == Route.Research) "(Local brain, no live web: may be out of date)\n$answer" else answer
    }
}

/** The short spoken conversation of the local-only modes. Never throws: a failure is a sentence the user hears. */
object LocalChat {
    private val history = ArrayDeque<Pair<String, String>>()

    @Synchronized fun size(): Int = history.size

    fun localOnly(context: Context): Boolean = KeyVault(context).let { BrainConfig.configured(it) && BrainConfig.mode(it) != BrainMode.Hybrid }

    fun available(context: Context): Boolean = BrainConfig.configured(KeyVault(context))

    @Synchronized
    fun reply(context: Context, text: String): String = try {
        val answer = LocalBrain.chat(context, KeyVault(context), text, history.toList())
        history.addLast(text.take(300) to answer.take(600))
        while (history.size > 6) history.removeFirst()
        answer
    } catch (e: LocalBrainException) {
        "Mere apne server se jawab nahi aaya: ${e.message}."
    }
}
