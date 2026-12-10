package com.sigmap.plugin

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class SigMapCliResult(
    val exitCode: Int?,
    val stdout: String,
    val stderr: String,
    val json: JsonElement?,
    val error: String? = null,
)

data class DoctorCheck(
    val id: String,
    val label: String,
    val status: String,
    val detail: String,
    val fix: String,
)

data class ReviewFinding(
    val type: String,
    val file: String,
    val severity: String,
    val message: String,
)

data class ArchitectureModule(
    val name: String,
    val files: Int,
    val tokens: Int,
    val keyFiles: List<String>,
)

data class VerificationIssue(
    val type: String,
    val severity: String,
    val line: Int,
    val message: String,
    val evidence: String,
    val suggestion: String,
)

enum class ReviewMode(val label: String) {
    WORKTREE("Working tree"),
    STAGED("Staged only"),
    BRANCH("Branch vs base");

    override fun toString(): String = label
}

/** Machine-readable CLI operations used by both IDE Workbench implementations. */
object SigMapCli {
    private val streamReader = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "sigmap-cli-output").apply { isDaemon = true }
    }

    fun buildArgs(args: List<String>): List<String> = args.toList()

    fun reviewArgs(mode: ReviewMode, baseRef: String = ""): List<String> {
        val args = mutableListOf("review-pr", "--json")
        when (mode) {
            ReviewMode.WORKTREE -> args += "--worktree"
            ReviewMode.STAGED -> args += "--staged"
            ReviewMode.BRANCH -> baseRef.trim().takeIf { it.isNotEmpty() }?.let {
                args += listOf("--base", it)
            }
        }
        return args
    }

    fun parseJson(stdout: String): JsonElement? = try {
        val text = stdout.removePrefix("\uFEFF").trim()
        if (text.isEmpty()) null else JsonParser.parseString(text).takeIf { it.isJsonObject || it.isJsonArray }
    } catch (_: Exception) {
        null
    }

    fun parseVersion(stdout: String): String {
        val match = Regex("(?:SigMap\\s+)?v?([0-9]+\\.[0-9]+\\.[0-9]+(?:-[\\w.-]+)?)", RegexOption.IGNORE_CASE)
            .find(stdout.trim())
        return match?.groupValues?.getOrNull(1) ?: stdout.trim()
    }

    fun isSupportedVersion(version: String, minimum: String = "8.90.0"): Boolean {
        fun parts(value: String): List<Int>? {
            val match = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)(?:-[\\w.-]+)?$").matchEntire(value.trim()) ?: return null
            return (1..3).map { match.groupValues[it].toIntOrNull() ?: return null }
        }
        val actual = parts(version) ?: return false
        val required = parts(minimum) ?: return false
        for (index in 0..2) {
            if (actual[index] != required[index]) return actual[index] > required[index]
        }
        return !version.contains('-')
    }

    fun doctorChecks(json: JsonElement?): List<DoctorCheck> = try {
        json?.asJsonObject?.getAsJsonArray("checks")?.mapNotNull { element ->
            if (!element.isJsonObject) return@mapNotNull null
            val check = element.asJsonObject
            DoctorCheck(
                id = check.stringValue("id", "check"),
                label = check.stringValue("label", check.stringValue("id", "Check")),
                status = check.stringValue("status", "unknown"),
                detail = check.stringValue("detail", ""),
                fix = check.stringValue("fix", ""),
            )
        } ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    fun reviewFindings(json: JsonElement?): List<ReviewFinding> = try {
        json?.asJsonObject?.getAsJsonArray("findings")?.mapNotNull { element ->
            if (!element.isJsonObject) return@mapNotNull null
            val finding = element.asJsonObject
            val type = finding.stringValue("type", "finding")
            ReviewFinding(
                type = type,
                file = finding.stringValue("file", ""),
                severity = finding.stringValue("severity", "info"),
                message = finding.stringValue("message", finding.stringValue("detail", type)),
            )
        } ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    fun architectureModules(json: JsonElement?): List<ArchitectureModule> = try {
        json?.asJsonObject?.getAsJsonArray("modules")?.mapNotNull { element ->
            if (!element.isJsonObject) return@mapNotNull null
            val module = element.asJsonObject
            val files = module.getAsJsonArray("keyFiles")?.mapNotNull { value ->
                runCatching { value.asString }.getOrNull()
            } ?: emptyList()
            ArchitectureModule(
                name = module.stringValue("name", "Module"),
                files = module.intValue("files"),
                tokens = module.intValue("tokens"),
                keyFiles = files,
            )
        } ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    fun verificationIssues(json: JsonElement?): List<VerificationIssue> = try {
        json?.asJsonObject?.getAsJsonArray("issues")?.mapNotNull { element ->
            if (!element.isJsonObject) return@mapNotNull null
            val issue = element.asJsonObject
            val type = issue.stringValue("type", "verification")
            val evidence = issue.stringValue("ref", issue.stringValue("value", ""))
            val location = issue.stringValue("location", "")
            val line = issue.intValue("line").takeIf { it > 0 }
                ?: Regex("L(\\d+)", RegexOption.IGNORE_CASE).find(location)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: 1
            val confidence = issue.stringValue("confidence", "high").lowercase()
            val rawSeverity = issue.stringValue("severity", "").lowercase()
            val severity = when {
                rawSeverity in setOf("error", "warn", "warning", "info", "information") -> rawSeverity
                confidence == "medium" -> "warning"
                confidence == "low" -> "info"
                else -> "error"
            }
            VerificationIssue(
                type = type,
                severity = severity,
                line = line,
                message = issue.stringValue("message", type + if (evidence.isBlank()) "" else ": " + evidence),
                evidence = evidence,
                suggestion = issue.stringValue("suggestion", ""),
            )
        } ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    fun run(
        projectPath: String,
        command: GenContextLocator.Command,
        args: List<String>,
        timeoutSeconds: Long = 45,
    ): SigMapCliResult {
        var process: Process? = null
        try {
            process = SigMapProcess.start(command, buildArgs(args), projectPath)
            val outFuture = readAsync(process.inputStream)
            val errFuture = readAsync(process.errorStream)
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return SigMapCliResult(null, "", "", null, "SigMap command timed out after $timeoutSeconds seconds.")
            }
            val stdout = outFuture.get(5, TimeUnit.SECONDS)
            val stderr = errFuture.get(5, TimeUnit.SECONDS)
            val json = parseJson(stdout)
            val exitCode = process.exitValue()
            val expectsJson = args.any { it == "--json" }
            val error = when {
                json != null -> null
                exitCode != 0 || expectsJson -> {
                    val detail = stderr.trim().ifBlank {
                        stdout.trim().ifBlank { "SigMap returned no JSON output." }
                    }
                    "$detail (exit code $exitCode)"
                }
                else -> null
            }
            return SigMapCliResult(
                exitCode = exitCode,
                stdout = stdout,
                stderr = stderr,
                json = json,
                error = error,
            )
        } catch (e: Exception) {
            process?.destroyForcibly()
            return SigMapCliResult(null, "", "", null, e.message ?: "SigMap command failed.")
        }
    }

    private fun readAsync(stream: InputStream) = streamReader.submit(Callable {
        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    })

    private fun JsonObject.stringValue(key: String, fallback: String): String =
        get(key)?.takeUnless { it.isJsonNull }?.asString ?: fallback

    private fun JsonObject.intValue(key: String): Int =
        runCatching { get(key)?.asInt ?: 0 }.getOrDefault(0)
}
