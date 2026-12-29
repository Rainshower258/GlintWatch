package com.glintwatch.core

import com.glintwatch.R
import com.glintwatch.i18n.AppText
import com.glintwatch.i18n.msg
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.UUID

/** 收集厂商局域网发现协议的应答。各协议按响应结构提取设备信息，分别给出置信度。 */
object VendorProbe {

    data class Hit(
        val ip: String,
        private val vendorId: Int,
        val detail: String,
        val severity: Severity,
        val confidence: Int,
        val evidence: List<String>,
    ) {
        val vendor get() = msg(vendorId)
        val ruleVendor get() = AppText.chinese.msg(vendorId)
    }

    private const val MULTICAST_SSDP = "239.255.255.250"
    private const val DHCP_MULTICAST = "239.255.255.251"

    /** 全部私有探测，串行执行（限定在当前选定局域网网卡，每个都有独立超时） */
    fun all(timeoutMs: Int = 1200, lan: Net.LocalNet): List<Hit> {
        val out = ArrayList<Hit>(6)
        out += sadp(timeoutMs, lan)
        out += pppp(timeoutMs, lan)
        out += dahuaDhip(timeoutMs, lan)
        out += dahuaLegacy(timeoutMs, lan)
        out += vivotekAndFoscam(timeoutMs, lan)
        return out.distinctBy { "${it.ip}|${it.vendor}" }
    }

    // 通用收发

    /**
     * 发一个 UDP 探测包并收集指定时间内的应答。
     * 广播仅面向当前选定局域网接口的定向广播地址（不再跨网卡泛洪）。
     */
    private fun probe(
        target: InetAddress,
        port: Int,
        payload: ByteArray,
        timeoutMs: Int,
        lan: Net.LocalNet,
        bindPort: Int = 0,
        accept: (ByteArray, String) -> Hit?,
    ): List<Hit> {
        LanProbeEngine.tagSocket()
        val hits = ArrayList<Hit>()
        var socket: DatagramSocket? = null
        try {
            val network = lan.currentTransport() ?: return emptyList()
            socket = DatagramSocket(bindPort)
            network.bindSocket(socket)
            socket.broadcast = true
            socket.soTimeout = 250
            val targets = if (target.hostAddress == "255.255.255.255") {
                broadcastAddresses(lan)
            } else {
                listOf(target)
            }
            for (dst in targets) {
                try {
                    socket.send(DatagramPacket(payload, payload.size, dst, port))
                } catch (_: Throwable) {
                }
            }
            val deadline = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(8192)
            while (System.currentTimeMillis() < deadline && !Thread.currentThread().isInterrupted) {
                val r = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(r)
                } catch (_: Throwable) {
                    continue
                }
                val from = r.address?.hostAddress ?: continue
                if (!Net.isValidLanProbeTarget(from, lan)) continue
                val data = r.data.copyOfRange(0, r.length)
                accept(data, from)?.let { hits.add(it) }
            }
        } catch (_: Throwable) {
        } finally {
            try {
                socket?.close()
            } catch (_: Throwable) {
            }
        }
        return hits
    }

    private fun parseTags(text: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (m in Regex("<([A-Za-z0-9_:]+)>([^<]*)</").findAll(text)) {
            val k = m.groupValues[1].substringAfter(':')
            val v = m.groupValues[2].trim()
            if (k.isNotEmpty() && v.isNotEmpty()) map[k] = v
        }
        return map
    }

    // 海康 SADP

    /** 读取 SADP 应答中的设备型号和网络信息。 */
    fun sadp(timeoutMs: Int = 1200, lan: Net.LocalNet): List<Hit> {
        val xml = """<?xml version="1.0" encoding="utf-8"?><Probe><Uuid>${UUID.randomUUID()}</Uuid><Types>inquiry</Types></Probe>"""
        val payload = xml.toByteArray(Charsets.UTF_8)
        return try {
            probe(InetAddress.getByName(MULTICAST_SSDP), 37020, payload, timeoutMs, lan) { data, from ->
                val text = String(data, Charsets.UTF_8)
                if (!text.contains("ProbeMatch", true) && !text.contains("DeviceSN", true)) return@probe null
                val tags = parseTags(text)
                val sn = tags.entries.firstOrNull { it.key.contains("SN", true) }?.value
                val type = tags.entries.firstOrNull { it.key.contains("DeviceType", true) }?.value
                val mac = tags.entries.firstOrNull { it.key.contains("MAC", true) }?.value
                val declaredIp = tags.entries.firstOrNull { it.key.contains("IPv4", true) || it.key.equals("IPAddress", true) }?.value
                val sw = tags.entries.firstOrNull { it.key.contains("SoftwareVersion", true) || it.key.contains("DSPVersion", true) }?.value
                val evidence = ArrayList<String>(4)
                evidence.add(msg(R.string.vendorprobe_hikvision_sadp_response_on_udp))
                type?.let { evidence.add(msg(R.string.vendorprobe_model, it)) }
                sn?.let { evidence.add(msg(R.string.vendorprobe_serial_number, it)) }
                mac?.let { evidence.add("MAC: $it") }
                if (!declaredIp.isNullOrBlank() && declaredIp != from) evidence.add(msg(R.string.vendorprobe_reported_address, declaredIp))
                sw?.let { evidence.add(msg(R.string.vendorprobe_firmware, it)) }
                tags["CommandPort"]?.let { evidence.add(msg(R.string.vendorprobe_sdk_port, it)) }
                tags["HttpPort"]?.let { evidence.add(msg(R.string.vendorprobe_http_port, it)) }
                tags["Activated"]?.let { evidence.add(msg(R.string.vendorprobe_activated, it)) }
                tags["ChannelNum"]?.let { evidence.add(msg(R.string.vendorprobe_video_channels, it)) }
                // 以 UDP 包源地址 from 作为权威应答者，防止伪造报文自述 IP 诱导跨网段探测
                Hit(
                    ip = from,
                    vendorId = R.string.vendorprobe_hikvision_including_oem_devices,
                    detail = msg(R.string.vendorprobe_device_responded_via_hikvision_sadp) + (type?.let { msg(R.string.vendor_model_suffix, it) } ?: ""),
                    severity = Severity.HIGH,
                    confidence = 94,
                    evidence = evidence,
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    // PPPP / CS2 / iLnkP2P

    /** 收集 PPPP 设备的局域网发现应答，并尝试解析设备标识。 */
    fun pppp(timeoutMs: Int = 1200, lan: Net.LocalNet): List<Hit> {
        val payload = byteArrayOf(0xF1.toByte(), 0x30, 0x00, 0x00)
        return try {
            probe(InetAddress.getByName("255.255.255.255"), 32108, payload, timeoutMs, lan) { data, from ->
                val uid = parsePpppPunch(data) ?: return@probe null
                Hit(
                    ip = from,
                    vendorId = R.string.vendorprobe_pppp_ilnkp2_p_mini_camera_platform,
                    detail = msg(R.string.vendorprobe_device_responded_via_pppp_discovery) + if (uid.isNotEmpty()) msg(R.string.vendorprobe_uid, uid) else "",
                    severity = Severity.HIGH,
                    confidence = 90,
                    evidence = buildList {
                        add(msg(R.string.vendorprobe_pppp_punch_pkt_xf1_x41_reply))
                        if (uid.isNotEmpty()) add(msg(R.string.vendorprobe_device_uid, uid))
                    },
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** 解析 PPPP 应答。畸形数据返回 null，结构有效但没有可读标识时返回空串。 */
    fun parsePpppPunch(data: ByteArray): String? {
        if (data.size < 8) return null
        if (data[0] != 0xF1.toByte() || data[1] != 0x41.toByte()) return null
        val declaredLen = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
        if (declaredLen < 4 || declaredLen > 512) return null
        if (data.size < 4 + declaredLen) return null
        val body = data.copyOfRange(4, 4 + declaredLen)
        // 常见两种 UID 编码：直接 ASCII 字符串（空字节补齐）或 prefix(8B)+serial(uint32)+check(8B)
        val ascii = StringBuilder()
        for (b in body) {
            val c = b.toInt() and 0xFF
            if (c in 0x20..0x7E) ascii.append(c.toChar())
            else if (c == 0) ascii.append(' ')
        }
        val tokens = ascii.toString().trim().split(Regex("\\s+")).filter { it.length >= 4 }
        // 至少要有合法结构（典型 20 字节标准 UID 块，或含可打印前缀）
        val uid = tokens.joinToString("-").take(40)
        if (uid.isEmpty() && declaredLen != 20) return null
        return uid
    }

    // 大华 DHIP / 旧版

    /**
     * Dahua DHIP v2：组播 239.255.255.251:37810，32 字节头 + JSON。
     * 尚未完成大样本实机复核，置信度低于 SADP。
     */
    fun dahuaDhip(timeoutMs: Int = 1200, lan: Net.LocalNet): List<Hit> {
        return try {
            val json = """{"method":"DHDiscover.search","params":{"mac":"","uni":true},"id":1}"""
            val jb = json.toByteArray(Charsets.UTF_8)
            val header = ByteArray(32)
            // magic 'DHIP'
            header[0] = 'D'.code.toByte()
            header[1] = 'H'.code.toByte()
            header[2] = 'I'.code.toByte()
            header[3] = 'P'.code.toByte()
            // 头部其余字段在开源实现里是长度/序列号，常见实现填 0 亦可被接受
            val payload = header + jb
            probe(InetAddress.getByName(DHCP_MULTICAST), 37810, payload, timeoutMs, lan) { data, from ->
                val text = String(data, Charsets.ISO_8859_1)
                val hasMagic = data.size >= 4 && data[0] == 'D'.code.toByte() && data[1] == 'H'.code.toByte() &&
                    data[2] == 'I'.code.toByte() && data[3] == 'P'.code.toByte()
                if (!hasMagic && !text.contains("DHDiscover", true) && !text.contains("deviceType", true)) {
                    return@probe null
                }
                val tags = parseTags(text)
                val evidence = ArrayList<String>(3)
                evidence.add(msg(R.string.vendorprobe_dahua_dhip_response_on_udp))
                Regex("\"deviceType\"\\s*:\\s*\"([^\"]+)\"").find(text)?.let { evidence.add(msg(R.string.vendorprobe_device_type, it.groupValues[1])) }
                Regex("\"serialNumber\"\\s*:\\s*\"([^\"]+)\"").find(text)?.let { evidence.add(msg(R.string.vendorprobe_serial_number, it.groupValues[1])) }
                Regex("\"version\"\\s*:\\s*\"([^\"]+)\"").find(text)?.let { evidence.add(msg(R.string.vendorprobe_version, it.groupValues[1])) }
                tags["mac"]?.let { evidence.add("MAC: $it") }
                Hit(
                    ip = from,
                    vendorId = R.string.vendorprobe_dahua,
                    detail = msg(R.string.vendorprobe_device_responded_via_dahua_dhip),
                    severity = Severity.HIGH,
                    confidence = 84,
                    evidence = evidence,
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** 旧版 Dahua 发现：UDP 5050，请求魔数 0xA3，应答魔数 0xB3，明文含 VirtualName */
    fun dahuaLegacy(timeoutMs: Int = 900, lan: Net.LocalNet): List<Hit> {
        return try {
            probe(InetAddress.getByName("255.255.255.255"), 5050, byteArrayOf(0xA3.toByte()), timeoutMs, lan) { data, from ->
                if (data.isEmpty() || data[0] != 0xB3.toByte()) return@probe null
                val text = String(data, Charsets.ISO_8859_1)
                val name = Regex("VirtualName:([^\\s;]+)").find(text)?.groupValues?.get(1)
                Hit(
                    ip = from,
                    vendorId = R.string.vendorprobe_dahua_legacy_discovery,
                    detail = msg(R.string.vendorprobe_device_responded_via_legacy_dahua_discovery) + (name?.let { msg(R.string.vendorprobe_device_name, it) } ?: ""),
                    severity = Severity.HIGH,
                    confidence = 78,
                    evidence = listOf(
                        msg(R.string.vendorprobe_udp_reply_with_marker_xb3),
                        msg(R.string.vendorprobe_response, text.take(120)),
                    ),
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** Vivotek 魔数 0x4A5D8F1C、Foscam 魔数 'MO_I'，均在 UDP 10000 */
    fun vivotekAndFoscam(timeoutMs: Int = 900, lan: Net.LocalNet): List<Hit> {
        val vivotek = try {
            probe(
                InetAddress.getByName("255.255.255.255"),
                10000,
                byteArrayOf(0x4A, 0x5D, 0x8F.toByte(), 0x1C),
                timeoutMs,
                lan,
            ) { data, from ->
                if (data.size < 4) return@probe null
                val magic = (data[0].toInt() and 0xFF shl 24) or (data[1].toInt() and 0xFF shl 16) or
                    (data[2].toInt() and 0xFF shl 8) or (data[3].toInt() and 0xFF)
                if (magic != 0x4A5D8F1C) return@probe null
                Hit(
                    from,
                    R.string.vendorprobe_vivotek,
                    msg(R.string.vendorprobe_device_responded_via_vivotek_discovery),
                    Severity.HIGH,
                    76,
                    listOf(msg(R.string.vendorprobe_udp_reply_with_marker_x4_a5)),
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
        val foscam = try {
            probe(
                InetAddress.getByName("255.255.255.255"),
                10000,
                "MO_I".toByteArray(Charsets.ISO_8859_1),
                timeoutMs,
                lan,
            ) { data, from ->
                val text = String(data, Charsets.ISO_8859_1)
                if (!text.startsWith("MO_I")) return@probe null
                Hit(
                    from,
                    R.string.vendor_foscam,
                    msg(R.string.vendorprobe_device_responded_via_foscam_discovery),
                    Severity.HIGH,
                    74,
                    listOf(msg(R.string.vendorprobe_udp_mo_i_reply), msg(R.string.vendorprobe_response, text.take(100))),
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
        return vivotek + foscam
    }

    /** 仅使用本轮选中接口和 IPv4 地址对应的定向广播地址。 */
    private fun broadcastAddresses(lan: Net.LocalNet): List<InetAddress> {
        val iface = NetworkInterface.getByName(lan.iface) ?: return emptyList()
        return iface.interfaceAddresses.filter { it.address.hostAddress == lan.ip }.mapNotNull { it.broadcast }
    }
}
