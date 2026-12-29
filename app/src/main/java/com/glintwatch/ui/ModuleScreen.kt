package com.glintwatch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import com.glintwatch.RadarTarget
import com.glintwatch.core.ModuleUiState
import com.glintwatch.core.RowItem
import com.glintwatch.core.RuleListType
import com.glintwatch.core.Severity
import com.glintwatch.i18n.msg

/** 展示模块状态、启停操作和排查结果。较长的设备列表默认折叠。 */
@Composable
fun ModuleScreen(
    state: ModuleUiState,
    guideLine: String? = null,
    onToggle: () -> Unit,
    requestedHere: Boolean? = null,
    requestedByFinder: Boolean = false,
    selectedId: String? = null,
    onSelectTarget: ((RadarTarget) -> Unit)? = null,
    onQuickRule: ((RowItem, RuleListType) -> Unit)? = null,
    extra: (@Composable () -> Unit)? = null,
) {
    var showLog by remember(state.id) { mutableStateOf(false) }
    var showMetrics by remember(state.id) { mutableStateOf(false) }
    var showAllRows by remember(state.id) { mutableStateOf(false) }
    var frozen by remember(state.id) { mutableStateOf<List<RowItem>?>(null) }
    var frozenAt by remember(state.id) { mutableStateOf("") }

    Column(Modifier.fillMaxWidth()) {
        // 顶部：状态 + 启停
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(state.title, color = Sh.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    if (guideLine != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(guideLine, color = Sh.Dim, fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    StatusPill(state.running, state.statusText)
                    if (requestedByFinder) Text(msg(R.string.module_tracker_is_also_scanning), color = Sh.Dim, fontSize = 10.sp)
                }
                Spacer(Modifier.width(10.dp))
                val btnText = when {
                    requestedByFinder && requestedHere == false -> msg(R.string.module_enable_here)
                    requestedByFinder && requestedHere == true -> msg(R.string.module_stop_here)
                    requestedHere == true && !state.running -> msg(R.string.module_cancel_wait)
                    state.running -> msg(R.string.module_stop)
                    state.waiting -> msg(R.string.module_cancel_wait)
                    else -> msg(R.string.module_start_scan)
                }
                if (requestedHere ?: (state.running || state.waiting)) {
                    GlassSecondaryButton(btnText) { onToggle() }
                } else {
                    GlassPrimaryButton(btnText) { onToggle() }
                }
            }
            if (extra != null) {
                Spacer(Modifier.height(12.dp))
                extra()
            }
        }

        // 不可用原因
        if (!state.available || state.unavailableReason != null) {
            SectionCard(tint = Sh.of(Severity.MEDIUM).copy(alpha = 0.10f)) {
                SeverityBadge(Severity.MEDIUM, msg(R.string.module_unavailable))
                Spacer(Modifier.height(6.dp))
                Text(
                    state.unavailableReason?.render() ?: msg(R.string.module_this_module_is_currently_unavailable),
                    color = Sh.Text,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
        }

        // 优先展示本模块的发现。
        if (state.findings.isNotEmpty()) {
            SectionCard(title = msg(R.string.home_findings, state.findings.size)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.findings.sortedWith(
                        compareByDescending<com.glintwatch.core.Finding> { it.severity.rank }
                            .thenByDescending { it.confidence },
                    ).forEach { FindingCard(it) }
                }
            }
        }

        // 设备/目标列表
        val shownRows = frozen ?: state.rows
        if (shownRows.isNotEmpty()) {
            val visibleRows = if (showAllRows || shownRows.size <= 30) shownRows else shownRows.take(30)
            SectionCard(
                title = state.rowsTitle ?: msg(R.string.module_scan_results),
                subtitle = if (frozen != null) msg(R.string.module_paused_at_total, frozenAt, shownRows.size) else msg(R.string.module_total, shownRows.size),
            ) {
                if (onSelectTarget != null) {
                    TextButtonPlain(if (frozen != null) msg(R.string.module_resume_live_updates) else msg(R.string.module_pause_list_to_select)) {
                        if (frozen != null) {
                            frozen = null
                        } else {
                            frozen = state.rows
                            frozenAt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    visibleRows.forEach { row ->
                        ItemRow(
                            row = row,
                            selected = row.id == selectedId,
                            onSelect = onSelectTarget?.let { cb ->
                                { r: RowItem -> cb(RadarTarget(kindOf(state.id), r.id, r.title)) }
                            },
                            onQuickRule = onQuickRule,
                        )
                    }
                }
                if (shownRows.size > 30) {
                    Spacer(Modifier.height(8.dp))
                    TextButtonPlain(if (showAllRows) msg(R.string.module_show_first) else msg(R.string.module_show_all, shownRows.size)) {
                        showAllRows = !showAllRows
                    }
                }
            }
        }

        // 条形图（信道/场强/磁场波形）
        if (state.bars.isNotEmpty()) {
            SectionCard(title = state.barsTitle ?: msg(R.string.module_signal_distribution)) { BarChart(state.bars) }
        }

        // 技术指标（默认折叠，保持主界面清爽）
        if (state.metrics.isNotEmpty()) {
            SectionCard {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { showMetrics = !showMetrics },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(msg(R.string.module_metrics, state.metrics.size), color = Sh.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text(if (showMetrics) msg(R.string.home_collapse) else msg(R.string.home_expand), color = Sh.Dim, fontSize = 11.sp)
                }
                if (showMetrics) {
                    Spacer(Modifier.height(10.dp))
                    MetricGrid(state.metrics)
                }
            }
        }

        // 调试日志
        if (state.log.isNotEmpty()) {
            SectionCard {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { showLog = !showLog },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(msg(R.string.module_log, state.log.size), color = Sh.Text, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Text(if (showLog) msg(R.string.home_collapse) else msg(R.string.home_expand), color = Sh.Dim, fontSize = 11.sp)
                }
                if (showLog) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(InnerGlassShape)
                            .background(Color(0x55000000))
                            .padding(10.dp),
                    ) {
                        state.log.take(30).forEach {
                            Text(
                                it,
                                color = Sh.Dim,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 13.sp,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(92.dp))
    }
}

private fun kindOf(moduleId: String): String = when (moduleId) {
    "ble" -> "ble"
    "wifi" -> "wifi"
    else -> moduleId
}

@Composable
fun ToggleRow(label: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Sh.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            if (hint != null) Text(hint, color = Sh.Dim, fontSize = 10.sp, lineHeight = 14.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Sh.PrimaryBtnText,
                checkedTrackColor = Sh.Accent,
            ),
        )
    }
}

@Composable
fun ChoiceRow(label: String, hint: String?, choices: List<Int>, selected: Int, suffix: String, onPick: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, color = Sh.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        if (hint != null) Text(hint, color = Sh.Dim, fontSize = 10.sp, lineHeight = 14.sp)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            choices.forEach { c ->
                val on = c == selected
                Text(
                    "$c$suffix",
                    color = if (on) Sh.PrimaryBtnText else Sh.Text,
                    fontSize = 12.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier
                        .clip(PillShape)
                        .background(if (on) Sh.PrimaryBtn else Color(0x14FFFFFF))
                        .border(1.dp, Sh.GlassBorder, PillShape)
                        .clickable { onPick(c) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
fun ActionRow(vararg actions: Pair<String, () -> Unit>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        actions.forEach { (label, cb) ->
            GlassSecondaryButton(label) { cb() }
        }
    }
}
