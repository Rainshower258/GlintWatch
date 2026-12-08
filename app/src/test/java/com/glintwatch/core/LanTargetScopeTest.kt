package com.glintwatch.core

import org.junit.Assert.assertTrue
import org.junit.Test

class LanTargetScopeTest {
    @Test
    fun initialScanContainsNoHostsOnPubliclyAddressedInterface() {
        // RFC 5737 文档网段，代表不属于 RFC 1918 的局域网接口。
        val net = Net.LocalNet("test", "192.0.2.8", 24, "192.0.2.0", 256)
        assertTrue(Net.hostsIn(net).isEmpty())
    }

    @Test
    fun everyGeneratedHostPassesTheFinalDestinationCheck() {
        val net = Net.LocalNet("test", "10.0.0.5", 28, "10.0.0.0", 16)
        val hosts = Net.hostsIn(net)
        assertTrue(hosts.isNotEmpty())
        assertTrue(hosts.all { Net.isValidLanProbeTarget(it, net) })
    }
}
