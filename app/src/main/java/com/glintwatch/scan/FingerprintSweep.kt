package com.glintwatch.scan

import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.net.wifi.WifiManager
import com.glintwatch.core.AppLog
import com.glintwatch.core.Crash
import com.glintwatch.core.CustomRule
import com.glintwatch.core.CustomRulesEngine
import com.glintwatch.core.Fingerprint
import com.glintwatch.core.Finding
import com.glintwatch.core.Hit
import com.glintwatch.core.LanProbeEngine
import com.glintwatch.core.MatchSubject
import com.glintwatch.core.Metric
import com.glintwatch.core.Net
import com.glintwatch.core.Perms
import com.glintwatch.core.RuleVerdict
import com.glintwatch.core.deviceFindings
import com.glintwatch.core.RuleListType
import com.glintwatch.core.Severity
import com.glintwatch.core.VendorProbe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/** 用户启动的一次性指纹检查。汇总 Wi-Fi、BLE 和当前局域网的线索，保留命中内置指纹或自定义名单的条目。 */
class FingerprintSweep(
    private val ctx: Context,
    private val rulesProvider: () -> List<CustomRule>,
) {
    data class SweepItem(
        val id: String,
        val channel: String,
        val deviceTitle: String,
        val subtitle: String,
        val subject: MatchSubject,
        val hits: List<Hit>,
        val verdict: RuleVerdict,
        val keyword: String? = null,
    ) {
        val ip get() = subject.ip
        val port get() = subject.ports.firstOrNull()
        val mac get() = subject.mac
        val whitelisted get() = verdict.isWhitelisted
        val blacklisted get() = verdict.isBlacklisted
        private val strongest = hits.filter { it.severity != Severity.INFO }
            .maxByOrNull { it.severity.rank * 100 + it.confidence }
        val hasFingerprint get() = strongest != null
        val title get() = (verdict.whitelistedBy ?: verdict.blacklistedBy.firstOrNull())
            ?.let { "${it.name} · $deviceTitle" } ?: deviceTitle
        val severity get() = when {
            whitelisted -> Severity.INFO
            blacklisted -> Severity.CRITICAL
            else -> strongest?.severity ?: Severity.INFO
        }
        val badge get() = when {
            whitelisted -> "白名单豁免"
            blacklisted -> "黑名单命中"
            else -> severity.label
        }
        val evidence get() = buildList {
            verdict.whitelistedBy?.let { add("命中白名单「${it.name}」（${it.summaryFields()}）") }
            verdict.blacklistedBy.forEach { add("命中黑名单「${it.name}」（${it.summaryFields()}）") }
            addAll(hits.map { it.evidence }.distinct())
        }

        fun findings(): List<Finding> {
            val fingerprint = strongest?.let { hit ->
                Finding(
                    key = "sweep:$id",
                    severity = hit.severity,
                    confidence = when (hit.severity) {
                        Severity.CRITICAL -> 95
                        Severity.HIGH -> 82
                        Severity.MEDIUM -> 58
                        else -> 32
                    },
                    title = "$channel：$deviceTitle",
                    detail = subtitle,
                    module = "sweep",
                    evidence = hits.map { it.evidence }.distinct(),
                )
            }
            return verdict.deviceFindings(fingerprint, "sweep:rule:$id", "命中关注规则（$channel）：$deviceTitle", "sweep", subtitle)
        }
    }

    data class SweepState(
        val running: Boolean = false,
        val statusText: String = "未开始 · 点击开始只查已收录指纹与关注名单",
        val metrics: List<Metric> = emptyList(),
        val items: List<SweepItem> = emptyList(),
        /** 汇入全局总览风险分的有效结论（已自动剔除白名单） */
        val findings: List<Finding> = emptyList(),
        val channelNotes: List<String> = emptyList(),
        val lastFinishedAt: String? = null,
    )

    private val _state = MutableStateFlow(SweepState())
    val state: StateFlow<SweepState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    /** 清空上次快扫结果（也会同步从总览风险分中移除） */
    fun clearResults() {
        _state.update {
            SweepState(statusText = "已清空 · 点击开始重新快速排查")
        }
    }

    /** 规则变更后对现有快扫命中即时重算（零网络发包、零启动硬件） */
    fun reapplyRules() {
        val cur = _state.value
        if (cur.items.isEmpty()) return
        val rules = rulesProvider()
        val updated = cur.items.map { item ->
            item.copy(verdict = CustomRulesEngine.evaluate(rules, item.subject))
        }.filter { it.whitelisted || it.blacklisted || it.hasFingerprint }
        publishItems(updated, cur.channelNotes, cur.lastFinishedAt ?: stamp())
    }

    private fun publishItems(all: List<SweepItem>, notes: List<String>, doneAt: String) {
        val blackCount = all.count { it.blacklisted }
        val whiteCount = all.count { it.whitelisted }
        val fpCount = all.count { !it.whitelisted && it.hasFingerprint }
        val findings = all.flatMap { it.findings() }
        _state.update {
            it.copy(
                running = false,
                statusText = "排查完成 · 命中 ${all.size} 条（关注 $blackCount · 指纹 $fpCount · 自己设备 $whiteCount）· $doneAt",
                metrics = listOf(
                    Metric("重点关注", "$blackCount", severity = if (blackCount > 0) Severity.CRITICAL else Severity.INFO),
                    Metric("收录指纹", "$fpCount", severity = if (fpCount > 0) Severity.HIGH else Severity.INFO),
                    Metric("自己设备", "$whiteCount", "已按白名单跳过"),
                    Metric("排查范围", "Wi-Fi / BLE / 局域网", "扫完已自动停扫"),
                ),
                items = all.sortedWith(
                    compareByDescending<SweepItem> { it.blacklisted }.thenBy { it.whitelisted }.thenByDescending { it.severity.rank },
                ),
                findings = findings,
                channelNotes = notes,
                lastFinishedAt = doneAt,
            )
        }
    }

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.update {
                it.copy(
                    running = true,
                    statusText = "正在定向扫描已收录指纹（Wi-Fi + 4s BLE + 局域网）…",
                    channelNotes = emptyList(),
                )
            }
            try {
                val rules = rulesProvider()
                val notes = ArrayList<String>()
                val (wifiItems, bleItems, lanItems) = coroutineScope {
                    val w = async { sweepWifi(rules, notes) }
                    val b = async { sweepBle(rules, notes) }
                    val l = async { sweepLan(rules, notes) }
                    Triple(w.await(), b.await(), l.await())
                }
                val all = wifiItems + bleItems + lanItems
                val doneAt = stamp()
                AppLog.i("sweep", "一键定向排查完成：命中 ${all.size} 条；${notes.joinToString("；")}")
                publishItems(all, notes.toList(), doneAt)
            } catch (e: CancellationException) {
                _state.update { it.copy(running = false, statusText = "定向扫描已停止") }
                throw e
            } catch (t: Throwable) {
                Crash.log("sweep", t)
                _state.update { it.copy(running = false, statusText = "扫描异常：${Crash.describe(t)}") }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun close() {
        stop()
        scope.cancel()
    }

    // Wi-Fi 定向匹配

    @Suppress("DEPRECATION")
    private suspend fun sweepWifi(rules: List<CustomRule>, notes: MutableList<String>): List<SweepItem> {
        val blocker = Perms.wifiScanBlocker(ctx)
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (blocker != null || wm == null) {
            synchronized(notes) { notes.add("Wi-Fi 通道跳过：${blocker ?: "无 Wi-Fi 服务"}") }
            return emptyList()
        }
        try {
            wm.startScan()
        } catch (_: SecurityException) {
            synchronized(notes) { notes.add("Wi-Fi 通道已停止：系统未授予扫描权限") }
            return emptyList()
        } catch (_: IllegalStateException) {
            synchronized(notes) { notes.add("Wi-Fi 服务不可用，尝试读取缓存结果") }
        }
        delay(1200)
        val results = try {
            wm.scanResults ?: emptyList()
        } catch (_: SecurityException) {
            synchronized(notes) { notes.add("Wi-Fi 通道已停止：无法读取扫描结果，请检查权限") }
            return emptyList()
        }
        synchronized(notes) { notes.add("Wi-Fi 通道：检查了 ${results.size} 个周边 AP") }

        val out = ArrayList<SweepItem>()
        for (r in results) {
            val ssid = r.SSID.orEmpty()
            val bssid = r.BSSID
            val hits = ArrayList<Hit>()
            hits += Fingerprint.classifySsid(ssid)
            val oui = Fingerprint.lookupOui(bssid)
            if (oui != null && oui.kind.risk != Severity.INFO) {
                hits += Hit(oui.vendor, oui.kind.risk, oui.confidence, "OUI ${Fingerprint.ouiOf(bssid)} → ${oui.vendor}")
            }
            val subject = MatchSubject(mac = bssid, texts = listOfNotNull(ssid.ifEmpty { null }, oui?.vendor))
            val verdict = CustomRulesEngine.evaluate(rules, subject)
            if (!verdict.isWhitelisted && !verdict.isBlacklisted && hits.none { it.severity != Severity.INFO }) {
                continue
            }
            val title = if (ssid.isEmpty()) "(隐藏 SSID)" else ssid
            out.add(
                SweepItem(
                    id = "wifi:${bssid ?: ssid}",
                    channel = "Wi-Fi",
                    deviceTitle = title,
                    subtitle = "${bssid ?: "?"} · ${r.level} dBm" + (oui?.let { " · ${it.vendor}" } ?: ""),
                    hits = hits,
                    subject = subject,
                    verdict = verdict,
                    keyword = ssid.ifEmpty { null },
                ),
            )
        }
        return out
    }

    // BLE 4 秒短扫

    private suspend fun sweepBle(rules: List<CustomRule>, notes: MutableList<String>): List<SweepItem> {
        val blocker = Perms.bleBlocker(ctx)
        val adapter = (ctx.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (blocker != null || adapter == null) {
            synchronized(notes) { notes.add("BLE 通道跳过：${blocker ?: "系统蓝牙未打开"}") }
            return emptyList()
        }
        val scanner = try {
            if (adapter.isEnabled) adapter.bluetoothLeScanner else null
        } catch (_: SecurityException) {
            synchronized(notes) { notes.add("BLE 通道已停止：系统未授予蓝牙权限") }
            return emptyList()
        }
        if (scanner == null) {
            synchronized(notes) { notes.add("BLE 通道跳过：无法获取 BLE 扫描器") }
            return emptyList()
        }
        val seen = ConcurrentHashMap<String, Pair<ScanResult, Long>>()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val addr = try {
                    result.device?.address
                } catch (_: SecurityException) {
                    null
                } ?: return
                seen[addr] = result to System.currentTimeMillis()
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { onScanResult(0, it) }
            }
        }
        try {
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setReportDelay(0)
                .build()
            scanner.startScan(null, settings, cb)
            delay(BLE_SWEEP_MS)
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            synchronized(notes) { notes.add("BLE 通道已停止：系统未授予扫描权限") }
            return emptyList()
        } catch (t: IllegalStateException) {
            synchronized(notes) { notes.add("BLE 通道异常：${t.javaClass.simpleName}") }
            return emptyList()
        } finally {
            try {
                scanner.stopScan(cb)
            } catch (_: SecurityException) {
                synchronized(notes) { notes.add("BLE 权限已变更，无法确认扫描已停止") }
            } catch (_: IllegalStateException) {
                synchronized(notes) { notes.add("BLE 服务已关闭") }
            }
        }
        synchronized(notes) { notes.add("BLE 通道：4 秒内捕获 ${seen.size} 个周边蓝牙设备") }

        val out = ArrayList<SweepItem>()
        for ((addr, pair) in seen) {
            val r = pair.first
            val rec = r.scanRecord
            val name = (rec?.deviceName ?: try {
                r.device?.name
            } catch (_: SecurityException) {
                null
            })?.trim()?.ifBlank { null }
            val companyId = rec?.manufacturerSpecificData?.let { if (it.size() > 0) it.keyAt(0) else null }
            val services = rec?.serviceUuids?.map { it.uuid.toString().take(8) } ?: emptyList()

            val hits = ArrayList<Hit>()
            hits += Fingerprint.classifyBleName(name)
            val oui = Fingerprint.lookupOui(addr)
            if (oui != null && oui.kind.risk != Severity.INFO && !Fingerprint.isRandomMac(addr)) {
                hits += Hit(oui.vendor, oui.kind.risk, (oui.confidence - 15).coerceAtLeast(20), "BLE OUI ${Fingerprint.ouiOf(addr)} → ${oui.vendor}")
            }
            for (u in services) {
                Fingerprint.classifyServiceUuid(u)?.let {
                    hits += Hit(it.name, it.severity, it.confidence, "BLE UUID $u → ${it.name}")
                }
            }
            if (companyId != null) {
                Fingerprint.company(companyId)?.let { c ->
                    if (c.severity != Severity.INFO) {
                        hits += Hit("厂商: ${c.name}", c.severity, c.confidence, "BLE 厂商 0x%04X = ${c.name}".format(companyId))
                    }
                }
            }
            val subject = MatchSubject(
                mac = addr,
                texts = listOfNotNull(name, oui?.vendor, companyId?.let { Fingerprint.companyName(it) }),
            )
            val verdict = CustomRulesEngine.evaluate(rules, subject)
            if (!verdict.isWhitelisted && !verdict.isBlacklisted && hits.none { it.severity != Severity.INFO }) {
                continue
            }
            val label = name ?: "(无名称 BLE)"
            out.add(
                SweepItem(
                    id = "ble:$addr",
                    channel = "BLE",
                    deviceTitle = label,
                    subtitle = "$addr · ${if (r.rssi < BleScanner.RSSI_UNAVAILABLE) "${r.rssi} dBm" else "信号未知"}",
                    hits = hits,
                    subject = subject,
                    verdict = verdict,
                    keyword = name,
                ),
            )
        }
        return out
    }

    // 局域网指纹快扫

    private suspend fun sweepLan(rules: List<CustomRule>, notes: MutableList<String>): List<SweepItem> {
        val lan = Net.scanNetwork(ctx)
        if (lan == null) {
            synchronized(notes) { notes.add("局域网通道跳过：当前活动网络须为私有 Wi-Fi 或以太网，VPN 连接期间暂停") }
            return emptyList()
        }
        if (!LanProbeEngine.scanMutex.tryLock()) {
            synchronized(notes) { notes.add("局域网通道跳过：常规局域网扫描正在运行，避免并发叠加") }
            return emptyList()
        }
        val extraPorts = rules.filter { it.type == RuleListType.BLACKLIST }.mapNotNull { it.port }.take(16)
        val rawExtraIps = rules.filter { it.type == RuleListType.BLACKLIST }.mapNotNull { it.ip }
        val extraIps = rawExtraIps.filter { Net.isValidLanProbeTarget(it, lan) }
        val skippedIps = rawExtraIps.size - extraIps.size
        if (skippedIps > 0) {
            synchronized(notes) { notes.add("已跳过 $skippedIps 条非当前子网黑名单 IP（仅允许探测当前已连局域网）") }
            AppLog.w("sweep", "跳过 $skippedIps 条非当前子网黑名单 IP，禁止跨网段/公网扫描")
        }
        val ports = (LanScanner.QUICK_PORTS + extraPorts).distinct()
        val hosts = (Net.hostsIn(lan) + extraIps).distinct().filter { it != lan.ip }

        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val mlock = try {
            wm?.createMulticastLock("glintwatch_sweep")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Throwable) {
            null
        }
        try {
            val (openMap, vendorHits, onvifMap) = coroutineScope {
                val vendorJob = async(Dispatchers.IO) { VendorProbe.all(1200, lan) }
                val onvifJob = async(Dispatchers.IO) { LanProbeEngine.wsDiscovery(lan, 1500) }
                val sem = LanProbeEngine.probeSemaphore
                val portJob = async {
                    hosts.map { ip ->
                        async {
                            val opened = ArrayList<Int>(2)
                            for (p in ports) {
                                if (sem.withPermit { Net.tcpOpen(lan, ip, p, 260) } != null && Net.tcpVerifyOpen(lan, ip, p, 600)) {
                                    opened.add(p)
                                }
                            }
                            if (opened.isEmpty()) null else ip to opened.toList()
                        }
                    }.awaitAll().filterNotNull().toMap()
                }
                Triple(portJob.await(), vendorJob.await(), onvifJob.await())
            }
            val vendorByIp = vendorHits.groupBy { it.ip }
            val candidates = (openMap.keys + vendorByIp.keys + onvifMap.keys + extraIps)
                .filter { Net.isValidLanProbeTarget(it, lan) }
                .toSet()
            synchronized(notes) {
                notes.add("局域网通道：已扫 ${hosts.size} 地址 × ${ports.size} 特征端口 + 5 类私有协议，${candidates.size} 台主机响应")
            }

            val items = coroutineScope {
                candidates.map { ip ->
                    async { inspectLanHost(lan, ip, openMap[ip].orEmpty(), vendorByIp[ip].orEmpty(), onvifMap[ip], rules) }
                }.awaitAll().filterNotNull()
            }
            return items
        } finally {
            LanProbeEngine.scanMutex.unlock()
            try {
                if (mlock?.isHeld == true) mlock.release()
            } catch (_: Throwable) {
            }
        }
    }

    private suspend fun inspectLanHost(
        lan: Net.LocalNet,
        ip: String,
        openPorts: List<Int>,
        vendorHits: List<VendorProbe.Hit>,
        onvifText: String?,
        rules: List<CustomRule>,
    ): SweepItem? {
        val hits = ArrayList<Hit>()
        val texts = ArrayList<String>()
        val rtspScored = HashSet<Int>()

        if (openPorts.any { it == 554 || it == 8554 }) {
            val p = if (554 in openPorts) 554 else 8554
            val r = Net.rtspProbe(lan, ip, p, 900)
            if (r.hasRtspResponse) {
                rtspScored.add(p)
                hits += Hit("RTSP 流媒体服务(端口 $p)", Severity.HIGH, 62, "TCP $ip:$p 返回 RTSP 响应" + (r.serverHeader?.let { "，$it" } ?: ""))
            }
            r.serverHeader?.let {
                texts += it
                hits += Fingerprint.classifyBanner(it)
            }
        }
        val webPort = openPorts.firstOrNull { it in setOf(80, 443, 8000, 8080, 8443, 8899) }
        if (webPort != null) {
            val r = if (webPort == 443 || webPort == 8443) Net.httpsProbe(lan, ip, webPort, 900) else Net.httpProbe(lan, ip, webPort, "/", 900)
            if (r.open) {
                listOfNotNull(r.serverHeader, r.title, r.authRealm, r.certSubject).forEach { texts += it }
                val combined = listOfNotNull(r.serverHeader, r.title, r.authRealm, r.certSubject, r.rawHead).joinToString(" ")
                hits += Fingerprint.classifyBanner(combined)
            }
        }
        for (p in openPorts) {
            if (p in rtspScored) continue
            val fp = Fingerprint.portFingerprint(p) ?: continue
            if (fp.severity != Severity.INFO) {
                hits += Hit(fp.label, fp.severity, fp.confidence, "TCP $ip:$p 开放（${fp.note ?: fp.label}）")
            }
        }
        vendorHits.forEach { vh ->
            texts += vh.vendor
            hits += Hit(vh.vendor, vh.severity, vh.confidence, vh.detail)
        }
        if (onvifText != null) {
            hits += Fingerprint.classifyOnvif(onvifText)
        }
        Fingerprint.defaultIpNote(ip)?.let { note ->
            hits += Hit(note, Severity.MEDIUM, 38, "匹配厂商默认 IP：$note")
        }

        val subject = MatchSubject(ip = ip, ports = openPorts, texts = texts)
        val verdict = CustomRulesEngine.evaluate(rules, subject)
        if (!verdict.isWhitelisted && !verdict.isBlacklisted && hits.none { it.severity != Severity.INFO }) {
            return null
        }
        // 如果没有任何端口响应且没有私有协议响应（比如用户黑名单里填的离线 IP），跳过
        if (openPorts.isEmpty() && vendorHits.isEmpty() && onvifText == null) return null

        return SweepItem(
            id = "lan:$ip",
            channel = "局域网",
            deviceTitle = ip,
            subtitle = buildString {
                if (openPorts.isNotEmpty()) append("端口: ").append(openPorts.joinToString(", "))
                if (vendorHits.isNotEmpty()) {
                    if (isNotEmpty()) append(" · ")
                    append(vendorHits.first().vendor)
                }
            }.ifBlank { "局域网响应主机" },
            hits = hits,
            subject = subject,
            verdict = verdict,
        )
    }

    private fun stamp(): String =
        java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())

    companion object {
        private const val BLE_SWEEP_MS = 4000L
    }
}
