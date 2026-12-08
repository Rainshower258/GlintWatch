package com.glintwatch.core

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

    private const val SRC_OUI = "IEEE OUI 注册表 MA-L（全量核验）"
    private const val SRC_DOC = "厂商文档/官方规范确认"
    private const val SRC_COMMUNITY = "社区经验规则（未获厂商文档确认）"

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
    private fun bulk(prefixes: String, vendor: String, kind: DeviceKind, conf: Int, src: String = SRC_OUI) =
        prefixes.split(',', '|').map { it.trim() }.filter { it.isNotEmpty() }
            .map { oui(it, vendor, kind, conf, src) }

    /** 前缀重复时，后加入的条目覆盖前一条，因此通用模组排在专用设备厂商之前。 */
    val OUI: Map<String, OuiEntry> = listOf(
        bulk(V_ESP, "Espressif 乐鑫 ESP32/ESP8266（360 个 OUI，非摄像头产品极多）", DeviceKind.IOT_CAM_CHIP, 34),
        bulk(V_BEKEN, "Beken 博通集成 BK7252/BK7231（A9 针孔与涂鸦系常用模组，非摄像头也用）", DeviceKind.IOT_CAM_CHIP, 36),
        bulk(V_TPLINK, "TP-Link（含 Tapo 摄像头，与路由器无法用 OUI 区分）", DeviceKind.IOT_DEVICE, 20),
        bulk(V_XIAOMI, "Xiaomi 小米生态（手机/路由/摄像机共用）", DeviceKind.IOT_DEVICE, 16),
        bulk(V_SOC, "摄像头 SoC 主控（仅线索，非摄像头产品也用）", DeviceKind.IOT_CAM_CHIP, 40),
        bulk(V_TUYA, "Tuya 涂鸦 / Smart Life 白牌（智能家居，含廉价摄像头）", DeviceKind.SMART_CAM, 58),
        bulk(V_QIHOO_IOT, "360 智能硬件（摄像机/门铃/扫地机等，非全是摄像头）", DeviceKind.SMART_CAM, 52),
        bulk(V_MILESIGHT, "Milesight 星纵物联（摄像机 + LoRaWAN 传感器）", DeviceKind.SMART_CAM, 50),
        bulk(V_HIK, "Hikvision 海康威视", DeviceKind.CAMERA, 88),
        bulk(V_EZVIZ, "EZVIZ 萤石（海康消费品牌）", DeviceKind.SMART_CAM, 86),
        bulk(V_DAHUA, "Dahua 大华（含浙江大华智联）", DeviceKind.CAMERA, 88),
        bulk(V_IMOU, "Imou 乐橙（登记名 Hangzhou Huacheng Network）", DeviceKind.SMART_CAM, 84),
        bulk(V_UNV, "Uniview 宇视", DeviceKind.CAMERA, 84),
        bulk(V_AXIS, "Axis Communications", DeviceKind.CAMERA, 86),
        bulk(V_BOSCH, "Bosch Security Systems（安防，非汽车电子）", DeviceKind.CAMERA, 84),
        bulk(V_HANWHA, "Hanwha / Samsung Techwin (Wisenet)", DeviceKind.CAMERA, 82),
        bulk(V_REOLINK, "Reolink", DeviceKind.SMART_CAM, 84),
        bulk(V_AMCREST, "Amcrest（大华代工）", DeviceKind.SMART_CAM, 80),
        bulk(V_WYZE, "Wyze Labs", DeviceKind.SMART_CAM, 82),
        bulk(V_RING, "Ring (Amazon)", DeviceKind.SMART_CAM, 80),
        bulk(V_BLINK, "Blink (Amazon)", DeviceKind.SMART_CAM, 80),
        bulk(V_ARLO, "Arlo Technologies", DeviceKind.SMART_CAM, 80),
        bulk(V_NEST, "Nest Labs", DeviceKind.SMART_CAM, 74),
        bulk(V_IMILAB, "Imilab 创米（米家/小白摄像机）", DeviceKind.SMART_CAM, 82),
        bulk(V_HUALAI, "HuaLai 天津华来（小方/大方/Wyze 摄像机 ODM）", DeviceKind.SMART_CAM, 78),
        bulk(V_XIAOYI, "小蚁 Shanghai Xiaoyi（小蚁摄像机）", DeviceKind.SMART_CAM, 78),
        bulk(V_TVT, "TVT 同为数码（安防监控）", DeviceKind.CAMERA, 84),
        bulk(V_TIANDY, "Tiandy 天地伟业", DeviceKind.CAMERA, 84),
        bulk(V_JOVISION, "Jovision 中维世纪", DeviceKind.CAMERA, 82),
        bulk(V_SUNELL, "Sunell 景阳", DeviceKind.CAMERA, 82),
        bulk(V_RAYSHARP, "Zhuhai Raysharp（DVR/NVR 代工）", DeviceKind.NVR_DVR, 80),
        bulk(V_VIVOTEK, "Vivotek 晶睿", DeviceKind.CAMERA, 84),
        bulk(V_MOBOTIX, "Mobotix", DeviceKind.CAMERA, 84),
        bulk(V_LOREX, "Lorex", DeviceKind.CAMERA, 82),
        bulk(V_SWANN, "Swann", DeviceKind.CAMERA, 82),
        bulk(V_NANIT, "Nanit 婴儿监视器（带摄像头）", DeviceKind.SMART_CAM, 80),
    ).flatten().toMap()

    // AP SSID

    val SSID_RULES: List<NameRule> = listOf(
        // —— 厂商文档确认过默认热点名的（强证据）
        NameRule(
            Regex("^Wlan-[0-9A-Za-z]{4,}", RegexOption.IGNORE_CASE),
            "Hikvision AP 模式热点 Wlan-<序列号>",
            Severity.HIGH, 88,
        ),
        NameRule(Regex("^Hik-[0-9A-Za-z]{4,}", RegexOption.IGNORE_CASE), "Hikvision AP 模式热点 Hik-<序列号>", Severity.HIGH, 86),
        NameRule(
            Regex("^IPCAM-[0-9A-Za-z]{4,}", RegexOption.IGNORE_CASE),
            "IPCAM-xxxxxx 常见网络摄像机配网热点（单一来源，需现场核实）",
            Severity.HIGH, 78,
        ),
        NameRule(
            Regex("^GW_IPC", RegexOption.IGNORE_CASE),
            "GW_IPC 常见网络摄像机配网热点（单一来源，需现场核实）",
            Severity.HIGH, 76,
        ),
        NameRule(
            Regex("^GW_AP[_-]?[0-9A-Za-z]{4,}", RegexOption.IGNORE_CASE),
            "Yoosee / Gwelltimes 默认配网热点 GW_AP_xxxxxx（厂商手册确认）",
            Severity.HIGH, 80,
        ),
        // —— 常见廉价针孔/A9/X5 迷你摄像头白牌生态（逆向项目 a9-v720 / A9_PPPP / DEEFRAG/A9 + 厂商手册核验）
        // 刻意不收过短易撞词前缀（如 AI... / F... / G... / 无 UID 结构的 BAT...）
        NameRule(
            Regex("^Nax_[0-9A-Fa-f]{8,16}$", RegexOption.IGNORE_CASE),
            "V720 / Naxclow（常见 A9 迷你针孔方案）默认热点 Nax_<MAC/ID>",
            Severity.HIGH, 82,
        ),
        NameRule(
            Regex("^DGO[ABCK][-_]?[0-9A-Za-z]{6,}$", RegexOption.IGNORE_CASE),
            "HDWifiCamPro / 365Cam（A9 PPPP 针孔方案）默认热点 DGOA/B/C/K",
            Severity.HIGH, 80,
        ),
        NameRule(
            Regex("^[AB]CCQ[-_]?[0-9A-Za-z-]{6,}$", RegexOption.IGNORE_CASE),
            "Little Stars / JXLCam（常见迷你针孔方案）默认热点 ACCQ/BCCQ",
            Severity.HIGH, 80,
        ),
        NameRule(
            Regex("^(FTYC|BATE)[-_]?[0-9]{5,8}[-_]?[A-Za-z]{4,6}$", RegexOption.IGNORE_CASE),
            "PPPP / iLnkP2P 迷你摄像头 UID 热点（FTYC/BATE 格式）",
            Severity.HIGH, 78,
        ),
        NameRule(
            Regex("^TUT-[0-9]{5,8}-[A-Za-z]{4,6}$", RegexOption.IGNORE_CASE),
            "LookCam 迷你摄像头默认 UID 热点 TUT-xxxxxx-xxxxx（厂商手册）",
            Severity.HIGH, 76,
        ),
        NameRule(
            Regex("^Care-AP[-_]?[0-9A-Za-z]*$", RegexOption.IGNORE_CASE),
            "CareCam / CareCam Pro 默认热点 Care-AP（厂商手册）",
            Severity.HIGH, 78,
        ),
        NameRule(
            Regex("^@MC-[0-9A-Za-z]{4,}$", RegexOption.IGNORE_CASE),
            "O-KAM / O-KAM Pro 摄像头默认热点 @MC-xxxxxx（厂商手册）",
            Severity.HIGH, 76,
        ),
        NameRule(
            Regex("^IPC_[0-9]{5,10}$", RegexOption.IGNORE_CASE),
            "SriHome / Sricam 摄像头默认热点 IPC_xxxxxx（厂商手册）",
            Severity.HIGH, 74,
        ),
        NameRule(
            Regex("^Hisee[0-9A-Za-z]*", RegexOption.IGNORE_CASE),
            "Hisee 摄像头热点（单一来源，注意没有下划线）",
            Severity.HIGH, 72,
        ),
        NameRule(
            Regex("^MV[0-9]{6,8}$", RegexOption.IGNORE_CASE),
            "V380/XiongMai 官方热点 MV########（单一来源）",
            Severity.HIGH, 74,
        ),
        NameRule(
            Regex("^(TP-LINK_IPC|Tapo_Cam_|Tapo_[0-9A-Fa-f]{4})", RegexOption.IGNORE_CASE),
            "TP-Link Tapo / IPC 摄像头热点",
            Severity.HIGH, 84,
        ),
        NameRule(
            Regex("^wyze_(camera|station)", RegexOption.IGNORE_CASE),
            "Wyze 旅行模式热点 wyze_camera_xxx（单一来源）",
            Severity.HIGH, 72,
        ),
        NameRule(
            Regex("^(Fosbaby_|C[12]_[0-9A-Za-z]{3,})", RegexOption.IGNORE_CASE),
            "Foscam 摄像头热点（Foscam FAQ：热点名即型号名）",
            Severity.MEDIUM, 62,
        ),

        // —— 名称里直接带品牌/敏感词：与"默认热点"无关，命中就是强证据
        NameRule(
            Regex("hikvision|ezviz|dahua|imou|uniview|reolink|foscam|amcrest|wisenet|hanwha|tapo|wyze|axis", RegexOption.IGNORE_CASE),
            "SSID 中直接出现安防品牌名",
            Severity.HIGH, 86,
        ),
        NameRule(
            Regex("wificam|wifi_cam|wifi-cam|minicam|mini_cam|spycam|spy_cam|hidden_?cam|pinhole", RegexOption.IGNORE_CASE),
            "SSID 含隐蔽/迷你摄像头常见词",
            Severity.HIGH, 88,
        ),
        NameRule(
            Regex("lookcam|jxlcam|hdwificam|littlestars|v720|yoosee|srihome|carecam|icam365", RegexOption.IGNORE_CASE),
            "SSID 中出现常见白牌/迷你摄像头生态名",
            Severity.HIGH, 82,
        ),
        NameRule(
            Regex("^(MEARI|CloudEdge|CLOUDCAM)[-_][0-9A-Za-z]{4,}", RegexOption.IGNORE_CASE),
            "Meari / CloudEdge / iCam365 配网热点（厂商手册/社区核验）",
            Severity.MEDIUM, 62,
        ),

        // —— 社区经验规则：保留但降级并明确标注
        NameRule(
            Regex("^IPCAM", RegexOption.IGNORE_CASE),
            "IPCAM 前缀（下划线形式未经厂商确认，属社区命名）",
            Severity.MEDIUM, 48,
        ),
        NameRule(
            Regex("^(V380|MV)", RegexOption.IGNORE_CASE),
            "V380 系列命名（V380_xxxx 形式为社区经验）",
            Severity.LOW, 40,
        ),
        NameRule(Regex("^(XM[-_]|XMEYE)", RegexOption.IGNORE_CASE), "雄迈 XMeye 式命名（社区经验）", Severity.LOW, 42),
        NameRule(Regex("^(DVR|NVR|XVR)[-_]", RegexOption.IGNORE_CASE), "录像机式命名（社区经验）", Severity.MEDIUM, 50),
        NameRule(Regex("P2PCAM|NETCAM|YCC365", RegexOption.IGNORE_CASE), "P2P 摄像头式命名（社区经验）", Severity.MEDIUM, 55),
        NameRule(Regex("^(HD|SD|FHD)[-_]?IPC", RegexOption.IGNORE_CASE), "IPC 模组式命名（社区经验）", Severity.MEDIUM, 52),
        NameRule(Regex("(CAMERA|CAM)[-_][0-9A-Fa-f]{4}", RegexOption.IGNORE_CASE), "CAM-XXXX 式命名（社区经验）", Severity.MEDIUM, 46),
        NameRule(Regex("^(CAR[-_]?DVR|DASHCAM)", RegexOption.IGNORE_CASE), "行车记录仪热点（社区经验）", Severity.MEDIUM, 45),

        // —— 智能家居：涂鸦的默认热点名是厂商文档确认的，但涂鸦不等于摄像头
        NameRule(
            Regex("^(SmartLife|TuyaSmart)", RegexOption.IGNORE_CASE),
            "Tuya 官方默认热点 SmartLife-XXXX / TuyaSmart（涂鸦≠摄像头）",
            Severity.MEDIUM, 44,
        ),
        NameRule(Regex("^(Sonoff|Tuya)", RegexOption.IGNORE_CASE), "智能家居默认热点（社区经验）", Severity.LOW, 20),
        NameRule(Regex("^ESP[-_]?(32|8266)", RegexOption.IGNORE_CASE), "ESP DIY 命名（ESP 官方无默认 SSID，纯社区约定）", Severity.LOW, 22),
        NameRule(Regex("(Mi|Xiaomi|Mijia|Redmi)[-_].*(cam|ipc)", RegexOption.IGNORE_CASE), "小米生态摄像头式命名（社区经验）", Severity.MEDIUM, 50),
        NameRule(Regex("(360|xiaoyi|yi)[-_]?(cam|home|ipc)", RegexOption.IGNORE_CASE), "消费级摄像头式命名（社区经验）", Severity.MEDIUM, 45),
    )

    // BLE 广播名

    val BLE_NAME_RULES: List<NameRule> = listOf(
        NameRule(Regex("v380", RegexOption.IGNORE_CASE), "V380 摄像头", Severity.HIGH, 84),
        NameRule(
            Regex("hikvision|ezviz|dahua|imou|uniview|reolink|foscam|amcrest|tapo|wyze|wisenet", RegexOption.IGNORE_CASE),
            "安防品牌设备名",
            Severity.HIGH, 86,
        ),
        NameRule(Regex("ipcam|ip_cam|ip-cam|p2pcam|netcam", RegexOption.IGNORE_CASE), "IP 摄像头命名", Severity.HIGH, 78),
        NameRule(Regex("xmeye|xiongmai|gwelltimes|hisee|gw_ipc", RegexOption.IGNORE_CASE), "低成本摄像头方案命名", Severity.HIGH, 76),
        NameRule(
            Regex("lookcam|jxlcam|hdwificam|littlestars|v720|yoosee|srihome|carecam|cloudedge|meari|icam365", RegexOption.IGNORE_CASE),
            "常见白牌/迷你摄像头生态名",
            Severity.HIGH, 82,
        ),
        NameRule(
            Regex("^(DGO[ABCK]|[AB]CCQ|Nax_|GW_AP|Care-AP|@MC-)", RegexOption.IGNORE_CASE),
            "常见迷你摄像头配网广播前缀",
            Severity.HIGH, 78,
        ),
        NameRule(Regex("(mini|micro|spy|hidden)[-_]?cam", RegexOption.IGNORE_CASE), "迷你/隐蔽摄像头命名", Severity.HIGH, 88),
        NameRule(Regex("^(DVR|NVR)[-_]", RegexOption.IGNORE_CASE), "录像机命名", Severity.HIGH, 70),
        NameRule(Regex("camera|cam[-_]", RegexOption.IGNORE_CASE), "名称含 camera/cam", Severity.MEDIUM, 52),
        NameRule(Regex("smartlife|tuya", RegexOption.IGNORE_CASE), "涂鸦智能设备", Severity.MEDIUM, 42),
        NameRule(Regex("^ESP", RegexOption.IGNORE_CASE), "ESP 模组广播名（DIY 约定）", Severity.LOW, 24),
    )

    // HTTP / RTSP 服务端横幅
    //
    // 基于公开厂商文档与常见设备 HTTP/RTSP 响应头标识独立编写的匹配规则。
    // 刻意排除了 GoAhead / Boa / thttpd / mini_httpd / nginx 等通用嵌入式服务端作为高置信度规则，
    // 避免在普通路由、打印机或 NAS 上产生高频误报。

    val BANNER_RULES: List<NameRule> = listOf(
        NameRule(
            Regex("hikvision-?webs|dnvrs-?webs|dvrdvs-?webs|app-?webs", RegexOption.IGNORE_CASE),
            "Hikvision 摄像机/NVR HTTP 服务标识",
            Severity.HIGH, 88,
        ),
        NameRule(Regex("""realm="?hikvision""", RegexOption.IGNORE_CASE), "Hikvision HTTP 认证域标识", Severity.HIGH, 86),
        NameRule(Regex("""dahua\s+rtsp\s+server""", RegexOption.IGNORE_CASE), "Dahua RTSP 服务标识", Severity.HIGH, 86),
        NameRule(Regex("uc-httpd", RegexOption.IGNORE_CASE), "XiongMai uc-httpd 服务标识", Severity.HIGH, 78),
        NameRule(Regex("""netwave\s+ip\s+camera""", RegexOption.IGNORE_CASE), "Netwave IP 摄像机服务标识", Severity.HIGH, 76),
        NameRule(Regex("h264dvr", RegexOption.IGNORE_CASE), "H264DVR 服务端标识", Severity.HIGH, 74),
        NameRule(Regex("""hipcam\s+realserver""", RegexOption.IGNORE_CASE), "Hipcam RealServer 服务标识", Severity.HIGH, 72),
        NameRule(Regex("""jaws/1\.0""", RegexOption.IGNORE_CASE), "JAWS/1.0 录像机 Web 服务标识", Severity.HIGH, 72),
        NameRule(Regex("""vivotek\s+network\s+camera|^\s*network\s+camera""", RegexOption.IGNORE_CASE), "Vivotek 网络摄像机标识", Severity.HIGH, 74),
        NameRule(Regex("""vcs-videojet|divar\s+web\s+client|bosch\s+security""", RegexOption.IGNORE_CASE), "Bosch 安防设备标识", Severity.HIGH, 76),
        NameRule(Regex("onvif", RegexOption.IGNORE_CASE), "ONVIF 协议", Severity.HIGH, 82),
        NameRule(Regex("""(rtsp|rtsps)\s*server""", RegexOption.IGNORE_CASE), "RTSP 服务端标识", Severity.HIGH, 70),
        NameRule(Regex("ipcam|ip[ _-]?camera|network[ _-]?camera", RegexOption.IGNORE_CASE), "IP 摄像头标识", Severity.HIGH, 80),
        NameRule(Regex("""^\s*axis|axis\s+communications""", RegexOption.IGNORE_CASE), "Axis 摄像头", Severity.HIGH, 68),
        NameRule(Regex("xiongmai|xmeye|netsurveillance", RegexOption.IGNORE_CASE), "雄迈/XMeye 服务端标识", Severity.HIGH, 82),
        NameRule(Regex("""ipcamera-http|ipcamera\s+http""", RegexOption.IGNORE_CASE), "IPCamera HTTP 服务标识", Severity.MEDIUM, 60),
        NameRule(Regex("""cross\s+web\s+server""", RegexOption.IGNORE_CASE), "Cross DVR Web 服务标识", Severity.MEDIUM, 58),
        NameRule(Regex("geohttpserver", RegexOption.IGNORE_CASE), "GeoVision HTTP 服务标识", Severity.MEDIUM, 56),
        NameRule(Regex("""camera\s+web\s+server|auther:\s*steven\s+wu""", RegexOption.IGNORE_CASE), "Camera Web Server 服务标识", Severity.MEDIUM, 55),
        NameRule(Regex("sq-webcam", RegexOption.IGNORE_CASE), "SQ-WEBCAM 服务标识", Severity.MEDIUM, 55),
        NameRule(Regex("dvss-httpserver", RegexOption.IGNORE_CASE), "DVSS-HttpServer 服务标识", Severity.MEDIUM, 55),
        NameRule(Regex("""surveillance|video[ _-]?server|\bnvr\b|\bdvr\b""", RegexOption.IGNORE_CASE), "监控服务标识", Severity.MEDIUM, 55),
        NameRule(Regex("gsoap", RegexOption.IGNORE_CASE), "gSOAP（ONVIF 实现常用）", Severity.MEDIUM, 45),
        // 常见视频监控 / NVR 服务端 Web 标题标识（不代表存在未经授权录像，需现场核实）
        NameRule(
            Regex("""blue\s*iris|zoneminder|shinobi|motioneye|frigate|webcamxp|yawcam""", RegexOption.IGNORE_CASE),
            "监控/NVR 服务端（Blue Iris/ZoneMinder/Shinobi/motionEye/Frigate/webcamXP/Yawcam）",
            Severity.HIGH, 78,
        ),
        NameRule(Regex("""ivms-""", RegexOption.IGNORE_CASE), "海康 iVMS 客户端/平台", Severity.HIGH, 76),
        NameRule(Regex("""dvr\s+components\s+download""", RegexOption.IGNORE_CASE), "DVR 网页控件下载页（老式录像机）", Severity.HIGH, 74),
        NameRule(Regex("""hi35\d\d|hisilicon|hisi""", RegexOption.IGNORE_CASE), "海思主控标识", Severity.MEDIUM, 46),
        NameRule(Regex("goahead", RegexOption.IGNORE_CASE), "GoAhead 嵌入式 httpd（路由/iDRAC 等也大量使用，仅作旁证）", Severity.LOW, 20),
        NameRule(Regex("boa/", RegexOption.IGNORE_CASE), "Boa 嵌入式 httpd（不指向摄像头）", Severity.LOW, 18),
        NameRule(Regex("""upnp/1\.[01]""", RegexOption.IGNORE_CASE), "UPnP 嵌入式设备", Severity.INFO, 12),
    )

    // BLE 厂商 ID / 服务 UUID

    /** 按 Bluetooth SIG Company Identifier 标注广播中声明的厂商。 */
    val BLE_COMPANIES: Map<Int, CompanyId> = mapOf(
        0x0E25 to CompanyId("Hangzhou Hikvision 海康威视", Severity.HIGH, 80),
        0x0D5B to CompanyId("Axis Communications", Severity.HIGH, 76),
        0x0C19 to CompanyId("Arlo Technologies", Severity.HIGH, 74),
        0x0870 to CompanyId("Wyze Labs", Severity.HIGH, 74),
        0x03D5 to CompanyId("Wyzelink Systems", Severity.MEDIUM, 50),
        0x07D0 to CompanyId("Hangzhou Tuya 涂鸦", Severity.MEDIUM, 40),
        0x02A6 to CompanyId("Robert Bosch（含安防）", Severity.MEDIUM, 40),
        0x01B5 to CompanyId("Nest Labs", Severity.MEDIUM, 42),
        0x02E5 to CompanyId("Espressif 乐鑫（360 个 OUI，非摄像头产品也大量使用）", Severity.MEDIUM, 34),
        0x010F to CompanyId("HiSilicon 海思（摄像头主控常见）", Severity.MEDIUM, 42),
        0x0B93 to CompanyId("Hangzhou BroadLink", Severity.LOW, 20),
        0x0BDE to CompanyId("Yale", Severity.LOW, 16),
        0x038F to CompanyId("Xiaomi 小米（手机/路由/摄像机共用）", Severity.LOW, 12),
        0x0171 to CompanyId("Amazon（Echo/Ring/Blink 共用）", Severity.LOW, 16),
        0x018E to CompanyId("Google LLC", Severity.INFO, 0),
        0x00E0 to CompanyId("Google", Severity.INFO, 0),
        0x02DE to CompanyId("Samsung SDS", Severity.INFO, 0),
        0x0446 to CompanyId("NETGEAR", Severity.INFO, 0),
        0x0EC5 to CompanyId("Alibaba 阿里巴巴", Severity.INFO, 0),
        0x005D to CompanyId("Realtek 瑞昱（网卡/模组通用）", Severity.INFO, 0),
        0x004C to CompanyId("Apple", Severity.INFO, 0),
        0x0006 to CompanyId("Microsoft", Severity.INFO, 0),
        0x0075 to CompanyId("Samsung", Severity.INFO, 0),
    )

    /** 成员服务 UUID 指向登记厂商；设备类别仍需结合其他广播字段判断。 */
    data class ServiceUuid(val name: String, val severity: Severity, val confidence: Int, val src: String)

    val BLE_SERVICES: Map<String, ServiceUuid> = mapOf(
        "0000fd50" to ServiceUuid("Tuya 涂鸦专用服务 UUID", Severity.MEDIUM, 45, SRC_DOC),
        "0000fd7b" to ServiceUuid("Wyze Labs 成员服务 UUID", Severity.HIGH, 62, "Bluetooth SIG 成员服务 UUID"),
        "0000fd3a" to ServiceUuid("Verkada（商用 IP 摄像机）成员服务 UUID", Severity.HIGH, 70, "Bluetooth SIG 成员服务 UUID"),
        "0000fd3b" to ServiceUuid("Verkada（商用 IP 摄像机）成员服务 UUID", Severity.HIGH, 70, "Bluetooth SIG 成员服务 UUID"),
        "0000feaf" to ServiceUuid("Nest Labs 成员服务 UUID", Severity.MEDIUM, 50, "Bluetooth SIG 成员服务 UUID"),
        "0000feb0" to ServiceUuid("Nest Labs 成员服务 UUID", Severity.MEDIUM, 50, SRC_OUI),
        "0000a201" to ServiceUuid("Tuya 旧版 BLE 配网服务 0xA201", Severity.MEDIUM, 42, SRC_DOC),
    )

    /** 厂商出厂默认局域网地址：只作为"旁证"，命中本身不构成结论 */
    val DEFAULT_IPS: Map<String, String> = mapOf(
        "192.168.1.108" to "Dahua 大华出厂默认地址",
        "192.168.1.13" to "Uniview 宇视出厂默认地址",
        "192.168.1.10" to "XiongMai 雄迈出厂默认地址",
        "192.168.0.123" to "TVT 天视通出厂默认地址",
        "192.168.0.20" to "D-Link 摄像头出厂默认地址",
        "192.168.8.253" to "Hikvision AP 模式热点地址",
    )

    // RTSP 路径

    /** 用于匹配 RTSP 服务的已知路径。仅成功的 DESCRIBE 响应参与匹配。 */
    val RTSP_PATHS: List<Pair<String, String>> = listOf(
        "/Streaming/Channels/101" to "Hikvision 主码流（官方文档）",
        "/cam/realmonitor?channel=1&subtype=0" to "Dahua 主码流（dahuawiki / go2rtc）",
        "/Preview_01_main" to "Reolink 主码流（Reolink 官方文档）",
        "/media/video1" to "Uniview 主码流（官方文档）",
        "/videoMain" to "Foscam 主码流（Foscam FAQ）",
        "/axis-media/media.amp" to "Axis 媒体路径（Axis 开发者文档）",
        "/stream1" to "TP-Link Tapo 主码流（TP-Link FAQ）",
        "/h264Preview_01_main" to "Amcrest / Reolink OEM 主码流（Amcrest 文档）",
        "/Streaming/Channels/102" to "Hikvision 子码流（官方文档）",
        "/ISAPI/Streaming/channels/101" to "Hikvision ISAPI 通道（官方文档）",
        "/mpeg4/1/media.amp" to "Axis 旧固件媒体路径（Axis 迁移指南）",
        "/live/ch00_0" to "V380 主码流（固件逆向/社区）",
        "/live/ch00_1" to "V380 子码流（固件逆向/社区）",
        "/1/h264major" to "SriHome / Sricam 主码流（官方文档）",
        "/onvif1" to "通用/YOOSEE 主码流（社区）",
        "/onvif2" to "通用/YOOSEE 子码流（社区）",
    )

    // 端口

    val PORTS: Map<Int, PortFingerprint> = listOf(
        PortFingerprint(554, "RTSP 视频流端口开放", Severity.HIGH, 68, "摄像头/录像机最典型的端口"),
        PortFingerprint(8554, "RTSP 备用端口开放", Severity.HIGH, 64, "常见于 IP 摄像头与流媒体服务"),
        PortFingerprint(10554, "RTSP 端口开放（海康开启鉴权后的默认值）", Severity.HIGH, 70, "Hikvision 官方文档：启用鉴权后默认 RTSP 端口改为 10554"),
        PortFingerprint(37777, "大华 Dahua 私有端口", Severity.HIGH, 86, "Dahua NVR/IPC 的 SDK 端口"),
        PortFingerprint(34567, "雄迈 XiongMai 私有端口", Severity.HIGH, 86, "XMeye 方案 DVR/IPC 的 DVRIP 端口"),
        PortFingerprint(32108, "PPPP / CS2 / iLnkP2P 摄像头发现端口", Severity.HIGH, 82, "A9/LookCam/HDWifiCamPro/Little Stars 等迷你摄像头局域网发现端口", proto = "udp"),
        PortFingerprint(8899, "雄迈 XiongMai Web/ONVIF 端口", Severity.MEDIUM, 52, "XMeye 方案的备用端口"),
        PortFingerprint(8800, "V380 / MacroVideo 本地流媒体端口", Severity.MEDIUM, 54, "V380 摄像头私有流控端口（部分普通 Web 服务也用 8800，需结合其它证据）"),
        PortFingerprint(8000, "海康 SDK / 通用 Web 端口", Severity.MEDIUM, 42, "Hikvision SADP 上报的 CommandPort 默认即 8000"),
        PortFingerprint(2020, "ONVIF/TP-Link 摄像头服务端口", Severity.MEDIUM, 46, "TP-Link Tapo 等把 ONVIF 放在 2020（TP-Link FAQ）"),
        PortFingerprint(1935, "RTMP 端口开放", Severity.MEDIUM, 34, "直播推流，也可能是摄像头"),
        PortFingerprint(23, "Telnet 开放", Severity.LOW, 22, "廉价摄像头/路由器常留后门"),
        PortFingerprint(
            9527, "雄迈调试控制台端口", Severity.MEDIUM, 50,
            "XiongMai 设备的硬编码口令调试口（SEC Consult 2018、CVE-2021-41506）；前端开发服务器也常用 9527，需结合其它证据",
        ),
        PortFingerprint(9898, "Yoosee / 智能网关本地通信端口", Severity.LOW, 28, "Yoosee 摄像头与 Aqara 网关均可能使用 9898，仅作旁证"),
        PortFingerprint(21, "FTP 开放", Severity.LOW, 16, "部分摄像头用它备份录像"),
        PortFingerprint(5000, "UPnP/厂商发现端口", Severity.LOW, 18, "大量网络设备使用"),
        PortFingerprint(9000, "备用管理端口", Severity.LOW, 14, null),
    ).associateBy { it.port }
}
