package com.glintwatch.core

import com.glintwatch.R
import com.glintwatch.i18n.Localized
import com.glintwatch.i18n.Strings

/**
 * 设备指纹与来源标记。MAC 前缀仅使用 IEEE MA-L 的 24 位登记段，共享的细分地址段不按前三字节匹配。
 * 通用芯片和社区命名规则的权重较低。厂商归属、协议和服务响应供现场复核。
 */
object OuiData {

    data class NameRule(
        val pattern: Regex,
        val label: String,
        val severity: Severity,
        val confidence: Int,
    )

    data class CompanyId(val name: String, val severity: Severity, val confidence: Int)

    private val Strings.SRC_OUI get() = msg(R.string.signature_ieee_ma_l_oui_registry_verified)
    private val Strings.SRC_DOC get() = msg(R.string.signature_vendor_documentation_or_official_specification)

    // MAC OUI（MA-L）

    private const val V_ESP = "00:4b:12,00:70:07,00:fb:4a,04:83:08,04:b2:47,08:3a:8d,08:3a:f2,08:92:72,08:a6:f7,08:ad:0a,08:b6:1f,08:d1:f9,08:f9:e0,0c:4e:a0,0c:8b:95,0c:b8:15,0c:dc:7e,10:00:3b,10:06:1c,10:20:ba,10:51:db,10:52:1c,10:91:a8,10:97:bd,10:b4:1d,10:bd:a3,14:08:08,14:2b:2f,14:33:5c,14:63:93,14:c1:9f,18:8b:0e,18:fe:34,1c:29:04,1c:69:20,1c:8f:57,1c:9d:c2,1c:c3:ab,1c:db:d4,20:25:65,20:43:a8,20:50:0d,20:6e:f1,20:9b:a9,20:e7:c8,24:0a:c4,24:4c:ab,24:58:7c,24:62:ab,24:6f:28,24:a1:60,24:b2:de,24:d7:eb,24:dc:c3,24:ec:4a,28:05:a5,28:37:2f,28:56:2f,28:84:85,2c:3a:e8,2c:bc:bb,2c:f4:32,30:30:f9,30:76:f5,30:83:98,30:ae:a4,30:c6:f7,30:c9:22,30:ed:a0,34:5f:45,34:85:18,34:86:5d,34:94:54,34:98:7a,34:ab:95,34:b4:72,34:b7:da,34:cd:b0,38:18:2b,38:3e:51,38:44:be,3c:0f:02,3c:61:05,3c:71:bf,3c:84:27,3c:8a:1f,3c:dc:75,3c:e9:0e,40:22:d8,40:2b:d6,40:4c:ca,40:91:51,40:f5:20,44:17:93,44:1b:f6,44:1d:64,44:7b:30,44:b1:76,44:bd:8d,48:27:e2,48:31:b7,48:3f:da,48:55:19,48:9d:31,48:af:f3,48:ca:43,48:e7:29,48:f6:ee,4c:11:ae,4c:75:25,4c:84:21,4c:c3:82,4c:eb:d6,50:02:91,50:78:7d,54:32:04,54:43:b2,54:5a:a6,54:9d:ea,58:2a:bd,58:2b:d3,58:8c:81,58:bf:25,58:cf:79,58:e6:c5,5c:01:3b,5c:cf:7f,60:01:94,60:55:f9,64:89:14,64:b7:08,64:e8:33,68:09:47,68:25:dd,68:67:25,68:9d:d2,68:b6:b3,68:c6:3a,68:ee:8f,68:fe:71,6c:b4:56,6c:c8:40,70:03:9f,70:04:1d,70:4b:ca,70:af:09,70:b8:f6,74:4d:bd,74:89:27,78:1c:3c,78:21:84,78:42:1c,78:e3:6d,78:ee:4c,7c:0c:5f,7c:2c:67,7c:4f:ad,7c:73:98,7c:87:ce,7c:9e:bd,7c:d5:44,7c:df:a1,7c:e8:b1,80:45:6b,80:53:e0,80:64:6f,80:65:99,80:7d:3a,80:b5:4e,80:f1:b2,80:f3:da,84:0d:8e,84:1f:e8,84:c7:bb,84:cc:a8,84:f3:eb,84:f7:03,84:fc:e6,88:13:bf,88:56:a6,88:57:21,88:f1:55,8c:45:98,8c:4b:14,8c:4f:00,8c:8c:29,8c:94:df,8c:aa:b5,8c:bf:ea,8c:ce:4e,8c:fd:49,90:15:06,90:38:0c,90:64:9b,90:70:69,90:97:d5,90:b3:39,90:da:72,90:e5:b1,94:3c:c6,94:51:dc,94:54:c5,94:a9:90,94:b5:55,94:b9:7e,94:e6:86,98:3d:ae,98:88:e0,98:a3:16,98:c3:77,98:cd:ac,98:f4:ab,9c:13:9e,9c:9c:1f,9c:9e:6e,9c:cc:01,a0:20:a6,a0:76:4e,a0:85:e3,a0:a3:b3,a0:b7:65,a0:dd:6c,a0:f2:62,a4:7b:9d,a4:cb:8f,a4:cf:12,a4:e5:7c,a4:f0:0f,a8:03:2a,a8:42:e3,a8:46:74,a8:48:fa,a8:fd:07,ac:0b:fb,ac:15:18,ac:27:6e,ac:67:b2,ac:a7:04,ac:d0:74,ac:eb:e6,b0:3f:d3,b0:81:84,b0:a6:04,b0:a7:32,b0:b2:1c,b0:cb:d8,b4:3a:45,b4:8a:0a,b4:a6:4a,b4:bf:e9,b4:e6:2d,b8:1f:3f,b8:7b:4d,b8:d6:1a,b8:f0:09,b8:f8:62,bc:19:26,bc:dd:c2,bc:ff:4d,c0:49:ef,c0:4e:30,c0:5d:89,c0:cd:d6,c4:4f:33,c4:5b:be,c4:9e:7e,c4:d8:d5,c4:dd:57,c4:de:e2,c8:2b:96,c8:2e:18,c8:85:41,c8:8a:7b,c8:c9:a3,c8:ea:71,c8:ed:8b,c8:f0:9e,cc:50:e3,cc:68:c7,cc:7b:5c,cc:7e:1f,cc:8d:a2,cc:ba:97,cc:db:a7,d0:cf:13,d0:ef:76,d4:05:92,d4:8a:fc,d4:8c:49,d4:d4:da,d4:e9:f4,d4:f9:8d,d8:13:2a,d8:3b:da,d8:85:ac,d8:a0:1d,d8:bc:38,d8:bf:c0,d8:f1:5b,dc:06:75,dc:0a:69,dc:1e:d5,dc:4f:22,dc:54:75,dc:55:b1,dc:b4:d9,dc:da:0c,e0:5a:1b,e0:72:a1,e0:8c:fe,e0:98:06,e0:e2:e6,e4:65:b8,e4:b0:63,e4:b3:23,e8:06:90,e8:31:cd,e8:3d:c1,e8:68:e7,e8:6b:ea,e8:9f:6d,e8:db:84,e8:f6:0a,ec:62:60,ec:64:c9,ec:94:cb,ec:c9:ff,ec:d6:1b,ec:da:3b,ec:e3:34,ec:fa:bc,f0:08:d1,f0:16:1d,f0:24:f9,f0:9e:9e,f0:f5:bd,f4:12:fa,f4:2d:c9,f4:65:0b,f4:cf:a2,f8:43:ee,f8:5b:1b,f8:b3:b7,fc:01:2c,fc:b4:67,fc:e8:c0,fc:f5:c4|10:a8:5b,1c:8b:84,1c:e4:cb,20:d5:c2,3c:0d:0d,54:16:a5,6c:3d:d8,6c:e2:10,9c:96:d5,ac:a2:6a,b8:bb:11,c8:da:29,d0:9a:af"
    private const val V_TPLINK = "00:1d:0f,14:cc:20,50:c7:bf,60:32:b1,9c:53:22,ac:84:c6,b0:4e:26,c4:6e:1f,f4:ec:38,14:eb:b6,3c:84:6a,98:da:c4,78:8c:b5,a4:2b:b0"
    private const val V_XIAOMI = "04:cf:8c,64:09:80,78:11:dc,50:ec:50,ec:fa:bc,f0:b4:29,8c:be:be,28:6c:07,34:ce:00,44:23:7c,74:23:44,9c:99:a0,ac:c1:ee,f8:a4:5f"
    private const val V_SOC = "84:8a:59|3c:b5:3d|d0:31:10|00:9d:85,14:c9:cf,50:7b:91,d0:7c:b2,24:14:07|00:e0:4c,fc:93:4e"
    private const val V_TUYA = "00:33:7a,10:5a:17,10:d5:61,18:69:d8,18:de:50,1c:90:ff,20:f1:b2,2c:b4:71,30:48:7d,38:1f:8d,38:2c:e5,38:a5:c9,3c:0b:59,4c:a9:19,50:8a:06,50:8b:b9,68:57:2d,70:89:76,7c:f6:66,80:64:7c,84:e3:42,a0:92:08,a8:80:55,a8:dd:bc,ac:f8:78,b8:06:0d,bc:35:1e,c0:f8:53,c4:82:e1,cc:8c:bf,d0:32:e7,d0:82:e8,d0:82:eb,d4:a6:51,d8:1f:12,d8:c8:0c,d8:d6:68,d8:fc:92,e4:ae:e4,f8:17:2d,fc:3c:d7,fc:67:1f"
    private const val V_HIK = "00:bc:99,04:03:12,04:ee:cd,08:3b:c1,08:54:11,08:a1:89,08:cc:81,0c:75:d2,10:12:fb,18:68:cb,18:80:25,24:0f:9b,24:28:fd,24:32:ae,24:48:45,28:57:be,2c:a5:9c,34:09:62,3c:1b:f8,40:ac:bf,40:b5:70,44:19:b6,44:47:cc,44:a6:42,48:78:5b,4c:1f:86,4c:62:df,4c:bd:8f,4c:f5:dc,50:e5:38,54:8c:81,54:c4:15,58:03:fb,58:50:ed,5c:34:5b,64:db:8b,68:6d:bc,74:3f:c2,80:48:9f,80:7c:62,80:be:af,80:f5:ae,84:94:59,84:9a:40,88:de:39,8c:22:d2,8c:e7:48,94:e1:ac,98:8b:0a,98:9d:e5,98:df:82,98:f1:12,a0:ff:0c,a4:14:37,a4:29:02,a4:4b:d9,a4:a4:59,a4:d5:c2,ac:b9:2f,ac:cb:51,b0:ff:0d,b4:a3:82,bc:5e:33,bc:9b:5e,bc:ad:28,bc:ba:c2,c0:51:7e,c0:56:e3,c0:6d:ed,c4:2f:90,c8:a7:02,cc:13:f3,d4:e8:53,dc:07:f8,dc:d2:6a,e0:ba:ad,e0:ca:3c,e0:df:13,e4:d5:8b,e8:a0:ed,ec:a9:71,ec:c8:9c,f8:4d:fc,fc:9f:fd|24:b1:05,bc:29:78"
    private const val V_EZVIZ = "0c:a6:4c,20:bb:bc,34:c6:dd,38:f2:5d,54:d6:0d,58:8f:cf,64:24:4d,64:f2:fb,78:a6:a0,78:c1:ae,94:ec:13,ac:1c:26,ec:97:e0,f4:70:18,fc:24:22"
    private const val V_DAHUA = "08:ed:ed,14:a7:8b,24:52:6a,38:af:29,3c:e3:6b,3c:ef:8c,4c:11:bf,5c:f5:1a,64:fd:29,6c:1c:71,74:c9:29,8c:e9:b4,90:02:a9,98:f9:cc,9c:14:63,a0:bd:1d,b4:4c:3b,bc:32:5f,c0:39:5a,c4:aa:c4,d4:43:0e,e0:2e:fe,e0:50:8b,e4:24:6c,f4:b1:c2,fc:5f:49,fc:b6:9d|30:dd:aa,40:7a:a4,4c:99:e8,f8:ce:07|20:2c:05,a8:ca:87"
    private const val V_IMOU = "90:6a:94,a8:31:62,1c:4d:89,30:24:50,ac:3d:fa,00:d9:8b"
    private const val V_UNV = "14:ba:88,6c:f1:7e,88:26:3f,c4:79:05,48:ea:63"
    private const val V_AXIS = "00:40:8c,ac:cc:8e,b8:a4:4f,e8:27:25"
    private const val V_BOSCH = "00:04:63,00:01:31,30:f0:28"
    private const val V_HANWHA = "00:09:18,44:b4:23,e4:30:22,8c:1d:55"
    private const val V_REOLINK = "ec:71:db"
    private const val V_AMCREST = "00:65:1e,9c:8e:cd,a0:60:32"
    private const val V_WYZE = "2c:aa:8e,7c:78:b2,80:48:2c,d0:3f:27,f0:c8:8b"
    private const val V_RING = "00:b4:63,18:7f:88,24:2b:d6,34:3e:a4,50:e4:67,54:e0:19,5c:47:5e,64:9a:63,90:48:6c,9c:76:13,ac:9f:c3,c4:db:ad,cc:3b:fb|b0:09:da"
    private const val V_BLINK = "3c:a0:70,70:ad:43,74:13:48,74:ab:93,c8:19:d8,f0:74:c1"
    private const val V_ARLO = "48:62:64,a4:11:62,fc:9c:98"
    private const val V_NEST = "18:b4:30,64:16:66"

    // 只收录能匹配登记组织的 MA-L 前缀。
    private const val V_IMILAB = "60:7e:a4,b4:10:1c,78:df:72,94:f8:27,b8:88:80"
    private const val V_XIAOYI = "58:70:c6"
    private const val V_TVT = "00:18:ae,58:5b:69"
    private const val V_TIANDY = "3c:da:6d,e4:e6:6c,bc:51:6c"
    private const val V_JOVISION = "e0:62:90,ac:95:72"
    private const val V_SUNELL = "00:1c:27"
    private const val V_RAYSHARP = "00:23:63"
    private const val V_VIVOTEK = "00:02:d1"
    private const val V_MOBOTIX = "00:03:c5"
    private const val V_LOREX = "00:1f:54"
    private const val V_SWANN = "bc:51:fe"
    private const val V_NANIT = "44:ea:54"
    private const val V_QIHOO_IOT = "64:e1:72,dc:84:e9"
    private const val V_MILESIGHT = "1c:c3:16,c0:ba:1f,24:e1:24"

    // 通用模组也用于插座和灯具，单独按芯片类别标记。
    private const val V_BEKEN = "c8:47:8c,70:87:9e,80:6d:de"
    private const val V_HUALAI = "e4:aa:ec,18:50:73"

    private fun oui(prefix: String, vendor: String, kind: DeviceKind, conf: Int, src: String) =
        prefix to OuiEntry(prefix, vendor, kind, conf, src)

    /** 把逗号/竖线分隔的前缀串展开成表项 */
    private fun Strings.bulk(prefixes: String, vendor: String, kind: DeviceKind, conf: Int, src: String = SRC_OUI) =
        prefixes.split(',', '|').map { it.trim() }.filter { it.isNotEmpty() }
            .map { oui(it, vendor, kind, conf, src) }

    /** 前缀重复时，后加入的条目覆盖前一条，因此通用模组排在专用设备厂商之前。 */
    // Keep the original vendor text for stored keyword rules in either language.
    internal fun ruleVendor(prefix: String) = vendors.zh[prefix]?.vendor
    internal fun ruleCompany(id: Int) = companies.zh[id]?.name

    private val vendors = Localized {
        listOf(
            bulk(V_ESP, msg(R.string.signature_espressif_esp32_esp8266_ouis_widely_used), DeviceKind.IOT_CAM_CHIP, 34),
            bulk(V_BEKEN, msg(R.string.signature_beken_bk7252_bk7231_used_by_a9), DeviceKind.IOT_CAM_CHIP, 36),
            bulk(V_TPLINK, msg(R.string.signature_tp_link_tapo_cameras_and_routers), DeviceKind.IOT_DEVICE, 20),
            bulk(V_XIAOMI, msg(R.string.signature_xiaomi_phones_routers_and_cameras), DeviceKind.IOT_DEVICE, 16),
            bulk(V_SOC, msg(R.string.signature_camera_soc_also_used_in_other), DeviceKind.IOT_CAM_CHIP, 40),
            bulk(V_TUYA, msg(R.string.signature_tuya_smart_life_smart_home_products), DeviceKind.SMART_CAM, 58),
            bulk(V_QIHOO_IOT, msg(R.string.signature_smart_devices_cameras_doorbells_robot_vacuums), DeviceKind.SMART_CAM, 52),
            bulk(V_MILESIGHT, msg(R.string.signature_milesight_cameras_and_lorawan_sensors), DeviceKind.SMART_CAM, 50),
            bulk(V_HIK, msg(R.string.signature_hikvision), DeviceKind.CAMERA, 88),
            bulk(V_EZVIZ, msg(R.string.signature_ezviz_hikvision_consumer_brand), DeviceKind.SMART_CAM, 86),
            bulk(V_DAHUA, msg(R.string.signature_dahua_including_zhejiang_dahua_zhilian), DeviceKind.CAMERA, 88),
            bulk(V_IMOU, msg(R.string.signature_imou_registered_as_hangzhou_huacheng_network), DeviceKind.SMART_CAM, 84),
            bulk(V_UNV, msg(R.string.signature_uniview), DeviceKind.CAMERA, 84),
            bulk(V_AXIS, "Axis Communications", DeviceKind.CAMERA, 86),
            bulk(V_BOSCH, msg(R.string.signature_bosch_security_systems_security_products), DeviceKind.CAMERA, 84),
            bulk(V_HANWHA, "Hanwha / Samsung Techwin (Wisenet)", DeviceKind.CAMERA, 82),
            bulk(V_REOLINK, "Reolink", DeviceKind.SMART_CAM, 84),
            bulk(V_AMCREST, msg(R.string.signature_amcrest_dahua_oem), DeviceKind.SMART_CAM, 80),
            bulk(V_WYZE, "Wyze Labs", DeviceKind.SMART_CAM, 82),
            bulk(V_RING, "Ring (Amazon)", DeviceKind.SMART_CAM, 80),
            bulk(V_BLINK, "Blink (Amazon)", DeviceKind.SMART_CAM, 80),
            bulk(V_ARLO, "Arlo Technologies", DeviceKind.SMART_CAM, 80),
            bulk(V_NEST, "Nest Labs", DeviceKind.SMART_CAM, 74),
            bulk(V_IMILAB, msg(R.string.signature_imilab_mi_home_and_xiaobai_cameras), DeviceKind.SMART_CAM, 82),
            bulk(V_HUALAI, msg(R.string.signature_hualai_xiaofang_dafang_and_wyze_camera), DeviceKind.SMART_CAM, 78),
            bulk(V_XIAOYI, msg(R.string.signature_shanghai_xiaoyi_yi_cameras), DeviceKind.SMART_CAM, 78),
            bulk(V_TVT, msg(R.string.signature_tvt_digital_surveillance), DeviceKind.CAMERA, 84),
            bulk(V_TIANDY, msg(R.string.signature_tiandy), DeviceKind.CAMERA, 84),
            bulk(V_JOVISION, msg(R.string.signature_jovision), DeviceKind.CAMERA, 82),
            bulk(V_SUNELL, msg(R.string.signature_sunell), DeviceKind.CAMERA, 82),
            bulk(V_RAYSHARP, msg(R.string.signature_zhuhai_raysharp_dvr_nvr_oem), DeviceKind.NVR_DVR, 80),
            bulk(V_VIVOTEK, msg(R.string.signature_vivotek), DeviceKind.CAMERA, 84),
            bulk(V_MOBOTIX, "Mobotix", DeviceKind.CAMERA, 84),
            bulk(V_LOREX, "Lorex", DeviceKind.CAMERA, 82),
            bulk(V_SWANN, "Swann", DeviceKind.CAMERA, 82),
            bulk(V_NANIT, msg(R.string.signature_nanit_baby_monitor_with_camera), DeviceKind.SMART_CAM, 80),
        ).flatten().toMap()
    }
    val OUI: Map<String, OuiEntry> by vendors

    // AP SSID

    val SSID_RULES: List<NameRule> by Localized {
        listOf(
            // —— 厂商文档确认过默认热点名的（强证据）
            NameRule(
                Regex("^Wlan-[0-9A-Za-z]{4,}", RegexOption.IGNORE_CASE),
                msg(R.string.signature_hikvision_ap_mode_wlan_serial),
                Severity.HIGH, 88,
            ),
            NameRule(Regex("^Hik-[0-9A-Za-z]{4,}", RegexOption.IGNORE_CASE), msg(R.string.signature_hikvision_ap_mode_hik_serial), Severity.HIGH, 86),
            NameRule(
                Regex("^IPCAM-[0-9A-Za-z]{4,}", RegexOption.IGNORE_CASE),
                msg(R.string.signature_ipcam_xxxxxx_camera_setup_network_single),
                Severity.HIGH, 78,
            ),
            NameRule(
                Regex("^GW_IPC", RegexOption.IGNORE_CASE),
                msg(R.string.signature_gw_ipc_camera_setup_network_single),
                Severity.HIGH, 76,
            ),
            NameRule(
                Regex("^GW_AP[_-]?[0-9A-Za-z]{4,}", RegexOption.IGNORE_CASE),
                msg(R.string.signature_yoosee_gwelltimes_gw_ap_xxxxxx_setup),
                Severity.HIGH, 80,
            ),
            // —— 常见廉价针孔/A9/X5 迷你摄像头白牌生态（逆向项目 a9-v720 / A9_PPPP / DEEFRAG/A9 + 厂商手册核验）
            // 刻意不收过短易撞词前缀（如 AI... / F... / G... / 无 UID 结构的 BAT...）
            NameRule(
                Regex("^Nax_[0-9A-Fa-f]{8,16}$", RegexOption.IGNORE_CASE),
                msg(R.string.signature_v720_naxclow_nax_mac_id_network),
                Severity.HIGH, 82,
            ),
            NameRule(
                Regex("^DGO[ABCK][-_]?[0-9A-Za-z]{6,}$", RegexOption.IGNORE_CASE),
                msg(R.string.signature_hdwificampro_cam_dgoa_b_c_k),
                Severity.HIGH, 80,
            ),
            NameRule(
                Regex("^[AB]CCQ[-_]?[0-9A-Za-z-]{6,}$", RegexOption.IGNORE_CASE),
                msg(R.string.signature_little_stars_jxlcam_accq_bccq_network),
                Severity.HIGH, 80,
            ),
            NameRule(
                Regex("^(FTYC|BATE)[-_]?[0-9]{5,8}[-_]?[A-Za-z]{4,6}$", RegexOption.IGNORE_CASE),
                msg(R.string.signature_pppp_ilnkp2_p_mini_camera_uid),
                Severity.HIGH, 78,
            ),
            NameRule(
                Regex("^TUT-[0-9]{5,8}-[A-Za-z]{4,6}$", RegexOption.IGNORE_CASE),
                msg(R.string.signature_lookcam_tut_xxxxxx_xxxxx_mini_camera),
                Severity.HIGH, 76,
            ),
            NameRule(
                Regex("^Care-AP[-_]?[0-9A-Za-z]*$", RegexOption.IGNORE_CASE),
                msg(R.string.signature_carecam_carecam_pro_care_ap_network),
                Severity.HIGH, 78,
            ),
            NameRule(
                Regex("^@MC-[0-9A-Za-z]{4,}$", RegexOption.IGNORE_CASE),
                msg(R.string.signature_o_kam_o_kam_pro_mc),
                Severity.HIGH, 76,
            ),
            NameRule(
                Regex("^IPC_[0-9]{5,10}$", RegexOption.IGNORE_CASE),
                msg(R.string.signature_srihome_sricam_ipc_xxxxxx_camera_network),
                Severity.HIGH, 74,
            ),
            NameRule(
                Regex("^Hisee[0-9A-Za-z]*", RegexOption.IGNORE_CASE),
                msg(R.string.signature_hisee_camera_network_single_source_no),
                Severity.HIGH, 72,
            ),
            NameRule(
                Regex("^MV[0-9]{6,8}$", RegexOption.IGNORE_CASE),
                msg(R.string.signature_v380_xiongmai_mv_network_single_source),
                Severity.HIGH, 74,
            ),
            NameRule(
                Regex("^(TP-LINK_IPC|Tapo_Cam_|Tapo_[0-9A-Fa-f]{4})", RegexOption.IGNORE_CASE),
                msg(R.string.signature_tp_link_tapo_ipc_camera_network),
                Severity.HIGH, 84,
            ),
            NameRule(
                Regex("^wyze_(camera|station)", RegexOption.IGNORE_CASE),
                msg(R.string.signature_wyze_travel_mode_wyze_camera_xxx),
                Severity.HIGH, 72,
            ),
            NameRule(
                Regex("^(Fosbaby_|C[12]_[0-9A-Za-z]{3,})", RegexOption.IGNORE_CASE),
                msg(R.string.signature_foscam_camera_network_model_name_per),
                Severity.MEDIUM, 62,
            ),

            // —— 名称里直接带品牌/敏感词：与"默认热点"无关，命中就是强证据
            NameRule(
                Regex("hikvision|ezviz|dahua|imou|uniview|reolink|foscam|amcrest|wisenet|hanwha|tapo|wyze|axis", RegexOption.IGNORE_CASE),
                msg(R.string.signature_security_brand_in_ssid),
                Severity.HIGH, 86,
            ),
            NameRule(
                Regex("wificam|wifi_cam|wifi-cam|minicam|mini_cam|spycam|spy_cam|hidden_?cam|pinhole", RegexOption.IGNORE_CASE),
                msg(R.string.signature_mini_or_hidden_camera_keyword_in),
                Severity.HIGH, 88,
            ),
            NameRule(
                Regex("lookcam|jxlcam|hdwificam|littlestars|v720|yoosee|srihome|carecam|icam365", RegexOption.IGNORE_CASE),
                msg(R.string.signature_generic_or_mini_camera_brand_in),
                Severity.HIGH, 82,
            ),
            NameRule(
                Regex("^(MEARI|CloudEdge|CLOUDCAM)[-_][0-9A-Za-z]{4,}", RegexOption.IGNORE_CASE),
                msg(R.string.signature_meari_cloudedge_icam365_setup_network_manuals),
                Severity.MEDIUM, 62,
            ),

            // —— 社区经验规则：保留但降级并明确标注
            NameRule(
                Regex("^IPCAM", RegexOption.IGNORE_CASE),
                msg(R.string.signature_ipcam_prefix_with_underscore_community_pattern),
                Severity.MEDIUM, 48,
            ),
            NameRule(
                Regex("^(V380|MV)", RegexOption.IGNORE_CASE),
                msg(R.string.signature_v380_xxxx_name_community_pattern),
                Severity.LOW, 40,
            ),
            NameRule(Regex("^(XM[-_]|XMEYE)", RegexOption.IGNORE_CASE), msg(R.string.signature_xiongmai_xmeye_name_community_pattern), Severity.LOW, 42),
            NameRule(Regex("^(DVR|NVR|XVR)[-_]", RegexOption.IGNORE_CASE), msg(R.string.signature_recorder_name_community_pattern), Severity.MEDIUM, 50),
            NameRule(Regex("P2PCAM|NETCAM|YCC365", RegexOption.IGNORE_CASE), msg(R.string.signature_p2_p_camera_name_community_pattern), Severity.MEDIUM, 55),
            NameRule(Regex("^(HD|SD|FHD)[-_]?IPC", RegexOption.IGNORE_CASE), msg(R.string.signature_ipc_module_name_community_pattern), Severity.MEDIUM, 52),
            NameRule(Regex("(CAMERA|CAM)[-_][0-9A-Fa-f]{4}", RegexOption.IGNORE_CASE), msg(R.string.signature_cam_xxxx_name_community_pattern), Severity.MEDIUM, 46),
            NameRule(Regex("^(CAR[-_]?DVR|DASHCAM)", RegexOption.IGNORE_CASE), msg(R.string.signature_dashcam_network_community_pattern), Severity.MEDIUM, 45),

            // —— 智能家居：涂鸦的默认热点名是厂商文档确认的，但涂鸦不等于摄像头
            NameRule(
                Regex("^(SmartLife|TuyaSmart)", RegexOption.IGNORE_CASE),
                msg(R.string.signature_tuya_smartlife_xxxx_tuyasmart_setup_network),
                Severity.MEDIUM, 44,
            ),
            NameRule(Regex("^(Sonoff|Tuya)", RegexOption.IGNORE_CASE), msg(R.string.signature_smart_home_network_community_pattern), Severity.LOW, 20),
            NameRule(Regex("^ESP[-_]?(32|8266)", RegexOption.IGNORE_CASE), msg(R.string.signature_esp_diy_name_community_convention_no), Severity.LOW, 22),
            NameRule(Regex("(Mi|Xiaomi|Mijia|Redmi)[-_].*(cam|ipc)", RegexOption.IGNORE_CASE), msg(R.string.signature_xiaomi_ecosystem_camera_name_community_pattern), Severity.MEDIUM, 50),
            NameRule(Regex("(360|xiaoyi|yi)[-_]?(cam|home|ipc)", RegexOption.IGNORE_CASE), msg(R.string.signature_consumer_camera_name_community_pattern), Severity.MEDIUM, 45),
        )
    }

    // BLE 广播名

    val BLE_NAME_RULES: List<NameRule> by Localized {
        listOf(
            NameRule(Regex("v380", RegexOption.IGNORE_CASE), msg(R.string.signature_v380_camera), Severity.HIGH, 84),
            NameRule(
                Regex("hikvision|ezviz|dahua|imou|uniview|reolink|foscam|amcrest|tapo|wyze|wisenet", RegexOption.IGNORE_CASE),
                msg(R.string.signature_security_brand_device_name),
                Severity.HIGH, 86,
            ),
            NameRule(Regex("ipcam|ip_cam|ip-cam|p2pcam|netcam", RegexOption.IGNORE_CASE), msg(R.string.signature_ip_camera_name), Severity.HIGH, 78),
            NameRule(Regex("xmeye|xiongmai|gwelltimes|hisee|gw_ipc", RegexOption.IGNORE_CASE), msg(R.string.signature_low_cost_camera_platform_name), Severity.HIGH, 76),
            NameRule(
                Regex("lookcam|jxlcam|hdwificam|littlestars|v720|yoosee|srihome|carecam|cloudedge|meari|icam365", RegexOption.IGNORE_CASE),
                msg(R.string.signature_generic_or_mini_camera_brand),
                Severity.HIGH, 82,
            ),
            NameRule(
                Regex("^(DGO[ABCK]|[AB]CCQ|Nax_|GW_AP|Care-AP|@MC-)", RegexOption.IGNORE_CASE),
                msg(R.string.signature_common_mini_camera_setup_prefix),
                Severity.HIGH, 78,
            ),
            NameRule(Regex("(mini|micro|spy|hidden)[-_]?cam", RegexOption.IGNORE_CASE), msg(R.string.signature_mini_or_hidden_camera_name), Severity.HIGH, 88),
            NameRule(Regex("^(DVR|NVR)[-_]", RegexOption.IGNORE_CASE), msg(R.string.signature_recorder_name), Severity.HIGH, 70),
            NameRule(Regex("camera|cam[-_]", RegexOption.IGNORE_CASE), msg(R.string.signature_name_contains_camera_or_cam), Severity.MEDIUM, 52),
            NameRule(Regex("smartlife|tuya", RegexOption.IGNORE_CASE), msg(R.string.signature_tuya_smart_device), Severity.MEDIUM, 42),
            NameRule(Regex("^ESP", RegexOption.IGNORE_CASE), msg(R.string.signature_esp_module_broadcast_name_diy_convention), Severity.LOW, 24),
        )
    }

    // HTTP / RTSP 服务端横幅
    //
    // 基于公开厂商文档与常见设备 HTTP/RTSP 响应头标识独立编写的匹配规则。
    // 刻意排除了 GoAhead / Boa / thttpd / mini_httpd / nginx 等通用嵌入式服务端作为高置信度规则，
    // 避免在普通路由、打印机或 NAS 上产生高频误报。

    val BANNER_RULES: List<NameRule> by Localized {
        listOf(
            NameRule(
                Regex("hikvision-?webs|dnvrs-?webs|dvrdvs-?webs|app-?webs", RegexOption.IGNORE_CASE),
                msg(R.string.signature_hikvision_camera_nvr_http_service),
                Severity.HIGH, 88,
            ),
            NameRule(Regex("""realm="?hikvision""", RegexOption.IGNORE_CASE), msg(R.string.signature_hikvision_http_authentication_realm), Severity.HIGH, 86),
            NameRule(Regex("""dahua\s+rtsp\s+server""", RegexOption.IGNORE_CASE), msg(R.string.signature_dahua_rtsp_service), Severity.HIGH, 86),
            NameRule(Regex("uc-httpd", RegexOption.IGNORE_CASE), msg(R.string.signature_xiongmai_uc_httpd_service), Severity.HIGH, 78),
            NameRule(Regex("""netwave\s+ip\s+camera""", RegexOption.IGNORE_CASE), msg(R.string.signature_netwave_ip_camera_service), Severity.HIGH, 76),
            NameRule(Regex("h264dvr", RegexOption.IGNORE_CASE), msg(R.string.signature_h264_dvr_server), Severity.HIGH, 74),
            NameRule(Regex("""hipcam\s+realserver""", RegexOption.IGNORE_CASE), msg(R.string.signature_hipcam_realserver), Severity.HIGH, 72),
            NameRule(Regex("""jaws/1\.0""", RegexOption.IGNORE_CASE), msg(R.string.signature_jaws_recorder_web_service), Severity.HIGH, 72),
            NameRule(Regex("""vivotek\s+network\s+camera|^\s*network\s+camera""", RegexOption.IGNORE_CASE), msg(R.string.signature_vivotek_ip_camera), Severity.HIGH, 74),
            NameRule(Regex("""vcs-videojet|divar\s+web\s+client|bosch\s+security""", RegexOption.IGNORE_CASE), msg(R.string.signature_bosch_security_device), Severity.HIGH, 76),
            NameRule(Regex("onvif", RegexOption.IGNORE_CASE), msg(R.string.signature_onvif_protocol), Severity.HIGH, 82),
            NameRule(Regex("""(rtsp|rtsps)\s*server""", RegexOption.IGNORE_CASE), msg(R.string.signature_rtsp_server), Severity.HIGH, 70),
            NameRule(Regex("ipcam|ip[ _-]?camera|network[ _-]?camera", RegexOption.IGNORE_CASE), msg(R.string.signature_ip_camera_signature), Severity.HIGH, 80),
            NameRule(Regex("""^\s*axis|axis\s+communications""", RegexOption.IGNORE_CASE), msg(R.string.signature_axis_camera), Severity.HIGH, 68),
            NameRule(Regex("xiongmai|xmeye|netsurveillance", RegexOption.IGNORE_CASE), msg(R.string.signature_xiongmai_xmeye_server), Severity.HIGH, 82),
            NameRule(Regex("""ipcamera-http|ipcamera\s+http""", RegexOption.IGNORE_CASE), msg(R.string.signature_ipcamera_http_service), Severity.MEDIUM, 60),
            NameRule(Regex("""cross\s+web\s+server""", RegexOption.IGNORE_CASE), msg(R.string.signature_cross_dvr_web_service), Severity.MEDIUM, 58),
            NameRule(Regex("geohttpserver", RegexOption.IGNORE_CASE), msg(R.string.signature_geovision_http_service), Severity.MEDIUM, 56),
            NameRule(Regex("""camera\s+web\s+server|auther:\s*steven\s+wu""", RegexOption.IGNORE_CASE), msg(R.string.signature_camera_web_server), Severity.MEDIUM, 55),
            NameRule(Regex("sq-webcam", RegexOption.IGNORE_CASE), msg(R.string.signature_sq_webcam_service), Severity.MEDIUM, 55),
            NameRule(Regex("dvss-httpserver", RegexOption.IGNORE_CASE), msg(R.string.signature_dvss_httpserver_service), Severity.MEDIUM, 55),
            NameRule(Regex("""surveillance|video[ _-]?server|\bnvr\b|\bdvr\b""", RegexOption.IGNORE_CASE), msg(R.string.signature_surveillance_service), Severity.MEDIUM, 55),
            NameRule(Regex("gsoap", RegexOption.IGNORE_CASE), msg(R.string.signature_gsoap_common_onvif_implementation), Severity.MEDIUM, 45),
            // 常见视频监控 / NVR 服务端 Web 标题标识（不代表存在未经授权录像，需现场核实）
            NameRule(
                Regex("""blue\s*iris|zoneminder|shinobi|motioneye|frigate|webcamxp|yawcam""", RegexOption.IGNORE_CASE),
                msg(R.string.signature_surveillance_or_nvr_server_blue_iris),
                Severity.HIGH, 78,
            ),
            NameRule(Regex("""ivms-""", RegexOption.IGNORE_CASE), msg(R.string.signature_hikvision_ivms_client_or_platform), Severity.HIGH, 76),
            NameRule(Regex("""dvr\s+components\s+download""", RegexOption.IGNORE_CASE), msg(R.string.signature_legacy_dvr_web_component_download_page), Severity.HIGH, 74),
            NameRule(Regex("""hi35\d\d|hisilicon|hisi""", RegexOption.IGNORE_CASE), msg(R.string.signature_hisilicon_chip), Severity.MEDIUM, 46),
            NameRule(Regex("goahead", RegexOption.IGNORE_CASE), msg(R.string.signature_goahead_embedded_http_server_also_common), Severity.LOW, 20),
            NameRule(Regex("boa/", RegexOption.IGNORE_CASE), msg(R.string.signature_boa_embedded_http_server_generic), Severity.LOW, 18),
            NameRule(Regex("""upnp/1\.[01]""", RegexOption.IGNORE_CASE), msg(R.string.signature_upnp_embedded_device), Severity.INFO, 12),
        )
    }

    // BLE 厂商 ID / 服务 UUID

    /** 按 Bluetooth SIG Company Identifier 标注广播中声明的厂商。 */
    private val companies = Localized {
        mapOf(
            0x0E25 to CompanyId(msg(R.string.signature_hangzhou_hikvision), Severity.HIGH, 80),
            0x0D5B to CompanyId("Axis Communications", Severity.HIGH, 76),
            0x0C19 to CompanyId("Arlo Technologies", Severity.HIGH, 74),
            0x0870 to CompanyId("Wyze Labs", Severity.HIGH, 74),
            0x03D5 to CompanyId("Wyzelink Systems", Severity.MEDIUM, 50),
            0x07D0 to CompanyId(msg(R.string.signature_hangzhou_tuya), Severity.MEDIUM, 40),
            0x02A6 to CompanyId(msg(R.string.signature_robert_bosch_including_security_products), Severity.MEDIUM, 40),
            0x01B5 to CompanyId("Nest Labs", Severity.MEDIUM, 42),
            0x02E5 to CompanyId(msg(R.string.signature_espressif_ouis_widely_used_outside_cameras), Severity.MEDIUM, 34),
            0x010F to CompanyId(msg(R.string.signature_hisilicon_common_camera_chip), Severity.MEDIUM, 42),
            0x0B93 to CompanyId("Hangzhou BroadLink", Severity.LOW, 20),
            0x0BDE to CompanyId("Yale", Severity.LOW, 16),
            0x038F to CompanyId(msg(R.string.signature_xiaomi_company), Severity.LOW, 12),
            0x0171 to CompanyId(msg(R.string.signature_amazon_echo_ring_and_blink), Severity.LOW, 16),
            0x018E to CompanyId("Google LLC", Severity.INFO, 0),
            0x00E0 to CompanyId("Google", Severity.INFO, 0),
            0x02DE to CompanyId("Samsung SDS", Severity.INFO, 0),
            0x0446 to CompanyId("NETGEAR", Severity.INFO, 0),
            0x0EC5 to CompanyId(msg(R.string.signature_alibaba), Severity.INFO, 0),
            0x005D to CompanyId(msg(R.string.signature_realtek_network_adapters_and_modules), Severity.INFO, 0),
            0x004C to CompanyId("Apple", Severity.INFO, 0),
            0x0006 to CompanyId("Microsoft", Severity.INFO, 0),
            0x0075 to CompanyId("Samsung", Severity.INFO, 0),
        )
    }
    val BLE_COMPANIES: Map<Int, CompanyId> by companies

    /** 成员服务 UUID 指向登记厂商；设备类别仍需结合其他广播字段判断。 */
    data class ServiceUuid(val name: String, val severity: Severity, val confidence: Int, val src: String)

    val BLE_SERVICES: Map<String, ServiceUuid> by Localized {
        mapOf(
            "0000fd50" to ServiceUuid(msg(R.string.signature_tuya_service_uuid), Severity.MEDIUM, 45, SRC_DOC),
            "0000fd7b" to ServiceUuid(msg(R.string.signature_wyze_labs_member_service_uuid), Severity.HIGH, 62, msg(R.string.signature_bluetooth_sig_member_service_uuid)),
            "0000fd3a" to ServiceUuid(msg(R.string.signature_verkada_member_service_uuid_commercial_ip), Severity.HIGH, 70, msg(R.string.signature_bluetooth_sig_member_service_uuid)),
            "0000fd3b" to ServiceUuid(msg(R.string.signature_verkada_member_service_uuid_commercial_ip), Severity.HIGH, 70, msg(R.string.signature_bluetooth_sig_member_service_uuid)),
            "0000feaf" to ServiceUuid(msg(R.string.signature_nest_labs_member_service_uuid), Severity.MEDIUM, 50, msg(R.string.signature_bluetooth_sig_member_service_uuid)),
            "0000feb0" to ServiceUuid(msg(R.string.signature_nest_labs_member_service_uuid), Severity.MEDIUM, 50, SRC_OUI),
            "0000a201" to ServiceUuid(msg(R.string.signature_tuya_legacy_ble_setup_service_xa201), Severity.MEDIUM, 42, SRC_DOC),
        )
    }

    /** 厂商出厂默认局域网地址：只作为"旁证"，命中本身不构成结论 */
    val DEFAULT_IPS: Map<String, String> by Localized {
        mapOf(
            "192.168.1.108" to msg(R.string.signature_dahua_factory_ip),
            "192.168.1.13" to msg(R.string.signature_uniview_factory_ip),
            "192.168.1.10" to msg(R.string.signature_xiongmai_factory_ip),
            "192.168.0.123" to msg(R.string.signature_tvt_factory_ip),
            "192.168.0.20" to msg(R.string.signature_d_link_camera_factory_ip),
            "192.168.8.253" to msg(R.string.signature_hikvision_ap_mode_address),
        )
    }

    // RTSP 路径

    /** 用于匹配 RTSP 服务的已知路径。仅成功的 DESCRIBE 响应参与匹配。 */
    val RTSP_PATHS: List<Pair<String, String>> by Localized {
        listOf(
            "/Streaming/Channels/101" to msg(R.string.signature_hikvision_main_stream_official_docs),
            "/cam/realmonitor?channel=1&subtype=0" to msg(R.string.signature_dahua_main_stream_dahuawiki_go2_rtc),
            "/Preview_01_main" to msg(R.string.signature_reolink_main_stream_official_docs),
            "/media/video1" to msg(R.string.signature_uniview_main_stream_official_docs),
            "/videoMain" to msg(R.string.signature_foscam_main_stream_faq),
            "/axis-media/media.amp" to msg(R.string.signature_axis_media_path_developer_docs),
            "/stream1" to msg(R.string.signature_tp_link_tapo_main_stream_faq),
            "/h264Preview_01_main" to msg(R.string.signature_amcrest_reolink_oem_main_stream_amcrest),
            "/Streaming/Channels/102" to msg(R.string.signature_hikvision_substream_official_docs),
            "/ISAPI/Streaming/channels/101" to msg(R.string.signature_hikvision_isapi_channel_official_docs),
            "/mpeg4/1/media.amp" to msg(R.string.signature_axis_legacy_media_path_migration_guide),
            "/live/ch00_0" to msg(R.string.signature_v380_main_stream_firmware_analysis_and),
            "/live/ch00_1" to msg(R.string.signature_v380_substream_firmware_analysis_and_community),
            "/1/h264major" to msg(R.string.signature_srihome_sricam_main_stream_official_docs),
            "/onvif1" to msg(R.string.signature_generic_yoosee_main_stream_community),
            "/onvif2" to msg(R.string.signature_generic_yoosee_substream_community),
        )
    }

    // 端口

    val PORTS: Map<Int, PortFingerprint> by Localized {
        listOf(
            PortFingerprint(554, msg(R.string.signature_rtsp_video_port_open), Severity.HIGH, 68, msg(R.string.signature_common_on_cameras_and_recorders)),
            PortFingerprint(8554, msg(R.string.signature_alternate_rtsp_port_open), Severity.HIGH, 64, msg(R.string.signature_used_by_ip_cameras_and_streaming)),
            PortFingerprint(10554, msg(R.string.signature_rtsp_port_open_hikvision_default_with), Severity.HIGH, 70, msg(R.string.signature_hikvision_documents_as_the_default_rtsp)),
            PortFingerprint(37777, msg(R.string.signature_dahua_proprietary_port), Severity.HIGH, 86, msg(R.string.signature_dahua_nvr_ipc_sdk_port)),
            PortFingerprint(34567, msg(R.string.signature_xiongmai_proprietary_port), Severity.HIGH, 86, msg(R.string.signature_xmeye_dvr_ipc_dvrip_port)),
            PortFingerprint(32108, msg(R.string.signature_pppp_cs2_ilnkp2_p_discovery_port), Severity.HIGH, 82, msg(R.string.signature_used_by_mini_cameras_such_as), proto = "udp"),
            PortFingerprint(8899, msg(R.string.signature_xiongmai_web_onvif_port), Severity.MEDIUM, 52, msg(R.string.signature_alternate_xmeye_port)),
            PortFingerprint(8800, msg(R.string.signature_v380_macrovideo_local_streaming_port), Severity.MEDIUM, 54, msg(R.string.signature_used_by_v380_cameras_and_ordinary)),
            PortFingerprint(8000, msg(R.string.signature_hikvision_sdk_or_generic_web_port), Severity.MEDIUM, 42, msg(R.string.signature_default_commandport_reported_by_hikvision_sadp)),
            PortFingerprint(2020, msg(R.string.signature_onvif_tp_link_camera_port), Severity.MEDIUM, 46, msg(R.string.signature_tp_link_tapo_uses_this_port)),
            PortFingerprint(1935, msg(R.string.signature_rtmp_port_open), Severity.MEDIUM, 34, msg(R.string.signature_used_for_live_streaming_including_cameras)),
            PortFingerprint(23, msg(R.string.signature_telnet_open), Severity.LOW, 22, msg(R.string.signature_found_on_some_low_cost_cameras)),
            PortFingerprint(
                9527, msg(R.string.signature_xiongmai_debug_console_port), Severity.MEDIUM, 50,
                msg(R.string.signature_reported_on_xiongmai_devices_sec_consult),
            ),
            PortFingerprint(9898, msg(R.string.signature_yoosee_or_smart_gateway_port), Severity.LOW, 28, msg(R.string.signature_both_yoosee_cameras_and_aqara_gateways)),
            PortFingerprint(21, msg(R.string.signature_ftp_open), Severity.LOW, 16, msg(R.string.signature_some_cameras_back_up_recordings_over)),
            PortFingerprint(5000, msg(R.string.signature_upnp), Severity.LOW, 18, msg(R.string.signature_used_by_many_network_devices)),
            PortFingerprint(9000, msg(R.string.signature_alternate_management_port), Severity.LOW, 14, null),
        ).associateBy { it.port }
    }
}
