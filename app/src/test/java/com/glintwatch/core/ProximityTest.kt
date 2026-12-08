package com.glintwatch.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProximityTest {

    @Test
    fun beepTempoOnlyFastWhenTouching() {
        // 常规近桌距离（约 −50 dBm）不应触发贴近档
        assertTrue(Proximity.beepIntervalMs(-50) >= 400)
        assertEquals(100L, Proximity.beepIntervalMs(-30))
        assertEquals(1200L, Proximity.beepIntervalMs(-100))
        // 单调：越强越快
        var prev = Long.MAX_VALUE
        for (r in -100..-30) {
            val t = Proximity.beepIntervalMs(r)
            assertTrue("$r → $t", t <= prev)
            prev = t
        }
    }

    @Test
    fun smoothingDampsSingleSpike() {
        assertEquals(-60, Proximity.smoothed(listOf(-70, -62, -62, -62, -54)))
        assertEquals(null, Proximity.smoothed(emptyList()))
    }

    @Test
    fun levelsMatchTempo() {
        assertEquals(Proximity.Level.NEAR, Proximity.level(-50))
        assertEquals(Proximity.Level.TOUCH, Proximity.level(-34))
        assertEquals(1f, Proximity.fraction(-35))
    }
}
