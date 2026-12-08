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
import com.glintwatch.core.Finding
import com.glintwatch.core.ModuleUiState
import com.glintwatch.core.Modules
import com.glintwatch.core.RiskSummary
import com.glintwatch.core.Severity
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
                        Text("需要授予扫描权限", color = Sh.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "缺少：${env.missingPerms.joinToString("、")}",
                            color = Sh.Dim,
                            fontSize = 11.sp,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    GlassPrimaryButton("一键开启") { onRequestPerms() }
                }
            }
        } else if (!env.locationOn) {
            SectionCard(tint = Sh.of(Severity.MEDIUM).copy(alpha = 0.10f)) {
                Text(
                    "系统定位总开关未打开，Wi-Fi 列表可能为空。如需扫描周边热点，请先在系统里打开定位开关。",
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
                    if (summary.score == 0) "快扫会主动探测同网设备，仅限自有或经管理员授权的网络。"
                    else summary.detail + " 快扫仅限自有或经管理员授权的网络。",
                    color = Sh.Dim,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
                Spacer(Modifier.height(14.dp))
                GlassPrimaryButton(
                    text = if (sweep.running) "快速排查中…（点此停止）" else "一键快速排查",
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
                        StatusPill(true, "当前运行中 $runningCount 个模块")
                        TextButtonPlain("全部停止") { onStopAll() }
                    }
                }
            }
        }

        // 按排查场景进入对应模块。
        Spacer(Modifier.height(2.dp))
        ScenarioCard(
            icon = Icons.Outlined.WifiFind,
            title = "查房间网络",
            subtitle = "仅在自有或获授权 Wi-Fi 下清点同网设备与周边热点",
            status = lanShortStatus(states[Modules.LAN]),
        ) { onGoNetwork(Modules.LAN) }

        ScenarioCard(
            icon = Icons.Outlined.CenterFocusWeak,
            title = "关灯查镜头",
            subtitle = "暗房找红外夜视小灯与手电镜片反光",
            status = if (states[Modules.IR]?.running == true) "检测中" else "去排查",
        ) { onGoPhysical(Modules.IR) }

        ScenarioCard(
            icon = Icons.Outlined.MyLocation,
            title = "贴近找位置",
            subtitle = "用磁场贴墙扫描和蓝牙/Wi-Fi 信号寻踪",
            status = if (states[Modules.MAG]?.running == true) "磁场运行中" else "去定位",
        ) { onGoPhysical(Modules.MAG) }

        // 汇总命中证据（可直接下钻）
        if (findings.isNotEmpty()) {
            SectionCard(
                title = "发现的线索（${findings.size}）",
                subtitle = "按风险从高到低排列，可进入对应页面核实或标为自己设备",
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    findings.forEach { f ->
                        FindingCard(f) { onLocateModule(f.module) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                GlassSecondaryButton("导出本次排查报告", modifier = Modifier.fillMaxWidth()) {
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
                    Text("当前环境与排查说明", color = Sh.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "${env.label}" + (env.localIp?.let { " · $it" } ?: ""),
                        color = Sh.Dim,
                        fontSize = 10.sp,
                    )
                }
                Text(if (showEnvDetail) "收起" else "展开", color = Sh.Dim, fontSize = 11.sp)
            }
            if (showEnvDetail) {
                Spacer(Modifier.height(10.dp))
                KeyValue("当前 Wi-Fi", env.ssid ?: "未连接")
                KeyValue("本机地址", env.localIp ?: "无局域网地址")
                KeyValue("飞行模式", if (env.airplane) "已开启" else "关闭")
                KeyValue("定位开关", if (env.locationOn) "已打开" else "未打开")
                KeyValue("权限状态", if (env.missingPerms.isEmpty()) "齐全" else "缺 ${env.missingPerms.size} 项")
                Spacer(Modifier.height(8.dp))
                Text(
                    "边界提醒：手机无法发现纯离线只插 SD 卡且无红外灯的设备、有线模拟摄像头及 1.2G/5.8G 模拟图传；发现可疑物请保留现场，勿遮挡或拆卸消防、电气设施。",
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
    st == null -> "去排查"
    st.running -> "扫描中"
    st.findings.isNotEmpty() -> "${st.findings.size} 条线索"
    st.tick > 0 -> "已排查"
    else -> "去排查"
}

private fun calmHeadline(score: Int): String = when {
    score >= 65 -> "发现高危目标"
    score >= 38 -> "高度可疑"
    score >= 18 -> "值得留意"
    score >= 6 -> "略有线索"
    else -> "环境平静"
}

private fun riskColor(score: Int) = when {
    score >= 65 -> Sh.of(Severity.CRITICAL)
    score >= 38 -> Sh.of(Severity.HIGH)
    score >= 18 -> Sh.of(Severity.MEDIUM)
    score >= 6 -> Sh.of(Severity.LOW)
    else -> Sh.Accent
}
