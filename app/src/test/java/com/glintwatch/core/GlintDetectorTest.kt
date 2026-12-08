package com.glintwatch.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class GlintDetectorTest {
    private val w = 160
    private val h = 120

    /** 手电照平面：中心 227、向外平滑衰减到 ~110 的大光斑（模拟漫反射平面） */
    private fun torchBlob(cx: Int = 70, cy: Int = 95): IntArray = IntArray(w * h) { i ->
        val d = hypot((i % w - cx).toDouble(), (i / w - cy).toDouble())
        (227 - d * 1.6).toInt().coerceIn(110, 227)
    }

    @Test
    fun smoothTorchBlobIsNotAGlint() {
        val r = GlintDetector.detect(torchBlob(), w, h)
        assertTrue("平滑光斑不应判为反光点：${r.glints}", r.glints.isEmpty())
    }

    @Test
    fun smallSharpSpotIsAGlint() {
        val g = torchBlob()
        // 2×2 的反光点，比周围亮一大截
        for (y in 40..41) for (x in 50..51) g[y * w + x] = 250
        val r = GlintDetector.detect(g, w, h)
        assertEquals(1, r.glints.size)
        val s = r.glints[0]
        assertTrue(s.contrast >= GlintDetector.MIN_LOCAL_CONTRAST)
        assertTrue(kotlin.math.abs(s.nx - 51f / w) < 0.02f && kotlin.math.abs(s.ny - 41f / h) < 0.03f)
    }

    @Test
    fun largeSaturatedAreaIsNotAGlint() {
        val g = IntArray(w * h) { 90 }
        for (y in 30..80) for (x in 40..110) g[y * w + x] = 255
        val r = GlintDetector.detect(g, w, h)
        assertTrue("整片过曝不应判为反光点：${r.glints}", r.glints.isEmpty())
        assertTrue(r.largestBrightArea > 1000)
    }

    @Test
    fun dimSpotBelowPeakIsIgnored() {
        val g = IntArray(w * h) { 20 }
        g[60 * w + 80] = 100 // 局部对比够，但本身太暗（噪点）
        assertTrue(GlintDetector.detect(g, w, h).glints.isEmpty())
    }

    @Test
    fun irModeDetectsSmallDistantIrLedAndIgnoresLargeLightLeak() {
        // 模拟暗室背景（~6）+ 远距离 940nm 红外小灯（1×2 细格，峰值 165）
        val dark = IntArray(w * h) { 6 }
        dark[55 * w + 75] = 165
        dark[55 * w + 76] = 148
        val r = GlintDetector.detectIr(dark, w, h)
        assertEquals(1, r.glints.size)
        assertTrue(r.glints[0].peak >= GlintDetector.IR_MIN_PEAK)
        assertTrue(r.glints[0].contrast >= GlintDetector.IR_MIN_LOCAL_CONTRAST)

        // 模拟门缝大片漏光（15×15 = 225 格 > IR_MAX_AREA=64），不应判为红外小灯
        val leak = IntArray(w * h) { 8 }
        for (y in 20 until 35) for (x in 20 until 35) leak[y * w + x] = 200
        assertTrue(GlintDetector.detectIr(leak, w, h).glints.isEmpty())
    }

    @Test
    fun irSensitivityTiersDifferentiateWeakDistantDots() {
        // 较弱的远距离红外点：峰值 108，背景 12（对比度 96）
        // 灵敏档（minPeak=92）应检出；标准档（120）与保守档（155）不误报
        val weak = IntArray(w * h) { 12 }
        weak[60 * w + 80] = 108
        weak[60 * w + 81] = 104

        assertTrue(GlintDetector.detectIr(weak, w, h, GlintDetector.Sensitivity.SENSITIVE).glints.isNotEmpty())
        assertTrue(GlintDetector.detectIr(weak, w, h, GlintDetector.Sensitivity.STANDARD).glints.isEmpty())
        assertTrue(GlintDetector.detectIr(weak, w, h, GlintDetector.Sensitivity.CONSERVATIVE).glints.isEmpty())

        // 中等红外点：峰值 135，背景 10 -> 灵敏与标准检出，保守档过滤
        val medium = IntArray(w * h) { 10 }
        medium[60 * w + 80] = 135
        medium[60 * w + 81] = 130

        assertTrue(GlintDetector.detectIr(medium, w, h, GlintDetector.Sensitivity.SENSITIVE).glints.isNotEmpty())
        assertTrue(GlintDetector.detectIr(medium, w, h, GlintDetector.Sensitivity.STANDARD).glints.isNotEmpty())
        assertTrue(GlintDetector.detectIr(medium, w, h, GlintDetector.Sensitivity.CONSERVATIVE).glints.isEmpty())
    }

    @Test
    fun glintSensitivityTiersDifferentiateMediumSpecularDot() {
        // 中等强度镜头反光：峰值 205，平滑背景约 115（对比度 ~90）
        // 灵敏档（minPeak=195）应检出；标准档（220）与保守档（235）不误报
        val g = torchBlob(cx = 120, cy = 95)
        for (y in 20..21) for (x in 25..26) g[y * w + x] = 205

        assertTrue(GlintDetector.detectGlint(g, w, h, GlintDetector.Sensitivity.SENSITIVE).glints.isNotEmpty())
        assertTrue(GlintDetector.detectGlint(g, w, h, GlintDetector.Sensitivity.STANDARD).glints.isEmpty())
        assertTrue(GlintDetector.detectGlint(g, w, h, GlintDetector.Sensitivity.CONSERVATIVE).glints.isEmpty())
    }
}
