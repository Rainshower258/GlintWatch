package com.glintwatch.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 验证前后台切换、权限变化及手动停止时的模块请求。 */
class ModuleControlTest {

    private val all = setOf(Modules.WIFI, Modules.BLE, Modules.LAN, Modules.CELL, Modules.MAG, Modules.IR)

    @Test
    fun enteringForegroundStartsNothingByDefault() {
        val mc = ModuleControl(all)
        val a = mc.onForeground()
        assertTrue(a.toStart.isEmpty())
        assertTrue(a.toStop.isEmpty())
        assertTrue(mc.runningSnapshot().isEmpty())
    }

    @Test
    fun enablingOneModuleNeverStartsOthers() {
        val mc = ModuleControl(all)
        mc.onForeground()

        val a = mc.toggle(Modules.MAG)
        assertEquals(setOf(Modules.MAG), a.toStart)
        assertTrue(a.toStop.isEmpty())
        assertEquals(setOf(Modules.MAG), mc.runningSnapshot())

        // 手动停止后，生命周期与权限回调均应保持停止状态。
        val b = mc.toggle(Modules.MAG)
        assertEquals(setOf(Modules.MAG), b.toStop)
        assertTrue(mc.runningSnapshot().isEmpty())

        assertTrue(mc.onBackground().toStop.isEmpty())
        assertTrue(mc.onForeground().toStart.isEmpty())
        assertTrue(mc.onPermissionsChanged().toStart.isEmpty())
    }

    @Test
    fun foregroundResumesOnlyUserEnabledPassiveModules() {
        val mc = ModuleControl(all)
        mc.onForeground()
        mc.enable(Modules.WIFI)
        mc.enable(Modules.LAN)

        val bg = mc.onBackground()
        assertEquals(setOf(Modules.WIFI, Modules.LAN), bg.toStop)
        assertTrue(mc.runningSnapshot().isEmpty())

        // 切回前台：只恢复 WIFI，主动发包的 LAN 绝不自动重启，未开启的 BLE/CELL/MAG/IR 也不启动
        val fg = mc.onForeground()
        assertEquals(setOf(Modules.WIFI), fg.toStart)
        assertEquals(setOf(Modules.WIFI), mc.runningSnapshot())
        assertEquals(setOf(Modules.WIFI), mc.enabledSnapshot())
    }

    @Test
    fun permissionsChangedRestartsOnlyCurrentlyEnabledModules() {
        val mc = ModuleControl(all)
        mc.onForeground()
        mc.enableBatch(listOf(Modules.WIFI, Modules.BLE, Modules.CELL, Modules.MAG))
        mc.disable(Modules.CELL)
        mc.disable(Modules.MAG)

        val perm = mc.onPermissionsChanged()
        assertEquals(setOf(Modules.WIFI, Modules.BLE), perm.toStop)
        assertEquals(setOf(Modules.WIFI, Modules.BLE), perm.toStart)
        assertEquals(setOf(Modules.WIFI, Modules.BLE), mc.runningSnapshot())
    }

    @Test
    fun permissionChangeKeepsActiveLanAvailableToStop() {
        val control = ModuleControl(all)
        control.onForeground()
        control.enable(Modules.LAN)

        val changes = control.onPermissionsChanged()
        assertTrue(changes.toStart.isEmpty())
        assertTrue(changes.toStop.isEmpty())
        assertEquals(setOf(Modules.LAN), control.runningSnapshot())
        assertEquals(setOf(Modules.LAN), control.onBackground().toStop)
    }

    @Test
    fun disableAllStopsEverythingAndPreventsResume() {
        val mc = ModuleControl(all)
        mc.onForeground()
        mc.enableBatch(listOf(Modules.WIFI, Modules.BLE, Modules.CELL, Modules.MAG))
        mc.enable(Modules.LAN)

        val stop = mc.disableAll()
        assertEquals(setOf(Modules.WIFI, Modules.BLE, Modules.CELL, Modules.MAG, Modules.LAN), stop.toStop)
        assertTrue(mc.enabledSnapshot().isEmpty())
        assertTrue(mc.runningSnapshot().isEmpty())
        assertTrue(mc.onForeground().toStart.isEmpty())
    }

    @Test
    fun selfStoppedLanClearsEnabledState() {
        val mc = ModuleControl(all)
        mc.onForeground()
        mc.enable(Modules.LAN)
        mc.onSelfStopped(Modules.LAN)
        assertTrue(mc.enabledSnapshot().isEmpty())
        assertTrue(mc.runningSnapshot().isEmpty())
    }

    @Test
    fun stopSoundReleasesOnlyFinderRequestsInEitherStartOrder() {
        for (networkFirst in listOf(true, false)) {
            val control = ModuleControl(all)
            control.onForeground()
            if (networkFirst) control.enable(Modules.WIFI)
            val wifi = control.setFinderChannel(Modules.WIFI, true)
            assertEquals(if (networkFirst) emptySet() else setOf(Modules.WIFI), wifi.toStart)
            if (!networkFirst) assertTrue(control.enable(Modules.WIFI).toStart.isEmpty())
            control.setFinderChannel(Modules.BLE, true)
            val off = control.stopFinder()
            assertEquals(setOf(Modules.BLE), off.toStop)
            assertEquals(setOf(Modules.WIFI), off.requests.modules)
            assertTrue(off.requests.finder.isEmpty())
            control.onBackground()
            assertEquals(setOf(Modules.WIFI), control.onForeground().toStart)
        }
    }

    @Test
    fun channelsCanBeReleasedIndividuallyAndAllStopResetsBothOwners() {
        val control = ModuleControl(all)
        control.onForeground()
        control.setFinderChannel(Modules.WIFI, true)
        control.setFinderChannel(Modules.BLE, true)
        control.enableBatch(listOf(Modules.WIFI, Modules.CELL))
        assertTrue(control.disable(Modules.WIFI).toStop.isEmpty())
        assertEquals(setOf(Modules.WIFI), control.setFinderChannel(Modules.WIFI, false).toStop)
        assertEquals(setOf(Modules.BLE, Modules.CELL), control.onPermissionsChanged().toStart)
        val allOff = control.disableAll()
        assertEquals(setOf(Modules.BLE, Modules.CELL), allOff.toStop)
        assertEquals(ModuleControl.Requests(), allOff.requests)
        assertTrue(control.onForeground().toStart.isEmpty())
    }
}
