package com.glintwatch.core

import com.glintwatch.core.WifiTargetSamples.Status
import org.junit.Assert.assertEquals
import org.junit.Test

class WifiTargetSamplesTest {
    @Test
    fun cachedObservationNeverAddsSamplesOrExtendsSound() {
        val samples = WifiTargetSamples()
        val seen = 20_000_000L
        assertEquals(Status.NEW, samples.check(seen, seen))
        assertEquals(Status.UNCHANGED, samples.check(seen, seen + 400_000))
        assertEquals(Status.UNCHANGED, samples.check(seen, seen + WifiTargetSamples.FRESH_US - 1))
        assertEquals(Status.EXPIRED, samples.check(seen, seen + WifiTargetSamples.FRESH_US))
        assertEquals(Status.EXPIRED, samples.check(seen, seen + 31_000_000))
        assertEquals(Status.NEW, samples.check(seen + 31_000_000, seen + 31_000_000))
    }

    @Test
    fun rejectsOldReorderedMissingAndFutureTimestamps() {
        val samples = WifiTargetSamples()
        assertEquals(Status.EXPIRED, samples.check(1, 31_000_000))
        assertEquals(Status.EXPIRED, samples.check(0, 31_000_000))
        assertEquals(Status.EXPIRED, samples.check(32_000_000, 31_000_000))
        assertEquals(Status.NEW, samples.check(30_000_000, 31_000_000))
        assertEquals(Status.EXPIRED, samples.check(29_000_000, 31_000_000))
    }
}
