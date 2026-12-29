package com.glintwatch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import com.glintwatch.R
import com.glintwatch.core.CustomRule
import com.glintwatch.core.CustomRulesEngine
import com.glintwatch.core.LogEntry
import com.glintwatch.core.LogLevel
import com.glintwatch.core.LogSessionInfo
import com.glintwatch.core.OuiData
import com.glintwatch.core.ReportStore
import com.glintwatch.core.RuleListType
import com.glintwatch.core.SavedReport
import com.glintwatch.core.Severity
import com.glintwatch.i18n.AppText
import com.glintwatch.i18n.msg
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
                "rules" to msg(R.string.records_my_lists),
                "reports" to msg(R.string.records_reports),
                "logs" to msg(R.string.records_logs),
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
            title = { Text(msg(R.string.records_clear_all_logs), color = Sh.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text(msg(R.string.records_this_permanently_deletes_saved_sessions_and), color = Sh.Dim, fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = { onClearAllLogs(); confirmClearLogs = false }) {
                    Text(msg(R.string.records_clear_all), color = Sh.of(Severity.CRITICAL))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearLogs = false }) { Text(msg(R.string.records_cancel), color = Sh.Dim) }
            },
        )
    }

    if (confirmClearReports) {
        AlertDialog(
            onDismissRequest = { confirmClearReports = false },
            containerColor = Sh.Surface,
            shape = GlassCardShape,
            title = { Text(msg(R.string.records_clear_all_reports), color = Sh.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text(msg(R.string.records_this_deletes_all_reports_saved_in), color = Sh.Dim, fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = { onClearReports(); confirmClearReports = false }) {
                    Text(msg(R.string.records_clear_all), color = Sh.of(Severity.CRITICAL))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearReports = false }) { Text(msg(R.string.records_cancel), color = Sh.Dim) }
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
                Text(msg(R.string.records_device_lists), color = Sh.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(
                    msg(R.string.records_watching_mine_one_field_per_rule, blacks.size, whites.size),
                    color = Sh.Dim,
                    fontSize = 11.sp,
                )
            }
            GlassPrimaryButton(msg(R.string.records_add)) { onOpenAdd() }
        }
        Spacer(Modifier.height(10.dp))
        if (rules.isEmpty()) {
            Text(
                msg(R.string.records_no_rules_yet_tap_add_and),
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
                            SeverityBadge(sev, if (isBlack) msg(R.string.common_watch) else msg(R.string.records_my_devices))
                            Spacer(Modifier.width(8.dp))
                            Text(r.name, color = Sh.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(r.summaryFields(), color = Sh.Dim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButtonPlain(if (isBlack) msg(R.string.records_move_to_mine) else msg(R.string.records_move_to_watchlist)) { onFlipRule(r.id) }
                            TextButtonPlain(msg(R.string.records_delete)) { onDeleteRule(r.id) }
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
                Text(msg(R.string.records_quick_scan_for_known_signatures), color = Sh.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(msg(R.string.quick_scan_warning), color = Sh.Dim, fontSize = 11.sp)
                StatusPill(sweep.running, sweep.statusText)
            }
            Spacer(Modifier.width(8.dp))
            if (sweep.running) {
                GlassSecondaryButton(msg(R.string.module_stop)) { onStopSweep() }
            } else {
                GlassPrimaryButton(msg(R.string.records_quick_scan)) { onStartSweep() }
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
            TextButtonPlain(msg(R.string.records_clear_scan_results)) { onClearSweep() }
        }
    }

    // 3) 内置指纹库速查（折叠态，保持清爽）
    val vendorGroups = remember(AppText.current) { OuiData.OUI.values.groupBy { it.vendor }.entries.sortedByDescending { it.value.first().confidence } }
    var query by remember { mutableStateOf("") }
    SectionCard {
        Row(
            Modifier.fillMaxWidth().clickable { onToggleCatalog() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(msg(R.string.records_built_in_signatures), color = Sh.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    msg(R.string.records_oui_wi_fi_ports_banners, OuiData.OUI.size, OuiData.SSID_RULES.size, OuiData.PORTS.size, OuiData.BANNER_RULES.size),
                    color = Sh.Dim,
                    fontSize = 10.sp,
                )
            }
            Text(if (showCatalog) msg(R.string.home_collapse) else msg(R.string.records_browse), color = Sh.Dim, fontSize = 11.sp)
        }
        if (showCatalog) {
            Spacer(Modifier.height(10.dp))
            RuleInput(label = msg(R.string.records_search), value = query, placeholder = msg(R.string.records_e_g_a9_hikvision_or_v380)) { query = it }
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
            CatalogSection(msg(R.string.records_ports_and_protocols, matchPorts.size)) {
                matchPorts.forEach { p ->
                    Text("· ${p.proto.uppercase()} ${p.port}  ${p.label}", color = Sh.Dim, fontSize = 10.sp, lineHeight = 14.sp)
                }
            }
            CatalogSection(msg(R.string.records_wi_fi_name_patterns, matchSsid.size)) {
                matchSsid.take(18).forEach { r ->
                    Text("· ${r.label}  /${r.pattern.pattern}/", color = Sh.Dim, fontSize = 10.sp, lineHeight = 14.sp)
                }
            }
            CatalogSection(msg(R.string.records_mac_prefixes_by_vendor, matchVendors.size)) {
                matchVendors.take(18).forEach { (v, list) ->
                    Text(msg(R.string.records_prefixes_e_g, v, list.size, list.first().prefix), color = Sh.Dim, fontSize = 10.sp, lineHeight = 14.sp)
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
        title = msg(R.string.records_create_a_scan_report),
        subtitle = msg(R.string.records_include_the_assessment_findings_limits_and),
    ) {
        ToggleRow(
            label = msg(R.string.records_redact_details_recommended),
            hint = msg(R.string.records_keep_a_structured_summary_and_omit),
            checked = sanitize,
            onChange = onSanitize,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassPrimaryButton(msg(R.string.records_markdown), modifier = Modifier.weight(1f)) { onSaveReport("md") }
            GlassSecondaryButton(msg(R.string.records_json), modifier = Modifier.weight(0.65f)) { onSaveReport("json") }
        }
    }

    SectionCard(
        title = msg(R.string.records_saved_reports, reports.size),
        subtitle = msg(R.string.records_you_can_share_redacted_reports_in),
    ) {
        if (reports.isEmpty()) {
            Text(msg(R.string.records_no_saved_reports_choose_a_format), color = Sh.Dim, fontSize = 11.sp)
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
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (ReportStore.isShareable(r.fileName)) {
                                TextButtonPlain(msg(R.string.records_share)) { onShare(r.fileName) }
                            }
                            TextButtonPlain(if (ReportStore.isShareable(r.fileName)) msg(R.string.records_save_copy) else msg(R.string.records_save_original)) { onExportSaf(r.fileName) }
                            TextButtonPlain(msg(R.string.records_delete)) { onDelete(r.fileName) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            TextButtonPlain(msg(R.string.clear_all_reports)) { onRequestClearAll() }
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
    val modules = listOf("all" to msg(R.string.records_all), "sweep" to msg(R.string.records_quick), "lan" to msg(R.string.records_lan), "wifi" to "Wi-Fi", "ble" to msg(R.string.tracker_bluetooth), "ir" to msg(R.string.records_camera), "mag" to msg(R.string.common_magnetic), "crash" to msg(R.string.records_crashes))

    SectionCard(
        title = msg(R.string.records_app_logs),
        subtitle = msg(R.string.records_up_to_mb_stored_locally_sessions, sessions.size, formatSize(totalBytes)),
    ) {
        ToggleRow(
            label = msg(R.string.records_redact_on_export),
            hint = msg(R.string.records_keep_only_timestamps_log_levels_and),
            checked = sanitize,
            onChange = onSanitize,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassPrimaryButton(msg(R.string.records_share_logs), modifier = Modifier.weight(1f)) { onShareLogs() }
            GlassSecondaryButton(msg(R.string.records_save_to_file), modifier = Modifier.weight(1f)) { onExportSaf() }
        }
        Spacer(Modifier.height(8.dp))
        TextButtonPlain(msg(R.string.records_clear_logs)) { onRequestClearAll() }
    }

    SectionCard(title = msg(R.string.records_live_log_latest, entries.size)) {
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
            Text(msg(R.string.records_no_entries_match_these_filters), color = Sh.Dim, fontSize = 11.sp)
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
        SectionCard(title = msg(R.string.records_sessions, sessions.size)) {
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
                                s.fileName + if (s.active) msg(R.string.records_current) else "",
                                color = Sh.Text,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                            Text(formatSize(s.sizeBytes), color = Sh.Dim, fontSize = 10.sp)
                        }
                        TextButtonPlain(if (s.active) msg(R.string.records_clear) else msg(R.string.records_delete)) { onDeleteSession(s.fileName) }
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
        title = { Text(msg(R.string.records_add_a_rule), color = Sh.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(msg(R.string.records_enter_at_least_one_field_you), color = Sh.Dim, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        RuleListType.WHITELIST to msg(R.string.rule_type_mine),
                        RuleListType.BLACKLIST to msg(R.string.records_watchlist),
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
                RuleInput(msg(R.string.records_name_optional), name, msg(R.string.records_example_device)) { name = it }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RuleInput(msg(R.string.records_ip_address_optional), ip, "192.0.2.10", Modifier.weight(1.3f)) { ip = it }
                    RuleInput(msg(R.string.records_port_optional), port, "49152", Modifier.weight(0.9f)) { port = it }
                }
                RuleInput(msg(R.string.records_mac_address_or_byte_prefix_optional), mac, "02:00:00") { mac = it }
                RuleInput(msg(R.string.records_name_or_wi_fi_keyword_optional), keyword, "EXAMPLE") { keyword = it }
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
                Text(msg(R.string.records_save), color = Sh.Accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(msg(R.string.records_cancel), color = Sh.Dim) }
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
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (item.evidence.isNotEmpty()) {
                TextButtonPlain(if (expanded) msg(R.string.home_collapse) else msg(R.string.common_details, item.evidence.size)) { expanded = !expanded }
            }
            if (!item.whitelisted) TextButtonPlain(msg(R.string.common_mark_as_mine)) { onQuickRule(RuleListType.WHITELIST) }
            if (!item.blacklisted) TextButtonPlain(msg(R.string.common_watch)) { onQuickRule(RuleListType.BLACKLIST) }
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
