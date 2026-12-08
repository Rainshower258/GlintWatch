package com.glintwatch.scan

import android.content.Context
import android.os.Build
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.TelephonyManager
import com.glintwatch.core.AppLog
import com.glintwatch.core.Bar
import com.glintwatch.core.Crash
import com.glintwatch.core.Detector
import com.glintwatch.core.Finding
import com.glintwatch.core.Metric
import com.glintwatch.core.ModuleUiState
import com.glintwatch.core.Modules
import com.glintwatch.core.Perms
import com.glintwatch.core.RowItem
import com.glintwatch.core.Severity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 读取系统上报的服务小区和邻区。邻区可能为空，信号变化仅供参考。 */
class CellScanner(private val ctx: Context) : Detector {

    override val id = Modules.CELL
    override val title = "蜂窝基站 / 小区"

    private val _state = MutableStateFlow(ModuleUiState(id = id, title = title))
    override val state: StateFlow<ModuleUiState> = _state.asStateFlow()

    private val tm = ctx.applicationContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private val log = ArrayDeque<String>()

    override fun start() {
        if (job?.isActive == true) return
        if (tm == null) {
            _state.update { it.copy(available = false, unavailableReason = "本机无蜂窝模块", statusText = "不可用") }
            return
        }
        job = scope.launch {
            _state.update { it.copy(running = true, statusText = "正在读取小区信息…") }
            while (true) {
                try {
                    publish()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Exception) {
                    Crash.log(id, t)
                }
                delay(4000)
            }
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
        _state.update { it.copy(running = false, statusText = "已停止") }
    }

    override fun close() {
        stop()
        scope.cancel()
    }

    private fun publish() {
        val t = tm ?: return
        if (!Perms.granted(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION)) {
            locationUnavailable()
            return
        }

        // Android 10 起由系统限流刷新，当前轮仍读取缓存。
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                t.requestCellInfoUpdate(
                    ctx.mainExecutor,
                    object : TelephonyManager.CellInfoCallback() {
                        override fun onCellInfo(cellInfo: MutableList<CellInfo>) = Unit
                    },
                )
            } catch (_: SecurityException) {
                locationUnavailable()
                return
            } catch (_: UnsupportedOperationException) {
                // 部分设备仅支持读取缓存。
            }
        }
        val cells: List<CellInfo> = try {
            t.allCellInfo?.toList() ?: emptyList()
        } catch (_: SecurityException) {
            locationUnavailable()
            return
        } catch (_: UnsupportedOperationException) {
            emptyList()
        }

        val findings = ArrayList<Finding>()
        val rows = ArrayList<RowItem>()
        val bars = ArrayList<Bar>()

        data class C(
            val tech: String,
            val registered: Boolean,
            val pci: Int,
            val ch: Long,
            val band: String,
            val rsrp: Int,
            val quality: String,
            val operator: String?,
            val timing: String?,
        )

        val parsed = ArrayList<C>()
        for (c in cells) {
            try {
                when {
                    c is CellInfoLte -> {
                        val ci = c.cellIdentity
                        val ss = c.cellSignalStrength
                        val pci = ci.pci
                        val earfcn = ci.earfcn
                        val op = if (Build.VERSION.SDK_INT >= 28) {
                            listOfNotNull(ci.mccString, ci.mncString).joinToString("-")
                        } else null
                        parsed.add(
                            C(
                                tech = "LTE",
                                registered = c.isRegistered,
                                pci = pci,
                                ch = earfcn.toLong(),
                                band = lteBand(earfcn),
                                rsrp = ss.rsrp,
                                quality = "RSRP ${ss.rsrp} / RSRQ ${ss.rsrq} / level ${ss.level}",
                                operator = op,
                                timing = if (ss.timingAdvance != Int.MAX_VALUE) {
                                    "TA ${ss.timingAdvance}"
                                } else null,
                            )
                        )
                    }
                    Build.VERSION.SDK_INT >= 29 && c is CellInfoNr -> {
                        val ci = c.cellIdentity as? android.telephony.CellIdentityNr
                        val ss = c.cellSignalStrength as? android.telephony.CellSignalStrengthNr
                        parsed.add(
                            C(
                                tech = "NR(5G)",
                                registered = c.isRegistered,
                                pci = ci?.pci ?: -1,
                                ch = ci?.nrarfcn?.toLong() ?: -1,
                                band = nrBand(ci?.nrarfcn ?: -1),
                                rsrp = ss?.ssRsrp ?: Int.MAX_VALUE,
                                quality = "SS-RSRP ${ss?.ssRsrp ?: "?"} / SS-SINR ${ss?.ssSinr ?: "?"}",
                                operator = ci?.let { listOfNotNull(it.mccString, it.mncString).joinToString("-") }
                                    ?.ifBlank { null },
                                timing = null,
                            )
                        )
                    }
                    c is CellInfoGsm -> {
                        val ci = c.cellIdentity
                        parsed.add(
                            C(
                                tech = "GSM(2G)",
                                registered = c.isRegistered,
                                pci = ci.bsic,
                                ch = ci.arfcn.toLong(),
                                band = "GSM",
                                rsrp = c.cellSignalStrength.dbm,
                                quality = "dBm ${c.cellSignalStrength.dbm} / LAC ${ci.lac} / CID ${ci.cid}",
                                operator = null,
                                timing = null,
                            )
                        )
                    }
                    c is CellInfoWcdma -> {
                        val ci = c.cellIdentity
                        parsed.add(
                            C(
                                tech = "WCDMA(3G)",
                                registered = c.isRegistered,
                                pci = ci.psc,
                                ch = ci.uarfcn.toLong(),
                                band = "UMTS",
                                rsrp = c.cellSignalStrength.dbm,
                                quality = "dBm ${c.cellSignalStrength.dbm} / LAC ${ci.lac} / CID ${ci.cid}",
                                operator = null,
                                timing = null,
                            )
                        )
                    }
                }
            } catch (e: RuntimeException) {
                note("跳过不可读取的小区记录（${e.javaClass.simpleName}）")
            }
        }

        // 系统可能重复上报同一小区。
        val unique = parsed.distinctBy { "${it.tech}|${it.pci}|${it.ch}|${it.rsrp}" }

        val sorted = unique.sortedWith(compareByDescending<C> { it.registered }.thenByDescending { it.rsrp })
        val serving = unique.firstOrNull { it.registered }

        for (c in sorted) {
            val lvl = rsrpSeverity(c.rsrp)
            rows.add(
                RowItem(
                    id = "${c.tech}:${c.pci}:${c.ch}",
                    title = "${if (c.registered) "服务小区" else "邻区"} · ${c.tech} · ${c.band}",
                    subtitle = buildString {
                        append("PCI/PSC ").append(c.pci)
                        append("  ·  ").append(if (c.tech.startsWith("NR")) "NR-ARFCN " else "EARFCN/ARFCN ").append(c.ch)
                        if (!c.operator.isNullOrBlank()) append("  ·  PLMN ").append(c.operator)
                        if (c.timing != null) append("  ·  ").append(c.timing)
                        append('\n').append(c.quality)
                    },
                    badge = if (c.registered) "已驻留" else null,
                    severity = lvl,
                    trailing = if (c.rsrp == Int.MAX_VALUE) null else "${c.rsrp} dBm",
                    fraction = rsrpFraction(c.rsrp),
                )
            )
            bars.add(
                Bar(
                    label = "${c.tech.substringBefore('(')}-${c.pci}",
                    fraction = rsrpFraction(c.rsrp),
                    text = "${c.rsrp}",
                    severity = lvl,
                )
            )
        }

        // 单独看到 2G 邻区仅作信息展示。
        val gsm = unique.filter { it.tech.startsWith("GSM") }
        if (gsm.isNotEmpty() && serving != null && serving.tech != "GSM(2G)") {
            findings.add(
                Finding(
                    key = "cell:2g",
                    severity = Severity.INFO,
                    confidence = 18,
                    title = "在驻留 ${serving.tech} 的同时看到 ${gsm.size} 个 2G 小区",
                    detail = "同时收到不同制式的邻区信号可能是正常测量，此项仅供参考。",
                    module = id,
                )
            )
        }
        // 多个小区可共享 PCI 和频点，重复组合仅记入日志。
        val dupPci = unique.groupBy { it.pci to it.ch }.filter { it.value.size > 1 }
        if (dupPci.isNotEmpty()) {
            note("同一 PCI/频点出现 ${dupPci.size} 组重复上报（已去重，不再作为异常结论）")
        }

        if (cells.isEmpty()) {
            val reason = when {
                Perms.airplaneOn(ctx) -> "当前处于飞行模式"
                t.simState != TelephonyManager.SIM_STATE_READY -> "SIM 卡未就绪（无卡/未解锁）"
                else -> "无服务或系统未上报小区信息"
            }
            _state.update {
                it.copy(
                    available = true,
                    statusText = "未读取到小区（$reason）",
                    metrics = listOf(
                        Metric("状态", "无小区信息", reason),
                        Metric("运营商", t.networkOperatorName ?: "-"),
                        Metric("飞行模式", if (Perms.airplaneOn(ctx)) "开" else "关"),
                    ),
                    rowsTitle = null,
                    rows = emptyList(),
                    barsTitle = null,
                    bars = emptyList(),
                    findings = emptyList(),
                    note = "蜂窝模块在无卡/无服务时读不到基站列表，这是正常的，不影响 Wi-Fi/BLE/局域网三个模块工作。",
                    tick = it.tick + 1,
                    log = logSnapshot(),
                )
            }
            return
        }

        val simName = try {
            t.simOperatorName
        } catch (_: UnsupportedOperationException) {
            null
        }
        val roaming = try {
            t.isNetworkRoaming
        } catch (_: UnsupportedOperationException) {
            null
        }

        val metrics = listOf(
            Metric("服务小区", serving?.let { "${it.tech} ${it.band} PCI${it.pci}" } ?: "无", "当前驻留小区"),
            Metric("小区总数", "${unique.size}", "服务小区 + 可读到的邻区"),
            Metric("邻区数", "${unique.count { !it.registered }}", if (unique.count { !it.registered } == 0) "系统未上报邻区（Android 12+ 常见）" else null),
            Metric("运营商", t.networkOperatorName ?: "-", simName?.let { "SIM: $it" }),
            Metric("漫游", when (roaming) {
                true -> "是"
                false -> "否"
                null -> "未知"
            }),
        )

        _state.update {
            it.copy(
                running = true,
                available = true,
                unavailableReason = null,
                statusText = "已读取 ${unique.size} 个小区 · ${stamp()}",
                metrics = metrics,
                barsTitle = "各小区场强（RSRP/dBm，越靠右越强）",
                bars = bars,
                rowsTitle = "小区明细",
                rows = rows,
                findings = findings,
                note = "提示：Android 12 起普通应用多数只能拿到服务小区，邻区为空属于系统限制。",
                tick = it.tick + 1,
                log = logSnapshot(),
            )
        }
    }

    private fun locationUnavailable() {
        _state.update {
            ModuleUiState(id = id, title = title, running = it.running, available = false,
                unavailableReason = "缺少精确位置权限，无法读取小区信息", statusText = "缺权限", tick = it.tick)
        }
    }

    private fun stamp(): String =
        java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())

    private fun note(s: String) {
        AppLog.i(id, s)
        synchronized(log) {
            log.addFirst("[${stamp()}] $s")
            while (log.size > 40) log.removeLast()
        }
    }

    private fun logSnapshot(): List<String> = synchronized(log) { log.toList() }

    private fun rsrpSeverity(rsrp: Int): Severity = when {
        rsrp == Int.MAX_VALUE -> Severity.INFO
        rsrp >= -85 -> Severity.INFO
        rsrp >= -100 -> Severity.INFO
        rsrp >= -110 -> Severity.LOW
        else -> Severity.MEDIUM
    }

    private fun rsrpFraction(rsrp: Int): Float {
        if (rsrp == Int.MAX_VALUE) return 0f
        // RSRP 常见区间 -140..-44
        return ((rsrp + 140).coerceIn(0, 96)) / 96f
    }

    /** EARFCN → LTE 频段（常用频段子集，近似映射） */
    private fun lteBand(earfcn: Int): String {
        if (earfcn == Int.MAX_VALUE) return "LTE"
        val name = when (earfcn) {
            in 0..599 -> "B1(2100)"
            in 600..1199 -> "B2(1900)"
            in 1200..1949 -> "B3(1800)"
            in 1950..2399 -> "B4(AWS)"
            in 2400..2649 -> "B5(850)"
            in 2750..3449 -> "B7(2600)"
            in 3450..3799 -> "B8(900)"
            in 5010..5179 -> "B12(700)"
            in 5180..5279 -> "B13(700)"
            in 5730..5849 -> "B17(700)"
            in 6150..6449 -> "B20(800)"
            in 9210..9659 -> "B28(700)"
            in 36200..36349 -> "B34(2010)"
            in 37750..38249 -> "B38(TDD2600)"
            in 38250..38649 -> "B39(TDD1900)"
            in 38650..39649 -> "B40(TDD2300)"
            in 39650..41589 -> "B41(TDD2500)"
            else -> "LTE?"
        }
        return name
    }

    private fun nrBand(nrarfcn: Int): String = when (nrarfcn) {
        -1 -> "NR"
        in 422000..434000 -> "n1(2100)"
        in 361000..376000 -> "n3(1800)"
        in 151600..160600 -> "n28(700)"
        in 499200..537999 -> "n41(2500)"
        in 620000..653333 -> "n78(3500)"
        in 693334..733333 -> "n79(4900)"
        // 下行 NR-ARFCN（TS 38.104）：n5 869–894MHz、n8 925–960MHz
        in 173800..178800 -> "n5(850)"
        in 185000..192000 -> "n8(900)"
        else -> "NR?"
    }
}
