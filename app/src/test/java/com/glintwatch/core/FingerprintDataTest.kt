package com.glintwatch.core

import com.glintwatch.scan.LanScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 指纹库的回归测试：厂家 OUI（MAC 前三字节）来自公开注册表，后缀与热点样例均为合成数据 */
class FingerprintDataTest : LocalizedTest() {

    @Test
    fun ieeeVerifiedCameraVendorsAreKnown() {
        val expect = mapOf(
            "60:7e:a4" to "Imilab",
            "58:70:c6" to "Xiaoyi",
            "00:18:ae" to "TVT",
            "bc:51:6c" to "Tiandy",
            "ac:95:72" to "Jovision",
            "00:02:d1" to "Vivotek",
            "bc:51:fe" to "Swann",
        )
        for ((oui, vendor) in expect) {
            val mac = "$oui:00:00:01"
            val e = Fingerprint.lookupOui(mac)
            assertNotNull("$mac 应命中 $vendor", e)
            assertTrue("$mac → ${e!!.vendor}", e.vendor.contains(vendor, ignoreCase = true))
            assertEquals(Severity.HIGH, e.kind.risk)
        }
    }

    @Test
    fun unverifiedCommunityPrefixesAreNotIncluded() {
        // privacy-scanner 手工整理的 Foscam/Yi/Eufy 前缀：IEEE 未登记或属于无关公司
        for (p in listOf("c0:56:2d", "c8:d7:19", "00:8e:10", "e0:b9:e5", "00:1e:f2", "78:02:5e", "98:f1:b1", "78:c5:7d")) {
            assertNull("$p 不应在库里", OuiData.OUI[p])
        }
    }

    @Test
    fun mixedUseVendorsStayMediumConfidence() {
        val qihoo = OuiData.OUI["64:e1:72"]!!
        val milesight = OuiData.OUI["24:e1:24"]!!
        assertTrue(qihoo.confidence < 60)
        assertTrue(milesight.confidence < 60)
    }

    @Test
    fun nvrSoftwareBannersMatch() {
        for (t in listOf("Blue Iris Login", "ZoneMinder Console", "motionEye", "Frigate", "webcamXP 5", "iVMS-4200", "DVR Components Download")) {
            assertTrue("应命中：$t", Fingerprint.classifyBanner(t).any { it.severity == Severity.HIGH })
        }
        // 普通网页不应被这些规则误伤
        assertTrue(Fingerprint.classifyBanner("nginx/1.24.0 Welcome").none { it.severity == Severity.HIGH })
    }

    @Test
    fun bannerRegexEscapesWork() {
        // 回归：BANNER_RULES 曾因转义被写坏（\s、\b、引号）
        assertTrue(Fingerprint.classifyBanner("Dahua Rtsp Server").any { it.label.contains("Dahua RTSP") })
        assertTrue(Fingerprint.classifyBanner("Basic realm=\"Hikvision\"").any { it.label.contains("Hikvision HTTP") })
        assertFalse(Fingerprint.classifyBanner("jaws/1x0").any { it.label.contains("JAWS") })
    }

    @Test
    fun xiongmaiDebugPortIsDeepOnlyAndMedium() {
        val p = OuiData.PORTS[9527]!!
        assertEquals(Severity.MEDIUM, p.severity)
        assertTrue(9527 in LanScanner.DEEP_PORTS)
        assertFalse(9527 in LanScanner.QUICK_PORTS)
        assertTrue(8554 in LanScanner.QUICK_PORTS && 8899 in LanScanner.QUICK_PORTS)
    }

    @Test
    fun severityRankGrowsWithDanger() {
        // 回归：rank 曾被定义反了，INFO 命中被当成"疑似摄像头"
        val asc = listOf(Severity.INFO, Severity.LOW, Severity.MEDIUM, Severity.HIGH, Severity.CRITICAL)
        assertEquals(asc, asc.sortedBy { it.rank })
        assertFalse(Severity.INFO.rank >= Severity.HIGH.rank)
        assertFalse(Severity.LOW.rank >= Severity.HIGH.rank)
    }

    @Test
    fun dashcamHotspotWithHyphenMatches() {
        // 回归：连字符格式的行车记录仪热点名也应匹配（不能只认下划线）
        assertTrue(Fingerprint.classifySsid("CAR-DVR-1A2B").isNotEmpty())
        assertTrue(Fingerprint.classifySsid("CAR_DVR_1234").isNotEmpty())
    }

    @Test
    fun pinholeAndMiniCameraEcosystemsMatchWithoutFalsePositives() {
        // 针孔/A9/白牌迷你摄像头热点应命中 HIGH
        val positives = listOf(
            "Nax_000000000001",
            "DGOA_000000000002",
            "DGOC-00000003",
            "ACCQ-000004-ABCDE",
            "BCCQ000005ABCDE",
            "FTYC000006ABCDE",
            "BATE-000007-ABCDE",
            "TUT-000008-ABCDE",
            "GW_AP_000009",
            "Care-AP_0010",
            "@MC-000011",
            "IPC_000012",
        )
        for (ssid in positives) {
            assertTrue(
                "$ssid 应命中高危摄像头指纹",
                Fingerprint.classifySsid(ssid).any { it.severity == Severity.HIGH },
            )
        }
        // 普通家用/校园热点不应误报
        val negatives = listOf(
            "EXAMPLE_WIFI",
            "BATTERY_TEST",
            "EXAMPLE-NET-01",
            "EXAMPLE_5G",
            "EXAMPLE_DEVICE_0001",
            "EXAMPLE_PHONE",
            "TUTOR_WIFI",
        )
        for (ssid in negatives) {
            assertTrue(
                "$ssid 不应被判为摄像头",
                Fingerprint.classifySsid(ssid).none { it.severity.rank >= Severity.MEDIUM.rank },
            )
        }
    }

    @Test
    fun bekenAndHualaiOuiGradesAreRespected() {
        // Beken 为通用芯片模组，保持 MEDIUM/低置信度；华来为摄像机 ODM，归为 HIGH
        for (oui in listOf("c8:47:8c", "70:87:9e", "80:6d:de")) {
            val mac = "$oui:00:00:01"
            val e = Fingerprint.lookupOui(mac)
            assertNotNull("$mac 应命中 Beken", e)
            assertEquals(DeviceKind.IOT_CAM_CHIP, e!!.kind)
            assertTrue(e.confidence < 45)
        }
        for (oui in listOf("e4:aa:ec", "18:50:73")) {
            val mac = "$oui:00:00:01"
            val e = Fingerprint.lookupOui(mac)
            assertNotNull("$mac 应命中 HuaLai", e)
            assertEquals(Severity.HIGH, e!!.kind.risk)
        }
        assertEquals("udp", OuiData.PORTS[32108]?.proto)
    }
}
