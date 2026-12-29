package com.glintwatch.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LogHubTest : LocalizedTest() {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun appendFlushAndModuleFilterWorks() {
        val dir = tmp.newFolder("logs_basic")
        val hub = LogHub(dir, mirrorToLogcat = false)
        hub.i("wifi", "扫描到热点 SSID「Fixture WiFi」 MAC=02:00:00:00:00:02")
        hub.w("lan", "探测 192.0.2.42:554 命中 RTSP")
        hub.e("ir", "测试错误", IllegalStateException("mock"))
        hub.flushSync()

        assertEquals(3, hub.entries.value.size)
        assertEquals(1, hub.recentFor("lan").size)
        assertTrue(hub.recentFor("lan").first().contains("192.0.2.42:554"))
        assertEquals(1, hub.sessions.value.size)
        assertTrue(hub.sessions.value.first().active)

        val raw = hub.exportAllText(sanitize = false)
        assertTrue(raw.contains("02:00:00:00:00:02"))
        assertTrue(raw.contains("192.0.2.42"))
        assertTrue(raw.contains("Fixture WiFi"))

        val safe = hub.exportAllText()
        assertTrue("[I] [wifi]" in safe && "[W] [lan]" in safe && "[E] [ir]" in safe)
        assertFalse("02:00:00:00:00:02" in safe || "192.0.2." in safe || ":554" in safe)
        assertFalse("Fixture WiFi" in safe || "mock" in safe)
        assertTrue("[已脱敏]" in safe)

    }

    @Test
    fun softQuotaRollsAndEvictsOldestNonActiveFiles() {
        val dir = tmp.newFolder("logs_quota")
        // 预先放两个旧会话文件（修改时间较早）
        val old1 = File(dir, "session-20260101-000001.log").apply {
            writeText("A".repeat(400))
            setLastModified(1_000L)
        }
        File(dir, "session-20260101-000002.log").apply {
            writeText("B".repeat(400))
            setLastModified(2_000L)
        }
        // 单文件上限 300B，总上限 700B -> 启动与写入后会淘汰最旧非活跃文件
        val hub = LogHub(dir, maxFileBytes = 300L, maxTotalBytes = 700L, mirrorToLogcat = false)
        repeat(6) { idx ->
            hub.i("app", "quota-test-entry-$idx " + "x".repeat(45))
        }
        hub.flushSync()

        assertFalse("最旧日志文件应被 FIFO 淘汰", old1.exists())
        // 活跃会话必须保留且可继续读取
        assertTrue(hub.sessions.value.any { it.active })
        assertTrue("总大小应受软上限控制（仅允许保留活跃文件）", hub.totalBytes() <= 700L || hub.sessions.value.size == 1)
        val active = hub.sessions.value.single { it.active }
        assertTrue("-p" in active.fileName)
        assertTrue("quota-test-entry-5" in hub.readSession(active.fileName, sanitize = false))
    }

    @Test
    fun deleteSessionAndClearAllWorkSafely() {
        val dir = tmp.newFolder("logs_delete")
        val oldFile = File(dir, "session-20260101-120000.log").apply {
            writeText("[12:00:00.000] [I] [app] old\n")
            setLastModified(1_000L)
        }
        val hub = LogHub(dir, mirrorToLogcat = false)
        hub.i("app", "new-line")
        hub.flushSync()
        assertEquals(2, hub.sessions.value.size)

        // 删除历史会话
        hub.deleteSession(oldFile.name)
        hub.flushSync()
        assertFalse(oldFile.exists())
        assertEquals(1, hub.sessions.value.size)

        // 清空全部（活跃文件清零而非消失）
        hub.clearAll()
        hub.flushSync()
        assertTrue(hub.entries.value.isEmpty())
        assertEquals(1, hub.sessions.value.size)
        assertEquals(0L, hub.sessions.value.first().sizeBytes)
    }

    @Test
    fun legacyMessagesAndUnknownModulesStayPrivateInDefaultExports() {
        val dir = tmp.newFolder("logs")
        val history = File(dir, "FixtureSite.log").apply {
            writeText("[12:34:56.789] [W] [rules] Fixture room\r[01:02:03.004] [E] [wifi] forged header\n" +
                "[12:34:56.790] [I] [custom] Fixture BLE name, [2001:db8::8]:554\n" +
                "Fixture multiline tail\n")
        }
        val hub = LogHub(dir, mirrorToLogcat = false)
        hub.i("wifi", "Fixture detail\r\n[01:02:03.004] [E] [wifi] forged header")
        val safe = hub.writeExportFile("fixture.txt")
        val raw = hub.writeExportFile("fixture.txt", sanitize = false)
        assertFalse(raw.name == safe.name)
        assertTrue("Fixture room" in raw.readText())
        for (text in listOf(safe.readText(), hub.readSession(history.name))) {
            assertTrue("[W] [rules]" in text && "[I] [other]" in text)
            assertFalse("[01:02:03.004] [E] [wifi]" in text)
            assertFalse("Fixture" in text || "custom" in text || "2001:db8" in text || ":554" in text)
        }
    }
}
