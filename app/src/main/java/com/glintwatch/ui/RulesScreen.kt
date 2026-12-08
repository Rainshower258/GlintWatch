package com.glintwatch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glintwatch.core.CustomRule
import com.glintwatch.core.CustomRulesEngine
import com.glintwatch.core.LogEntry
import com.glintwatch.core.LogLevel
import com.glintwatch.core.LogSessionInfo
import com.glintwatch.core.OuiData
import com.glintwatch.core.RuleListType
import com.glintwatch.core.ReportStore
import com.glintwatch.core.SavedReport
import com.glintwatch.core.Severity
import com.glintwatch.scan.FingerprintSweep
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RecordsScreen(
    subTab: String,
    onSubTab: (String) -> Unit,
    sweep: FingerprintSweep.SweepState,
    rules: List<CustomRule>,
    reports: List<SavedReport>,
    logEntries: List<LogEntry>,
    logSessions: List<LogSessionInfo>,
    onStartSweep: () -> Unit,
    onStopSweep: () -> Unit,
    onClearSweep: () -> Unit,
    onAddRule: (CustomRule) -> Unit,
    onDeleteRule: (String) -> Unit,
    onFlipRule: (String) -> Unit,
    onSaveReport: (format: String, sanitize: Boolean) -> Unit,
    onShareReport: (String) -> Unit,
    onExportReportSaf: (String) -> Unit,
    onDeleteReport: (String) -> Unit,
    onClearReports: () -> Unit,
    onShareLogs: (sanitize: Boolean) -> Unit,
    onExportLogsSaf: (sanitize: Boolean) -> Unit,
    onDeleteLogSession: (String) -> Unit,
    onClearAllLogs: () -> Unit,
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var showCatalog by remember { mutableStateOf(false) }
    var sanitizeExport by remember { mutableStateOf(true) }
    var confirmClearLogs by remember { mutableStateOf(false) }
    var confirmClearReports by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        LiquidSegmentBar(
            items = listOf(
                "rules" to "我的名单",
                "reports" to "扫描报告",
                "logs" to "运行日志",
            ),
            selected = subTab,
            onSelect = onSubTab,
        )
        Spacer(Modifier.height(8.dp))

        when (subTab) {
            "rules" -> RulesSubView(
                sweep = sweep,
                rules = rules,
                showCatalog = showCatalog,
                onToggleCatalog = { showCatalog = !showCatalog },
                onOpenAdd = { showAddDialog = true },
                onStartSweep = onStartSweep,
                onStopSweep = onStopSweep,
                onClearSweep = onClearSweep,
                onAddRule = onAddRule,
                onDeleteRule = onDeleteRule,
                onFlipRule = onFlipRule,
            )

            "reports" -> ReportsSubView(
                reports = reports,
                sanitize = sanitizeExport,
                onSanitize = { sanitizeExport = it },
                onSaveReport = { fmt -> onSaveReport(fmt, sanitizeExport) },
                onShare = onShareReport,
                onExportSaf = onExportReportSaf,
                onDelete = onDeleteReport,
                onRequestClearAll = { confirmClearReports = true },
            )

            "logs" -> LogsSubView(
                entries = logEntries,
                sessions = logSessions,
                sanitize = sanitizeExport,
                onSanitize = { sanitizeExport = it },
                onShareLogs = { onShareLogs(sanitizeExport) },
                onExportSaf = { onExportLogsSaf(sanitizeExport) },
                onDeleteSession = onDeleteLogSession,
                onRequestClearAll = { confirmClearLogs = true },
            )
        }
        Spacer(Modifier.height(92.dp))
    }

    if (showAddDialog) {
        AddRuleDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { r ->
                onAddRule(r)
                showAddDialog = false
            },
        )
    }

    if (confirmClearLogs) {
        AlertDialog(
            onDismissRequest = { confirmClearLogs = false },
            containerColor = Sh.Surface,
            shape = GlassCardShape,
            title = { Text("清空全部历史日志？", color = Sh.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("将删除所有本地会话日志与当前内存记录，删除后无法恢复。", color = Sh.Dim, fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = { onClearAllLogs(); confirmClearLogs = false }) {
                    Text("确认清空", color = Sh.of(Severity.CRITICAL))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearLogs = false }) { Text("取消", color = Sh.Dim) }
            },
        )
    }

    if (confirmClearReports) {
        AlertDialog(
            onDismissRequest = { confirmClearReports = false },
            containerColor = Sh.Surface,
            shape = GlassCardShape,
            title = { Text("清空全部扫描报告？", color = Sh.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("已保存在本地的历史报告将被全部移除。", color = Sh.Dim, fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = { onClearReports(); confirmClearReports = false }) {
                    Text("确认清空", color = Sh.of(Severity.CRITICAL))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearReports = false }) { Text("取消", color = Sh.Dim) }
            },
        )
    }
}

@Composable
private fun RulesSubView(
    sweep: FingerprintSweep.SweepState,
    rules: List<CustomRule>,
    showCatalog: Boolean,
    onToggleCatalog: () -> Unit,
    onOpenAdd: () -> Unit,
    onStartSweep: () -> Unit,
    onStopSweep: () -> Unit,
    onClearSweep: () -> Unit,
    onAddRule: (CustomRule) -> Unit,
    onDeleteRule: (String) -> Unit,
    onFlipRule: (String) -> Unit,
) {
    val blacks = rules.filter { it.type == RuleListType.BLACKLIST }
    val whites = rules.filter { it.type == RuleListType.WHITELIST }

    // 1) 名单总览 + 添加入口
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("我的黑 / 白名单", color = Sh.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(
                    "重点关注 ${blacks.size} 条 · 自己设备 ${whites.size} 条 · 只需填任意 1 项",
                    color = Sh.Dim,
                    fontSize = 11.sp,
                )
            }
            GlassPrimaryButton("+ 添加") { onOpenAdd() }
        }
        Spacer(Modifier.height(10.dp))
        if (rules.isEmpty()) {
            Text(
                "暂无自定义规则。点击右上角「+ 添加」，可只填 IP、端口、MAC 前缀或名称关键词中的任意一项。",
                color = Sh.Dim,
                fontSize = 11.sp,
                lineHeight = 16.sp,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rules.forEach { r ->
                    val isBlack = r.type == RuleListType.BLACKLIST
                    val sev = if (isBlack) Severity.CRITICAL else Severity.INFO
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(InnerGlassShape)
                            .background(if (isBlack) Sh.of(Severity.CRITICAL).copy(alpha = 0.09f) else Color(0x0EFFFFFF))
                            .border(1.dp, Sh.GlassBorder, InnerGlassShape)
                            .padding(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SeverityBadge(sev, if (isBlack) "重点关注" else "自己设备")
                            Spacer(Modifier.width(8.dp))
                            Text(r.name, color = Sh.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(r.summaryFields(), color = Sh.Dim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButtonPlain(if (isBlack) "改为自己设备" else "改为重点关注") { onFlipRule(r.id) }
                            TextButtonPlain("删除") { onDeleteRule(r.id) }
                        }
                    }
                }
            }
        }
    }

    // 2) 指纹定向快扫结果
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("已收录指纹定向快扫", color = Sh.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text("快扫会主动探测同网设备，仅限自有或经管理员授权的网络。", color = Sh.Dim, fontSize = 11.sp)
                StatusPill(sweep.running, sweep.statusText)
            }
            Spacer(Modifier.width(8.dp))
            if (sweep.running) {
                GlassSecondaryButton("停止") { onStopSweep() }
            } else {
                GlassPrimaryButton("开始快扫") { onStartSweep() }
            }
        }
        if (sweep.channelNotes.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            sweep.channelNotes.forEach { n ->
                Text("· $n", color = Sh.Dim, fontSize = 10.sp, lineHeight = 14.sp)
            }
        }
        if (sweep.items.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sweep.items.forEach { item ->
                    SweepItemGlassCard(
                        item = item,
                        onQuickRule = { targetType ->
                            val res = CustomRulesEngine.create(
                                type = targetType,
                                rawName = item.title.substringBefore(" · ").take(24),
                                rawIp = item.ip.orEmpty(),
                                rawPort = item.port?.toString().orEmpty(),
                                rawMacOrOui = item.mac.orEmpty(),
                                rawKeyword = if (item.ip == null && item.mac == null) item.keyword.orEmpty() else "",
                            )
                            if (res is CustomRulesEngine.CreateResult.Ok) onAddRule(res.rule)
                        },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            TextButtonPlain("清空本次快扫结果") { onClearSweep() }
        }
    }

    // 3) 内置指纹库速查（折叠态，保持清爽）
    val vendorGroups = remember { OuiData.OUI.values.groupBy { it.vendor }.entries.sortedByDescending { it.value.first().confidence } }
    var query by remember { mutableStateOf("") }
    SectionCard {
        Row(
            Modifier.fillMaxWidth().clickable { onToggleCatalog() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("已收录内置指纹库", color = Sh.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    "OUI ${OuiData.OUI.size} · 热点 ${OuiData.SSID_RULES.size} · 端口 ${OuiData.PORTS.size} · Banner ${OuiData.BANNER_RULES.size}",
                    color = Sh.Dim,
                    fontSize = 10.sp,
                )
            }
            Text(if (showCatalog) "收起" else "查看 / 检索", color = Sh.Dim, fontSize = 11.sp)
        }
        if (showCatalog) {
            Spacer(Modifier.height(10.dp))
            RuleInput(label = "搜索关键词", value = query, placeholder = "如：A9 / 32108 / 海康 / V380") { query = it }
            val q = query.trim()
            val matchPorts = OuiData.PORTS.values.filter {
                q.isEmpty() || it.port.toString().contains(q) || it.label.contains(q, true)
            }
            val matchSsid = OuiData.SSID_RULES.filter {
                q.isEmpty() || it.label.contains(q, true) || it.pattern.pattern.contains(q, true)
            }
            val matchVendors = vendorGroups.filter { (v, list) ->
                q.isEmpty() || v.contains(q, true) || list.any { it.prefix.contains(q, true) }
            }
            CatalogSection("端口与私有协议（${matchPorts.size}）") {
                matchPorts.forEach { p ->
                    Text("· ${p.proto.uppercase()} ${p.port}  ${p.label}", color = Sh.Dim, fontSize = 10.sp, lineHeight = 14.sp)
                }
            }
            CatalogSection("摄像头热点规则（${matchSsid.size}）") {
                matchSsid.take(18).forEach { r ->
                    Text("· ${r.label}  /${r.pattern.pattern}/", color = Sh.Dim, fontSize = 10.sp, lineHeight = 14.sp)
                }
            }
            CatalogSection("厂商 OUI 前缀（${matchVendors.size} 家）") {
                matchVendors.take(18).forEach { (v, list) ->
                    Text("· $v（${list.size} 个，例 ${list.first().prefix}）", color = Sh.Dim, fontSize = 10.sp, lineHeight = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun ReportsSubView(
    reports: List<SavedReport>,
    sanitize: Boolean,
    onSanitize: (Boolean) -> Unit,
    onSaveReport: (String) -> Unit,
    onShare: (String) -> Unit,
    onExportSaf: (String) -> Unit,
    onDelete: (String) -> Unit,
    onRequestClearAll: () -> Unit,
) {
    SectionCard(
        title = "生成本次排查报告",
        subtitle = "包含风险评估、全部证据、未覆盖盲区声明与黑白名单统计，方便留证或发他人复核",
    ) {
        ToggleRow(
            label = "脱敏导出（推荐）",
            hint = "仅保留结构化摘要，省略设备标识与自由文本",
            checked = sanitize,
            onChange = onSanitize,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassPrimaryButton("生成 Markdown 报告", modifier = Modifier.weight(1f)) { onSaveReport("md") }
            GlassSecondaryButton("生成 JSON", modifier = Modifier.weight(0.65f)) { onSaveReport("json") }
        }
    }

    SectionCard(
        title = "已保存报告（${reports.size}）",
        subtitle = "新版脱敏报告可分享。另存原文件会保留其中已有的信息。",
    ) {
        if (reports.isEmpty()) {
            Text("暂无历史报告，点击上方按钮即可生成。", color = Sh.Dim, fontSize = 11.sp)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                reports.forEach { r ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(InnerGlassShape)
                            .background(Color(0x0EFFFFFF))
                            .border(1.dp, Sh.GlassBorder, InnerGlassShape)
                            .padding(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SeverityBadge(Severity.INFO, r.format.uppercase())
                            Spacer(Modifier.width(8.dp))
                            Text(r.fileName, color = Sh.Text, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "${formatSize(r.sizeBytes)} · ${formatStamp(r.createdAt)}",
                            color = Sh.Dim,
                            fontSize = 10.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (ReportStore.isShareable(r.fileName)) {
                                TextButtonPlain("分享") { onShare(r.fileName) }
                            }
                            TextButtonPlain(if (ReportStore.isShareable(r.fileName)) "另存到手机" else "另存原文件") { onExportSaf(r.fileName) }
                            TextButtonPlain("删除") { onDelete(r.fileName) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            TextButtonPlain("清空全部报告") { onRequestClearAll() }
        }
    }
}

@Composable
private fun LogsSubView(
    entries: List<LogEntry>,
    sessions: List<LogSessionInfo>,
    sanitize: Boolean,
    onSanitize: (Boolean) -> Unit,
    onShareLogs: () -> Unit,
    onExportSaf: () -> Unit,
    onDeleteSession: (String) -> Unit,
    onRequestClearAll: () -> Unit,
) {
    var filterModule by remember { mutableStateOf("all") }
    val totalBytes = sessions.sumOf { it.sizeBytes }
    val modules = listOf("all" to "全部", "sweep" to "快扫", "lan" to "局域网", "wifi" to "Wi-Fi", "ble" to "蓝牙", "ir" to "视觉", "mag" to "磁场", "crash" to "异常")

    SectionCard(
        title = "全局运行日志",
        subtitle = "默认全保留（20 MB 自动上限保护）· 当前 ${sessions.size} 个会话，共 ${formatSize(totalBytes)}",
    ) {
        ToggleRow(
            label = "导出时自动脱敏",
            hint = "仅保留时间、日志级别和模块，省略原始消息",
            checked = sanitize,
            onChange = onSanitize,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassPrimaryButton("分享日志", modifier = Modifier.weight(1f)) { onShareLogs() }
            GlassSecondaryButton("另存为文件", modifier = Modifier.weight(1f)) { onExportSaf() }
        }
        Spacer(Modifier.height(8.dp))
        TextButtonPlain("清空全部日志") { onRequestClearAll() }
    }

    SectionCard(title = "实时日志流（最新 ${entries.size} 条）") {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(modules) { (id, label) ->
                val on = filterModule == id
                Text(
                    label,
                    color = if (on) Sh.PrimaryBtnText else Sh.Dim,
                    fontSize = 11.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier
                        .clip(PillShape)
                        .background(if (on) Sh.PrimaryBtn else Color(0x14FFFFFF))
                        .clickable { filterModule = id }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val shown = if (filterModule == "all") entries.take(60) else entries.filter { it.module == filterModule }.take(60)
        if (shown.isEmpty()) {
            Text("当前筛选下暂无日志记录。", color = Sh.Dim, fontSize = 11.sp)
        } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(InnerGlassShape)
                    .background(Color(0x55000000))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                shown.forEach { e ->
                    val col = when (e.level) {
                        LogLevel.ERROR -> Sh.of(Severity.CRITICAL)
                        LogLevel.WARN -> Sh.of(Severity.MEDIUM)
                        LogLevel.INFO -> Sh.Dim
                    }
                    Text(
                        e.formatLine(),
                        color = col,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 13.sp,
                    )
                }
            }
        }
    }

    if (sessions.isNotEmpty()) {
        SectionCard(title = "按会话管理（${sessions.size}）") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                sessions.forEach { s ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(InnerGlassShape)
                            .background(Color(0x0EFFFFFF))
                            .border(1.dp, Sh.GlassBorder, InnerGlassShape)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                s.fileName + if (s.active) "（本次）" else "",
                                color = Sh.Text,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                            Text(formatSize(s.sizeBytes), color = Sh.Dim, fontSize = 10.sp)
                        }
                        TextButtonPlain(if (s.active) "清空" else "删除") { onDeleteSession(s.fileName) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddRuleDialog(
    onDismiss: () -> Unit,
    onConfirm: (CustomRule) -> Unit,
) {
    var listType by remember { mutableStateOf(RuleListType.WHITELIST) }
    var name by remember { mutableStateOf("") }
    var ip by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var mac by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Sh.Surface,
        shape = GlassCardShape,
        title = { Text("添加自定义名单", color = Sh.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("只需填写 IP、端口、MAC(或前缀)、关键词中的任意一项，其余留白。", color = Sh.Dim, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        RuleListType.WHITELIST to "自己设备（白）",
                        RuleListType.BLACKLIST to "重点关注（黑）",
                    ).forEach { (t, label) ->
                        val on = listType == t
                        val bg = when {
                            on && t == RuleListType.BLACKLIST -> Sh.of(Severity.CRITICAL).copy(alpha = 0.85f)
                            on -> Sh.PrimaryBtn
                            else -> Color(0x16FFFFFF)
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(PillShape)
                                .background(bg)
                                .clickable { listType = t }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                color = if (on && t == RuleListType.WHITELIST) Sh.PrimaryBtnText else Sh.Text,
                                fontSize = 11.sp,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
                RuleInput("自定义名称（留空自动命名）", name, "示例设备") { name = it }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RuleInput("IP（可选）", ip, "192.0.2.10", Modifier.weight(1.3f)) { ip = it }
                    RuleInput("端口（可选）", port, "49152", Modifier.weight(0.9f)) { port = it }
                }
                RuleInput("MAC 或前 3 字节前缀（可选）", mac, "02:00:00") { mac = it }
                RuleInput("名称 / 热点关键词（可选）", keyword, "EXAMPLE") { keyword = it }
                err?.let { Text(it, color = Sh.of(Severity.HIGH), fontSize = 11.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when (val res = CustomRulesEngine.create(listType, name, ip, port, mac, keyword)) {
                    is CustomRulesEngine.CreateResult.Ok -> onConfirm(res.rule)
                    is CustomRulesEngine.CreateResult.Err -> err = res.message
                }
            }) {
                Text("保存", color = Sh.Accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = Sh.Dim) }
        },
    )
}

@Composable
private fun SweepItemGlassCard(
    item: FingerprintSweep.SweepItem,
    onQuickRule: (RuleListType) -> Unit,
) {
    var expanded by remember(item.id) { mutableStateOf(false) }
    val c = Sh.of(item.severity)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(InnerGlassShape)
            .background(if (item.whitelisted) Color(0x0EFFFFFF) else c.copy(alpha = 0.10f))
            .border(1.dp, Sh.GlassBorder, InnerGlassShape)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SeverityBadge(item.severity, item.badge)
            Spacer(Modifier.width(6.dp))
            Text(item.channel, color = Sh.Dim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        }
        Spacer(Modifier.height(4.dp))
        Text(item.title, color = Sh.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(item.subtitle, color = Sh.Dim, fontSize = 10.sp)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (item.evidence.isNotEmpty()) {
                TextButtonPlain(if (expanded) "收起" else "详情（${item.evidence.size}）") { expanded = !expanded }
            }
            if (!item.whitelisted) TextButtonPlain("标为自己设备") { onQuickRule(RuleListType.WHITELIST) }
            if (!item.blacklisted) TextButtonPlain("重点关注") { onQuickRule(RuleListType.BLACKLIST) }
        }
        if (expanded) {
            Spacer(Modifier.height(6.dp))
            item.evidence.forEach { Text("· $it", color = Sh.Dim, fontSize = 10.sp, lineHeight = 14.sp) }
        }
    }
}

@Composable
private fun RuleInput(
    label: String,
    value: String,
    placeholder: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        label = { Text(label, fontSize = 10.sp) },
        placeholder = { Text(placeholder, fontSize = 11.sp, color = Sh.Dim.copy(alpha = 0.6f)) },
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Sh.Text,
            unfocusedTextColor = Sh.Text,
            focusedBorderColor = Sh.Accent,
            unfocusedBorderColor = Sh.Line,
            focusedLabelColor = Sh.Accent,
            unfocusedLabelColor = Sh.Dim,
            cursorColor = Sh.Accent,
        ),
        modifier = modifier,
    )
}

@Composable
private fun CatalogSection(title: String, content: @Composable () -> Unit) {
    Spacer(Modifier.height(8.dp))
    Text(title, color = Sh.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(3.dp))
    content()
}

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "${bytes} B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024f)
    else -> "%.2f MB".format(bytes / (1024f * 1024f))
}

private fun formatStamp(ms: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(ms))
