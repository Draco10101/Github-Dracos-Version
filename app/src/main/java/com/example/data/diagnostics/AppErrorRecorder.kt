package com.example.data.diagnostics

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class ErrorSeverity(val label: String) {
    CRITICAL("Critical"),
    HIGH("High"),
    MEDIUM("Medium"),
    LOW("Low"),
    INFO("Info")
}

enum class ErrorSource(val label: String) {
    FIRESTORE("Firestore"),
    AI_ENGINE("AI Engine"),
    NETWORK("Network"),
    VOICE("Voice"),
    MANUAL_FINDING("Research Finding"),
    APP_RUNTIME("Runtime")
}

data class BugTriageAnalysis(
    val severity: String,
    val likelyRootCause: String,
    val impactSummary: String,
    val reproductionChecklist: List<String>,
    val remediationSteps: List<String>,
    val reportMarkdown: String
)

data class CapturedErrorEvent(
    val id: String = UUID.randomUUID().toString().take(12),
    val timestampMs: Long = System.currentTimeMillis(),
    val severity: ErrorSeverity,
    val source: ErrorSource,
    val title: String,
    val detail: String,
    val targetPath: String = "",
    val category: String = "General",
    val reproSteps: String = "",
    val aiTriage: BugTriageAnalysis? = null
)

object AppErrorRecorder {

    private const val MAX_EVENTS = 100
    private val _events = MutableStateFlow<List<CapturedErrorEvent>>(emptyList())
    val events: StateFlow<List<CapturedErrorEvent>> = _events.asStateFlow()

    private val bearerRegex = Regex("(?i)(bearer\\s+)[a-zA-Z0-9\\-._~+/]+=*")
    private val secretParamRegex = Regex("(?i)(password|passwd|secret|api[_-]?key|token|id[_-]?token)\\s*[:=]\\s*[^\\s,&}\"']+")
    private val googleKeyRegex = Regex("AIza[0-9A-Za-z\\-_]{20,}")

    fun sanitizeSensitiveText(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(bearerRegex, "$1[REDACTED]")
            .replace(secretParamRegex, "$1=[REDACTED]")
            .replace(googleKeyRegex, "[REDACTED_KEY]")
    }

    fun record(
        severity: ErrorSeverity,
        source: ErrorSource,
        title: String,
        detail: String,
        targetPath: String = "",
        category: String = "General",
        reproSteps: String = ""
    ): CapturedErrorEvent {
        val event = CapturedErrorEvent(
            severity = severity,
            source = source,
            title = sanitizeSensitiveText(title.trim().ifBlank { "Captured Diagnostic Event" }).take(140),
            detail = sanitizeSensitiveText(detail.trim()).take(1600),
            targetPath = sanitizeSensitiveText(targetPath.trim()).take(220),
            category = category.trim().ifBlank { "General" }.take(60),
            reproSteps = sanitizeSensitiveText(reproSteps.trim()).take(1200)
        )
        _events.update { current ->
            (listOf(event) + current).take(MAX_EVENTS)
        }
        return event
    }

    fun attachAiTriage(eventId: String, analysis: BugTriageAnalysis) {
        val sanitized = analysis.copy(
            likelyRootCause = sanitizeSensitiveText(analysis.likelyRootCause),
            impactSummary = sanitizeSensitiveText(analysis.impactSummary),
            reproductionChecklist = analysis.reproductionChecklist.map { sanitizeSensitiveText(it) },
            remediationSteps = analysis.remediationSteps.map { sanitizeSensitiveText(it) },
            reportMarkdown = sanitizeSensitiveText(analysis.reportMarkdown)
        )
        _events.update { current ->
            current.map { event ->
                if (event.id == eventId) event.copy(aiTriage = sanitized) else event
            }
        }
    }

    fun remove(eventId: String) {
        _events.update { current -> current.filterNot { it.id == eventId } }
    }

    fun clearAll() {
        _events.value = emptyList()
    }

    fun buildMarkdownReport(
        events: List<CapturedErrorEvent>,
        firmwareSummary: String,
        serverOnline: Boolean,
        pendingSyncCount: Int
    ): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US)
        return buildString {
            appendLine("# CyberLab Diagnostic & Bug Report")
            appendLine()
            appendLine("- **Generated**: ${fmt.format(Date())}")
            appendLine("- **Account Server**: ${if (serverOnline) "ONLINE" else "STOPPED / OFFLINE"}")
            appendLine("- **Pending Sync Queue**: $pendingSyncCount")
            if (firmwareSummary.isNotBlank()) {
                appendLine("- **Device Firmware**: $firmwareSummary")
            }
            appendLine("- **Total Findings / Errors**: ${events.size}")
            appendLine()
            if (events.isEmpty()) {
                appendLine("_No runtime errors or research findings recorded._")
            } else {
                events.forEachIndexed { idx, ev ->
                    appendLine("## ${idx + 1}. [${ev.severity.label.uppercase(Locale.US)}] ${ev.title}")
                    appendLine("- **Source**: ${ev.source.label} • **Category**: ${ev.category}")
                    appendLine("- **Timestamp**: ${fmt.format(Date(ev.timestampMs))}")
                    if (ev.targetPath.isNotBlank()) {
                        appendLine("- **Target / Path**: `${ev.targetPath}`")
                    }
                    if (ev.detail.isNotBlank()) {
                        appendLine()
                        appendLine("**Details**:")
                        appendLine("```")
                        appendLine(ev.detail)
                        appendLine("```")
                    }
                    if (ev.reproSteps.isNotBlank()) {
                        appendLine()
                        appendLine("**Reproduction Steps**:")
                        appendLine(ev.reproSteps)
                    }
                    ev.aiTriage?.let { triage ->
                        appendLine()
                        appendLine("**AI Triage Analysis** (${triage.severity}):")
                        appendLine("- **Likely Root Cause**: ${triage.likelyRootCause}")
                        appendLine("- **Impact**: ${triage.impactSummary}")
                        if (triage.remediationSteps.isNotEmpty()) {
                            appendLine("- **Remediation**:")
                            triage.remediationSteps.forEach { step ->
                                appendLine("  - $step")
                            }
                        }
                    }
                    appendLine()
                }
            }
        }
    }

    fun buildJsonReport(
        events: List<CapturedErrorEvent>,
        firmwareSummary: String,
        serverOnline: Boolean,
        pendingSyncCount: Int
    ): String {
        val arr = JSONArray()
        events.forEach { ev ->
            val obj = JSONObject().apply {
                put("id", ev.id)
                put("timestampMs", ev.timestampMs)
                put("severity", ev.severity.name)
                put("source", ev.source.name)
                put("category", ev.category)
                put("title", ev.title)
                put("detail", ev.detail)
                put("targetPath", ev.targetPath)
                put("reproSteps", ev.reproSteps)
                ev.aiTriage?.let { triage ->
                    put(
                        "aiTriage",
                        JSONObject().apply {
                            put("severity", triage.severity)
                            put("likelyRootCause", triage.likelyRootCause)
                            put("impactSummary", triage.impactSummary)
                            put("reproductionChecklist", JSONArray(triage.reproductionChecklist))
                            put("remediationSteps", JSONArray(triage.remediationSteps))
                        }
                    )
                }
            }
            arr.put(obj)
        }
        return JSONObject().apply {
            put("generatedAtMs", System.currentTimeMillis())
            put("serverOnline", serverOnline)
            put("pendingSyncCount", pendingSyncCount)
            put("firmwareSummary", firmwareSummary)
            put("findingsCount", events.size)
            put("findings", arr)
        }.toString(2)
    }

    fun suggestedFileName(asJson: Boolean): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return if (asJson) "cyberlab_bug_report_$stamp.json" else "cyberlab_bug_report_$stamp.md"
    }

    fun writeReportToStream(outputStream: OutputStream, content: String) {
        outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.write(content)
            writer.flush()
        }
    }

    fun exportReportToCacheFile(
        context: Context,
        content: String,
        fileName: String
    ): Uri {
        val dir = File(context.cacheDir, "bug_reports").apply { mkdirs() }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
            .ifBlank { "cyberlab_bug_report.md" }
        val file = File(dir, safeName)
        file.writeText(content, Charsets.UTF_8)
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }
}
