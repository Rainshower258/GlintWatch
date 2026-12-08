package com.glintwatch.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 私有发现协议解析器的对抗测试（含截断、长度溢出、随机噪音、标准/变体 UID）。
 */
class VendorProbeTest {

    private fun buildPpppPunch(payload: ByteArray, declaredLen: Int = payload.size): ByteArray {
        val out = ByteArray(4 + payload.size)
        out[0] = 0xF1.toByte()
        out[1] = 0x41.toByte()
        out[2] = ((declaredLen shr 8) and 0xFF).toByte()
        out[3] = (declaredLen and 0xFF).toByte()
        payload.copyInto(out, 4)
        return out
    }

    @Test
    fun parsesStandardAsciiPpppPunchUid() {
        // 合成 UID，仅用于验证字段边界。
        val rawUid = "TEST-000000-ZZZZZ\u0000\u0000\u0000".toByteArray(Charsets.US_ASCII)
        val pkt = buildPpppPunch(rawUid)
        val uid = VendorProbe.parsePpppPunch(pkt)
        assertEquals("TEST-000000-ZZZZZ", uid)
    }

    @Test
    fun parsesSegmentedBinaryPpppPunch20ByteBlock() {
        // prefix(8B ASCII + NUL) + serial(4B binary) + check(8B ASCII + NUL)
        val body = ByteArray(20)
        "TEST".toByteArray().copyInto(body, 0)
        body[8] = 0x00; body[9] = 0x01; body[10] = 0x23; body[11] = 0x45
        "ABCDE".toByteArray().copyInto(body, 12)
        val uid = VendorProbe.parsePpppPunch(buildPpppPunch(body))
        assertNotNull(uid)
        assertTrue("应提取出前缀与校验段：$uid", uid!!.contains("TEST") && uid.contains("ABCDE"))
    }

    @Test
    fun rejectsMalformedTruncatedAndRandomPackets() {
        // 空包 / 过短
        assertNull(VendorProbe.parsePpppPunch(byteArrayOf()))
        assertNull(VendorProbe.parsePpppPunch(byteArrayOf(0xF1.toByte(), 0x41, 0x00, 0x04)))
        // 错误魔数或错误类型（回显 LAN_SEARCH 0x30 必须忽略，防止把自己的广播当摄像头）
        assertNull(VendorProbe.parsePpppPunch(byteArrayOf(0xF1.toByte(), 0x30, 0x00, 0x00, 0, 0, 0, 0)))
        assertNull(VendorProbe.parsePpppPunch(byteArrayOf(0xAA.toByte(), 0x41, 0x00, 0x10) + ByteArray(16)))
        // 声明长度大于实际包长（截断/溢出攻击）
        assertNull(VendorProbe.parsePpppPunch(buildPpppPunch(ByteArray(10), declaredLen = 20)))
        assertNull(VendorProbe.parsePpppPunch(buildPpppPunch(ByteArray(20), declaredLen = 600)))
        // 非 20 字节且全是不可打印垃圾字节
        assertNull(VendorProbe.parsePpppPunch(buildPpppPunch(ByteArray(12) { 0xFF.toByte() })))
    }
}
