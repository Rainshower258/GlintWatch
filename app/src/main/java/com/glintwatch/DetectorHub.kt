package com.glintwatch

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import com.glintwatch.core.AppLog
import com.glintwatch.core.CustomRule
import com.glintwatch.core.CustomRulesEngine
import com.glintwatch.core.CustomRulesStore
import com.glintwatch.core.Detector
import com.glintwatch.core.Finding
import com.glintwatch.core.ModuleControl
import com.glintwatch.core.ModuleUiState
import com.glintwatch.core.Modules
import com.glintwatch.core.Net
import com.glintwatch.core.Perms
import com.glintwatch.core.ReportSnapshot
import com.glintwatch.core.ReportStore
import com.glintwatch.core.RiskSummary
import com.glintwatch.core.RuleListType
import com.glintwatch.core.Score
import com.glintwatch.core.WifiTargetSamples
import com.glintwatch.i18n.AppText
import com.glintwatch.i18n.msg
import com.glintwatch.scan.BleScanner
import com.glintwatch.scan.CellScanner
import com.glintwatch.scan.FingerprintSweep
import com.glintwatch.scan.IrScanner
import com.glintwatch.scan.LanScanner
import com.glintwatch.scan.MagScanner
import com.glintwatch.scan.WifiScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 寻踪目标 */
data class RadarTarget(val kind: String, val id: String, val label: String)

/** 当前网络传输方式和无线模块的可用状态。 */
data class EnvInfo(
    val hasWifi: Boolean = false,
    val hasCellular: Boolean = false,
    val hasInternet: Boolean = false,
    val wifiConnected: Boolean = false,
    val ssid: String? = null,
    val localIp: String? = null,
    val gateway: String? = null,
    val airplane: Boolean = false,
    val wifiSwitchOn: Boolean = false,
    /** Wi-Fi 关着时系统仍允许扫描（scan-only 模式），Wi-Fi 模块照常可用 */
    val scanAlways: Boolean = false,
    val locationOn: Boolean = false,
    val missingPerms: List<Int> = emptyList(),
) {
    val label: String
        get() = when {
            wifiConnected && hasInternet -> msg(R.string.hub_wi_fi_with_internet)
            wifiConnected && !hasInternet -> msg(R.string.hub_wi_fi_without_internet_local_checks)
            hasCellular && hasInternet -> msg(R.string.hub_mobile_data)
            hasCellular -> msg(R.string.hub_cellular_without_data)
            else -> msg(R.string.hub_offline)
        }
}

/** 用 AndroidViewModel 托管 DetectorHub，避免 Activity 重建时泄漏协程和相机线程 */
class DetectorHubViewModel(app: Application) : AndroidViewModel(app) {
    val hub = DetectorHub(app)

    override fun onCleared() {
        hub.close()
    }
}

/** 协调侦测模块的前台生命周期，汇总评分并维护寻踪目标的信号记录。 */
class DetectorHub(private val app: Application) {

    val logHub = AppLog.init(app)
    val rulesStore = CustomRulesStore(app)
    val reportStore = ReportStore(app)
    val sweep = FingerprintSweep(app) { rulesStore.rules.value }

    val wifi = WifiScanner(app) { rulesStore.rules.value }
    val ble = BleScanner(app) { rulesStore.rules.value }
    val cell = CellScanner(app)
    val lan = LanScanner(app) { rulesStore.rules.value }
    val mag = MagScanner(app)
    val ir = IrScanner(app)

    val detectors: List<Detector> = listOf(wifi, ble, lan, cell, mag, ir)
    private val byId: Map<String, Detector> = detectors.associateBy { it.id }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 显式模块控制状态机：默认全部停止，只启停用户明确操作过的模块 */
    private val controlLock = Any()
    private val control = ModuleControl(
        allIds = byId.keys,
        transientIds = setOf(Modules.LAN),
    )

    private val _requests = MutableStateFlow(ModuleControl.Requests())
    val requests = _requests.asStateFlow()

    private val language = snapshotFlow { AppText.current }

    /** 模块 id -> 状态 */
    val states: StateFlow<Map<String, ModuleUiState>> =
        combine(listOf(wifi.state, ble.state, lan.state, cell.state, mag.state, ir.state)) { arr ->
            arr.associateBy { it.id }
        }.combine(language) { states, _ ->
            states.mapValues { (id, state) -> state.copy(title = byId.getValue(id).title) }
        }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** 当前实际正在运行的模块 ID 集合 */
    val runningModules: StateFlow<Set<String>> = states
        .map { m -> m.values.filter { it.running }.map { it.id }.toSet() }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** 所有模块 + 一键快扫发现的问题，按严重度与置信度排序 */
    val allFindings: StateFlow<List<Finding>> = combine(states, sweep.state) { m, sw ->
        (m.values.flatMap { it.findings } + sw.findings)
            .sortedWith(
                compareByDescending<Finding> { it.severity.rank }
                    .thenByDescending { it.confidence },
            )
            .distinctBy { it.key }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** 全部证据（含一键快扫）汇总后的风险评分 */
    val summary: StateFlow<RiskSummary> = allFindings
        .combine(language) { findings, _ -> Score.overall(findings) }
        .stateIn(scope, SharingStarted.Eagerly, Score.overall(emptyList()))

    private val _env = MutableStateFlow(EnvInfo())
    val env: StateFlow<EnvInfo> = _env.asStateFlow()

    // 寻踪（RSSI 定位）

    data class Tracking(
        val target: RadarTarget? = null,
        val history: List<Int> = emptyList(),
        val lostReason: String? = null,
        val validUntilUs: Long? = null,
    )

    private val _tracking = MutableStateFlow(Tracking())
    val tracking = _tracking.asStateFlow()
    private var wifiSamples = WifiTargetSamples()

    /**
     * 环境轮询 + 寻踪采样。只在前台跑；无寻踪目标时不采样 RSSI。
     */
    private var pollJob: Job? = null

    init {
        // LAN 扫满预定轮数自动结束时，同步退出控制状态机，避免显示“已启用但未运行”
        lan.onFinished = {
            synchronized(controlLock) {
                val act = control.onSelfStopped(Modules.LAN)
                _requests.value = act.requests
            }
        }
        // 规则变化时对缓存结果重新评分，避免再次启动扫描。
        scope.launch {
            rulesStore.rules.drop(1).collect {
                wifi.reapplyRules()
                ble.reapplyRules()
                lan.reapplyRules()
                sweep.reapplyRules()
            }
        }
    }

    /** 列表行内快捷加入黑/白名单，返回操作提示文案 */
    fun quickAddRule(
        type: RuleListType,
        name: String,
        ip: String? = null,
        port: Int? = null,
        mac: String? = null,
        keyword: String? = null,
    ): String? {
        val res = CustomRulesEngine.create(
            type = type,
            rawName = name,
            rawIp = ip.orEmpty(),
            rawPort = port?.toString().orEmpty(),
            rawMacOrOui = mac.orEmpty(),
            rawKeyword = if (ip == null && mac == null) keyword.orEmpty() else "",
        )
        return when (res) {
            is CustomRulesEngine.CreateResult.Ok -> {
                rulesStore.add(res.rule)
                logHub.i("rules", msg(R.string.hub_added_to, type.label, res.rule.name, res.rule.summaryFields()))
                msg(R.string.hub_rule_added, type.label, res.rule.name)
            }
            is CustomRulesEngine.CreateResult.Err -> res.message
        }
    }

    fun buildReportSnapshot(): ReportSnapshot {
        val e = env.value
        val sw = sweep.state.value
        val rules = rulesStore.rules.value
        return ReportSnapshot(
            generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()),
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidVersion = Build.VERSION.RELEASE ?: "?",
            envLabel = e.label,
            ssid = e.ssid,
            localIp = e.localIp,
            summary = summary.value,
            allFindings = allFindings.value,
            moduleStates = states.value,
            sweepChecked = sw.lastFinishedAt != null,
            sweepSummary = sw.lastFinishedAt?.let { sw.statusText },
            blacklistCount = rules.count { it.type == RuleListType.BLACKLIST },
            whitelistCount = rules.count { it.type == RuleListType.WHITELIST },
        )
    }

    fun saveReport(format: String = "md", sanitize: Boolean = true): File {
        val file = reportStore.save(buildReportSnapshot(), format, sanitize)
        logHub.i("report", msg(R.string.hub_report_created_redacted, file.name, sanitize))
        return file
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            launch {
                while (true) {
                    _env.value = readEnv()
                    delay(2000)
                }
            }
            launch {
                while (true) {
                    sampleTarget()
                    delay(400)
                }
            }
        }
    }

    @Synchronized
    fun selectTarget(t: RadarTarget?) {
        wifiSamples = WifiTargetSamples()
        _tracking.value = Tracking(target = t)
    }

    @Synchronized
    private fun sampleTarget() {
        val previous = _tracking.value
        val target = previous.target ?: return
        fun lost(reason: String) {
            _tracking.value = previous.copy(lostReason = reason, validUntilUs = null)
        }

        var validUntilUs: Long? = null
        val rssi = when (target.kind) {
            Modules.BLE -> {
                if (!ble.state.value.running) return lost(msg(R.string.hub_bluetooth_scan_is_off))
                val latest = ble.latest(target.id) ?: return lost(msg(R.string.hub_no_broadcasts_received_beeps_paused))
                if (latest.second > BLE_TARGET_LOST_MS) {
                    return lost(msg(R.string.hub_no_broadcast_for_seconds_beeps_paused, latest.second / 1000))
                }
                latest.first
            }
            Modules.WIFI -> {
                if (!wifi.state.value.running) return lost(msg(R.string.hub_wi_fi_scan_is_off))
                val result = wifi.lastResults.firstOrNull { it.BSSID == target.id }
                    ?: return lost(msg(R.string.hub_target_missing_from_the_latest_wi))
                when (wifiSamples.check(result.timestamp, SystemClock.elapsedRealtimeNanos() / 1000)) {
                    WifiTargetSamples.Status.EXPIRED -> return lost(msg(R.string.hub_no_new_reading_in_the_last))
                    WifiTargetSamples.Status.UNCHANGED -> {
                        // 同一有效读数可在其原有时限内恢复提示，但不能重复加入曲线。
                        _tracking.value = previous.copy(lostReason = null,
                            validUntilUs = result.timestamp + WifiTargetSamples.FRESH_US)
                        return
                    }
                    WifiTargetSamples.Status.NEW -> validUntilUs = result.timestamp + WifiTargetSamples.FRESH_US
                }
                result.level
            }
            else -> return
        }
        _tracking.value = Tracking(target, (previous.history + rssi).takeLast(240), validUntilUs = validUntilUs)
    }

    // 显式单模块与批量控制

    private fun applyAction(action: ModuleControl.Action) {
        for (id in action.toStop) byId[id]?.stop()
        for (id in action.toStart) byId[id]?.start()
    }

    private fun controlAction(change: ModuleControl.() -> ModuleControl.Action): ModuleControl.Action =
        synchronized(controlLock) { control.change().also { _requests.value = it.requests } }

    fun setFinderChannel(id: String, enabled: Boolean) {
        applyAction(controlAction { setFinderChannel(id, enabled) })
    }

    fun stopFinderScans() {
        applyAction(controlAction { stopFinder() })
    }

    fun enableModule(id: String) {
        val action = controlAction { enable(id) }
        applyAction(action)
    }

    fun disableModule(id: String) {
        val action = controlAction { disable(id) }
        applyAction(action)
    }

    fun toggleModule(id: String) {
        val action = controlAction { toggle(id) }
        applyAction(action)
    }

    /** 显式“启动被动监测”：仅启动 Wi-Fi / BLE / 基站 / 磁场，不自动开主动扫局域网和相机 */
    fun startPassiveAll() {
        val action = controlAction { enableBatch(PASSIVE_MODULES) }
        applyAction(action)
    }

    /** 清除模块和寻踪请求，返回前台后仍保持停止。 */
    fun stopAllUser() {
        sweep.stop()
        val action = controlAction { disableAll() }
        applyAction(action)
    }

    // 生命周期

    /** 恢复已启用的持续监测模块。局域网扫描需要重新手动启动。 */
    fun onForeground() {
        startPolling()
        val action = controlAction { onForeground() }
        applyAction(action)
    }

    /** 切入后台时停止扫描，保留持续监测请求并清除本次局域网扫描请求。 */
    fun onBackground() {
        pollJob?.cancel()
        pollJob = null
        sweep.stop()
        val action = controlAction { onBackground() }
        applyAction(action)
    }

    /** 权限变化时重新检查已请求的持续监测模块。 */
    fun onPermissionsChanged() {
        val action = controlAction { onPermissionsChanged() }
        applyAction(action)
        _env.value = readEnv()
    }

    fun stopIr() = disableModule(Modules.IR)

    fun toggleIr() = toggleModule(Modules.IR)

    /** ViewModel 销毁时彻底释放全部模块协程与后台线程 */
    fun close() {
        pollJob?.cancel()
        pollJob = null
        sweep.close()
        synchronized(controlLock) {
            val act = control.disableAll()
            _requests.value = act.requests
        }
        for (d in detectors) {
            try {
                d.close()
            } catch (e: RuntimeException) {
                AppLog.e(d.id, msg(R.string.hub_could_not_release_module_resources), e)
            }
        }
        scope.cancel()
    }

    // 环境探测

    private fun readEnv(): EnvInfo {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        var hasWifi = false
        var hasCell = false
        var internet = false
        val active = cm?.activeNetwork
        if (active != null) {
            val caps = cm.getNetworkCapabilities(active)
            if (caps != null) {
                hasWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                hasCell = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        }
        val lan = Net.preferredLan()
        val ssid = try {
            val wm = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            @Suppress("DEPRECATION")
            wm?.connectionInfo?.ssid?.trim('"')?.ifBlank { null }?.takeUnless { it == "<unknown ssid>" }
        } catch (_: SecurityException) {
            null
        }
        val wifiConnected = hasWifi && ssid != null
        return EnvInfo(
            hasWifi = hasWifi,
            hasCellular = hasCell,
            hasInternet = internet,
            wifiConnected = wifiConnected,
            ssid = ssid,
            localIp = lan?.ip,
            gateway = null,
            airplane = Perms.airplaneOn(app),
            wifiSwitchOn = Perms.wifiOn(app),
            scanAlways = Perms.scanAlwaysAvailable(app),
            locationOn = Perms.locationServicesOn(app),
            missingPerms = Perms.missing(app).map { it.labelId },
        )
    }

    companion object {
        val PASSIVE_MODULES = listOf(Modules.WIFI, Modules.BLE, Modules.CELL, Modules.MAG)

        /** 超过此时限未收到目标广播时，寻踪页将样本视为过期。 */
        const val BLE_TARGET_LOST_MS = 5000L
    }
}
