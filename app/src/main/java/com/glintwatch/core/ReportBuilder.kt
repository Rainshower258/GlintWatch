package com.glintwatch.core

import android.content.Context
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
                title = if (finding.fromUserRule) "自定义关注名单命中" else "独立检测线索",
                detail = "[已脱敏]",
                module = module,
                fromUserRule = finding.fromUserRule,
            )
        }
        val states = moduleStates.filterKeys { it in Modules.ORDER }.mapValues { (id, state) ->
            ModuleUiState(
                id = id,
                title = when (id) {
                    Modules.WIFI -> "Wi-Fi 热点"
                    Modules.BLE -> "蓝牙广播"
                    Modules.LAN -> "局域网设备"
                    Modules.CELL -> "蜂窝基站"
                    Modules.MAG -> "磁场"
                    Modules.IR -> "红外与镜头反光"
                    else -> id
                },
                available = state.available,
                running = state.running,
                tick = state.tick,
                statusText = when {
                    !state.available -> "不可用"
                    state.running -> "运行中"
                    state.tick > 0 -> "已运行"
                    else -> "未运行"
                },
            )
        }
        return copy(
            deviceModel = "[已脱敏]",
            androidVersion = "",
            envLabel = "[已脱敏]",
            ssid = ssid?.let { "[已脱敏]" },
            localIp = localIp?.let { "[已脱敏]" },
            summary = Score.overall(findings),
            allFindings = findings,
            moduleStates = states,
            sweepSummary = if (sweepChecked) "已完成" else null,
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
        if (snap.sweepChecked) checked.add("已收录指纹定向快扫")
        val independentFindings = snap.allFindings.filter { !it.fromUserRule }
        val userRuleFindings = snap.allFindings.filter { it.fromUserRule }

        return buildString {
            appendLine("# 寻光哨 GlintWatch 房间排查报告")
            appendLine()
            appendLine("- **生成时间**：${snap.generatedAt}")
            if (sanitize) {
                appendLine("- **导出范围**：已保留模块、置信度与评分，已隐藏设备、网络与线索原文。")
            } else {
                appendLine("- **测试设备**：${snap.deviceModel}（Android ${snap.androidVersion}）")
                appendLine("- **网络环境**：${snap.envLabel}")
                snap.ssid?.let { appendLine("- **当前 Wi-Fi**：SSID「$it」") }
                snap.localIp?.let { appendLine("- **本机地址**：$it") }
            }
            appendLine("- **自定义名单**：重点关注 ${snap.blacklistCount} 条 · 自己设备 ${snap.whitelistCount} 条")
            appendLine()
            appendLine("## 综合评估")
            appendLine()
            appendLine("- **独立线索评分**：${snap.summary.score} / 100（${snap.summary.label}）")
            appendLine("- **说明**：${snap.summary.detail}")
            appendLine("- **本次已排查维度**：${if (checked.isEmpty()) "无（尚未运行任何扫描模块）" else checked.joinToString("、")}")
            if (unavailable.isNotEmpty()) {
                appendLine("- **当前不可用维度**：${unavailable.joinToString("、")}")
            }
            if (unchecked.isNotEmpty()) {
                appendLine("- **本次未运行维度**：${unchecked.joinToString("、")}（未运行不代表安全）")
            }
            snap.sweepSummary?.let { appendLine("- **指纹快扫**：$it") }
            appendLine()
            appendLine("## 独立检测线索（${independentFindings.size} 条）")
            appendLine()
            if (independentFindings.isEmpty()) {
                appendLine("本次未发现独立设备线索。")
            } else {
                independentFindings.forEachIndexed { idx, f ->
                    appendLine("### ${idx + 1}. [${f.severity.label} · 置信度 ${f.confidence}%] ${f.title}")
                    appendLine("- 来源模块：`${f.module}`")
                    appendLine("- 详情：${f.detail}")
                    if (f.evidence.isNotEmpty()) {
                        appendLine("- 原始依据：")
                        f.evidence.forEach { e -> appendLine("  - $e") }
                    }
                    appendLine()
                }
            }
            if (userRuleFindings.isNotEmpty()) {
                appendLine("## 自定义关注名单命中（${userRuleFindings.size} 条，不计入独立评分）")
                appendLine()
                userRuleFindings.forEachIndexed { idx, f ->
                    appendLine("### ${idx + 1}. [关注名单] ${f.title}")
                    appendLine("- 来源模块：`${f.module}`")
                    appendLine("- 详情：${f.detail}")
                    if (f.evidence.isNotEmpty()) {
                        appendLine("- 匹配依据：")
                        f.evidence.forEach { e -> appendLine("  - $e") }
                    }
                    appendLine()
                }
            }
            appendLine("## 模块摘要")
            appendLine()
            for (id in Modules.ORDER) {
                val st = snap.moduleStates[id] ?: continue
                appendLine("- **${st.title}**：${if (!st.available) st.unavailableReason ?: "不可用" else st.statusText}")
                if (st.metrics.isNotEmpty()) {
                    appendLine("  - 指标：${st.metrics.joinToString(" | ") { "${it.label}=${it.value}" }}")
                }
            }
            appendLine()
            appendLine("## 能力边界与合规声明")
            appendLine()
            appendLine("GlintWatch 仅显示附近信号与设备服务线索。品牌、开放端口、红外亮点及自定义名单命中，都不能单独证明设备位于本房间、正在拍摄或存在偷拍行为；未发现线索也不能排除偷拍。纯离线无红外 SD 卡设备、有线模拟摄像头及非 Wi-Fi/BLE 射频图传超出手机硬件能力范围。主动局域网检查仅应在自有网络或取得网络管理者明确授权的范围内启用；发现具体疑点请记录现场并交由警方或有权限人员核查。")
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
