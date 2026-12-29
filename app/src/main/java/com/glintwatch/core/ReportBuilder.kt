package com.glintwatch.core

import android.content.Context
import com.glintwatch.R
import com.glintwatch.i18n.UiMessage
import com.glintwatch.i18n.msg
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ReportSnapshot(
    val generatedAt: String,
    val deviceModel: String,
    val androidVersion: String,
    val envLabel: String,
    val ssid: String?,
    val localIp: String?,
    val summary: RiskSummary,
    val allFindings: List<Finding>,
    val moduleStates: Map<String, ModuleUiState>,
    val sweepChecked: Boolean,
    val sweepSummary: String?,
    val blacklistCount: Int,
    val whitelistCount: Int,
)

data class SavedReport(
    val fileName: String,
    val format: String, // "md" or "json"
    val sizeBytes: Long,
    val createdAt: Long,
)

object ReportBuilder {
    // 设备响应、规则名和模块摘要可以包含任意文本。导出前按字段重建公开视图。
    private fun ReportSnapshot.redacted(): ReportSnapshot {
        val findings = allFindings.map { finding ->
            val module = finding.module.takeIf { it in Modules.ORDER || it == "sweep" } ?: "other"
            Finding(
                key = "",
                severity = finding.severity,
                confidence = finding.confidence,
                title = if (finding.fromUserRule) msg(R.string.report_watchlist_match) else msg(R.string.report_independent_finding),
                detail = msg(R.string.report_redacted),
                module = module,
                fromUserRule = finding.fromUserRule,
            )
        }
        val states = moduleStates.filterKeys { it in Modules.ORDER }.mapValues { (id, state) ->
            ModuleUiState(
                id = id,
                title = when (id) {
                    Modules.WIFI -> msg(R.string.report_wi_fi_networks)
                    Modules.BLE -> msg(R.string.report_bluetooth_broadcasts)
                    Modules.LAN -> msg(R.string.report_lan_devices)
                    Modules.CELL -> msg(R.string.report_cell_towers)
                    Modules.MAG -> msg(R.string.common_magnetic)
                    Modules.IR -> msg(R.string.report_ir_and_reflections)
                    else -> id
                },
                available = state.available,
                running = state.running,
                tick = state.tick,
                statusMessage = when {
                    !state.available -> UiMessage(R.string.report_unavailable)
                    state.running -> UiMessage(R.string.report_running)
                    state.tick > 0 -> UiMessage(R.string.report_checked)
                    else -> UiMessage(R.string.report_not_run)
                },
            )
        }
        return copy(
            deviceModel = msg(R.string.report_redacted),
            androidVersion = "",
            envLabel = msg(R.string.report_redacted),
            ssid = ssid?.let { msg(R.string.report_redacted) },
            localIp = localIp?.let { msg(R.string.report_redacted) },
            summary = Score.overall(findings),
            allFindings = findings,
            moduleStates = states,
            sweepSummary = if (sweepChecked) msg(R.string.report_complete) else null,
        )
    }

    fun buildMarkdown(snap: ReportSnapshot, sanitize: Boolean = true): String =
        renderMarkdown(if (sanitize) snap.redacted() else snap, sanitize)

    private fun renderMarkdown(snap: ReportSnapshot, sanitize: Boolean): String {
        val checked = ArrayList<String>()
        val unavailable = ArrayList<String>()
        val unchecked = ArrayList<String>()
        for (id in Modules.ORDER) {
            val st = snap.moduleStates[id]
            val name = st?.title ?: id
            when {
                st != null && !st.available -> unavailable.add(name)
                st != null && (st.tick > 0 || st.running) -> checked.add(name)
                else -> unchecked.add(name)
            }
        }
        if (snap.sweepChecked) checked.add(msg(R.string.records_quick_scan_for_known_signatures))
        val independentFindings = snap.allFindings.filter { !it.fromUserRule }
        val userRuleFindings = snap.allFindings.filter { it.fromUserRule }

        return buildString {
            appendLine(msg(R.string.report_glintwatch_room_inspection_report))
            appendLine()
            appendLine(msg(R.string.report_generated, snap.generatedAt))
            if (sanitize) {
                appendLine(msg(R.string.report_redaction_modules_confidence_levels_and_scores))
            } else {
                appendLine(msg(R.string.report_device_android, snap.deviceModel, snap.androidVersion))
                appendLine(msg(R.string.report_network, snap.envLabel))
                snap.ssid?.let { appendLine(msg(R.string.report_wi_fi_ssid, it)) }
                snap.localIp?.let { appendLine(msg(R.string.report_local_address, it)) }
            }
            appendLine(msg(R.string.report_custom_lists_watching_my_devices, snap.blacklistCount, snap.whitelistCount))
            appendLine()
            appendLine(msg(R.string.report_assessment))
            appendLine()
            appendLine(msg(R.string.report_independent_score, snap.summary.score, snap.summary.label))
            appendLine(msg(R.string.report_notes, snap.summary.detail))
            appendLine(msg(R.string.report_checked_modules, if (checked.isEmpty()) msg(R.string.report_none_no_scans_run) else checked.joinToString(msg(R.string.list_separator))))
            if (unavailable.isNotEmpty()) {
                appendLine(msg(R.string.report_unavailable_modules, unavailable.joinToString(msg(R.string.list_separator))))
            }
            if (unchecked.isNotEmpty()) {
                appendLine(msg(R.string.report_not_checked_unchecked_areas_may_still, unchecked.joinToString(msg(R.string.list_separator))))
            }
            snap.sweepSummary?.let { appendLine(msg(R.string.report_quick_scan, it)) }
            appendLine()
            appendLine(msg(R.string.report_independent_findings, independentFindings.size))
            appendLine()
            if (independentFindings.isEmpty()) {
                appendLine(msg(R.string.report_no_independent_device_findings))
                appendLine()
            } else {
                independentFindings.forEachIndexed { idx, f ->
                    appendLine(msg(R.string.report_finding_title, idx + 1, f.severity.label, f.confidence, f.title))
                    appendLine(msg(R.string.report_module, f.module))
                    appendLine(msg(R.string.report_details, f.detail))
                    if (f.evidence.isNotEmpty()) {
                        appendLine(msg(R.string.report_evidence))
                        f.evidence.forEach { e -> appendLine("  - $e") }
                    }
                    appendLine()
                }
            }
            if (userRuleFindings.isNotEmpty()) {
                appendLine(msg(R.string.report_watchlist_matches_excluded_from_the_independent, userRuleFindings.size))
                appendLine()
                userRuleFindings.forEachIndexed { idx, f ->
                    appendLine(msg(R.string.report_watchlist, idx + 1, f.title))
                    appendLine(msg(R.string.report_module, f.module))
                    appendLine(msg(R.string.report_details, f.detail))
                    if (f.evidence.isNotEmpty()) {
                        appendLine(msg(R.string.report_matching_evidence))
                        f.evidence.forEach { e -> appendLine("  - $e") }
                    }
                    appendLine()
                }
            }
            appendLine(msg(R.string.report_module_summary))
            appendLine()
            for (id in Modules.ORDER) {
                val st = snap.moduleStates[id] ?: continue
                appendLine(msg(R.string.report_module_status, st.title, if (!st.available) st.unavailableReason?.render() ?: msg(R.string.report_unavailable) else st.statusText))
                if (st.metrics.isNotEmpty()) {
                    appendLine(msg(R.string.report_metrics, st.metrics.joinToString(" | ") { "${it.label}=${it.value}" }))
                }
            }
            appendLine()
            appendLine(msg(R.string.report_limitations_and_authorized_use))
            appendLine()
            appendLine(msg(R.string.report_limitations))
        }
    }

    fun buildJson(snap: ReportSnapshot, sanitize: Boolean = true): String =
        renderJson(if (sanitize) snap.redacted() else snap)

    private fun renderJson(snap: ReportSnapshot): String =
        buildString {
            appendLine("{")
            appendLine("  \"schema\": \"glintwatch-report-v1\",")
            appendLine("  \"generatedAt\": \"${j(snap.generatedAt)}\",")
            val device = if (snap.androidVersion.isEmpty()) snap.deviceModel else "${snap.deviceModel} (Android ${snap.androidVersion})"
            appendLine("  \"device\": \"${j(device)}\",")
            appendLine("  \"env\": \"${j(snap.envLabel)}\",")
            appendLine("  \"ssid\": ${snap.ssid?.let { "\"${j(it)}\"" } ?: "null"},")
            appendLine("  \"localIp\": ${snap.localIp?.let { "\"${j(it)}\"" } ?: "null"},")
            appendLine("  \"riskScore\": ${snap.summary.score},")
            appendLine("  \"riskLabel\": \"${j(snap.summary.label)}\",")
            appendLine("  \"blacklistCount\": ${snap.blacklistCount},")
            appendLine("  \"whitelistCount\": ${snap.whitelistCount},")
            appendLine("  \"findings\": [")
            snap.allFindings.forEachIndexed { i, f ->
                val comma = if (i == snap.allFindings.lastIndex) "" else ","
                appendLine("    {")
                appendLine("      \"module\": \"${j(f.module)}\",")
                appendLine("      \"severity\": \"${f.severity.name}\",")
                appendLine("      \"confidence\": ${f.confidence},")
                appendLine("      \"title\": \"${j(f.title)}\",")
                appendLine("      \"detail\": \"${j(f.detail)}\",")
                appendLine("      \"evidence\": [${f.evidence.joinToString(", ") { "\"${j(it)}\"" }}]")
                appendLine("    }$comma")
            }
            appendLine("  ]")
            appendLine("}")
        }

    private fun j(value: String): String = buildString {
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                in '\u0000'..'\u001f' -> append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                else -> append(ch)
            }
        }
    }
}

class ReportStore internal constructor(private val dir: File) {
    constructor(ctx: Context) : this(File(ctx.applicationContext.filesDir, "reports"))

    private val redactedDir = File(dir, "redacted")
    private val _reports = MutableStateFlow(scanFiles())
    val reports: StateFlow<List<SavedReport>> = _reports.asStateFlow()

    @Synchronized
    fun save(snap: ReportSnapshot, format: String = "md", sanitize: Boolean = true): File {
        val ext = if (format == "json") "json" else "md"
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val tag = if (sanitize) "-redacted-v2" else ""
        val parent = if (sanitize) redactedDir else dir
        parent.mkdirs()
        val file = File(parent, "report-$stamp-${UUID.randomUUID()}$tag.$ext")
        val content = if (ext == "json") {
            ReportBuilder.buildJson(snap, sanitize)
        } else {
            ReportBuilder.buildMarkdown(snap, sanitize)
        }
        val pending = File.createTempFile("report-", ".tmp", parent)
        try {
            pending.writeText(content, Charsets.UTF_8)
            Files.move(pending.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            pending.delete()
        }
        _reports.value = scanFiles()
        return file
    }

    fun fileOf(fileName: String): File {
        require(fileName == File(fileName).name && (fileName.endsWith(".md") || fileName.endsWith(".json")))
        return File(if (isShareable(fileName)) redactedDir else dir, fileName)
    }

    fun read(fileName: String): String =
        fileOf(fileName).readText(Charsets.UTF_8)

    @Synchronized
    fun delete(fileName: String) {
        fileOf(fileName).delete()
        _reports.value = scanFiles()
    }

    @Synchronized
    fun clearAll() {
        scanFiles().forEach { fileOf(it.fileName).delete() }
        _reports.value = scanFiles()
    }

    private fun scanFiles(): List<SavedReport> =
        (dir.listFiles { f -> f.isFile && (f.extension == "md" || f.extension == "json") && !isShareable(f.name) }.orEmpty().asList() +
            redactedDir.listFiles { f -> f.isFile && isShareable(f.name) }.orEmpty().asList())
            .sortedByDescending { it.lastModified() }
            .map {
                SavedReport(
                    fileName = it.name,
                    format = it.extension.lowercase(),
                    sizeBytes = it.length(),
                    createdAt = it.lastModified(),
                )
            }

    companion object {
        private val redactedName = Regex("""report-\d{8}-\d{6}-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}-redacted-v2\.(?:md|json)""")

        fun isShareable(fileName: String): Boolean = redactedName.matches(fileName)
    }
}
