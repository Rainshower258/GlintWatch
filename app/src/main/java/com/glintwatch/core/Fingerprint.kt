package com.glintwatch.core

import com.glintwatch.R
import com.glintwatch.i18n.msg

/** 设备类别 */
enum class DeviceKind(private val labelId: Int, val risk: Severity, val baseConfidence: Int) {
    CAMERA(R.string.device_ip_camera, Severity.HIGH, 82),
    NVR_DVR(R.string.device_nvr_dvr_recorder, Severity.HIGH, 80),
    SMART_CAM(R.string.device_smart_home_camera, Severity.HIGH, 76),
    IOT_CAM_CHIP(R.string.device_common_camera_chip_or_module, Severity.MEDIUM, 46),
    IOT_DEVICE(R.string.device_iot_device, Severity.LOW, 24),
    PHONE(R.string.device_phone_or_tablet, Severity.INFO, 0),
    PC(R.string.device_computer, Severity.INFO, 0),
    ROUTER(R.string.device_router_or_gateway, Severity.INFO, 0),
    TV(R.string.device_tv_or_set_top_box, Severity.INFO, 0),
    PRINTER(R.string.device_printer, Severity.INFO, 0),
    NAS(R.string.device_nas_or_server, Severity.INFO, 0),
    UNKNOWN(R.string.device_unknown_device, Severity.INFO, 0);

    val label: String get() = msg(labelId)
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
                        evidence = msg(R.string.device_ssid_matches, ssid, rule.pattern.pattern),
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
                        evidence = msg(R.string.device_broadcast_name_matches, name, rule.pattern.pattern),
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
                    evidence = msg(R.string.device_response_contains, m.value.take(60)),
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
                    label = msg(R.string.device_onvif_network_camera_protocol),
                    severity = Severity.HIGH,
                    confidence = 88,
                    evidence = msg(R.string.device_device_responded_to_onvif_ws_discovery),
                )
            )
        }
        if (text.contains("Device", true) && text.contains("Manufacturer", true)) {
            val manu = Regex("(?is)<(?:tds:)?Manufacturer>(.*?)</").find(text)?.groupValues?.get(1)?.trim()
            if (!manu.isNullOrBlank()) {
                hits.add(
                    Hit(
                        label = msg(R.string.device_onvif_manufacturer, manu),
                        severity = Severity.HIGH,
                        confidence = 90,
                        evidence = msg(R.string.device_onvif_device_information_manufacturer, manu),
                    )
                )
            }
        }
        return hits
    }

    // 端口

    fun portFingerprint(port: Int): PortFingerprint? = OuiData.PORTS[port]
}
