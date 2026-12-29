package com.glintwatch.scan

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import com.glintwatch.R
import com.glintwatch.core.AppLog
import com.glintwatch.core.Bar
import com.glintwatch.core.Crash
import com.glintwatch.core.CustomRule
import com.glintwatch.core.CustomRulesEngine
import com.glintwatch.core.Detector
import com.glintwatch.core.Finding
import com.glintwatch.core.Fingerprint
import com.glintwatch.core.MatchSubject
import com.glintwatch.core.Metric
import com.glintwatch.core.ModuleUiState
import com.glintwatch.core.Modules
import com.glintwatch.core.OuiData
import com.glintwatch.core.Perms
import com.glintwatch.core.RowItem
import com.glintwatch.core.Severity
import com.glintwatch.core.radioFindings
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
import kotlinx.coroutines.withTimeoutOrNull

/** 汇总系统可见的 Wi-Fi 热点和 Wi-Fi Direct 邻居。系统限流时读取缓存。 */
class WifiScanner(
    private val ctx: Context,
    private val rulesProvider: () -> List<CustomRule> = { emptyList() },
) : Detector {

    override val id = Modules.WIFI
    override val title get() = msg(R.string.wifi_wi_fi_networks)

    private val _state = MutableStateFlow(ModuleUiState(id = id, title = title))
    override val state: StateFlow<ModuleUiState> = _state.asStateFlow()

    private val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var receiver: BroadcastReceiver? = null

    /** 最近一次扫描结果，供雷达/总览复用 */
    @Volatile
    var lastResults: List<ScanResult> = emptyList()
        private set

    @Volatile
    private var resultsAt = 0L

    @Volatile
    private var pendingScan = false

    @Volatile
    private var gotResult = false

    private val log = ArrayDeque<String>()

    /**
     * AP 列表显示顺序（BSSID）。已在列表里的 AP 位置不动，新 AP 按信号追加到末尾；
     * 与 BLE 列表同理，避免"锁定"按钮在手指下跳走。正常只由扫描协程访问，
     * 但 stop 后立刻 start 时新旧协程可能短暂并存，所以加锁。
     */
    private val apOrder = ArrayList<String>()

    /** 最近一次看到每个 AP 的结果与时间（受 apOrder 锁保护）。弱信号 AP 时有时无，暂时没扫到先保留 */
    private val apSeen = HashMap<String, Pair<ScanResult, Long>>()

    @Volatile
    private var resortRequested = false

    @Volatile
    private var lastConn: android.net.wifi.WifiInfo? = null

    @Volatile
    private var lastP2p: List<WifiP2pDevice> = emptyList()

    fun resortBySignal() {
        resortRequested = true
    }

    /** 规则变更后仅按最近缓存重算，不触发系统扫描 */
    fun reapplyRules() {
        val snap = lastResults
        if (snap.isEmpty() && _state.value.rows.isEmpty()) return
        publish(snap, lastConn, lastP2p)
    }

    /**
     * 广播接收器运行在主线程，而扫描循环在协程里。
     * 这里**只翻标志位**，所有实际处理都留给协程，避免两条线程同时改内部状态。
     */
    private val scanReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            if (intent?.action == WifiManager.SCAN_RESULTS_AVAILABLE_ACTION) {
                pendingScan = false
                resultsAt = System.currentTimeMillis()
                gotResult = true
            }
        }
    }

    override fun start() {
        if (job?.isActive == true) return
        // 每轮重新检查开关和权限，条件恢复后可继续用户已启动的扫描。
        if (receiver == null) {
            receiver = scanReceiver
            ContextCompat.registerReceiver(
                ctx,
                scanReceiver,
                IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        _state.update { it.copy(running = true, available = true, unavailableReason = null, statusMessage = UiMessage(R.string.wifi_starting)) }
        job = scope.launch {
            val p2p = P2pSession()
            try {
                while (true) {
                    try {
                        runCycle(p2p)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        Crash.log(id, t)
                        note(msg(R.string.wifi_scan_error, Crash.describe(t)))
                    }
                    delay(SCAN_INTERVAL_MS)
                }
            } finally {
                p2p.close()
            }
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
        receiver?.let {
            try {
                ctx.unregisterReceiver(it)
            } catch (_: Throwable) {
            }
        }
        receiver = null
        _state.update { it.copy(running = false, statusMessage = UiMessage(R.string.tracker_stopped)) }
    }

    override fun close() {
        stop()
        scope.cancel()
    }

    private suspend fun runCycle(p2p: P2pSession) {
        val w = wm ?: return
        val blocker = Perms.wifiScanBlocker(ctx)
        if (blocker != null) {
            markUnavailable(blocker)
            delay(3000)
            return
        }
        // 先清除标记，避免丢失在 startScan 返回前到达的结果广播。
        gotResult = false
        // 系统限流时 startScan 返回 false，此时只能展示上一次的缓存结果
        val started = try {
            @Suppress("DEPRECATION")
            w.startScan()
        } catch (_: SecurityException) {
            markUnavailable(UiMessage(R.string.wifi_wi_fi_scan_permission_required))
            return
        } catch (e: IllegalStateException) {
            note(msg(R.string.wifi_startscan_error, e.javaClass.simpleName))
            false
        }
        pendingScan = started
        if (!started) note(msg(R.string.wifi_scan_throttled_using_cached_results))
        // 等结果广播；部分 ROM 不发广播，超时后直接读缓存
        withTimeoutOrNull(if (started) 6000 else 200) {
            while (!gotResult) delay(100)
        }
        refresh(p2p)
    }

    @Suppress("DEPRECATION")
    private fun refresh(p2p: P2pSession) {
        val w = wm ?: return
        val results: List<ScanResult> = try {
            w.scanResults ?: emptyList()
        } catch (_: SecurityException) {
            markUnavailable(UiMessage(R.string.wifi_permission_required_to_read_wi_fi))
            return
        }
        lastResults = results
        val conn = try {
            w.connectionInfo
        } catch (_: SecurityException) {
            null
        }
        val p2pList = p2p.probe()
        lastConn = conn
        lastP2p = p2pList
        publish(results, conn, p2pList)
    }

    private fun markUnavailable(reason: UiMessage) {
        lastResults = emptyList()
        lastConn = null
        lastP2p = emptyList()
        synchronized(apOrder) {
            apSeen.clear()
            apOrder.clear()
        }
        _state.update {
            ModuleUiState(id = id, title = title, running = it.running, available = false,
                unavailableReason = reason, statusMessage = UiMessage(R.string.report_unavailable), tick = it.tick)
        }
    }

    // Wi-Fi Direct

    /** 每个扫描协程独占一个 P2P 通道，主线程回调通过易失字段发布结果。 */
    private inner class P2pSession {
        private var mgr: WifiP2pManager? = null
        private var ch: WifiP2pManager.Channel? = null

        @Volatile
        private var busy = false

        @Volatile
        private var peers: List<WifiP2pDevice> = emptyList()

        @Volatile
        private var lost = false

        fun probe(): List<WifiP2pDevice> {
            if (!Perms.granted(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION)) return emptyList()
            if (Build.VERSION.SDK_INT >= 33 && !Perms.granted(ctx, Perms.WIFI_NEARBY)) return emptyList()
            if (busy) return peers
            return try {
                if (!ctx.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_WIFI_DIRECT)) {
                    return emptyList()
                }
                val m = mgr ?: (ctx.applicationContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager)
                    ?.also { mgr = it }
                    ?: return emptyList()
                if (lost) close()
                val c = ch ?: m.initialize(
                    ctx,
                    Looper.getMainLooper(),
                    object : WifiP2pManager.ChannelListener {
                        override fun onChannelDisconnected() {
                            lost = true
                        }
                    },
                ).also {
                    ch = it
                    lost = false
                }
                busy = true
                m.discoverPeers(
                    c,
                    object : WifiP2pManager.ActionListener {
                        override fun onSuccess() {
                            // 回调到达时，用户可能已收回附近设备权限。
                            try {
                                m.requestPeers(c) { list ->
                                    peers = list?.deviceList?.toList() ?: emptyList()
                                    busy = false
                                }
                            } catch (_: SecurityException) {
                                peers = emptyList()
                                busy = false
                            }
                        }

                        override fun onFailure(reason: Int) {
                            busy = false
                        }
                    },
                )
                peers
            } catch (_: SecurityException) {
                peers = emptyList()
                busy = false
                emptyList()
            } catch (e: RuntimeException) {
                note(msg(R.string.wifi_wi_fi_direct_unavailable, e.javaClass.simpleName))
                peers = emptyList()
                busy = false
                emptyList()
            }
        }

        fun close() {
            val c = ch ?: return
            ch = null
            if (Build.VERSION.SDK_INT >= 27) {
                try {
                    c.close()
                } catch (_: Throwable) {
                }
            }
        }
    }

    // 汇总

    @Suppress("DEPRECATION")
    private fun publish(
        results: List<ScanResult>,
        conn: android.net.wifi.WifiInfo?,
        p2p: List<WifiP2pDevice>,
    ) {
        val findings = ArrayList<Finding>()
        val rows = ArrayList<RowItem>()
        val bars = ArrayList<Bar>()

        val ch24 = IntArray(15)
        var n24 = 0
        var n5 = 0
        var n6 = 0
        var hidden = 0
        var randomMac = 0

        for (r in results) {
            val band = bandOf(r.frequency)
            val ch = freqToChannel(r.frequency)
            when (band) {
                2 -> {
                    n24++
                    val half = halfWidthChannels(r)
                    for (c in (ch - half)..(ch + half)) if (c in 1..14) ch24[c]++
                }
                5 -> n5++
                6 -> n6++
            }
            if (r.SSID.isNullOrEmpty()) hidden++
            if (Fingerprint.isRandomMac(r.BSSID)) randomMac++
        }

        // 2.4G 信道占用（重叠计数）
        val max24 = (ch24.drop(1).maxOrNull() ?: 0).coerceAtLeast(1)
        val congested = (1..13).maxByOrNull { ch24[it] } ?: 1
        for (c in 1..13) {
            val v = ch24[c]
            bars.add(
                Bar(
                    label = "CH$c",
                    fraction = v.toFloat() / max24,
                    text = if (v == 0) "-" else "$v",
                    severity = when {
                        v >= 5 -> Severity.HIGH
                        v >= 3 -> Severity.MEDIUM
                        v >= 1 -> Severity.LOW
                        else -> Severity.INFO
                    },
                    key = "wifi24:$c",
                )
            )
        }
        // 5G 信道占用（只列有 AP 的信道）
        val ch5 = results.filter { bandOf(it.frequency) == 5 }
            .groupBy { freqToChannel(it.frequency) }
            .filterKeys { it > 0 }
            .toSortedMap()
        val max5 = (ch5.values.maxOfOrNull { it.size } ?: 1).coerceAtLeast(1)
        for ((c, list) in ch5) {
            bars.add(
                Bar(
                    label = "5G-$c",
                    fraction = list.size.toFloat() / max5,
                    text = "${list.size}",
                    severity = if (list.size >= 4) Severity.MEDIUM else Severity.LOW,
                    key = "wifi5:$c",
                )
            )
        }

        // 逐 AP 指纹（显示顺序稳定，见 apOrder）
        val nowMs = System.currentTimeMillis()
        val ordered: List<Pair<ScanResult, Long>> = synchronized(apOrder) {
            for (r in results) apSeen[r.BSSID ?: r.SSID ?: "?"] = r to nowMs
            val before = apSeen.size
            apSeen.entries.removeAll { nowMs - it.value.second > AP_HOLD_MS }
            note(msg(R.string.wifi_total_seen_retained_removed, apSeen.size, results.size, apSeen.size - results.size, before - apSeen.size))
            val byKey = apSeen
            apOrder.retainAll(byKey.keys)
            if (resortRequested) {
                resortRequested = false
                apOrder.clear()
            }
            val known = apOrder.toHashSet()
            byKey.filterKeys { it !in known }.entries
                .sortedByDescending { it.value.first.level }
                .forEach { apOrder.add(it.key) }
            apOrder.mapNotNull { byKey[it] }
        }
        val rules = rulesProvider()
        for ((r, seenAt) in ordered) {
            val staleSec = (nowMs - seenAt) / 1000
            val hits = ArrayList<com.glintwatch.core.Hit>()
            hits += Fingerprint.classifySsid(r.SSID)
            val oui = Fingerprint.lookupOui(r.BSSID)
            if (oui != null && oui.kind.risk != Severity.INFO) {
                hits += com.glintwatch.core.Hit(
                    label = oui.vendor,
                    severity = oui.kind.risk,
                    confidence = oui.confidence,
                    evidence = msg(R.string.wifi_mac_prefix_belongs_to, Fingerprint.ouiOf(r.BSSID), oui.vendor, oui.kind.label),
                )
            }
            val verdict = CustomRulesEngine.evaluate(
                rules,
                MatchSubject(mac = r.BSSID, texts = listOfNotNull(r.SSID?.ifEmpty { null }, oui?.let { OuiData.ruleVendor(it.prefix) })),
            )
            val deviceFindings = verdict.radioFindings(
                id, r.BSSID ?: r.SSID ?: "?", r.SSID?.ifEmpty { msg(R.string.wifi_hidden) } ?: msg(R.string.wifi_hidden),
                msg(R.string.wifi_address_channel_signal_dbm, r.BSSID, freqToChannel(r.frequency), r.level), hits,
            )
            val worst = deviceFindings.maxByOrNull { it.severity.rank }
            val band = bandOf(r.frequency)
            val bandTxt = when (band) {
                2 -> "2.4G"
                5 -> "5G"
                6 -> "6G"
                else -> "?"
            }
            val sec = securityOf(r)
            val baseTitle = if (r.SSID.isNullOrEmpty()) msg(R.string.wifi_hidden_ssid) else r.SSID
            val displayTitle = when {
                verdict.isWhitelisted -> "${verdict.whitelistedBy!!.name} · $baseTitle"
                verdict.isBlacklisted -> "${verdict.blacklistedBy.first().name} · $baseTitle"
                else -> baseTitle
            }
            rows.add(
                RowItem(
                    id = r.BSSID ?: r.SSID ?: "?",
                    title = displayTitle,
                    subtitle = buildString {
                        append(r.BSSID ?: "?")
                        append("  ·  ").append(bandTxt).append(" CH").append(freqToChannel(r.frequency))
                        append("  ·  ").append(r.frequency).append("MHz")
                        append("  ·  ").append(sec)
                        if (oui != null) append("  ·  ").append(oui.vendor)
                        if (Fingerprint.isRandomMac(r.BSSID)) append(msg(R.string.wifi_random_mac))
                        if (staleSec > 0) append(msg(R.string.wifi_last_seen)).append(staleSec).append(msg(R.string.wifi_s_ago))
                    },
                    badge = when {
                        verdict.isWhitelisted -> msg(R.string.records_my_devices)
                        verdict.isBlacklisted -> msg(R.string.common_watch)
                        worst != null && worst.severity.rank >= Severity.HIGH.rank -> msg(R.string.wifi_possible_camera)
                        worst != null && worst.severity.rank >= Severity.MEDIUM.rank -> msg(R.string.wifi_review)
                        else -> null
                    },
                    severity = if (verdict.isWhitelisted) Severity.INFO else (worst?.severity ?: Severity.INFO),
                    trailing = "${r.level} dBm",
                    fraction = rssiFraction(r.level),
                    selectable = true,
                    evidence = buildList {
                        verdict.whitelistedBy?.let { add(msg(R.string.wifi_matched_my_devices_alert_suppressed, it.name, it.summaryFields())) }
                        addAll(hits.map { it.evidence })
                        addAll(deviceFindings.firstOrNull { it.fromUserRule }?.evidence.orEmpty())
                    },
                    quickMac = r.BSSID,
                    quickKeyword = r.SSID?.ifEmpty { null },
                    isWhitelisted = verdict.isWhitelisted,
                    isBlacklisted = verdict.isBlacklisted,
                )
            )
            // 列表保留的旧热点不参与本轮风险判断。
            if (staleSec == 0L) findings.addAll(deviceFindings)
        }

        // P2P 对端（不进局域网、不发 BLE 的设备只能靠这个抓）
        for (p in p2p) {
            val hits = Fingerprint.classifyBleName(p.deviceName)
            val worst = hits.maxByOrNull { it.confidence }
            rows.add(
                RowItem(
                    id = "p2p:${p.deviceAddress}",
                    title = p.deviceName?.ifBlank { msg(R.string.wifi_unnamed_wi_fi_direct_device) } ?: msg(R.string.wifi_unnamed_wi_fi_direct_device),
                    subtitle = msg(R.string.wifi_wi_fi_direct_peer, p.deviceAddress),
                    badge = "Wi-Fi Direct",
                    severity = worst?.severity ?: Severity.LOW,
                    trailing = null,
                    evidence = hits.map { it.evidence },
                )
            )
            findings.add(
                Finding(
                    key = "p2p:${p.deviceAddress}",
                    severity = if (worst != null) worst.severity else Severity.LOW,
                    confidence = worst?.confidence ?: 30,
                    title = msg(R.string.wifi_wi_fi_direct_device, p.deviceName?.ifBlank { msg(R.string.wifi_unnamed) } ?: msg(R.string.wifi_unnamed)),
                    detail = msg(R.string.wifi_this_device_uses_a_peer_to) +
                        msg(R.string.wifi_dashcams_action_cameras_and_some_ip, p.deviceAddress),
                    module = id,
                    evidence = hits.map { it.evidence },
                )
            )
        }

        // 环境结论
        if (n24 >= 12) {
            findings.add(
                Finding(
                    key = "wifi:congestion:24",
                    // 环境拥挤度属于背景信息，只展示不计分，避免密集热点环境下风险分虚高
                    severity = Severity.INFO,
                    confidence = 55,
                    title = msg(R.string.wifi_busy_ghz_band_aps_busiest_channel, n24, congested),
                    detail = msg(R.string.wifi_congestion_can_degrade_video_quality_on),
                    module = id,
                )
            )
        }
        if (results.isEmpty()) {
            note(msg(R.string.wifi_no_results_check_location_wi_fi))
        }

        // 当前连接的是不是开放网络：与"偷拍"无关，但同属隐私风险，单独提示
        val openCount = results.count { r ->
            val c = r.capabilities ?: ""
            !c.contains("WPA") && !c.contains("WEP")
        }
        val connectedCaps = results.firstOrNull { r -> r.BSSID == conn?.bssid }?.capabilities ?: ""
        if (connectedCaps.isNotEmpty() && !connectedCaps.contains("WPA") && !connectedCaps.contains("WEP")) {
            findings.add(
                Finding(
                    key = "wifi:open-network",
                    // 隐私提示，不是偷拍证据：计分会让每个公共 Wi-Fi 都显示"有轻微异常"
                    severity = Severity.INFO,
                    confidence = 62,
                    title = msg(R.string.wifi_connected_to_an_open_network),
                    detail = msg(R.string.wifi_others_on_this_wi_fi_network) +
                        msg(R.string.wifi_avoid_signing_in_to_sensitive_accounts),
                    module = id,
                )
            )
        }
        val throttled = try {
            if (Build.VERSION.SDK_INT >= 30) wm?.isScanThrottleEnabled else null
        } catch (_: Throwable) {
            null
        }

        val metrics = listOf(
            Metric(msg(R.string.wifi_networks), "${results.size}", msg(R.string.wifi_wi_fi_networks_in_this_scan)),
            Metric("2.4G / 5G", "$n24 / $n5", if (n6 > 0) msg(R.string.wifi_also_on_ghz, n6) else null),
            Metric(msg(R.string.wifi_busiest), if (n24 > 0) msg(R.string.wifi_ch, congested, ch24[congested]) else "-", msg(R.string.wifi_ghz_overlaps)),
            Metric(msg(R.string.wifi_random_mac_label), "$randomMac", msg(R.string.wifi_common_privacy_feature_on_phones_and)),
            Metric(msg(R.string.wifi_hidden_ssid_label), "$hidden", msg(R.string.wifi_hidden_network_names_alone_do_not)),
            Metric(msg(R.string.wifi_open_networks), "$openCount", msg(R.string.wifi_unencrypted_networks_including_your_current_connection)),
            Metric(
                msg(R.string.wifi_scan_throttling),
                when (throttled) {
                    true -> msg(R.string.home_enabled)
                    false -> msg(R.string.wifi_disabled)
                    null -> msg(R.string.wifi_unknown)
                },
                msg(R.string.wifi_android_normally_allows_four_foreground_scans),
            ),
            Metric("Wi-Fi Direct", "${p2p.size}", msg(R.string.wifi_wi_fi_direct_peers)),
        )

        val connInfo = conn?.let {
            @Suppress("DEPRECATION")
            msg(R.string.wifi_connected_dbm_mbps, it.ssid?.trim('"') ?: "?", it.rssi, it.linkSpeed)
        }

        _state.update {
            it.copy(
                available = true,
                unavailableReason = null,
                statusMessage = if (!it.running) it.statusMessage
                else if (resultsAt == 0L) UiMessage(R.string.wifi_waiting_for_first_scan)
                else UiMessage(R.string.wifi_networks_updated_s_ago, results.size, (System.currentTimeMillis() - resultsAt) / 1000),
                metrics = metrics,
                barsTitle = msg(R.string.wifi_channel_use_ghz_channels_and_ghz),
                bars = bars,
                rowsTitle = msg(R.string.main_nearby_wi_fi_networks),
                rows = rows,
                findings = findings,
                note = connInfo,
                tick = it.tick + 1,
                log = logSnapshot(),
            )
        }
    }

    private fun note(s: String) {
        AppLog.i(id, s)
        synchronized(log) {
            log.addFirst("[${stamp()}] $s")
            while (log.size > 60) log.removeLast()
        }
    }

    private fun logSnapshot(): List<String> = synchronized(log) { log.toList() }

    private fun stamp(): String {
        val f = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
        return f.format(java.util.Date())
    }

    companion object {
        /** 暂时没扫到的 AP 在列表里保留多久 */
        const val AP_HOLD_MS = 5 * 60_000L

        const val SCAN_INTERVAL_MS = 31_000L

        fun rssiFraction(rssi: Int): Float = ((rssi + 100).coerceIn(0, 60)) / 60f

        fun bandOf(freq: Int): Int = when {
            freq in 2400..2500 -> 2
            freq in 5150..5895 -> 5
            freq in 5925..7125 -> 6
            else -> 0
        }

        fun freqToChannel(f: Int): Int = when {
            f == 2484 -> 14
            f in 2412..2472 -> (f - 2407) / 5
            f in 5160..5895 -> (f - 5000) / 5
            f in 5955..7115 -> (f - 5950) / 5
            else -> 0
        }

        private fun halfWidthChannels(r: ScanResult): Int = when (r.channelWidth) {
            ScanResult.CHANNEL_WIDTH_20MHZ -> 0
            ScanResult.CHANNEL_WIDTH_40MHZ -> 4
            ScanResult.CHANNEL_WIDTH_80MHZ -> 8
            ScanResult.CHANNEL_WIDTH_160MHZ -> 16
            else -> 0
        }

        private fun securityOf(r: ScanResult): String {
            val c = r.capabilities ?: return msg(R.string.wifi_unknown)
            return when {
                c.contains("WPA3") && c.contains("WPA2") -> "WPA2/WPA3"
                c.contains("WPA3") -> "WPA3"
                c.contains("WPA2") -> "WPA2"
                c.contains("WPA") -> "WPA"
                c.contains("WEP") -> msg(R.string.wifi_wep_obsolete)
                else -> msg(R.string.wifi_open_networks)
            }
        }
    }
}
