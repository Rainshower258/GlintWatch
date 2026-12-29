package com.glintwatch.core

import com.glintwatch.i18n.UiMessage
import com.glintwatch.i18n.AppText
import java.util.Locale
import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportBuilderTest : LocalizedTest() {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun englishRedactedReportUsesEnglishForExistingResults() {
        val snapshot = sampleSnapshot()
        AppText.select(Locale.ENGLISH)
        val markdown = ReportBuilder.buildMarkdown(snapshot)
        val json = ReportBuilder.buildJson(snapshot)
        assertTrue(markdown.startsWith("# GlintWatch room inspection report"))
        assertTrue("88% confidence" in markdown)
        assertTrue("Independent finding" in json)
        assertTrue("glintwatch-report-v1" in json)
        for (report in listOf(markdown, json)) {
            assertFalse(report.any { it in '一'..'鿿' })
            assertFalse("192.0.2.55" in report)
            assertFalse("Fixture" in report)
        }
    }

    private fun sampleSnapshot(): ReportSnapshot {
        val finding = Finding(
            key = "lan:192.0.2.55",
            module = Modules.LAN,
            severity = Severity.HIGH,
            confidence = 88,
            title = "疑似局域网摄像头 192.0.2.55",
            detail = "Fixture BLE name",
            evidence = listOf("IP 192.0.2.55:554", "MAC 02:00:00:00:00:01"),
        )
        val states = mapOf(
            Modules.LAN to ModuleUiState(
                id = Modules.LAN,
                title = "局域网设备",
                running = false,
                statusMessage = UiMessage.literal("Fixture status"),
                tick = 1,
                findings = listOf(finding),
                metrics = listOf(Metric("Fixture metric", "Fixture metric value")),
            ),
            Modules.WIFI to ModuleUiState(
                id = Modules.WIFI,
                title = "Wi-Fi 热点",
                running = false,
                statusMessage = UiMessage.literal("待启动"),
                tick = 0,
            ),
            Modules.IR to ModuleUiState(
                id = Modules.IR,
                title = "红外与镜头反光",
                running = false,
                statusMessage = UiMessage.literal("待启动"),
                tick = 0,
            ),
        )
        return ReportSnapshot(
            generatedAt = "2000-01-01 12:00:00",
            deviceModel = "FixtureDevice",
            androidVersion = "13",
            envLabel = "Fixture network",
            ssid = "Fixture WiFi",
            localIp = "2001:db8::34",
            summary = Score.overall(listOf(finding)),
            allFindings = listOf(finding),
            moduleStates = states,
            sweepChecked = true,
            sweepSummary = "Fixture sweep summary",
            blacklistCount = 1,
            whitelistCount = 2,
        )
    }

    @Test
    fun markdownListsCheckedAndUncheckedBlindSpotsHonesty() {
        val md = ReportBuilder.buildMarkdown(sampleSnapshot(), sanitize = false)
        val checked = md.lineSequence().single { "本次已排查维度" in it }
        val unchecked = md.lineSequence().single { "本次未运行维度" in it }
        assertTrue("局域网设备" in checked && "已收录指纹定向快扫" in checked)
        assertFalse("Wi-Fi 热点" in checked)
        assertTrue("Wi-Fi 热点" in unchecked)
        assertFalse("局域网设备" in unchecked)
        assertTrue(md.contains("未运行不代表安全"))
        assertTrue(md.contains("Fixture WiFi"))
        assertTrue(md.contains("192.0.2.55"))
        assertTrue(md.contains("能力边界与合规声明"))
    }

    @Test
    fun defaultReportsOnlyIncludeStructuredFindings() {
        val base = sampleSnapshot()
        val rule = base.allFindings.single().copy(
            title = "Fixture rule name",
            fromUserRule = true,
            evidence = listOf("Fixture host banner"),
        )
        val snap = base.copy(allFindings = base.allFindings + rule)
        val markdown = ReportBuilder.buildMarkdown(snap)
        val json = ReportBuilder.buildJson(snap)
        for (text in listOf(markdown, json)) {
            for (privateText in listOf("Fixture", "2001:db8", "192.0.2.", "02:00:00", ":554")) {
                assertFalse(text.contains(privateText))
            }
        }
        assertTrue(markdown.contains("自定义关注名单命中（1 条"))
        assertTrue(markdown.contains("置信度 88%"))
        assertTrue(json.contains("\"module\": \"lan\""))
        assertTrue(json.contains("\"riskScore\": ${snap.summary.score}"))
        assertTrue(ReportBuilder.buildJson(snap, sanitize = false).contains("Fixture rule name"))
    }

    @Test
    fun onlyNewRedactedReportsResolveInsideShareDirectory() {
        val dir = tmp.newFolder("reports")
        val old = File(dir, "report-20000101-120000-safe.md").apply { writeText("Fixture legacy") }
        val store = ReportStore(dir)
        val safe = store.save(sampleSnapshot(), format = "json")
        val raw = store.save(sampleSnapshot(), sanitize = false)
        assertEquals(setOf(safe.name, old.name, raw.name), store.reports.value.map { it.fileName }.toSet())
        assertTrue(ReportStore.isShareable(safe.name))
        assertFalse(ReportStore.isShareable(old.name))
        assertFalse(ReportStore.isShareable(raw.name))
        assertEquals(File(dir, "redacted"), store.fileOf(safe.name).parentFile)
        assertEquals("Fixture legacy", store.read(old.name))
        assertFalse("Fixture" in store.read(safe.name))
        assertTrue("FixtureDevice" in store.read(raw.name))
        store.delete(safe.name)
        assertThrows(IOException::class.java) { store.read(safe.name) }
        store.clearAll()
        assertTrue(store.reports.value.isEmpty())
        assertFalse(old.exists() || raw.exists())
    }

    @Test
    fun rawJsonEscapesControlCharactersInDeviceText() {
        val snap = sampleSnapshot().copy(ssid = "Fixture\u0001\r\n\"\\")
        val json = ReportBuilder.buildJson(snap, sanitize = false)
        assertTrue(json.contains("""Fixture\u0001\r\n\"\\"""))
        assertFalse('\u0001' in json)
    }
}
