package com.glintwatch.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 纯函数测试。私网场景使用合成 RFC 1918 地址，非私网场景使用文档保留地址。所有断言均不发包。 */
class SecurityGuardrailsTest : LocalizedTest() {

    @Test
    fun subnetGuardrailBlocksPublicAndCrossSubnetTargets() {
        val sampleLan = Net.LocalNet(
            iface = "fixture0",
            ip = "10.200.0.34",
            prefixLen = 24,
            network = "10.200.0.0",
            hostCount = 256,
        )
        // 当前子网内合法目标
        assertTrue(Net.isValidLanProbeTarget("10.200.0.1", sampleLan))
        assertTrue(Net.isValidLanProbeTarget("10.200.0.200", sampleLan))

        // 本机、网络号、广播地址必须拒绝
        assertFalse(Net.isValidLanProbeTarget("10.200.0.34", sampleLan))
        assertFalse(Net.isValidLanProbeTarget("10.200.0.0", sampleLan))
        assertFalse(Net.isValidLanProbeTarget("10.200.0.255", sampleLan))

        // 跨子网私网、公网、回环、组播必须拒绝
        assertFalse(Net.isValidLanProbeTarget("10.200.1.10", sampleLan))
        assertFalse(Net.isValidLanProbeTarget("203.0.113.10", sampleLan))
        assertFalse(Net.isValidLanProbeTarget("127.0.0.1", sampleLan))
        assertFalse(Net.isValidLanProbeTarget("239.255.255.250", sampleLan))

        // 同一子网内的非私网地址也必须拒绝。
        val documentationNet = Net.LocalNet("fixture0", "192.0.2.10", 24, "192.0.2.0", 256)
        assertFalse(Net.isValidLanProbeTarget("192.0.2.20", documentationNet))

        // 更小子网（/28）同样严格收窄
        val smallLan = Net.LocalNet("fixture0", "172.31.254.18", 28, "172.31.254.16", 16)
        assertTrue(Net.isValidLanProbeTarget("172.31.254.17", smallLan))
        assertTrue(Net.isValidLanProbeTarget("172.31.254.30", smallLan))
        assertFalse(Net.isValidLanProbeTarget("172.31.254.31", smallLan)) // broadcast
        assertFalse(Net.isValidLanProbeTarget("172.31.254.33", smallLan)) // outside /28
    }

    @Test
    fun userBlacklistRuleDoesNotInflateIndependentRiskScore() {
        val userRuleHit = Finding(
            key = "lan:192.0.2.50",
            severity = Severity.HIGH,
            confidence = 96,
            title = "命中关注规则：测试路由器（192.0.2.50）",
            detail = "用户自定义规则命中",
            module = Modules.LAN,
            fromUserRule = true,
        )
        val summary = Score.overall(listOf(userRuleHit))
        assertEquals("用户自定义规则不应推高独立摄像头风险分", 0, summary.score)
        assertEquals(1, summary.topFindings.size)
        assertTrue(summary.detail.contains("关注名单"))

        // 即使独立强证据达到 65+，文案也应保持克制，不出现绝对化“存在明确威胁”
        val highFindings = listOf(
            Finding("k1", Severity.CRITICAL, 95, "线索1", "d", Modules.LAN),
            Finding("k2", Severity.HIGH, 90, "线索2", "d", Modules.LAN),
        )
        val highSummary = Score.overall(highFindings)
        assertTrue(highSummary.score >= 65)
        assertFalse(highSummary.label.contains("明确威胁"))
    }

    @Test
    fun emptyTcpProbeDoesNotCountAsConfirmedRtsp() {
        val emptyTcp = Net.Probe(host = "192.0.2.20", port = 554, open = true, firstLine = null)
        assertFalse(emptyTcp.hasRtspResponse)

        val httpOn554 = Net.Probe(host = "192.0.2.20", port = 554, open = true, firstLine = "HTTP/1.1 200 OK")
        assertFalse(httpOn554.hasRtspResponse)

        val realRtsp = Net.Probe(host = "192.0.2.20", port = 554, open = true, firstLine = "RTSP/1.0 200 OK")
        assertTrue(realRtsp.hasRtspResponse)
    }
}
