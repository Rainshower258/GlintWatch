package com.glintwatch.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.WifiFind
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glintwatch.EnvInfo
import com.glintwatch.R
import com.glintwatch.core.Finding
import com.glintwatch.core.ModuleUiState
import com.glintwatch.core.Modules
import com.glintwatch.core.RiskSummary
import com.glintwatch.core.Severity
import com.glintwatch.i18n.msg
import com.glintwatch.scan.FingerprintSweep

/** 显示巡检摘要、快速排查入口以及各模块上报的线索。 */
@Composable
fun OverviewScreen(
    env: EnvInfo,
    summary: RiskSummary,
    states: Map<String, ModuleUiState>,
    sweep: FingerprintSweep.SweepState,
    findings: List<Finding>,
    runningCount: Int,
    onRequestPerms: () -> Unit,
    onStartQuickSweep: () -> Unit,
    onStopQuickSweep: () -> Unit,
    onStopAll: () -> Unit,
    onGoNetwork: (String) -> Unit,
    onGoPhysical: (String) -> Unit,
    onGoRecords: (String) -> Unit,
    onLocateModule: (String) -> Unit,
) {
    var showEnvDetail by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        // 权限/环境轻量提示条（仅异常时或点开详情时展开）
        if (env.missingPerms.isNotEmpty()) {
            SectionCard(tint = Sh.of(Severity.HIGH).copy(alpha = 0.12f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(msg(R.string.home_scan_permissions_needed), color = Sh.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            msg(R.string.home_missing, env.missingPerms.joinToString(msg(R.string.list_separator)) { msg(it) }),
                            color = Sh.Dim,
                            fontSize = 11.sp,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    GlassPrimaryButton(msg(R.string.home_allow)) { onRequestPerms() }
                }
            }
        } else if (!env.locationOn) {
            SectionCard(tint = Sh.of(Severity.MEDIUM).copy(alpha = 0.10f)) {
                Text(
                    msg(R.string.location_disabled_hint),
                    color = Sh.Text,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
            }
        }

        // 风险评分与快速排查入口。
        SectionCard {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val ringColor = riskColor(summary.score)
                val progress = (summary.score / 100f).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier.size(138.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(138.dp)) {
                        val strokeW = 9.dp.toPx()
                        val pad = strokeW / 2f + 2.dp.toPx()
                        val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
                        // 底层柔和轨道
                        drawArc(
                            color = Color(0x18FFFFFF),
                            startAngle = 140f,
                            sweepAngle = 260f,
                            useCenter = false,
                            topLeft = Offset(pad, pad),
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round),
                        )
                        // 当前状态弧（平静时给一段柔海沫青完整圆弧，有风险时按分值显示）
                        val sweepAngle = if (summary.score == 0) 260f else (260f * progress).coerceAtLeast(18f)
                        drawArc(
                            color = ringColor.copy(alpha = if (summary.score == 0) 0.55f else 0.85f),
                            startAngle = 140f,
                            sweepAngle = sweepAngle,
                            useCenter = false,
                            topLeft = Offset(pad, pad),
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round),
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "${summary.score}",
                            color = Sh.Text,
                            fontSize = 36.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                        )
                        Text(
                            calmHeadline(summary.score),
                            color = ringColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (summary.score == 0) msg(R.string.quick_scan_warning)
                    else summary.detail + msg(R.string.quick_scan_warning_short),
                    color = Sh.Dim,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
                Spacer(Modifier.height(14.dp))
                GlassPrimaryButton(
                    text = if (sweep.running) msg(R.string.home_scanning_tap_to_stop) else msg(R.string.home_quick_scan),
                    modifier = Modifier.fillMaxWidth(),
                    color = if (sweep.running) Color(0x28FFFFFF) else Sh.PrimaryBtn,
                    textColor = if (sweep.running) Sh.Text else Sh.PrimaryBtnText,
                ) {
                    if (sweep.running) onStopQuickSweep() else onStartQuickSweep()
                }
                if (sweep.lastFinishedAt != null || sweep.running) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        sweep.statusText,
                        color = Sh.Dim,
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                    )
                }
                if (runningCount > 0) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusPill(true, msg(R.string.home_active_modules, runningCount))
                        TextButtonPlain(msg(R.string.home_stop_all)) { onStopAll() }
                    }
                }
            }
        }

        // 按排查场景进入对应模块。
        Spacer(Modifier.height(2.dp))
        ScenarioCard(
            icon = Icons.Outlined.WifiFind,
            title = msg(R.string.home_network),
            subtitle = msg(R.string.home_network_hint),
            status = lanShortStatus(states[Modules.LAN]),
        ) { onGoNetwork(Modules.LAN) }

        ScenarioCard(
            icon = Icons.Outlined.CenterFocusWeak,
            title = msg(R.string.home_ir),
            subtitle = msg(R.string.home_ir_hint),
            status = if (states[Modules.IR]?.running == true) msg(R.string.home_active) else msg(R.string.home_check),
        ) { onGoPhysical(Modules.IR) }

        ScenarioCard(
            icon = Icons.Outlined.MyLocation,
            title = msg(R.string.home_tracker),
            subtitle = msg(R.string.home_tracker_hint),
            status = if (states[Modules.MAG]?.running == true) msg(R.string.home_scanning) else msg(R.string.home_locate),
        ) { onGoPhysical(Modules.MAG) }

        // 汇总命中证据（可直接下钻）
        if (findings.isNotEmpty()) {
            SectionCard(
                title = msg(R.string.home_findings, findings.size),
                subtitle = msg(R.string.home_findings_hint),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    findings.forEach { f ->
                        FindingCard(f) { onLocateModule(f.module) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                GlassSecondaryButton(msg(R.string.home_export_scan_report), modifier = Modifier.fillMaxWidth()) {
                    onGoRecords("reports")
                }
            }
        }

        // 折叠的环境状态摘要。
        SectionCard {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { showEnvDetail = !showEnvDetail },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(msg(R.string.home_environment_and_limits), color = Sh.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "${env.label}" + (env.localIp?.let { " · $it" } ?: ""),
                        color = Sh.Dim,
                        fontSize = 10.sp,
                    )
                }
                Text(if (showEnvDetail) msg(R.string.home_collapse) else msg(R.string.home_expand), color = Sh.Dim, fontSize = 11.sp)
            }
            if (showEnvDetail) {
                Spacer(Modifier.height(10.dp))
                KeyValue(msg(R.string.home_wi_fi), env.ssid ?: msg(R.string.home_disconnected))
                KeyValue(msg(R.string.home_local_ip), env.localIp ?: msg(R.string.home_no_local_address))
                KeyValue(msg(R.string.home_airplane_mode), if (env.airplane) msg(R.string.home_enabled) else msg(R.string.home_off))
                KeyValue(msg(R.string.home_location), if (env.locationOn) msg(R.string.home_on) else msg(R.string.location_off))
                KeyValue(msg(R.string.home_permissions), if (env.missingPerms.isEmpty()) msg(R.string.home_granted) else msg(R.string.permissions_missing_count, env.missingPerms.size))
                Spacer(Modifier.height(8.dp))
                Text(
                    msg(R.string.home_limitations),
                    color = Sh.Dim,
                    fontSize = 10.sp,
                    lineHeight = 15.sp,
                )
            }
        }
        Spacer(Modifier.height(92.dp))
    }
}

@Composable
private fun ScenarioCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    status: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(GlassCardShape)
            .background(Sh.GlassFill)
            .border(1.dp, Sh.GlassBorder, GlassCardShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color(0x14FFFFFF))
                .border(1.dp, Sh.GlassBorder, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = title, tint = Sh.Accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Sh.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = Sh.Dim, fontSize = 11.sp, lineHeight = 15.sp)
        }
        Spacer(Modifier.width(8.dp))
        Text(status, color = Sh.Dim, fontSize = 11.sp)
    }
}

private fun lanShortStatus(st: ModuleUiState?): String = when {
    st == null -> msg(R.string.home_check)
    st.running -> msg(R.string.lan_scanning)
    st.findings.isNotEmpty() -> msg(R.string.lan_findings_count, st.findings.size)
    st.tick > 0 -> msg(R.string.home_checked)
    else -> msg(R.string.home_check)
}

private fun calmHeadline(score: Int): String = when {
    score >= 65 -> msg(R.string.home_high_risk)
    score >= 38 -> msg(R.string.home_suspicious)
    score >= 18 -> msg(R.string.home_review)
    score >= 6 -> msg(R.string.home_minor_signs)
    else -> msg(R.string.home_no_clear_signs)
}

private fun riskColor(score: Int) = when {
    score >= 65 -> Sh.of(Severity.CRITICAL)
    score >= 38 -> Sh.of(Severity.HIGH)
    score >= 18 -> Sh.of(Severity.MEDIUM)
    score >= 6 -> Sh.of(Severity.LOW)
    else -> Sh.Accent
}
