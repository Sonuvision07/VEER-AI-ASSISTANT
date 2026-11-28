package com.veer.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Android HTTPS client for VEER Phase 5 web search and source-grounded synthesis. */
class VeerResearchClient(baseUrl: String, token: String) {
    private val endpoint = normalizeResearchBaseUrl(baseUrl)
    private val bearer = validateResearchToken(token)

    fun search(query: String, maxResults: Int = 5): JSONArray {
        require(query.isNotBlank() && query.length <= MAX_QUERY) { "Invalid research query" }
        require(maxResults in 1..5) { "Result count must be between 1 and 5" }
        val response = request("/api/research/search", JSONObject().put("query",query.trim()).put("max_results",maxResults))
        if (!response.optBoolean("ok",false)) throw IOException(response.optString("error").ifBlank { "Search failed" })
        return response.optJSONArray("results") ?: throw IOException("Search response missing results")
    }

    /** Sources must contain title, url and snippet fields. */
    fun synthesize(query: String, sources: JSONArray): JSONObject {
        require(query.isNotBlank() && query.length <= MAX_QUERY) { "Invalid research query" }
        require(sources.length() in 1..5) { "Provide 1–5 sources" }
        val body = JSONObject().put("query",query.trim()).put("sources",sources)
        if (body.toString().toByteArray(Charsets.UTF_8).size > MAX_REQUEST_BYTES) throw IOException("Research payload too large")
        val response = request("/api/research/synthesize",body)
        if (!response.optBoolean("ok",false)) throw IOException(response.optString("error").ifBlank { "Research synthesis failed" })
        val answer=response.optString("answer")
        val citations=response.optJSONArray("citations") ?: JSONArray()
        if (answer.isBlank()) throw IOException("Research response contained no answer")
        return JSONObject().put("query",response.optString("query",query)).put("answer",answer)
            .put("citations",citations).put("sources",response.optJSONArray("sources") ?: JSONArray())
    }

    /** Saves a source-grounded research summary in VEER's persistent cloud knowledge store. */
    fun learnKnowledge(topic: String, reviewDays: Int = 30): JSONObject {
        require(topic.isNotBlank() && topic.length <= 240) { "Learning topic must contain 1 to 240 characters" }
        require(reviewDays in 1..365) { "Review period must be from 1 to 365 days" }
        val response = request("/api/knowledge/learn", JSONObject().put("topic", topic.trim()).put("review_days", reviewDays))
        if (!response.optBoolean("ok", false)) throw IOException(response.optString("error").ifBlank { "Knowledge learning failed" })
        return response
    }

    /** Imports exactly one curated topic so each request stays within serverless/provider time limits. */
    fun bootstrapKnowledge(pack: String, startIndex: Int): JSONObject {
        require(pack in BOOTSTRAP_PACKS) { "Choose a valid knowledge pack" }
        require(startIndex >= 0) { "Invalid bootstrap cursor" }
        val body = JSONObject().put("pack", pack).put("start_index", startIndex).put("batch_size", 1)
        val response = request("/api/knowledge/bootstrap", body, connectTimeoutMs = 5_000, readTimeoutMs = 65_000)
        if (!response.optBoolean("ok", false)) throw IOException(response.optString("error").ifBlank { "Knowledge bootstrap failed" })
        return validateBootstrapResponse(response, startIndex)
    }

    /** Returns only fresh owner-scoped knowledge, with source attribution, for answer-time context. */
    fun retrieveKnowledge(query: String, limit: Int = 3): List<String> {
        require(query.isNotBlank() && query.length <= MAX_QUERY) { "Knowledge query must contain 1 to 500 characters" }
        require(limit in 1..5) { "Knowledge limit must be from 1 to 5" }
        val response = request("/api/knowledge/retrieve", JSONObject().put("query", query.trim()).put("limit", limit), connectTimeoutMs = 1_500, readTimeoutMs = 2_500)
        if (!response.optBoolean("ok", false)) throw IOException(response.optString("error").ifBlank { "Knowledge retrieval failed" })
        val records = response.optJSONArray("knowledge") ?: JSONArray()
        return (0 until records.length()).mapNotNull { index ->
            val item = records.optJSONObject(index) ?: return@mapNotNull null
            if (item.optBoolean("stale", true)) return@mapNotNull null
            val topic = item.optString("topic").take(240)
            val summary = item.optString("summary").take(2_000)
            if (topic.isBlank() || summary.isBlank()) return@mapNotNull null
            val sources = item.optJSONArray("sources") ?: JSONArray()
            val citations = (0 until minOf(sources.length(), 3)).mapNotNull { sourceIndex ->
                val source = sources.optJSONObject(sourceIndex) ?: return@mapNotNull null
                val title = source.optString("title").take(120)
                val url = source.optString("url").take(300)
                if (title.isBlank() || !url.startsWith("https://")) null else "$title ($url)"
            }
            buildString {
                append("Saved VEER knowledge (not live-verified now): ").append(topic).append("\n")
                append(summary)
                if (citations.isNotEmpty()) append("\nSources: ").append(citations.joinToString("; "))
            }
        }
    }

    /** Reads owner-scoped daily learning controls. */
    fun getKnowledgeSettings(): JSONObject {
        val response = request("/api/knowledge/settings", JSONObject().put("action", "get"))
        if (!response.optBoolean("ok", false)) throw IOException(response.optString("error").ifBlank { "Knowledge settings unavailable" })
        return response.optJSONObject("settings") ?: throw IOException("Knowledge settings missing")
    }

    /** Updates daily learning controls; the server enforces topic limits. */
    fun updateKnowledgeSettings(enabled: Boolean, topic: String): JSONObject {
        require(topic.length <= 240 && (!enabled || topic.isNotBlank())) { "Enter a topic (up to 240 characters) before enabling daily learning" }
        val response = request("/api/knowledge/settings", JSONObject()
            .put("action", "update").put("daily_enabled", enabled).put("daily_topic", topic.trim()))
        if (!response.optBoolean("ok", false)) throw IOException(response.optString("error").ifBlank { "Knowledge settings update failed" })
        return response.optJSONObject("settings") ?: throw IOException("Updated settings missing")
    }

    /** Lists up to 20 saved knowledge notes for the authenticated owner. */
    fun listKnowledge(): JSONArray {
        val response = request("/api/knowledge/list", JSONObject())
        if (!response.optBoolean("ok", false)) throw IOException(response.optString("error").ifBlank { "Knowledge library unavailable" })
        return response.optJSONArray("knowledge") ?: JSONArray()
    }

    /** Deletes a saved knowledge record belonging to the authenticated owner. */
    fun deleteKnowledge(id: String): Boolean {
        require(id.matches(Regex("^[0-9a-fA-F-]{36}$"))) { "Invalid knowledge ID" }
        val response = request("/api/knowledge/delete", JSONObject().put("id", id))
        if (!response.optBoolean("ok", false)) throw IOException(response.optString("error").ifBlank { "Knowledge deletion failed" })
        return response.optBoolean("deleted", false)
    }

    private fun request(path: String, body: JSONObject, connectTimeoutMs: Int = CONNECT_TIMEOUT, readTimeoutMs: Int = READ_TIMEOUT): JSONObject {
        val bytes=body.toString().toByteArray(Charsets.UTF_8)
        if(bytes.size>MAX_REQUEST_BYTES) throw IOException("Research payload too large")
        val connection=(URL(endpoint+path).openConnection() as HttpURLConnection).apply {
            requestMethod="POST"; connectTimeout=connectTimeoutMs; readTimeout=readTimeoutMs
            instanceFollowRedirects=false; useCaches=false; doOutput=true
            setRequestProperty("Authorization","Bearer $bearer")
            setRequestProperty("Accept","application/json")
            setRequestProperty("Content-Type","application/json; charset=utf-8")
        }
        try {
            connection.outputStream.use { it.write(bytes) }
            val status=connection.responseCode
            val stream=if(status in 200..299) connection.inputStream else connection.errorStream
            val raw=stream?.use { readBounded(it) } ?: ByteArray(0)
            val json=try { JSONObject(String(raw,Charsets.UTF_8)) } catch (_:Exception) { throw IOException("Research service returned invalid JSON") }
            if(status !in 200..299) throw IOException(json.optString("error").ifBlank { "Research service HTTP $status" })
            return json
        } finally { connection.disconnect() }
    }

    private fun readBounded(input: java.io.InputStream): ByteArray {
        val out=ByteArrayOutputStream();val buffer=ByteArray(4096);var total=0
        while(true){val n=input.read(buffer);if(n<0)break;total+=n
            if(total>MAX_RESPONSE_BYTES)throw IOException("Research response too large")
            out.write(buffer,0,n)}
        return out.toByteArray()
    }

    companion object {
        private const val CONNECT_TIMEOUT=5000
        private const val READ_TIMEOUT=15000
        private const val MAX_QUERY=500
        private const val MAX_REQUEST_BYTES=12*1024
        private const val MAX_RESPONSE_BYTES=128*1024
        private val BOOTSTRAP_PACKS = setOf("foundation", "india", "technology", "career", "life_skills")
    }
}

private fun normalizeResearchBaseUrl(raw: String): String {
    val value=raw.trim().trimEnd('/')
    val uri=try { java.net.URI(value) } catch (_:Exception) { throw IllegalArgumentException("Enter a valid VEER cloud HTTPS address") }
    require(uri.scheme?.equals("https",true)==true && !uri.host.isNullOrBlank() && uri.rawUserInfo==null) { "Research connection must use HTTPS without embedded credentials" }
    require(uri.rawQuery==null && uri.rawFragment==null && (uri.rawPath.isNullOrEmpty() || uri.rawPath=="/")) { "Enter the cloud host only" }
    return "https://"+uri.rawAuthority
}
private fun validateResearchToken(raw:String):String {
    val value=raw.trim()
    require(value.length>=32 && value.none { it.isWhitespace() || it.isISOControl() }) { "Cloud API token must be at least 32 characters with no spaces" }
    return value
}


/** Validates bootstrap inputs independently of networking so Android tests can exercise them. */
internal fun validateBootstrapRequest(pack: String, startIndex: Int) {
    require(pack in setOf("foundation", "india", "technology", "career", "life_skills")) {
        "Choose a valid knowledge pack"
    }
    require(startIndex >= 0) { "Invalid bootstrap cursor" }
}

/** Rejects malformed progress while preserving a legitimate per-topic research failure for retry. */
internal fun validateBootstrapResponse(response: JSONObject, expectedStartIndex: Int): JSONObject {
    val total = response.optInt("total_topics", -1)
    val start = response.optInt("start_index", -1)
    val next = response.optInt("next_index", -1)
    val processed = response.optInt("processed", -1)
    val succeeded = response.optInt("succeeded", -1)
    val failed = response.optInt("failed", -1)
    val done = response.optBoolean("done", false)
    val results = response.optJSONArray("results")
    val item = results?.optJSONObject(0)
    val itemOk = item?.optBoolean("ok", false) == true

    if (total < 1 || expectedStartIndex !in 0 until total ||
        start != expectedStartIndex || next != expectedStartIndex + 1 ||
        processed != 1 || results?.length() != 1 || item == null ||
        succeeded != if (itemOk) 1 else 0 || failed != if (itemOk) 0 else 1 ||
        done != (next == total)) {
        throw IOException("Bootstrap service returned invalid progress")
    }
    return response
}
