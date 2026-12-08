package com.glintwatch.core

/** 设备类别 */
enum class DeviceKind(val label: String, val risk: Severity, val baseConfidence: Int) {
    CAMERA("网络摄像头", Severity.HIGH, 82),
    NVR_DVR("录像机 NVR/DVR", Severity.HIGH, 80),
    SMART_CAM("家用智能摄像头", Severity.HIGH, 76),
    IOT_CAM_CHIP("摄像头常用主控/模组", Severity.MEDIUM, 46),
    IOT_DEVICE("物联网设备", Severity.LOW, 24),
    PHONE("手机/平板", Severity.INFO, 0),
    PC("电脑", Severity.INFO, 0),
    ROUTER("路由器/网关", Severity.INFO, 0),
    TV("电视/盒子", Severity.INFO, 0),
    PRINTER("打印机", Severity.INFO, 0),
    NAS("NAS/服务器", Severity.INFO, 0),
    UNKNOWN("未知设备", Severity.INFO, 0),
}

/** MAC OUI 表项，prefix 形如 "bc:ad:28" */
data class OuiEntry(
    val prefix: String,
    val vendor: String,
    val kind: DeviceKind,
    val confidence: Int,
    val source: String,
)

/** 一条指纹命中 */
data class Hit(
    val label: String,
    val severity: Severity,
    val confidence: Int,
    val evidence: String,
)

data class PortFingerprint(
    val port: Int,
    val label: String,
    val severity: Severity,
    val confidence: Int,
    val note: String? = null,
    val proto: String = "tcp",
)

/** 按 MAC 前缀、广播名称和服务响应匹配设备线索。每条命中保留依据和置信度。 */
object Fingerprint {

    // MAC / OUI

    fun normalizeMac(mac: String?): String? {
        if (mac.isNullOrBlank()) return null
        val clean = mac.lowercase().replace('-', ':').trim()
        return if (Regex("^([0-9a-f]{2}:){5}[0-9a-f]{2}$").matches(clean)) clean else null
    }

    fun ouiOf(mac: String?): String? = normalizeMac(mac)?.substring(0, 8)

    fun lookupOui(mac: String?): OuiEntry? {
        val oui = ouiOf(mac) ?: return null
        return OuiData.OUI[oui]
    }

    /** 检查首字节的本地管理位。置位的地址不宜按厂商登记前缀归属。 */
    fun isRandomMac(mac: String?): Boolean {
        val m = normalizeMac(mac) ?: return false
        val first = m.substring(0, 2).toIntOrNull(16) ?: return false
        return (first and 0x02) != 0
    }

    // SSID

    fun classifySsid(ssid: String?): List<Hit> {
        if (ssid.isNullOrBlank()) return emptyList()
        val hits = ArrayList<Hit>(2)
        for (rule in OuiData.SSID_RULES) {
            if (rule.pattern.containsMatchIn(ssid)) {
                hits.add(
                    Hit(
                        label = rule.label,
                        severity = rule.severity,
                        confidence = rule.confidence,
                        evidence = "SSID「$ssid」匹配规则 /${rule.pattern.pattern}/",
                    )
                )
            }
        }
        return hits
    }

    // BLE 名称

    fun classifyBleName(name: String?): List<Hit> {
        if (name.isNullOrBlank()) return emptyList()
        val hits = ArrayList<Hit>(2)
        for (rule in OuiData.BLE_NAME_RULES) {
            if (rule.pattern.containsMatchIn(name)) {
                hits.add(
                    Hit(
                        label = rule.label,
                        severity = rule.severity,
                        confidence = rule.confidence,
                        evidence = "广播名「$name」匹配规则 /${rule.pattern.pattern}/",
                    )
                )
            }
        }
        return hits
    }

    /** BLE 服务 UUID 指纹（注意：0xFDxx 只能指认厂商家族，不能指认"摄像头"） */
    fun classifyServiceUuid(uuid8: String?): OuiData.ServiceUuid? {
        if (uuid8.isNullOrBlank()) return null
        return OuiData.BLE_SERVICES[uuid8.lowercase()]
    }

    /** 厂商出厂默认局域网地址，只作旁证 */
    fun defaultIpNote(ip: String): String? = OuiData.DEFAULT_IPS[ip]

    fun company(id: Int): OuiData.CompanyId? = OuiData.BLE_COMPANIES[id]

    fun companyName(id: Int): String? = company(id)?.name

    // 服务端横幅

    /** 对 HTTP / RTSP 响应文本做厂商指纹匹配 */
    fun classifyBanner(text: String?): List<Hit> {
        if (text.isNullOrBlank()) return emptyList()
        val hits = ArrayList<Hit>(3)
        for (rule in OuiData.BANNER_RULES) {
            val m = rule.pattern.find(text) ?: continue
            hits.add(
                Hit(
                    label = rule.label,
                    severity = rule.severity,
                    confidence = rule.confidence,
                    evidence = "响应中出现「${m.value.take(60)}」",
                )
            )
        }
        return hits
    }

    /** ONVIF / WS-Discovery 响应体指纹 */
    fun classifyOnvif(text: String?): List<Hit> {
        if (text.isNullOrBlank()) return emptyList()
        val hits = ArrayList<Hit>(2)
        if (text.contains("onvif", true) || text.contains("NetworkVideoTransmitter", true)) {
            hits.add(
                Hit(
                    label = "ONVIF 网络摄像机协议",
                    severity = Severity.HIGH,
                    confidence = 88,
                    evidence = "设备响应了 ONVIF/WS-Discovery 探测",
                )
            )
        }
        if (text.contains("Device", true) && text.contains("Manufacturer", true)) {
            val manu = Regex("(?is)<(?:tds:)?Manufacturer>(.*?)</").find(text)?.groupValues?.get(1)?.trim()
            if (!manu.isNullOrBlank()) {
                hits.add(
                    Hit(
                        label = "ONVIF 厂商: $manu",
                        severity = Severity.HIGH,
                        confidence = 90,
                        evidence = "ONVIF 设备信息 Manufacturer=$manu",
                    )
                )
            }
        }
        return hits
    }

    // 端口

    fun portFingerprint(port: Int): PortFingerprint? = OuiData.PORTS[port]
}
