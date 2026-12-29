package com.glintwatch.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.glintwatch.R
import com.glintwatch.i18n.msg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.InterfaceAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Collections
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** 子网范围校验与当前物理网络上的设备发现。 */
object Net {

    /** 承载局域网的接口名前缀：Wi-Fi / 本机热点 / 有线 / USB·蓝牙共享 */
    private val LAN_IFACE_PREFIXES = listOf("wlan", "swlan", "ap", "eth", "rndis", "usb", "bt-pan", "bnep")

    data class LocalNet(
        val iface: String,
        val ip: String,
        val prefixLen: Int,
        val network: String,
        val hostCount: Int,
        private val transport: Network? = null,
        private val manager: ConnectivityManager? = null,
    ) {
        // 网络切换或重新分配地址后，后续探测必须由用户重新启动。
        fun currentTransport(): Network? {
            val network = transport ?: return null
            val cm = manager ?: return null
            if (cm.activeNetwork != network) return null
            val link = cm.getLinkProperties(network) ?: return null
            return network.takeIf {
                link.interfaceName == iface && link.linkAddresses.any { addr ->
                    addr.address.hostAddress == ip && addr.prefixLength == prefixLen
                }
            }
        }
    }

    data class Probe(
        val host: String,
        val port: Int,
        val open: Boolean,
        val latencyMs: Long = -1,
        val serverHeader: String? = null,
        val title: String? = null,
        val authRealm: String? = null,
        val firstLine: String? = null,
        val rawHead: String? = null,
        val certSubject: String? = null,
    ) {
        /** 确认收到了合法的 RTSP 协议响应行，避免空响应 TCP 端口被误报为 RTSP 流媒体 */
        val hasRtspResponse: Boolean
            get() = open && firstLine?.startsWith("RTSP/", ignoreCase = true) == true
    }

    data class SsdpDevice(
        val address: String,
        val server: String?,
        val location: String?,
        val st: String?,
        val usn: String?,
    )

    // 本机网络

    fun localNetworks(): List<LocalNet> {
        val out = ArrayList<LocalNet>()
        try {
            for (nif in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp || nif.isLoopback) continue
                val name = nif.name ?: ""
                // 只接受物理局域网接口，跳过 VPN 和蜂窝转接接口。
                if (LAN_IFACE_PREFIXES.none { name.startsWith(it) }) continue
                for (ia: InterfaceAddress in nif.interfaceAddresses) {
                    val addr = ia.address
                    if (addr !is Inet4Address) continue
                    if (addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress) continue
                    val prefix = ia.networkPrefixLength.toInt().coerceIn(8, 32)
                    out.add(
                        LocalNet(
                            iface = name,
                            ip = addr.hostAddress ?: continue,
                            prefixLen = prefix,
                            network = networkOf(addr.hostAddress ?: "", prefix),
                            hostCount = 1 shl (32 - prefix),
                        )
                    )
                }
            }
        } catch (_: Throwable) {
        }
        // wlan 优先
        return out.sortedBy { if (it.iface.startsWith("wlan")) 0 else 1 }
    }

    fun preferredLan(): LocalNet? =
        localNetworks().firstOrNull()

    /** 主动扫描固定到启动时的物理默认网络。VPN、蜂窝及公网地址均不进入发现流程。 */
    fun scanNetwork(ctx: Context): LocalNet? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(network) ?: return null
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return null
        val link = cm.getLinkProperties(network) ?: return null
        val net = localNetworks().firstOrNull { candidate ->
            candidate.iface == link.interfaceName && isInSubnet(candidate.ip, candidate) &&
                link.linkAddresses.any { it.address.hostAddress == candidate.ip && it.prefixLength == candidate.prefixLen }
        } ?: return null
        return net.copy(transport = network, manager = cm)
    }

    private fun socketFor(lan: LocalNet, host: String): Socket {
        require(isValidLanProbeTarget(host, lan))
        return requireNotNull(lan.currentTransport()).socketFactory.createSocket()
    }

    private fun networkOf(ip: String, prefix: Int): String {
        val v = ipv4ToLong(ip) ?: return ip
        val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        return longToIpv4(v and mask)
    }

    /** 生成当前子网的候选主机地址，较大的子网只展开本机所在的 /24。 */
    fun hostsIn(net: LocalNet): List<String> {
        val self = ipv4ToLong(net.ip) ?: return emptyList()
        val prefix = net.prefixLen.coerceIn(24, 32)
        if (!isInSubnet(net.ip, net)) return emptyList()
        val size = 1L shl (32 - prefix)
        val base = self and (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        val list = ArrayList<String>(size.toInt())
        for (i in 1 until size - 1) {
            val h = base or i
            val ip = longToIpv4(h)
            if (ip != net.ip) list.add(ip)
        }
        return list
    }

    /** 检查目标是否为本轮允许的私网单播主机，同时排除本机、网络和广播地址。 */
    fun isInSubnet(ip: String, net: LocalNet): Boolean {
        val target = ipv4ToLong(ip) ?: return false
        val self = ipv4ToLong(net.ip) ?: return false
        val prefix = net.prefixLen.coerceIn(24, 32)
        if (prefix >= 31) return false
        val mask = (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        val base = self and mask
        val broadcast = base or (mask.inv() and 0xFFFFFFFFL)
        if ((target and mask) != base) return false
        if (target == base || target == broadcast) return false
        // 仅允许 RFC1918 私网，排除 127/224+ 等特殊地址
        val firstOctet = (target shr 24) and 0xFF
        val secondOctet = (target shr 16) and 0xFF
        val isPrivate = firstOctet == 10L ||
            (firstOctet == 172L && secondOctet in 16L..31L) ||
            (firstOctet == 192L && secondOctet == 168L)
        return isPrivate
    }

    fun isValidLanProbeTarget(ip: String, net: LocalNet): Boolean =
        ip != net.ip && isInSubnet(ip, net)

    fun ipv4ToLong(ip: String): Long? {
        val parts = ip.split('.')
        if (parts.size != 4) return null
        var v = 0L
        for (p in parts) {
            if (p.isEmpty() || p.length > 3 || p.any { it !in '0'..'9' } || (p.length > 1 && p[0] == '0')) return null
            val n = p.toInt()
            if (n !in 0..255) return null
            v = (v shl 8) or n.toLong()
        }
        return v
    }

    fun longToIpv4(v: Long): String =
        "${(v shr 24) and 0xFF}.${(v shr 16) and 0xFF}.${(v shr 8) and 0xFF}.${v and 0xFF}"

    // 端口 / 指纹

    /** 只看端口是否开着，返回耗时(ms)，null 表示不通 */
    suspend fun tcpOpen(lan: LocalNet, host: String, port: Int, timeoutMs: Int = 400): Long? = withContext(Dispatchers.IO) {
        LanProbeEngine.tagSocket()
        val t0 = System.nanoTime()
        try {
            socketFor(lan, host).use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
                if (!s.isConnected || s.isClosed || s.remoteSocketAddress == null) return@withContext null
                (System.nanoTime() - t0) / 1_000_000
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** 对初筛命中的端口串行复连，减少瞬时响应造成的误报。 */
    suspend fun tcpVerifyOpen(lan: LocalNet, host: String, port: Int, timeoutMs: Int = 600): Boolean = withContext(Dispatchers.IO) {
        val ok = tcpOpen(lan, host, port, timeoutMs) != null
        if (!ok) {
            AppLog.w("net", msg(R.string.net_discarded_unconfirmed_port_after_recheck, host, port))
        }
        ok
    }

    /** 使用 HTTP/1.0 和短连接读取设备响应头及页面标题。 */
    suspend fun httpProbe(
        lan: LocalNet,
        host: String,
        port: Int,
        path: String = "/",
        timeoutMs: Int = 900,
    ): Probe = withContext(Dispatchers.IO) {
        probeRaw(
            lan = lan,
            host = host,
            port = port,
            request = "GET $path HTTP/1.0\r\nHost: $host\r\nUser-Agent: Mozilla/5.0\r\nAccept: */*\r\nConnection: close\r\n\r\n",
            timeoutMs = timeoutMs,
        )
    }

    /**
     * 局域网 HTTPS 探针（443 / 8443）：
     * 仅对本次短连接使用独立 SSLContext（不修改进程全局默认 TrustManager），
     * 以便读取内网自签名摄像头的证书 Subject/Issuer 与 HTTP 响应头。
     */
    suspend fun httpsProbe(
        lan: LocalNet,
        host: String,
        port: Int,
        timeoutMs: Int = 1200,
    ): Probe = withContext(Dispatchers.IO) {
        LanProbeEngine.tagSocket()
        val t0 = System.nanoTime()
        val request = "GET / HTTP/1.0\r\nHost: $host\r\nUser-Agent: Mozilla/5.0\r\nAccept: */*\r\nConnection: close\r\n\r\n"
        try {
            socketFor(lan, host).use { raw ->
                raw.connect(InetSocketAddress(host, port), timeoutMs)
                raw.soTimeout = timeoutMs
                val ssl = LAN_SSL_FACTORY.createSocket(raw, host, port, true) as SSLSocket
                ssl.use { s ->
                    s.soTimeout = timeoutMs
                    s.startHandshake()
                    val certInfo = try {
                        val certs = s.session.peerCertificates
                        val x = certs.firstOrNull() as? X509Certificate
                        listOfNotNull(x?.subjectX500Principal?.name, x?.issuerX500Principal?.name)
                            .distinct()
                            .joinToString(" | ")
                            .ifBlank { null }
                    } catch (_: Throwable) {
                        null
                    }
                    s.outputStream.write(request.toByteArray(Charsets.ISO_8859_1))
                    s.outputStream.flush()
                    val text = readResponseHead(s)
                    val latency = (System.nanoTime() - t0) / 1_000_000
                    parseProbeResponse(host, port, latency, text, certInfo)
                }
            }
        } catch (_: Throwable) {
            Probe(host, port, false)
        }
    }

    /** 发送 RTSP OPTIONS，读取状态行和服务端标识。 */
    suspend fun rtspProbe(lan: LocalNet, host: String, port: Int = 554, timeoutMs: Int = 900): Probe = withContext(Dispatchers.IO) {
        probeRaw(
            lan = lan,
            host = host,
            port = port,
            request = "OPTIONS rtsp://$host:$port/ RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: GlintWatch\r\n\r\n",
            timeoutMs = timeoutMs,
        )
    }

    /**
     * RTSP DESCRIBE：用来确认某条厂商专有路径是否存在（例如海康的 /Streaming/Channels/101）。
     * 只有返回 200/OK 才算命中，401/404 一律不算 —— 很多摄像头对任何路径都回 401，
     * 拿 401 当证据会造成假阳性。
     */
    suspend fun rtspDescribe(lan: LocalNet, host: String, port: Int, path: String, timeoutMs: Int = 900): Probe =
        withContext(Dispatchers.IO) {
            probeRaw(
                lan = lan,
                host = host,
                port = port,
                request = "DESCRIBE rtsp://$host:$port$path RTSP/1.0\r\nCSeq: 2\r\nAccept: application/sdp\r\nUser-Agent: GlintWatch\r\n\r\n",
                timeoutMs = timeoutMs,
            )
        }

    private fun probeRaw(lan: LocalNet, host: String, port: Int, request: String, timeoutMs: Int): Probe {
        LanProbeEngine.tagSocket()
        val t0 = System.nanoTime()
        try {
            socketFor(lan, host).use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
                s.soTimeout = timeoutMs
                s.getOutputStream().write(request.toByteArray(Charsets.ISO_8859_1))
                s.getOutputStream().flush()
                val text = readResponseHead(s)
                val latency = (System.nanoTime() - t0) / 1_000_000
                return parseProbeResponse(host, port, latency, text, null)
            }
        } catch (_: Throwable) {
            return Probe(host, port, false)
        }
    }

    private fun readResponseHead(s: Socket): String {
        val buf = ByteArray(8192)
        val sb = StringBuilder()
        var total = 0
        while (total < 8192) {
            val n = try {
                s.getInputStream().read(buf, 0, buf.size - total)
            } catch (_: Throwable) {
                break
            }
            if (n <= 0) break
            sb.append(String(buf, 0, n, Charsets.ISO_8859_1))
            total += n
            // HTTP 头结束即可停止（额外多读少量正文以便拿到 <title>）
            if (sb.contains("</title>", ignoreCase = true) || (sb.contains("\r\n\r\n") && total >= 2048)) break
        }
        return sb.toString()
    }

    private fun parseProbeResponse(
        host: String,
        port: Int,
        latency: Long,
        text: String,
        certSubject: String?,
    ): Probe {
        if (text.isEmpty()) return Probe(host, port, true, latency, certSubject = certSubject)
        val lines = text.split("\r\n")
        val firstLine = lines.firstOrNull()
        var server: String? = null
        var realm: String? = null
        for (l in lines) {
            val lower = l.lowercase()
            if (lower.startsWith("server:")) server = l.substringAfter(':').trim()
            if (lower.startsWith("www-authenticate:") && l.contains("realm=", true)) {
                realm = l.substringAfter("realm=").trim().trim('"')
            }
        }
        val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(text)?.groupValues?.get(1)?.trim()
        return Probe(host, port, true, latency, server, title, realm, firstLine, text.take(1200), certSubject)
    }

    /** 仅用于局域网设备自签名证书读取，不修改全局默认 SSLContext */
    private val LAN_SSL_FACTORY by lazy {
        val tm = arrayOf<TrustManager>(
            object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            },
        )
        SSLContext.getInstance("TLS").apply { init(emptyArray<KeyManager>(), tm, SecureRandom()) }.socketFactory
    }

    // SSDP

    /**
     * SSDP M-SEARCH 组播发现。
     * 调用前必须持有 WifiManager.MulticastLock，否则在 Android 上收不到组播回包。
     * 返回去重后的设备列表。
     */
    fun ssdpSearch(lan: LocalNet, timeoutMs: Int = 2500): List<SsdpDevice> {
        LanProbeEngine.tagSocket()
        val found = LinkedHashMap<String, SsdpDevice>()
        var socket: MulticastSocket? = null
        try {
            val group = InetAddress.getByName("239.255.255.250")
            val network = lan.currentTransport() ?: return emptyList()
            socket = MulticastSocket(0)
            network.bindSocket(socket)
            socket.networkInterface = NetworkInterface.getByName(lan.iface) ?: return emptyList()
            socket.reuseAddress = true
            socket.soTimeout = 700
            socket.joinGroup(group)
            val msg = buildString {
                append("M-SEARCH * HTTP/1.1\r\n")
                append("HOST: 239.255.255.250:1900\r\n")
                append("MAN: \"ssdp:discover\"\r\n")
                append("MX: 2\r\n")
                append("ST: ssdp:all\r\n")
                append("USER-AGENT: GlintWatch/1.1 UPnP/1.1\r\n")
                append("\r\n")
            }.toByteArray(Charsets.ISO_8859_1)
            socket.send(DatagramPacket(msg, msg.size, group, 1900))

            val deadline = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(4096)
            while (System.currentTimeMillis() < deadline) {
                val pkt = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(pkt)
                } catch (_: Throwable) {
                    continue
                }
                val text = String(pkt.data, 0, pkt.length, Charsets.ISO_8859_1)
                val headers = HashMap<String, String>()
                for (line in text.split("\r\n", "\n")) {
                    val i = line.indexOf(':')
                    if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
                }
                val from = pkt.address?.hostAddress ?: continue
                if (!isValidLanProbeTarget(from, lan)) continue
                val server = headers["server"]
                val location = headers["location"]
                val dev = SsdpDevice(
                    address = from,
                    server = server,
                    location = location,
                    st = headers["st"],
                    usn = headers["usn"],
                )
                // 同一 IP 可能回多条（不同 ST），保留信息量最大的那条
                val key = "$from|${dev.usn ?: dev.st}"
                if (!found.containsKey(key)) found[key] = dev
            }
        } catch (_: Throwable) {
        } finally {
            try {
                socket?.close()
            } catch (_: Throwable) {
            }
        }
        return found.values.toList()
    }

    /**
     * Android 10 起 /proc/net/arp 对普通应用不可读（SELinux 拒绝），
     * 这里保留一次尝试以兼容旧系统；失败完全正常，靠主动扫描兜底。
     */
    fun readArpTable(): List<Pair<String, String>> {
        return try {
            val f = java.io.File("/proc/net/arp")
            if (!f.canRead()) return emptyList()
            f.readLines().drop(1).mapNotNull { line ->
                val c = line.split(Regex("\\s+"))
                if (c.size >= 4 && c[3] != "00:00:00:00:00:00" && c[0].contains('.')) c[0] to c[3] else null
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }
}
