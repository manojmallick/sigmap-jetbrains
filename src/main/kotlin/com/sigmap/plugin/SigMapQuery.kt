package com.sigmap.plugin

import com.google.gson.JsonParser
import java.util.concurrent.TimeUnit

/** One ranked file from `--query <text> --json`. */
data class QueryResult(
    val rank: Int,
    val file: String,
    val score: Double,
    val sigs: List<String>,
    val tokens: Int,
    val previewSignature: String? = null,
)

/**
 * Runs SigMap's ranked retrieval (`--query <text> --json --top N`) through a
 * resolved command. Pure argument building and JSON parsing are separated out
 * for unit testing; [run] is blocking and must be called from a pooled thread.
 */
object SigMapQuery {

    const val DEFAULT_TOP = 10
    private const val TIMEOUT_SECONDS = 15L
    private val queryStopWords = setOf(
        "a", "an", "and", "are", "as", "at", "by", "do", "does", "for", "from", "how", "in", "is", "it",
        "me", "of", "on", "or", "show", "the", "to", "what", "where", "which", "with", "why",
    )

    fun buildArgs(command: GenContextLocator.Command, text: String, top: Int): List<String> =
        listOf(command.exe) + command.params + listOf("--query", text, "--json", "--top", top.toString())

    fun parseResults(json: String): List<QueryResult> = try {
        val root = JsonParser.parseString(json).asJsonObject
        root.getAsJsonArray("results")?.mapNotNull { el ->
            val o = el.asJsonObject
            val file = o.get("file")?.asString ?: return@mapNotNull null
            QueryResult(
                rank = o.get("rank")?.asInt ?: 0,
                file = file,
                score = o.get("score")?.asDouble ?: 0.0,
                sigs = o.getAsJsonArray("sigs")?.mapNotNull { runCatching { it.asString }.getOrNull() } ?: emptyList(),
                tokens = o.get("tokens")?.asInt ?: 0,
                previewSignature = o.get("previewSignature")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString,
            )
        } ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    /** Pick the signature with the strongest lexical overlap with the query; keep the first as a fallback. */
    fun relevantSignature(signatures: List<String>, query: String): String? {
        if (signatures.isEmpty()) return null
        val queryTerms = Regex("[\\p{L}\\p{N}_]+")
            .findAll(query.lowercase())
            .map { it.value }
            .filter { it.length >= 3 && it !in queryStopWords }
            .toSet()
        if (queryTerms.isEmpty()) return signatures.first()

        var bestSignature: String? = null
        var bestScore = 0
        signatures.forEach { signature ->
            val expanded = signature.replace(Regex("([a-z0-9])([A-Z])")) { match ->
                match.groupValues[1] + " " + match.groupValues[2]
            }
            val signatureTerms = Regex("[\\p{L}\\p{N}_]+")
                .findAll(expanded.lowercase())
                .map { it.value }
                .toSet()
            val score = queryTerms.fold(0) { total, term ->
                total + when {
                    term in signatureTerms -> 2
                    signatureTerms.any { it.startsWith(term) || (term.length >= 4 && term.startsWith(it)) } -> 1
                    else -> 0
                }
            }
            if (score > bestScore) {
                bestSignature = signature
                bestScore = score
            }
        }
        return bestSignature ?: signatures.first()
    }

    /** Blocking, bounded query. Returns [] on any failure. */
    fun run(projectPath: String, command: GenContextLocator.Command, text: String, top: Int = DEFAULT_TOP): List<QueryResult> {
        return try {
            val proc = SigMapProcess.start(command, listOf("--query", text, "--json", "--top", top.toString()), projectPath)
            if (!proc.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                proc.destroyForcibly()
                return emptyList()
            }
            if (proc.exitValue() != 0) return emptyList()
            parseResults(proc.inputStream.bufferedReader().readText())
        } catch (_: Exception) {
            emptyList()
        }
    }
}
