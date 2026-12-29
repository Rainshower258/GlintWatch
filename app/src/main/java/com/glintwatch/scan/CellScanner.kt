package com.glintwatch.scan

import android.content.Context
import android.os.Build
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.TelephonyManager
import com.glintwatch.R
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
import com.glintwatch.i18n.UiMessage
import com.glintwatch.i18n.msg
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
    override val title get() = msg(R.string.cell_cell_towers)

    private val _state = MutableStateFlow(ModuleUiState(id = id, title = title))
    override val state: StateFlow<ModuleUiState> = _state.asStateFlow()

    private val tm = ctx.applicationContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private val log = ArrayDeque<String>()

    override fun start() {
        if (job?.isActive == true) return
        if (tm == null) {
            _state.update { it.copy(available = false, unavailableReason = UiMessage(R.string.cell_this_phone_has_no_cellular_radio), statusMessage = UiMessage(R.string.report_unavailable)) }
            return
        }
        job = scope.launch {
            _state.update { it.copy(running = true, statusMessage = UiMessage(R.string.cell_reading_cell_information)) }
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
        _state.update { it.copy(running = false, statusMessage = UiMessage(R.string.tracker_stopped)) }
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
                note(msg(R.string.cell_skipped_unreadable_cell_record, e.javaClass.simpleName))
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
                    title = "${if (c.registered) msg(R.string.cell_serving_cell) else msg(R.string.cell_neighbor)} · ${c.tech} · ${c.band}",
                    subtitle = buildString {
                        append("PCI/PSC ").append(c.pci)
                        append("  ·  ").append(if (c.tech.startsWith("NR")) "NR-ARFCN " else "EARFCN/ARFCN ").append(c.ch)
                        if (!c.operator.isNullOrBlank()) append("  ·  PLMN ").append(c.operator)
                        if (c.timing != null) append("  ·  ").append(c.timing)
                        append('\n').append(c.quality)
                    },
                    badge = if (c.registered) msg(R.string.cell_connected) else null,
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
                    title = msg(R.string.cell_serving_network_nearby_g_cells, serving.tech, gsm.size),
                    detail = msg(R.string.cell_neighboring_cells_can_use_different_network),
                    module = id,
                )
            )
        }
        // 多个小区可共享 PCI 和频点，重复组合仅记入日志。
        val dupPci = unique.groupBy { it.pci to it.ch }.filter { it.value.size > 1 }
        if (dupPci.isNotEmpty()) {
            note(msg(R.string.cell_duplicate_reports_on_the_same_pci, dupPci.size))
        }

        if (cells.isEmpty()) {
            val reason = when {
                Perms.airplaneOn(ctx) -> msg(R.string.cell_airplane_mode_is_on)
                t.simState != TelephonyManager.SIM_STATE_READY -> msg(R.string.cell_sim_missing_or_locked)
                else -> msg(R.string.cell_no_service_or_cell_data_unavailable)
            }
            _state.update {
                it.copy(
                    available = true,
                    statusMessage = UiMessage(R.string.cell_no_cell_data, reason),
                    metrics = listOf(
                        Metric(msg(R.string.cell_status), msg(R.string.cell_no_data), reason),
                        Metric(msg(R.string.cell_carrier), t.networkOperatorName ?: "-"),
                        Metric(msg(R.string.home_airplane_mode), if (Perms.airplaneOn(ctx)) msg(R.string.cell_on) else msg(R.string.cell_off)),
                    ),
                    rowsTitle = null,
                    rows = emptyList(),
                    barsTitle = null,
                    bars = emptyList(),
                    findings = emptyList(),
                    note = msg(R.string.cell_cell_data_may_be_unavailable_without),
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
            Metric(msg(R.string.cell_serving_cell), serving?.let { "${it.tech} ${it.band} PCI${it.pci}" } ?: msg(R.string.cell_none), msg(R.string.cell_current)),
            Metric(msg(R.string.cell_total_cells), "${unique.size}", msg(R.string.cell_serving_and_visible_neighboring_cells)),
            Metric(msg(R.string.cell_neighbors), "${unique.count { !it.registered }}", if (unique.count { !it.registered } == 0) msg(R.string.cell_no_neighbors_reported_common_on_android) else null),
            Metric(msg(R.string.cell_carrier), t.networkOperatorName ?: "-", simName?.let { "SIM: $it" }),
            Metric(msg(R.string.cell_roaming), when (roaming) {
                true -> msg(R.string.cell_yes)
                false -> msg(R.string.cell_no)
                null -> msg(R.string.wifi_unknown)
            }),
        )

        _state.update {
            it.copy(
                running = true,
                available = true,
                unavailableReason = null,
                statusMessage = UiMessage(R.string.cell_cells, unique.size, stamp()),
                metrics = metrics,
                barsTitle = msg(R.string.cell_cell_signal_rsrp_in_dbm_longer),
                bars = bars,
                rowsTitle = msg(R.string.cell_cell_details),
                rows = rows,
                findings = findings,
                note = msg(R.string.cell_on_android_and_later_apps_may),
                tick = it.tick + 1,
                log = logSnapshot(),
            )
        }
    }

    private fun locationUnavailable() {
        _state.update {
            ModuleUiState(id = id, title = title, running = it.running, available = false,
                unavailableReason = UiMessage(R.string.cell_precise_location_permission_required_to_read), statusMessage = UiMessage(R.string.main_permissions), tick = it.tick)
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
