package com.glintwatch.scan

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.glintwatch.R
import com.glintwatch.core.AppLog
import com.glintwatch.core.Bar
import com.glintwatch.core.Crash
import com.glintwatch.core.CustomRule
import com.glintwatch.core.CustomRulesEngine
import com.glintwatch.core.Detector
import com.glintwatch.core.Finding
import com.glintwatch.core.Fingerprint
import com.glintwatch.core.Hit
import com.glintwatch.core.LanProbeEngine
import com.glintwatch.core.MatchSubject
import com.glintwatch.core.Metric
import com.glintwatch.core.ModuleUiState
import com.glintwatch.core.Modules
import com.glintwatch.core.Net
import com.glintwatch.core.RowItem
import com.glintwatch.core.RuleListType
import com.glintwatch.core.RuleVerdict
import com.glintwatch.core.Severity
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
import kotlinx.coroutines.withContext

/**
 * 在选定的私有局域网内收集设备服务线索。设备发现结合端口响应、组播和可用的 mDNS 服务。
 * 网络隔离会限制可见范围。ONVIF 设备通过 WS-Discovery 发现。
 */
class LanScanner(
    private val ctx: Context,
    private val rulesProvider: () -> List<CustomRule> = { emptyList() },
) : Detector {

    override val id = Modules.LAN
    override val title get() = msg(R.string.lan_local_network)

    /** 用户可切换的深度扫描：端口集更大、更慢 */
    @Volatile
    var aggressive: Boolean = false

    data class Host(
        val ip: String,
        val mac: String?,
        val openPorts: List<Int>,
        val server: String?,
        val title: String?,
        val realm: String?,
        val rtspServer: String?,
        val ssdpServer: String?,
        val onvif: Boolean,
        val mdns: List<String>,
        val hits: List<Hit>,
        val fingerprintScore: Int,
        val isGateway: Boolean,
        val isSelf: Boolean,
        val verdict: RuleVerdict,
    ) {
        val whitelistedName get() = verdict.whitelistedBy?.name
        val blacklistedName get() = verdict.blacklistedBy.firstOrNull()?.name
        val score get() = if (isSelf || verdict.isWhitelisted) 0 else fingerprintScore
    }

    private val _state = MutableStateFlow(
        ModuleUiState(id = id, title = title, statusMessage = UiMessage(R.string.lan_choose_rounds_and_tap_start_scan)),
    )
    override val state: StateFlow<ModuleUiState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private val log = ArrayDeque<String>()
    /** 启动时读取用户选择的轮数，完成后释放本次扫描请求。 */
    @Volatile
    var plannedRounds: Int = 2

    /** 扫满预定轮数自然结束时的回调，用于同步中心状态机 */
    @Volatile
    var onFinished: (() -> Unit)? = null

    /** 当前第几轮 / 共几轮：只由扫描协程写，界面经 _state 读 */
    @Volatile
    private var round = 0

    @Volatile
    private var total = 0

    /** 最近一次局域网扫描快照（用于修改黑/白名单后零发包即时重算风险分） */
    private data class LastLanCache(
        val lan: Net.LocalNet,
        val scanned: Int,
        val hosts: List<Host>,
        val multicast: Multicast,
        val mdns: Map<String, List<String>>,
    )

    @Volatile
    private var lastCache: LastLanCache? = null

    fun reapplyRules() {
        val c = lastCache ?: return
        val rules = rulesProvider()
        val reevaluated = c.hosts.map { h ->
            val verdict = CustomRulesEngine.evaluate(
                rules,
                MatchSubject(
                    ip = h.ip,
                    ports = h.openPorts,
                    mac = h.mac,
                    texts = listOfNotNull(h.server, h.title, h.realm, h.rtspServer, h.ssdpServer),
                ),
            )
            h.copy(verdict = verdict)
        }
        lastCache = c.copy(hosts = reevaluated)
        publish(c.lan, c.scanned, reevaluated, c.multicast, c.mdns, preserveRunning = _state.value.running)
    }

    override fun start() {
        if (job?.isActive == true) return
        val n = plannedRounds.coerceIn(1, MAX_ROUNDS)
        job = scope.launch {
            val selected = Net.scanNetwork(ctx)
            if (selected != null && Build.VERSION.SDK_INT < 33) {
                note(msg(R.string.lan_mdns_skipped_this_android_version_cannot))
            }
            total = n
            var done = 0
            _state.update { it.copy(running = true, statusMessage = UiMessage(R.string.lan_preparing_lan_scan_rounds, n)) }
            try {
                for (i in 1..n) {
                    round = i
                    try {
                        val current = if (i == 1) selected else Net.scanNetwork(ctx)
                        runRound(selected?.takeIf { it == current })
                        if (selected == null || current != selected) break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Crash.log(id, e)
                        note(msg(R.string.ble_scan_error, Crash.describe(e)))
                    }
                    done = i
                    if (i < n) delay(4000)
                }
                _state.update {
                    if (!it.available) it.copy(running = false)
                    else it.copy(running = false, statusMessage = UiMessage(R.string.lan_complete_rounds, done, stamp()))
                }
                onFinished?.invoke()
            } catch (e: CancellationException) {
                // 最终状态由本协程写：stop() 只负责取消，避免收尾中的一轮把"已停止"覆盖掉
                _state.update { it.copy(running = false, statusMessage = UiMessage(R.string.lan_stopped_rounds_complete, done, n)) }
                throw e
            }
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
        _state.update { it.copy(running = false) }
    }

    override fun close() {
        stop()
        scope.cancel()
    }

    // 主流程

    private suspend fun runRound(lan: Net.LocalNet?) {
        if (lan == null) {
            val why = if (onCellular()) {
                UiMessage(R.string.lan_mobile_data_only_connect_to_an)
            } else {
                UiMessage(R.string.lan_stay_on_the_same_private_wi)
            }
            _state.update {
                it.copy(
                    available = false,
                    unavailableReason = why,
                    statusMessage = UiMessage(R.string.lan_lan_unavailable),
                    metrics = emptyList(),
                    bars = emptyList(),
                    barsTitle = null,
                    rows = emptyList(),
                    rowsTitle = null,
                    findings = emptyList(),
                    tick = it.tick + 1,
                    log = logSnapshot(),
                )
            }
            return
        }

        val gateway = gatewayIp(lan)
        note(msg(R.string.lan_round_interface_gateway, round, total, lan.iface, lan.ip, lan.prefixLen, gateway ?: "?"))

        val lock = acquireMulticastLock()
        if (!LanProbeEngine.scanMutex.tryLock()) {
            releaseMulticastLock(lock)
            note(msg(R.string.lan_round_skipped_quick_scan_is_using))
            return
        }
        try {
            val rules = rulesProvider()
            val extraPorts = rules.filter { it.type == RuleListType.BLACKLIST }.mapNotNull { it.port }.take(16)
            val rawExtraIps = rules.filter { it.type == RuleListType.BLACKLIST }.mapNotNull { it.ip }
            val extraIps = rawExtraIps.filter { Net.isValidLanProbeTarget(it, lan) }
            val skipped = rawExtraIps.size - extraIps.size
            if (skipped > 0) {
                note(msg(R.string.lan_ignored_watchlist_addresses_outside_the_local, skipped))
            }
            val hosts = (Net.hostsIn(lan) + extraIps).distinct().filter { it != lan.ip }
            val ports = ((if (aggressive) DEEP_PORTS else QUICK_PORTS) + extraPorts).distinct()

            _state.update {
                it.copy(
                    available = true,
                    unavailableReason = null,
                    statusMessage = UiMessage(R.string.lan_round_checking_addresses_ports, round, total, hosts.size, ports.size),
                    tick = it.tick + 1,
                    log = logSnapshot(),
                )
            }

            // 三个发现通道并发：端口扫描 / SSDP+WS-Discovery / mDNS
            val (open, multicast, mdnsResult) = coroutineScope {
                val sniff = async { sniffMulticast(lan) }
                val mdns = async { mdnsScan(lan, MDNS_TIMEOUT_MS) }
                val openPorts = scanPorts(lan, hosts, ports)
                Triple(openPorts, sniff.await(), mdns.await())
            }

            // 合并 TCP 和发现协议的应答地址，让仅响应 UDP 的设备也参与指纹匹配。
            val candidates = (open.keys + multicast.vendor.keys)
                .filter { Net.isValidLanProbeTarget(it, lan) }
                .toSet()
            _state.update {
                it.copy(
                    statusMessage = UiMessage(R.string.lan_round_hosts_responded_checking_signatures, round, total, candidates.size),
                    tick = it.tick + 1,
                )
            }

            val detailed = coroutineScope {
                candidates.map { ip ->
                    async { enrich(ip, open[ip].orEmpty(), gateway, lan, multicast, mdnsResult, rules) }
                }.awaitAll()
            }

            val valid = detailed.filterNotNull()
            lastCache = LastLanCache(lan, hosts.size, valid, multicast, mdnsResult)
            publish(lan, hosts.size, valid, multicast, mdnsResult, preserveRunning = true)
        } finally {
            LanProbeEngine.scanMutex.unlock()
            releaseMulticastLock(lock)
        }
    }

    private fun onCellular(): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val n = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(n) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /**
     * 识别当前局域网默认网关（路由器常见开放 80/443/5000，单独降权以降低误报）。
     * 优先读取系统默认路由，兜底按当前子网 .1 地址推断。
     */
    private fun gatewayIp(lan: Net.LocalNet): String? {
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val n = cm?.activeNetwork
            val lp: LinkProperties? = if (cm != null && n != null) cm.getLinkProperties(n) else null
            if (lp != null) {
                for (r in lp.routes) {
                    val gw = r.gateway?.hostAddress
                    if (r.isDefaultRoute && gw != null && gw.contains('.')) return gw
                }
            }
        } catch (_: Throwable) {
        }
        val self = Net.ipv4ToLong(lan.ip) ?: return null
        val base = self and 0xFFFFFF00L
        return Net.longToIpv4(base or 1L)
    }

    // 端口扫描

    /** 返回 ip -> 开放端口列表 */
    private suspend fun scanPorts(lan: Net.LocalNet, hosts: List<String>, ports: List<Int>): Map<String, List<Int>> =
        coroutineScope {
            // 使用全局共享信号量，与首页快扫统一并发上限，防止叠加发包
            val sem = LanProbeEngine.probeSemaphore
            val results = hosts.map { ip ->
                async {
                    val opened = ArrayList<Int>(2)
                    for (p in ports) {
                        val lat = sem.withPermit { Net.tcpOpen(lan, ip, p, if (aggressive) 500 else 300) }
                        if (lat != null && Net.tcpVerifyOpen(lan, ip, p, 600)) opened.add(p)
                    }
                    if (opened.isEmpty()) null else ip to opened.toList()
                }
            }.awaitAll()
            results.filterNotNull().toMap()
        }

    // 指纹抓取

    private suspend fun enrich(
        ip: String,
        openPorts: List<Int>,
        gateway: String?,
        lan: Net.LocalNet,
        multicast: Multicast,
        mdns: Map<String, List<String>>,
        rules: List<CustomRule>,
    ): Host? {
        val hits = ArrayList<Hit>(3)
        val evidence = ArrayList<String>(4)

        var server: String? = null
        var title: String? = null
        var realm: String? = null
        var rtspServer: String? = null

        // RTSP：摄像头最直接的特征（记录已计分端口，避免下方通用端口循环二次加分）
        val rtspScoredPorts = HashSet<Int>(2)
        if (openPorts.any { it == 554 || it == 8554 }) {
            val port = if (openPorts.contains(554)) 554 else 8554
            val r = Net.rtspProbe(lan, ip, port, 1200)
            rtspServer = r.serverHeader
            if (r.hasRtspResponse) {
                rtspScoredPorts.add(port)
                hits.add(
                    Hit(
                        msg(R.string.lan_rtsp_service_open_port, port),
                        Severity.HIGH,
                        62,
                        msg(R.string.quick_tcp_returned_an_rtsp_response, ip, port) + (r.serverHeader?.let { msg(R.string.lan_server, it) } ?: ""),
                    )
                )
            }
            r.serverHeader?.let { hits.addAll(Fingerprint.classifyBanner(it)) }
            val auth = r.authRealm ?: r.rawHead?.let { h ->
                Regex("(?i)realm=\"?([^\"\\r\\n]+)").find(h)?.groupValues?.get(1)
            }
            if (!auth.isNullOrBlank()) {
                realm = auth
                hits.addAll(Fingerprint.classifyBanner(auth))
            }
        }

        // 只将成功的 RTSP DESCRIBE 响应计为路径命中。
        if (openPorts.any { it == 554 || it == 8554 }) {
            val rport = if (openPorts.contains(554)) 554 else 8554
            for ((path, label) in RTSP_PATHS) {
                val d = Net.rtspDescribe(lan, ip, rport, path, 900)
                if (d.open && d.firstLine?.contains("200") == true) {
                    hits.add(
                        Hit(
                            msg(R.string.lan_rtsp_path_match, label),
                            Severity.HIGH,
                            74,
                            msg(R.string.lan_describe_rtsp_returned_for_a_vendor, ip, rport, path),
                        )
                    )
                    break
                }
            }
        }

        // Web 界面：标题 / Server / 认证域 / TLS 自签名证书是最常见的指纹
        val webPorts = openPorts.filter { it in WEB_PORTS }
        for (p in webPorts.take(2)) {
            val r = if (p in TLS_PORTS) Net.httpsProbe(lan, ip, p, 1200) else Net.httpProbe(lan, ip, p, "/", 1200)
            if (!r.open) continue
            if (r.serverHeader != null && server == null) server = r.serverHeader
            if (r.title != null && title == null) title = r.title
            if (r.authRealm != null && realm == null) realm = r.authRealm
            val text = listOfNotNull(r.serverHeader, r.title, r.authRealm, r.certSubject, r.rawHead).joinToString(" ")
            val h = Fingerprint.classifyBanner(text)
            for (x in h) if (hits.none { it.label == x.label }) hits.add(x)
            if (h.isNotEmpty()) {
                val scheme = if (p in TLS_PORTS) "HTTPS" else "HTTP"
                evidence.add(msg(R.string.lan_response_contains_a_camera_signature, scheme, ip, p) + (r.certSubject?.let { msg(R.string.lan_certificate, it.take(60)) } ?: ""))
            }
        }
        // AirPlay 接收器也使用 5000/7000 端口，避免将其重复计为摄像头线索。
        val airPlay = listOfNotNull(server, multicast.servers[ip]).any { AIRPLAY.containsMatchIn(it) }
        if (airPlay) {
            hits.add(Hit(msg(R.string.lan_apple_airplay_receiver_mac_apple_tv), Severity.INFO, 0, "Server: $server"))
        }
        // 非 Web 端口如果开着，也顺手给个指纹提示（已在 RTSP 探针计分的端口不重复叠加）
        for (p in openPorts) {
            if (p in rtspScoredPorts) continue
            if (airPlay && p in AIRPLAY_PORTS) continue
            val fp = Fingerprint.portFingerprint(p) ?: continue
            if (fp.severity == Severity.INFO) continue
            hits.add(Hit(fp.label, fp.severity, fp.confidence, msg(R.string.quick_tcp_open, ip, p, fp.note)))
        }

        // SSDP
        val ssdpServer = multicast.servers[ip]
        if (ssdpServer != null) {
            hits.addAll(Fingerprint.classifyBanner(ssdpServer))
        }
        // ONVIF WS-Discovery
        val onvif = multicast.onvif[ip]
        if (onvif != null) {
            hits.addAll(Fingerprint.classifyOnvif(onvif))
        }
        // mDNS
        val myMdns = ArrayList<String>()
        for ((_, entries) in mdns) {
            for (e in entries) {
                if (e.startsWith("$ip|")) myMdns.add(e.substringAfter('|'))
            }
        }
        for (svc in myMdns) {
            val typ = svc.substringBefore('|')
            val flag = svc.substringAfter('|', "")
            val hit = mdnsHit(typ, flag)
            if (hit != null) {
                hits.add(hit.copy(evidence = msg(R.string.lan_announced_via_mdns, ip, typ) + if (flag == "ci17") msg(R.string.lan_homekit_camera_category_ci) else ""))
            } else {
                hits.add(Hit(msg(R.string.lan_mdns_service, typ), Severity.INFO, 15, msg(R.string.lan_announced, ip, typ)))
            }
        }

        // 合并厂商协议返回的证据及其各自的置信度。
        multicast.vendor[ip]?.forEach { vh ->
            hits.add(Hit(vh.vendor, vh.severity, vh.confidence, vh.detail))
            evidence.addAll(vh.evidence)
        }

        // 厂商出厂默认地址：只是旁证，单独不足以定性
        Fingerprint.defaultIpNote(ip)?.let { note ->
            hits.add(Hit(note, Severity.MEDIUM, 38, msg(R.string.lan_matches_the_vendor_default_ip, note)))
        }

        val mac = multicast.mac[ip] ?: Net.readArpTable().firstOrNull { it.first == ip }?.second
        mac?.let {
            val oui = Fingerprint.lookupOui(it)
            if (oui != null && oui.kind.risk != Severity.INFO) {
                hits.add(
                    Hit(
                        oui.vendor,
                        oui.kind.risk,
                        oui.confidence,
                        msg(R.string.lan_mac_prefix_belongs_to, it, oui.vendor, oui.kind.label),
                    )
                )
            }
        }

        val isGateway = gateway != null && ip == gateway
        val isSelf = ip == lan.ip

        val verdict = CustomRulesEngine.evaluate(
            rules,
            MatchSubject(
                ip = ip,
                ports = openPorts,
                mac = mac,
                texts = listOfNotNull(server, title, realm, rtspServer, ssdpServer),
            ),
        )
        var score = 0.0
        for (h in hits) {
            if (h.severity == Severity.INFO) continue
            score += h.confidence * when (h.severity) {
                Severity.CRITICAL -> 1.0
                Severity.HIGH -> 0.95
                Severity.MEDIUM -> 0.7
                else -> 0.4
            }
        }
        // 组合加成：同时命中 RTSP 与 ONVIF 时提高设备线索置信度
        if (openPorts.any { it == 554 || it == 8554 } && onvif != null) score += 18
        if (isGateway) score *= 0.45 // 路由器本身常开放 80/443/5000，降低误报

        return Host(
            ip = ip,
            mac = mac,
            openPorts = openPorts,
            server = server,
            title = title,
            realm = realm,
            rtspServer = rtspServer,
            ssdpServer = ssdpServer,
            onvif = onvif != null,
            mdns = myMdns,
            hits = hits,
            fingerprintScore = score.coerceAtMost(100.0).toInt(),
            isGateway = isGateway,
            isSelf = isSelf,
            verdict = verdict,
        )
    }

    // 组播发现

    private class Multicast {
        val servers = HashMap<String, String>()
        val onvif = HashMap<String, String>()
        val mac = HashMap<String, String>()

        /** 厂商私有发现协议（SADP / DHIP / …）的命中，按 IP 索引 */
        val vendor = HashMap<String, MutableList<com.glintwatch.core.VendorProbe.Hit>>()
    }

    private suspend fun sniffMulticast(lan: Net.LocalNet): Multicast = coroutineScope {
        val m = Multicast()
        val ssdp = async(Dispatchers.IO) {
            Net.ssdpSearch(lan, SSDP_TIMEOUT_MS)
        }
        val ws = async(Dispatchers.IO) {
            LanProbeEngine.wsDiscovery(lan, WS_TIMEOUT_MS)
        }
        // 厂商私有发现协议：限定当前选定局域网网卡，防止跨网卡泛洪
        val vendor = async(Dispatchers.IO) {
            com.glintwatch.core.VendorProbe.all(VENDOR_TIMEOUT_MS, lan)
        }
        for (d in ssdp.await()) {
            d.server?.let { m.servers[d.address] = it }
        }
        for ((addr, text) in ws.await()) {
            m.onvif[addr] = text
        }
        for ((ip, mac) in Net.readArpTable()) m.mac[ip] = mac
        for (h in vendor.await()) {
            m.vendor.getOrPut(h.ip) { ArrayList() }.add(h)
        }
        m
    }

    // mDNS

    private val nsd: NsdManager?
        get() = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager

    private suspend fun mdnsScan(lan: Net.LocalNet, timeoutMs: Long): Map<String, List<String>> =
        withContext(Dispatchers.Main) {
            // Android 13 起可限定 mDNS 的网络；旧接口会在其他网络同时发现服务。
            if (Build.VERSION.SDK_INT < 33) return@withContext emptyMap()
            val network = lan.currentTransport() ?: return@withContext emptyMap()
            val mgr = nsd ?: return@withContext emptyMap()
            var accepting = true
            // serviceType -> 出现的服务名列表
            // NSD 回调在系统线程，扫描函数在协程里，这里用并发容器避免竞争
            val found = java.util.concurrent.ConcurrentHashMap<String, MutableList<String>>()
            val resolved = java.util.concurrent.ConcurrentLinkedQueue<String>()
            val listeners = ArrayList<NsdManager.DiscoveryListener>()
            val infoCallbacks = java.util.concurrent.ConcurrentLinkedQueue<NsdManager.ServiceInfoCallback>()

            for (type in MDNS_TYPES) {
                val listener = object : NsdManager.DiscoveryListener {
                    override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                        runCatching { mgr.stopServiceDiscovery(this) }
                    }

                    override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
                    override fun onDiscoveryStarted(serviceType: String?) = Unit
                    override fun onDiscoveryStopped(serviceType: String?) = Unit
                    override fun onServiceLost(serviceInfo: NsdServiceInfo?) = Unit

                    override fun onServiceFound(info: NsdServiceInfo?) {
                        if (!accepting) return
                        val i = info ?: return
                        if (i.network != network) return
                        found.computeIfAbsent(i.serviceType ?: type) {
                            java.util.Collections.synchronizedList(ArrayList())
                        }.add(i.serviceName ?: "?")
                        // 只对真正能定位摄像机的服务做解析，避免解析风暴
                        if (CAMERA_MDNS.any { (i.serviceType ?: type).contains(it) }) {
                            try {
                                if (Build.VERSION.SDK_INT >= 34) {
                                    val cb = object : NsdManager.ServiceInfoCallback {
                                        override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = Unit
                                        override fun onServiceLost() = Unit
                                        override fun onServiceInfoCallbackUnregistered() = Unit
                                        override fun onServiceUpdated(si: NsdServiceInfo) {
                                            val host = si.hostAddresses
                                                .firstOrNull { it is java.net.Inet4Address }?.hostAddress
                                                ?: si.hostAddresses.firstOrNull()?.hostAddress
                                                ?: return
                                            val ci = try {
                                                si.attributes["ci"]?.toString(Charsets.UTF_8)
                                            } catch (_: Throwable) {
                                                null
                                            }
                                            val flag = if (ci == "17") "ci17" else ""
                                            resolved.add("$host|${si.serviceType}|$flag")
                                        }
                                    }
                                    infoCallbacks.add(cb)
                                    mgr.registerServiceInfoCallback(i, ctx.mainExecutor, cb)
                                } else {
                                    @Suppress("DEPRECATION")
                                    mgr.resolveService(i, ctx.mainExecutor, object : NsdManager.ResolveListener {
                                        override fun onResolveFailed(si: NsdServiceInfo?, e: Int) = Unit
                                        override fun onServiceResolved(si: NsdServiceInfo?) {
                                            @Suppress("DEPRECATION")
                                            val host = si?.host?.hostAddress ?: return
                                            resolved.add("$host|${si.serviceType}|")
                                        }
                                    })
                                }
                            } catch (_: Throwable) {
                            }
                        }
                    }
                }
                listeners.add(listener)
                try {
                    mgr.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, network, ctx.mainExecutor, listener)
                } catch (_: Throwable) {
                }
            }
            try {
                delay(timeoutMs)
            } finally {
                accepting = false
                if (Build.VERSION.SDK_INT >= 34) {
                    for (cb in infoCallbacks) {
                        try {
                            mgr.unregisterServiceInfoCallback(cb)
                        } catch (_: Throwable) {
                        }
                    }
                }
                for (l in listeners) {
                    try {
                        mgr.stopServiceDiscovery(l)
                    } catch (_: Throwable) {
                    }
                }
            }
            val out = LinkedHashMap<String, List<String>>()
            for ((k, v) in found) out[k] = synchronized(v) { v.toList() }
            out["__resolved__"] = resolved.distinct()
            out
        }

    // 汇总发布

    private fun publish(
        lan: Net.LocalNet,
        scanned: Int,
        hosts: List<Host>,
        multicast: Multicast,
        mdns: Map<String, List<String>>,
        preserveRunning: Boolean = true,
    ) {
        val findings = ArrayList<Finding>()
        val rows = ArrayList<RowItem>()
        val bars = ArrayList<Bar>()

        val sorted = hosts.sortedWith(compareByDescending<Host> { it.verdict.isBlacklisted }.thenByDescending { it.score })
        for (h in sorted) {
            val label = when {
                h.isSelf -> msg(R.string.lan_this_phone)
                h.whitelistedName != null -> msg(R.string.lan_mine, h.whitelistedName)
                h.blacklistedName != null -> msg(R.string.lan_watchlist, h.blacklistedName)
                h.isGateway -> msg(R.string.lan_local_gateway_or_router)
                else -> msg(R.string.lan_unknown_host)
            }
            rows.add(
                RowItem(
                    id = h.ip,
                    title = "$label  ·  ${h.ip}",
                    subtitle = buildString {
                        append(msg(R.string.lan_open_ports)).append(h.openPorts.joinToString(", "))
                        h.server?.let { append("  ·  Server: ").append(it) }
                        h.rtspServer?.let { append("  ·  RTSP: ").append(it) }
                        h.realm?.let { append(msg(R.string.lan_realm)).append(it) }
                        h.title?.let { append(msg(R.string.lan_title)).append(it.take(30)) }
                        h.mac?.let { append("  ·  MAC ").append(it) }
                        if (h.onvif) append("  ·  ONVIF")
                        if (h.mdns.isNotEmpty()) append("  ·  mDNS ").append(h.mdns.joinToString(","))
                    },
                    badge = when {
                        h.isSelf -> null
                        h.whitelistedName != null -> msg(R.string.records_my_devices)
                        h.blacklistedName != null -> msg(R.string.common_watch)
                        h.score >= 70 -> msg(R.string.wifi_possible_camera)
                        h.score >= 40 -> msg(R.string.wifi_review)
                        h.score >= 20 -> msg(R.string.lan_minor)
                        else -> null
                    },
                    severity = when {
                        h.isSelf || h.whitelistedName != null -> Severity.INFO
                        h.blacklistedName != null -> Severity.CRITICAL
                        h.score >= 70 -> Severity.HIGH
                        h.score >= 40 -> Severity.MEDIUM
                        h.score >= 20 -> Severity.LOW
                        else -> Severity.INFO
                    },
                    trailing = msg(R.string.lan_score, h.score),
                    fraction = h.score / 100f,
                    evidence = buildList {
                        h.verdict.whitelistedBy?.let { add(msg(R.string.quick_matched_my_devices, it.name, it.summaryFields())) }
                        h.verdict.blacklistedBy.forEach { add(msg(R.string.quick_matched_watchlist, it.name, it.summaryFields())) }
                        addAll(h.hits.map { it.evidence })
                    },
                    quickIp = if (h.isSelf) null else h.ip,
                    quickPort = h.openPorts.firstOrNull(),
                    quickMac = h.mac,
                    isWhitelisted = h.whitelistedName != null,
                    isBlacklisted = h.blacklistedName != null,
                )
            )
            if (!h.isSelf && !h.verdict.isWhitelisted && (h.score >= 20 || h.verdict.isBlacklisted)) {
                val detail = buildString {
                    append(msg(R.string.lan_open_ports_detail)).append(h.openPorts.joinToString("/"))
                    if (h.onvif) append(msg(R.string.lan_onvif_response))
                    if (h.rtspServer != null) append(msg(R.string.lan_rtsp_server, h.rtspServer))
                    append(msg(R.string.sentence_end))
                    if (h.isGateway) append(msg(R.string.lan_score_reduced_for_the_local_gateway))
                }
                val fingerprint = if (h.score < 20) null else Finding(
                    key = "lan:${h.ip}",
                    severity = when {
                        h.score >= 70 -> Severity.HIGH
                        h.score >= 40 -> Severity.MEDIUM
                        else -> Severity.LOW
                    },
                    confidence = h.score.coerceAtMost(95),
                    title = (if (h.score >= 70) msg(R.string.lan_possible_ip_camera) else msg(R.string.lan_device_to_review)) +
                        h.ip + (h.title?.let { msg(R.string.parenthetical, it) } ?: ""),
                    detail = detail,
                    module = id,
                    evidence = h.hits.map { it.evidence } + h.hits.map { it.label }.distinct(),
                )
                findings += h.verdict.deviceFindings(
                    fingerprint, "lan:rule:${h.ip}", msg(R.string.lan_watchlist_match, h.ip), id, detail,
                )
            }
            bars.add(
                Bar(
                    label = h.ip.substringAfterLast('.'),
                    fraction = h.score / 100f,
                    text = "${h.score}",
                    severity = when {
                        h.score >= 70 -> Severity.HIGH
                        h.score >= 40 -> Severity.MEDIUM
                        h.score >= 20 -> Severity.LOW
                        else -> Severity.INFO
                    },
                    key = h.ip,
                )
            )
        }

        val onvifCount = multicast.onvif.size
        val ssdpCount = multicast.servers.size
        val resolvedMdns = mdns["__resolved__"]?.size ?: 0
        val mdnsTypes = mdns.filterKeys { it != "__resolved__" }.keys.toList()

        if (sorted.none { it.score >= 20 } && sorted.isNotEmpty()) {
            note(msg(R.string.lan_round_complete_hosts_with_open_ports, round, total, sorted.size))
        }

        val metrics = listOf(
            Metric(msg(R.string.home_local_ip), "${lan.ip}/${lan.prefixLen}", msg(R.string.lan_interface, lan.iface)),
            Metric(msg(R.string.lan_addresses_checked), "$scanned", if (aggressive) msg(R.string.lan_extended) else msg(R.string.lan_quick)),
            Metric(msg(R.string.lan_responses), "${sorted.size}", msg(R.string.lan_at_least_one_open_port)),
            Metric("SSDP/UPnP", "$ssdpCount", msg(R.string.lan_upnp_responses)),
            Metric(msg(R.string.lan_onvif_cameras), "$onvifCount", msg(R.string.lan_camera_responses_to_ws_discovery)),
            Metric(
                msg(R.string.lan_protocol_matches),
                "${multicast.vendor.values.sumOf { it.size }}",
                msg(R.string.lan_sadp_hikvision_pppp_a9_dhip_dahua),
            ),
            Metric(msg(R.string.lan_mdns_services), msg(R.string.lan_types_resolved, mdnsTypes.size, resolvedMdns), mdnsTypes.joinToString(" ") { it.substringAfter("_").substringBefore(".") }),
        )

        val note = buildString {
            append(msg(R.string.lan_round, round, total))
            append(if (aggressive) msg(R.string.lan_extended_ports) else msg(R.string.lan_quick_ports))
            append(QUICK_PORTS.size).append("/").append(DEEP_PORTS.size).append(" · ")
            append(msg(R.string.lan_checks_are_limited_to_the_local))
            append(msg(R.string.lan_since_android_ordinary_apps_cannot_read))
        }

        _state.update {
            it.copy(
                running = preserveRunning,
                available = true,
                unavailableReason = null,
                statusMessage = if (preserveRunning) UiMessage(R.string.lan_round_complete_responses, round, total, sorted.size, stamp()) else it.statusMessage,
                metrics = metrics,
                barsTitle = msg(R.string.lan_device_score),
                bars = bars,
                rowsTitle = msg(R.string.lan_local_devices),
                rows = rows,
                findings = findings,
                note = note,
                tick = it.tick + 1,
                log = logSnapshot(),
            )
        }
    }

    private fun stamp(): String =
        java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())

    private fun note(s: String) {
        AppLog.i(id, s)
        synchronized(log) {
            log.addFirst("[${stamp()}] $s")
            while (log.size > 80) log.removeLast()
        }
    }

    private fun logSnapshot(): List<String> = synchronized(log) { log.toList() }

    // 组播锁

    private fun acquireMulticastLock(): WifiManager.MulticastLock? = try {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        wm?.createMulticastLock("glintwatch")?.apply {
            setReferenceCounted(false)
            acquire()
        }
    } catch (_: Throwable) {
        null
    }

    private fun releaseMulticastLock(lock: WifiManager.MulticastLock?) {
        try {
            if (lock?.isHeld == true) lock.release()
        } catch (_: Throwable) {
        }
    }

    companion object {
        /** 界面可选的轮数 */
        val ROUND_CHOICES = listOf(1, 2, 3, 5, 10)
        const val MAX_ROUNDS = 10

        private val AIRPLAY = Regex("""airtunes|airplay""", RegexOption.IGNORE_CASE)
        private val AIRPLAY_PORTS = setOf(5000, 7000)

        /** 第一轮必扫：覆盖 RTSP / 通用 Web / 海康 / 大华 / 雄迈 的默认端口 */
        val QUICK_PORTS = listOf(80, 554, 8000, 8080, 37777, 34567, 8554, 8899)

        /** 深度模式：额外覆盖常见备选 Web 端口、V380(8800)、telnet/ftp、备用 RTSP */
        val DEEP_PORTS = QUICK_PORTS + listOf(
            81, 82, 88, 443, 5000, 8001, 8081, 8443, 8800, 9000, 2020, 10554, 1935, 23, 21, 9527,
        )

        private val WEB_PORTS = setOf(80, 81, 82, 88, 443, 8000, 8001, 8080, 8081, 8443, 8899, 5000, 9000, 2020)
        private val TLS_PORTS = setOf(443, 8443)

        private const val SSDP_TIMEOUT_MS = 2600
        private const val WS_TIMEOUT_MS = 2200
        private const val MDNS_TIMEOUT_MS = 5200L
        private const val VENDOR_TIMEOUT_MS = 1500

        /** 覆盖 MDNS_TYPES 中所有摄像头/HomeKit 专用服务（确保 ci=17 等规则真正触发） */
        private val CAMERA_MDNS = listOf(
            "_rtsp", "_axis-video", "_axis-nvr", "_vapix-http", "_vapix-https", "_amba-cam", "_arec", "_hap",
        )

        /** 厂商专有 RTSP 路径；来自各厂商官方文档/FAQ */
        private val RTSP_PATHS = com.glintwatch.core.OuiData.RTSP_PATHS

        /** 向系统请求发现的 mDNS 服务类型。ONVIF 单独使用 WS-Discovery。 */
        private val MDNS_TYPES = listOf(
            "_axis-video._tcp",
            "_axis-nvr._tcp",
            "_vapix-http._tcp",
            "_vapix-https._tcp",
            "_amba-cam._udp",
            "_arec._tcp",
            "_rtsp._tcp",
            "_hap._tcp",
            "_http._tcp",
        )

        /** 根据服务类型和 HomeKit 类别生成线索。通用 HTTP 服务本身不参与评分。 */
        private fun mdnsHit(type: String, flag: String): Hit? = when {
            type.contains("_axis-video") -> Hit(msg(R.string.lan_axis_camera_mdns_service), Severity.HIGH, 78, "")
            type.contains("_axis-nvr") -> Hit(msg(R.string.lan_axis_recorder_mdns_service), Severity.HIGH, 74, "")
            type.contains("_vapix-http") || type.contains("_vapix-https") ->
                Hit(msg(R.string.lan_axis_vapix_service_camera_or_recorder), Severity.HIGH, 74, "")
            type.contains("_amba-cam") -> Hit(msg(R.string.lan_ambarella_camera_mdns_service), Severity.HIGH, 76, "")
            type.contains("_arec") -> Hit(msg(R.string.lan_arecont_vision_camera_mdns_service), Severity.HIGH, 70, "")
            type.contains("_rtsp") -> Hit(msg(R.string.lan_mdns_advertises_an_rtsp_streaming_service), Severity.HIGH, 70, "")
            type.contains("_hap") && flag == "ci17" ->
                Hit(msg(R.string.lan_homekit_camera), Severity.HIGH, 80, "")
            type.contains("_hap") -> Hit(msg(R.string.lan_homekit_device_ci_camera_unconfirmed), Severity.LOW, 26, "")
            else -> null
        }
    }
}
