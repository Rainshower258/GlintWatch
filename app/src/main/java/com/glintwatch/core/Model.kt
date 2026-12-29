package com.glintwatch.core

import com.glintwatch.R
import com.glintwatch.i18n.UiMessage
import com.glintwatch.i18n.msg

/**
 * 统一的数据模型：所有侦测模块都把自己的结果折算成 [ModuleUiState]，
 * 这样界面层只需要一套通用渲染逻辑，模块之间互不耦合。
 */

enum class Severity(private val labelId: Int, val weight: Double) {
    INFO(R.string.risk_info, 0.0),
    LOW(R.string.risk_notice, 8.0),
    MEDIUM(R.string.risk_possible_match, 22.0),
    HIGH(R.string.home_suspicious, 42.0),
    CRITICAL(R.string.risk_strong_evidence, 62.0);

    val label: String get() = msg(labelId)

    /** 数值越大风险越高（INFO=0 … CRITICAL=4），供排序与筛选统一比较 */
    val rank: Int get() = ordinal
}

/**
 * 一条侦测结论。
 *
 * @param confidence 0..100，表示"这条判断有多可信"，不是信号强度。
 *   指纹命中（OUI/SSID 精确匹配）给高值；纯启发式（磁场异常、常驻信标）给低值。
 * @param evidence 支撑这条结论的原始证据（会被展示给用户，便于人工复核）。
 */
data class Finding(
    val key: String,
    val severity: Severity,
    val confidence: Int,
    val title: String,
    val detail: String,
    val module: String,
    val evidence: List<String> = emptyList(),
    /** 来自用户自定义关注名单的命中：单独展示提醒，不计入独立摄像头风险分 */
    val fromUserRule: Boolean = false,
) {
    val contribution: Double get() = if (fromUserRule) 0.0 else severity.weight * (confidence.coerceIn(0, 100) / 100.0)
}

/** 顶部指标卡 */
data class Metric(
    val label: String,
    val value: String,
    val hint: String? = null,
    val severity: Severity = Severity.INFO,
)

/** 横向条形图（信道占用 / 信号强度排行 / 基站场强） */
data class Bar(
    val label: String,
    val fraction: Float,
    val text: String,
    val severity: Severity = Severity.INFO,
    /** 供点击定位用（例如 BLE 设备 MAC、信道号） */
    val key: String? = null,
)

/** 列表行 */
data class RowItem(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val badge: String? = null,
    val severity: Severity = Severity.INFO,
    val trailing: String? = null,
    val fraction: Float? = null,
    val selectable: Boolean = false,
    val evidence: List<String> = emptyList(),
    // 供常规列表行内一键加白 / 加黑使用
    val quickIp: String? = null,
    val quickPort: Int? = null,
    val quickMac: String? = null,
    val quickKeyword: String? = null,
    val isWhitelisted: Boolean = false,
    val isBlacklisted: Boolean = false,
)

data class ModuleUiState(
    val id: String,
    val title: String,
    val running: Boolean = false,
    /** 用户已开启但因蓝牙关闭/缺权限等原因处于等待恢复态，按钮应显示「取消等待」 */
    val waiting: Boolean = false,
    val available: Boolean = true,
    val statusMessage: UiMessage = UiMessage(R.string.main_idle),
    val unavailableReason: UiMessage? = null,
    val metrics: List<Metric> = emptyList(),
    val barsTitle: String? = null,
    val bars: List<Bar> = emptyList(),
    val rowsTitle: String? = null,
    val rows: List<RowItem> = emptyList(),
    val findings: List<Finding> = emptyList(),
    val note: String? = null,
    /** 每轮扫描自增，用于触发列表动画/滚动重置 */
    val tick: Long = 0,
    /** 原始可读日志（真机排障用） */
    val log: List<String> = emptyList(),
) {
    val statusText: String get() = statusMessage.render()
}

/** 各模块 ID 常量 */
object Modules {
    const val WIFI = "wifi"
    const val BLE = "ble"
    const val CELL = "cell"
    const val LAN = "lan"
    const val MAG = "mag"
    const val IR = "ir"
    const val RADAR = "radar"

    val ORDER = listOf(WIFI, BLE, LAN, CELL, MAG, IR)
}

/** 模块统一接口。start/stop 必须幂等。 */
interface Detector {
    val id: String
    val title: String
    val state: kotlinx.coroutines.flow.StateFlow<ModuleUiState>
    fun start()
    fun stop()
    /** 宿主要销毁时释放协程作用域/后台线程，默认仅停扫 */
    fun close() = stop()
}

/** 全局风险汇总 */
data class RiskSummary(
    val score: Int,
    val label: String,
    val detail: String,
    val topFindings: List<Finding>,
)

object Score {
    /** 独立证据按贡献降序累加，权重逐项减半。名单命中单独展示。 */
    fun overall(findings: List<Finding>): RiskSummary {
        val independent = findings
            .filter { it.severity != Severity.INFO && !it.fromUserRule }
            .sortedByDescending { it.contribution }
        val userRuleHits = findings.filter { it.fromUserRule }
        var total = 0.0
        var factor = 1.0
        for (f in independent) {
            total += f.contribution * factor
            factor *= 0.5
            if (factor < 0.03) break
        }
        val score = total.coerceIn(0.0, 100.0).toInt()
        val label = when {
            score >= 65 -> msg(R.string.risk_device_findings_need_review)
            score >= 38 -> msg(R.string.risk_several_device_findings)
            score >= 18 -> msg(R.string.risk_possible_signal_matches)
            score >= 6 -> msg(R.string.risk_minor_signal_activity)
            else -> msg(R.string.risk_no_obvious_anomalies)
        }
        val detail = when {
            score >= 65 -> msg(R.string.risk_at_least_one_module_found_a)
            score >= 38 -> msg(R.string.risk_several_signals_point_to_similar_devices)
            score >= 18 -> msg(R.string.risk_some_signals_merit_a_closer_look)
            score >= 6 -> msg(R.string.risk_only_weak_or_occasional_signals_were)
            userRuleHits.isNotEmpty() -> msg(R.string.risk_no_independent_camera_findings_watchlist_matches, userRuleHits.size)
            else -> msg(R.string.risk_no_clear_findings_from_active_modules)
        }
        val top = (userRuleHits + independent).take(8)
        return RiskSummary(score, label, detail, top)
    }
}
