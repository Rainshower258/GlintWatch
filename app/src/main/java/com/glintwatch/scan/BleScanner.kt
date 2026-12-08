package com.glintwatch.scan

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.core.util.isNotEmpty
import android.os.Handler
import android.os.Looper
import com.glintwatch.core.AppLog
import com.glintwatch.core.Bar
import com.glintwatch.core.Crash
import com.glintwatch.core.CustomRule
import com.glintwatch.core.CustomRulesEngine
import com.glintwatch.core.Detector
import com.glintwatch.core.Fingerprint
import com.glintwatch.core.Finding
import com.glintwatch.core.radioFindings
import com.glintwatch.core.Hit
import com.glintwatch.core.MatchSubject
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

/** 读取 BLE 广播的设备名、厂商代码和服务标识。信号强度用于相对寻踪。 */
class BleScanner(
    private val ctx: Context,
    private val rulesProvider: () -> List<CustomRule> = { emptyList() },
) : Detector {

    override val id = Modules.BLE
    override val title = "BLE 蓝牙广播"

    data class BleDev(
        val address: String,
        val name: String?,
        val rssi: Int,
        val history: List<Int>,
        val firstSeen: Long,
        val lastSeen: Long,
        val count: Int,
        val companyId: Int?,
        val services: List<String>,
        val hits: List<Hit>,
        val connectable: Boolean,
    )

    private val _state = MutableStateFlow(ModuleUiState(id = id, title = title))
    override val state: StateFlow<ModuleUiState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    /** 启停由主线程控制，扫描回调只更新标记。 */
    @Volatile
    private var scanning = false

    /** 扫描回调与汇总协程共享设备和信号记录，由同一把锁保护。 */
    private val lock = Any()
    private val devices = LinkedHashMap<String, BleDev>()

    /**
     * 列表显示顺序（地址），只在 lock 内读写。已在列表里的设备位置不动，新设备按信号强弱追加到末尾。
     */
    private val order = ArrayList<String>()

    /** 界面"按当前信号重新排序"：主线程只设标志，由 publish 在 lock 内执行 */
    @Volatile
    private var resortRequested = false

    fun resortBySignal() {
        resortRequested = true
    }

    /** 规则变更后仅按当前内存设备表重算，不启动蓝牙扫描 */
    fun reapplyRules() {
        if (snapshot.isEmpty() && _state.value.rows.isEmpty()) return
        publish()
    }

    /** 寻踪用：该设备最新一条广播的 RSSI 与距今毫秒数（不等每秒一次的快照）；没有则 null */
    fun latest(addr: String): Pair<Int, Long>? = synchronized(lock) {
        devices[addr]?.let { it.rssi to (System.currentTimeMillis() - it.lastSeen) }
    }
    private val advTimes = ArrayDeque<Long>()
    private val log = ArrayDeque<String>()
    private var totalAdv = 0L
    @Volatile
    private var lastError: String? = null

    private val adapter: BluetoothAdapter?
        get() = (ctx.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    /** 供雷达/寻踪界面读取的实时快照 */
    @Volatile
    var snapshot: Map<String, BleDev> = emptyMap()
        private set

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            ingest(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { ingest(it) }
        }

        override fun onScanFailed(errorCode: Int) {
            lastError = when (errorCode) {
                SCAN_FAILED_ALREADY_STARTED -> "已有扫描在运行"
                SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "应用注册失败，请重启蓝牙后重试"
                SCAN_FAILED_FEATURE_UNSUPPORTED -> "本机不支持该扫描参数"
                SCAN_FAILED_INTERNAL_ERROR -> "蓝牙栈内部错误"
                SCAN_FAILED_SCANNING_TOO_FREQUENTLY -> "扫描过于频繁，被系统限流"
                else -> "扫描失败 (code=$errorCode)"
            }
            note(lastError!!)
            scanning = false
        }
    }

    private fun ingest(r: ScanResult) {
        val dev = r.device ?: return
        val addr = try {
            dev.address
        } catch (_: SecurityException) {
            return
        } ?: return
        val now = System.currentTimeMillis()
        val rec = r.scanRecord
        val name = (r.scanRecord?.deviceName ?: try {
            dev.name
        } catch (_: SecurityException) {
            null
        })?.trim()?.ifBlank { null }
        val companyId = rec?.manufacturerSpecificData?.let { if (it.isNotEmpty()) it.keyAt(0) else null }
        val services = rec?.serviceUuids?.map { it.uuid.toString().take(8) } ?: emptyList()

        val hits = ArrayList<Hit>()
        hits += Fingerprint.classifyBleName(name)
        val oui = Fingerprint.lookupOui(addr)
        if (oui != null && oui.kind.risk != Severity.INFO && !Fingerprint.isRandomMac(addr)) {
            hits += Hit(
                label = oui.vendor,
                severity = oui.kind.risk,
                confidence = (oui.confidence - 15).coerceAtLeast(20),
                evidence = "BLE 地址前缀 ${Fingerprint.ouiOf(addr)} 属于 ${oui.vendor}（${oui.kind.label}）",
            )
        }
        for (u in services) {
            val su = Fingerprint.classifyServiceUuid(u) ?: continue
            hits += Hit(
                label = su.name,
                severity = su.severity,
                confidence = su.confidence,
                evidence = "广播了服务 UUID $u（${su.name}，来源：${su.src}）",
            )
        }
        if (companyId != null) {
            val c = Fingerprint.company(companyId)
            if (c != null) {
                hits += Hit(
                    label = "厂商: ${c.name}",
                    severity = c.severity,
                    confidence = if (c.severity == Severity.INFO) 30 else c.confidence,
                    evidence = "广播厂商 ID 0x%04X = ${c.name}".format(companyId),
                )
            }
        }

        synchronized(lock) {
            val old = devices[addr]
            // ScanResult 的 127 表示本次无 RSSI 读数。
            // 沿用上次的读数、不进曲线；首次出现就无效的，等下一条有效广播再收录。
            val valid = r.rssi < RSSI_UNAVAILABLE
            if (!valid && old == null) return
            val rssi = if (valid) r.rssi else old!!.rssi
            val hist = if (valid) (old?.history ?: emptyList()) + rssi else old!!.history
            devices[addr] = BleDev(
                address = addr,
                name = name ?: old?.name,
                rssi = rssi,
                history = hist.takeLast(24),
                firstSeen = old?.firstSeen ?: now,
                lastSeen = now,
                count = (old?.count ?: 0) + 1,
                companyId = companyId ?: old?.companyId,
                services = if (services.isNotEmpty()) services else (old?.services ?: emptyList()),
                hits = if (hits.isNotEmpty()) hits else (old?.hits ?: emptyList()),
                connectable = (r.isConnectable || r.isLegacy) || (old?.connectable ?: false),
            )
            advTimes.addLast(now)
            totalAdv++
            while (advTimes.isNotEmpty() && now - advTimes.first() > 5000) advTimes.removeFirst()
        }
    }

    /**
     * 用户是否希望本模块在跑（只在主线程读写）。系统蓝牙被关掉时扫描会被停掉，
     * 蓝牙重新打开时据此自动续上。
     */
    private var wanted = false

    /** 系统蓝牙开关广播：主线程派发，与 start/stop 同线程，无并发 */
    private var stateReceiver: BroadcastReceiver? = null

    private fun ensureStateReceiver() {
        if (stateReceiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                when (intent?.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                    BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> haltForAdapterOff()
                    BluetoothAdapter.STATE_ON -> if (wanted && job?.isActive != true) {
                        note("系统蓝牙已打开，自动恢复扫描")
                        beginScan()
                    }
                }
            }
        }
        stateReceiver = r
        ContextCompat.registerReceiver(
            ctx,
            r,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    private fun stopRadioScan() {
        try {
            adapter?.bluetoothLeScanner?.stopScan(callback)
        } catch (_: SecurityException) {
            note("蓝牙权限已撤回，停止本地监听")
        } catch (_: IllegalStateException) {
            // 蓝牙已关闭时系统可能先释放扫描器。
        }
        scanning = false
    }

    private fun haltForAdapterOff() {
        if (job == null && !scanning) return
        stopRadioScan()
        job?.cancel()
        job = null
        synchronized(lock) {
            devices.clear()
            order.clear()
        }
        snapshot = emptyMap()
        note("系统蓝牙已关闭，扫描暂停")
        _state.update {
            it.copy(
                running = false,
                waiting = wanted,
                available = false,
                unavailableReason = "系统蓝牙对应用不可用（关闭了蓝牙，或开了飞行模式）：打开蓝牙后会自动恢复扫描",
                statusText = if (wanted) "等待蓝牙打开…" else "蓝牙关闭",
                rows = emptyList(),
                bars = emptyList(),
                findings = emptyList(),
                metrics = emptyList(),
                tick = it.tick + 1,
            )
        }
    }

    /** 部分状态变化没有广播。后台轮询适配器，启停仍由主线程执行。 */
    private val main = Handler(Looper.getMainLooper())
    private var watchJob: Job? = null

    private fun startWatchdog() {
        if (watchJob?.isActive == true) return
        watchJob = scope.launch {
            while (true) {
                delay(2000)
                val on = try {
                    adapter?.isEnabled == true
                } catch (_: SecurityException) {
                    false
                }
                main.post {
                    if (!wanted) return@post
                    if (!on && job != null) {
                        haltForAdapterOff()
                    } else if (on && job?.isActive != true) {
                        note("蓝牙恢复可用，自动恢复扫描")
                        beginScan()
                    }
                }
            }
        }
    }

    override fun start() {
        if (job?.isActive == true) return
        wanted = true
        ensureStateReceiver()
        startWatchdog()
        beginScan()
    }

    private fun beginScan() {
        val blocker = Perms.bleBlocker(ctx)
        val a = adapter
        if (blocker != null || a == null) {
            _state.update {
                it.copy(
                    running = false,
                    waiting = wanted,
                    available = false,
                    unavailableReason = blocker ?: "无法获取蓝牙适配器",
                    statusText = "不可用",
                )
            }
            return
        }
        val enabled = try {
            a.isEnabled
        } catch (_: SecurityException) {
            scanUnavailable("缺少读取蓝牙状态的权限")
            return
        }
        if (!enabled) {
            _state.update {
                it.copy(
                    running = false,
                    waiting = wanted,
                    available = false,
                    unavailableReason = "蓝牙未打开：打开蓝牙后会自动开始扫描（无需配对）",
                    statusText = if (wanted) "等待蓝牙打开…" else "蓝牙关闭",
                )
            }
            return
        }
        try {
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setReportDelay(0)
                .build()
            val scanner = a.bluetoothLeScanner
            if (scanner == null) {
                scanUnavailable("蓝牙扫描器暂不可用")
                return
            }
            scanner.startScan(null, settings, callback)
            scanning = true
            lastError = null
            note("BLE 扫描已启动 (LOW_LATENCY)")
        } catch (_: SecurityException) {
            scanUnavailable("缺少蓝牙扫描权限")
            return
        } catch (e: IllegalStateException) {
            scanUnavailable("蓝牙扫描器暂不可用")
            return
        }
        _state.update { it.copy(running = true, waiting = false, available = true, unavailableReason = null, statusText = "正在监听 BLE 广播…") }
        job = scope.launch {
            while (true) {
                try {
                    publish()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Crash.log(id, t)
                    note("汇总异常：${Crash.describe(t)}")
                }
                delay(1000)
            }
        }
    }

    private fun scanUnavailable(reason: String) {
        scanning = false
        _state.update {
            ModuleUiState(id = id, title = title, waiting = wanted, available = false,
                unavailableReason = reason, statusText = "不可用", tick = it.tick)
        }
    }

    override fun stop() {
        wanted = false
        watchJob?.cancel()
        watchJob = null
        stateReceiver?.let {
            try {
                ctx.unregisterReceiver(it)
            } catch (_: Throwable) {
            }
        }
        stateReceiver = null
        stopRadioScan()
        job?.cancel()
        job = null
        _state.update { it.copy(running = false, waiting = false, statusText = "已停止") }
    }

    override fun close() {
        stop()
        scope.cancel()
    }

    private fun publish() {
        val now = System.currentTimeMillis()
        val list: List<BleDev>
        val rate: Double
        val total: Long
        synchronized(lock) {
            // 清掉 30 秒没再出现的设备，避免列表越滚越长
            devices.entries.removeAll { now - it.value.lastSeen > 30_000 }
            while (advTimes.isNotEmpty() && now - advTimes.first() > 5000) advTimes.removeFirst()
            order.retainAll(devices.keys)
            if (resortRequested) {
                resortRequested = false
                order.clear()
            }
            val known = order.toHashSet()
            devices.values.filter { it.address !in known }
                .sortedByDescending { it.rssi }
                .forEach { order.add(it.address) }
            list = order.mapNotNull { devices[it] }
            rate = advTimes.size / 5.0
            total = totalAdv
            snapshot = devices.toMap()
        }

        val findings = ArrayList<Finding>()
        val rows = ArrayList<RowItem>()
        val bars = ArrayList<Bar>()

        val rules = rulesProvider()
        val whitelistedAddrs = HashSet<String>()
        for (d in list) {
            val verdict = CustomRulesEngine.evaluate(
                rules,
                MatchSubject(
                    mac = d.address,
                    texts = listOfNotNull(d.name, d.companyId?.let { Fingerprint.companyName(it) }),
                ),
            )
            if (verdict.isWhitelisted) whitelistedAddrs.add(d.address)
            val seenSec = (now - d.firstSeen) / 1000
            val deviceFindings = verdict.radioFindings(
                id, d.address, d.name ?: "无名称",
                "地址 ${d.address}，信号 ${d.rssi} dBm，已持续 ${seenSec}s。", d.hits,
            )
            val worst = deviceFindings.maxByOrNull { it.severity.rank }
            val persistentUnknown = !verdict.isWhitelisted && !verdict.isBlacklisted && d.name == null &&
                d.hits.isEmpty() && seenSec >= 45 && d.rssi >= -72
            val baseName = d.name ?: "(无名称广播)"
            val displayTitle = when {
                verdict.isWhitelisted -> "${verdict.whitelistedBy!!.name} · $baseName"
                verdict.isBlacklisted -> "${verdict.blacklistedBy.first().name} · $baseName"
                else -> baseName
            }
            rows.add(
                RowItem(
                    id = d.address,
                    title = displayTitle,
                    subtitle = buildString {
                        append(d.address)
                        append("  ·  广播 ").append(d.count).append(" 次")
                        append("  ·  持续 ").append(seenSec).append("s")
                        if (d.companyId != null) {
                            val cn = Fingerprint.companyName(d.companyId)
                            append("  ·  厂商0x%04X".format(d.companyId))
                            if (cn != null) append("(").append(cn).append(")")
                        }
                        if (d.services.isNotEmpty()) append("  ·  UUID ").append(d.services.joinToString(","))
                        if (Fingerprint.isRandomMac(d.address)) append("  ·  随机MAC")
                    },
                    badge = when {
                        verdict.isWhitelisted -> "自己设备"
                        verdict.isBlacklisted -> "重点关注"
                        worst != null && worst.severity.rank >= Severity.HIGH.rank -> "疑似摄像头"
                        worst != null && worst.severity.rank >= Severity.MEDIUM.rank -> "待确认"
                        persistentUnknown -> "常驻未知"
                        else -> null
                    },
                    severity = if (verdict.isWhitelisted) Severity.INFO else (worst?.severity ?: if (persistentUnknown) Severity.LOW else Severity.INFO),
                    trailing = "${d.rssi} dBm",
                    fraction = WifiScanner.rssiFraction(d.rssi),
                    selectable = true,
                    evidence = buildList {
                        verdict.whitelistedBy?.let { add("命中用户白名单「${it.name}」（${it.summaryFields()}），已跳过报警") }
                        addAll(d.hits.map { it.evidence })
                        addAll(deviceFindings.firstOrNull { it.fromUserRule }?.evidence.orEmpty())
                    },
                    quickMac = d.address,
                    quickKeyword = d.name,
                    isWhitelisted = verdict.isWhitelisted,
                    isBlacklisted = verdict.isBlacklisted,
                )
            )
            findings.addAll(deviceFindings)
        }

        // 柱状图按当前信号强度展示前 14 项。
        for (d in list.sortedByDescending { it.rssi }.take(14)) {
            val label = d.name?.take(14) ?: d.address.takeLast(5)
            bars.add(
                Bar(
                    label = label,
                    fraction = WifiScanner.rssiFraction(d.rssi),
                    text = "${d.rssi}",
                    severity = when {
                        d.hits.any { it.severity.rank >= Severity.HIGH.rank } -> Severity.HIGH
                        d.hits.any { it.severity.rank >= Severity.MEDIUM.rank } -> Severity.MEDIUM
                        else -> Severity.INFO
                    },
                    key = d.address,
                )
            )
        }

        // 未知信标合并为一项，避免设备数量放大这一类低置信度线索的评分。
        val unknowns = list.filter { d ->
            d.address !in whitelistedAddrs && d.name == null && d.hits.none { it.severity != Severity.INFO } && d.rssi >= -72
        }
        if (unknowns.size >= 2) {
            val strongest = unknowns.maxByOrNull { it.rssi }
            findings.add(
                Finding(
                    key = "ble:unknown-beacons",
                    severity = Severity.LOW,
                    confidence = 30,
                    title = "发现 ${unknowns.size} 个常驻无名称 BLE 广播",
                    detail = "这些设备没有名称也没有已知指纹，但持续广播且信号较强。" +
                        "手机、耳机、手环、传感器都会这样，绝大多数是正常设备；" +
                        "如果数量明显异常（比如房间里只有你一个人却有十几个），值得用寻踪页逐个靠近确认。",
                    module = id,
                    evidence = unknowns.sortedByDescending { it.rssi }.take(12)
                        .map { "${it.address}  ${it.rssi} dBm  广播 ${it.count} 次  持续 ${(now - it.firstSeen) / 1000}s" },
                )
            )
        }

        val suspect = list.count { d -> d.hits.any { it.severity.rank >= Severity.HIGH.rank } }
        val metrics = listOf(
            Metric("当前设备数", "${list.size}", "30 秒内有广播的设备"),
            Metric("累计广播", "$total", "本轮启动以来收到的广播总数"),
            Metric("广播速率", "%.1f/s".format(rate), "2.4G BLE 信道(37/38/39)繁忙度代理指标"),
            Metric("疑似摄像头", "$suspect", "命中名称/厂商指纹的设备数"),
            Metric("有名称", "${list.count { it.name != null }}", "无名广播更常见于传感器"),
            Metric("常驻未知", "${list.count { d -> d.name == null && d.hits.none { it.severity != Severity.INFO } }}", "无名称无指纹的设备数"),
        )

        _state.update {
            it.copy(
                statusText = if (!it.running) it.statusText
                else if (lastError != null) "扫描异常：$lastError"
                else "监听中 · ${list.size} 个设备 · %.1f 广播/秒".format(rate),
                metrics = metrics,
                barsTitle = "信号强度排行（越靠右越近，可用于靠近寻踪）",
                bars = bars,
                rowsTitle = "周边蓝牙设备",
                rows = rows,
                findings = findings,
                tick = it.tick + 1,
                log = logSnapshot(),
            )
        }
    }

    private fun note(s: String) {
        AppLog.i(id, s)
        val f = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
        synchronized(log) {
            log.addFirst("[${f.format(java.util.Date())}] $s")
            while (log.size > 60) log.removeLast()
        }
    }

    private fun logSnapshot(): List<String> = synchronized(log) { log.toList() }

    companion object {
        /** ScanResult 的 RSSI 不可用值 */
        const val RSSI_UNAVAILABLE = 127

        private const val SCAN_FAILED_ALREADY_STARTED = 1
        private const val SCAN_FAILED_APPLICATION_REGISTRATION_FAILED = 2
        private const val SCAN_FAILED_FEATURE_UNSUPPORTED = 4
        private const val SCAN_FAILED_INTERNAL_ERROR = 3
        private const val SCAN_FAILED_SCANNING_TOO_FREQUENTLY = 6
    }
}
