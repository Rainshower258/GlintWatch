package com.glintwatch.scan

import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.net.wifi.WifiManager
import com.glintwatch.R
import com.glintwatch.core.AppLog
import com.glintwatch.core.Crash
import com.glintwatch.core.CustomRule
import com.glintwatch.core.CustomRulesEngine
import com.glintwatch.core.Finding
import com.glintwatch.core.Fingerprint
import com.glintwatch.core.Hit
import com.glintwatch.core.LanProbeEngine
import com.glintwatch.core.MatchSubject
import com.glintwatch.core.Metric
import com.glintwatch.core.Net
import com.glintwatch.core.OuiData
import com.glintwatch.core.Perms
import com.glintwatch.core.RuleListType
import com.glintwatch.core.RuleVerdict
import com.glintwatch.core.Severity
import com.glintwatch.core.VendorProbe
import com.glintwatch.core.deviceFindings
import com.glintwatch.i18n.UiMessage
import com.glintwatch.i18n.msg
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
            whitelisted -> msg(R.string.quick_my_device)
            blacklisted -> msg(R.string.quick_watchlist)
            else -> severity.label
        }
        val evidence get() = buildList {
            verdict.whitelistedBy?.let { add(msg(R.string.quick_matched_my_devices, it.name, it.summaryFields())) }
            verdict.blacklistedBy.forEach { add(msg(R.string.quick_matched_watchlist, it.name, it.summaryFields())) }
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
                    title = msg(R.string.channel_title, channel, deviceTitle),
                    detail = subtitle,
                    module = "sweep",
                    evidence = hits.map { it.evidence }.distinct(),
                )
            }
            return verdict.deviceFindings(fingerprint, "sweep:rule:$id", msg(R.string.watchlist_match_source, channel, deviceTitle), "sweep", subtitle)
        }
    }

    data class SweepState(
        val running: Boolean = false,
        val statusMessage: UiMessage = UiMessage(R.string.quick_idle_start_to_check_known_signatures),
        val metrics: List<Metric> = emptyList(),
        val items: List<SweepItem> = emptyList(),
        /** 汇入全局总览风险分的有效结论（已自动剔除白名单） */
        val findings: List<Finding> = emptyList(),
        val channelNotes: List<String> = emptyList(),
        val lastFinishedAt: String? = null,
    ) {
        val statusText: String get() = statusMessage.render()
    }

    private val _state = MutableStateFlow(SweepState())
    val state: StateFlow<SweepState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    /** 清空上次快扫结果（也会同步从总览风险分中移除） */
    fun clearResults() {
        _state.update {
            SweepState(statusMessage = UiMessage(R.string.quick_cleared_start_a_new_quick_scan))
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
                statusMessage = UiMessage(R.string.quick_done_total_watching_signatures_mine, all.size, blackCount, fpCount, whiteCount, doneAt),
                metrics = listOf(
                    Metric(msg(R.string.common_watch), "$blackCount", severity = if (blackCount > 0) Severity.CRITICAL else Severity.INFO),
                    Metric(msg(R.string.quick_signatures), "$fpCount", severity = if (fpCount > 0) Severity.HIGH else Severity.INFO),
                    Metric(msg(R.string.records_my_devices), "$whiteCount", msg(R.string.quick_my_devices_skipped)),
                    Metric(msg(R.string.quick_coverage), msg(R.string.quick_wi_fi_ble_lan), msg(R.string.quick_stopped_automatically)),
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
                    statusMessage = UiMessage(R.string.quick_checking_signatures_wi_fi_seconds_of),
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
                AppLog.i("sweep", msg(R.string.quick_quick_scan_complete_matches, all.size, notes.joinToString(msg(R.string.list_separator))))
                publishItems(all, notes.toList(), doneAt)
            } catch (e: CancellationException) {
                _state.update { it.copy(running = false, statusMessage = UiMessage(R.string.quick_quick_scan_stopped)) }
                throw e
            } catch (t: Throwable) {
                Crash.log("sweep", t)
                _state.update { it.copy(running = false, statusMessage = UiMessage(R.string.ble_scan_error, Crash.describe(t))) }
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
            synchronized(notes) { notes.add(msg(R.string.quick_wi_fi_skipped, blocker?.render() ?: msg(R.string.quick_wi_fi_service_unavailable))) }
            return emptyList()
        }
        try {
            wm.startScan()
        } catch (_: SecurityException) {
            synchronized(notes) { notes.add(msg(R.string.quick_wi_fi_stopped_scan_permission_required)) }
            return emptyList()
        } catch (_: IllegalStateException) {
            synchronized(notes) { notes.add(msg(R.string.quick_wi_fi_service_unavailable_checking_cached)) }
        }
        delay(1200)
        val results = try {
            wm.scanResults ?: emptyList()
        } catch (_: SecurityException) {
            synchronized(notes) { notes.add(msg(R.string.quick_wi_fi_stopped_cannot_read_results)) }
            return emptyList()
        }
        synchronized(notes) { notes.add(msg(R.string.quick_wi_fi_networks_checked, results.size)) }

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
            val subject = MatchSubject(mac = bssid, texts = listOfNotNull(ssid.ifEmpty { null }, oui?.let { OuiData.ruleVendor(it.prefix) }))
            val verdict = CustomRulesEngine.evaluate(rules, subject)
            if (!verdict.isWhitelisted && !verdict.isBlacklisted && hits.none { it.severity != Severity.INFO }) {
                continue
            }
            val title = if (ssid.isEmpty()) msg(R.string.wifi_hidden_ssid) else ssid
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
            synchronized(notes) { notes.add(msg(R.string.quick_ble_skipped, blocker?.render() ?: msg(R.string.quick_bluetooth_is_off))) }
            return emptyList()
        }
        val scanner = try {
            if (adapter.isEnabled) adapter.bluetoothLeScanner else null
        } catch (_: SecurityException) {
            synchronized(notes) { notes.add(msg(R.string.quick_ble_stopped_bluetooth_permission_required)) }
            return emptyList()
        }
        if (scanner == null) {
            synchronized(notes) { notes.add(msg(R.string.quick_ble_skipped_scanner_unavailable)) }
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
            synchronized(notes) { notes.add(msg(R.string.quick_ble_stopped_scan_permission_required)) }
            return emptyList()
        } catch (t: IllegalStateException) {
            synchronized(notes) { notes.add(msg(R.string.quick_ble_error, t.javaClass.simpleName)) }
            return emptyList()
        } finally {
            try {
                scanner.stopScan(cb)
            } catch (_: SecurityException) {
                synchronized(notes) { notes.add(msg(R.string.quick_ble_permissions_changed_unable_to_verify)) }
            } catch (_: IllegalStateException) {
                synchronized(notes) { notes.add(msg(R.string.quick_ble_service_off)) }
            }
        }
        synchronized(notes) { notes.add(msg(R.string.quick_ble_devices_seen_in_seconds, seen.size)) }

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
                        hits += Hit(msg(R.string.ble_vendor, c.name), c.severity, c.confidence, msg(R.string.quick_ble_vendor_x, c.name, companyId))
                    }
                }
            }
            val subject = MatchSubject(
                mac = addr,
                texts = listOfNotNull(name, oui?.let { OuiData.ruleVendor(it.prefix) }, companyId?.let { OuiData.ruleCompany(it) }),
            )
            val verdict = CustomRulesEngine.evaluate(rules, subject)
            if (!verdict.isWhitelisted && !verdict.isBlacklisted && hits.none { it.severity != Severity.INFO }) {
                continue
            }
            val label = name ?: msg(R.string.quick_unnamed_ble_device)
            out.add(
                SweepItem(
                    id = "ble:$addr",
                    channel = "BLE",
                    deviceTitle = label,
                    subtitle = "$addr · ${if (r.rssi < BleScanner.RSSI_UNAVAILABLE) "${r.rssi} dBm" else msg(R.string.quick_unknown_signal)}",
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
            synchronized(notes) { notes.add(msg(R.string.quick_lan_skipped_use_private_wi_fi)) }
            return emptyList()
        }
        if (!LanProbeEngine.scanMutex.tryLock()) {
            synchronized(notes) { notes.add(msg(R.string.quick_lan_skipped_because_a_lan_scan)) }
            return emptyList()
        }
        val extraPorts = rules.filter { it.type == RuleListType.BLACKLIST }.mapNotNull { it.port }.take(16)
        val rawExtraIps = rules.filter { it.type == RuleListType.BLACKLIST }.mapNotNull { it.ip }
        val extraIps = rawExtraIps.filter { Net.isValidLanProbeTarget(it, lan) }
        val skippedIps = rawExtraIps.size - extraIps.size
        if (skippedIps > 0) {
            synchronized(notes) { notes.add(msg(R.string.quick_skipped_watchlist_addresses_outside_the_current, skippedIps)) }
            AppLog.w("sweep", msg(R.string.quick_skipped_watchlist_addresses_outside_the_local, skippedIps))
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
                notes.add(msg(R.string.quick_lan_addresses_ports_and_protocols_hosts, hosts.size, ports.size, candidates.size))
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
                hits += Hit(msg(R.string.quick_rtsp_streaming_service_port, p), Severity.HIGH, 62, msg(R.string.quick_tcp_returned_an_rtsp_response, ip, p) + (r.serverHeader?.let { msg(R.string.comma_value, it) } ?: ""))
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
                hits += Hit(fp.label, fp.severity, fp.confidence, msg(R.string.quick_tcp_open, ip, p, fp.note ?: fp.label))
            }
        }
        vendorHits.forEach { vh ->
            texts += vh.ruleVendor
            hits += Hit(vh.vendor, vh.severity, vh.confidence, vh.detail)
        }
        if (onvifText != null) {
            hits += Fingerprint.classifyOnvif(onvifText)
        }
        Fingerprint.defaultIpNote(ip)?.let { note ->
            hits += Hit(note, Severity.MEDIUM, 38, msg(R.string.quick_matches_default_vendor_ip, note))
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
            channel = msg(R.string.records_lan),
            deviceTitle = ip,
            subtitle = buildString {
                if (openPorts.isNotEmpty()) append(msg(R.string.quick_ports)).append(openPorts.joinToString(", "))
                if (vendorHits.isNotEmpty()) {
                    if (isNotEmpty()) append(" · ")
                    append(vendorHits.first().vendor)
                }
            }.ifBlank { msg(R.string.quick_responding_lan_host) },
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
