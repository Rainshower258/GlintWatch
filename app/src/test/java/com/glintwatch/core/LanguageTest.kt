package com.glintwatch.core

import com.glintwatch.R
import com.glintwatch.i18n.AppLanguage
import com.glintwatch.i18n.AppText
import com.glintwatch.i18n.UiMessage
import com.glintwatch.i18n.msg
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageTest : LocalizedTest() {
    @Test
    fun systemDefaultAndOverrides() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromKey(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromKey("invalid"))
        for (tag in listOf("zh-Hans-CN", "zh-Hant-TW", "zh-HK", "zh-SG", "en-US", "ja-JP", "ar")) {
            val locale = Locale.forLanguageTag(tag)
            val expected = if (tag.startsWith("zh")) Locale.SIMPLIFIED_CHINESE else Locale.ENGLISH
            assertEquals(expected, AppLanguage.SYSTEM.resolve(locale))
            assertEquals(Locale.ENGLISH, AppLanguage.fromKey("en").resolve(locale))
            assertEquals(Locale.SIMPLIFIED_CHINESE, AppLanguage.fromKey("zh").resolve(locale))
        }
    }

    @Test
    fun translatedResourcesUseTheSameFormatArguments() {
        assertEquals(en.keys - R.string.vendor_foscam, zh.keys)
        val argument = Regex("""%(\d+)[$][.0-9]*([sdfX])""")
        fun placeholders(s: String) = argument.findAll(s).map { it.value }.sorted().toList()
        for ((id, translation) in zh) {
            val english = en.getValue(id)
            assertEquals(english, placeholders(english), placeholders(translation))
            assertFalse(english, english.any { it in '一'..'鿿' })
            val args = argument.findAll(english).sortedBy { it.groupValues[1].toInt() }.map {
                when (it.groupValues[2]) {
                    "f" -> 1.5
                    "s" -> "测试 90%"
                    else -> 42
                }
            }.toList().toTypedArray<Any>()
            AppText.english.msg(id, *args)
            AppText.chinese.msg(id, *args)
        }
    }

    @Test
    fun retainedStateAndCatalogFollowLanguageWithoutChangingRuleInputs() {
        val state = ModuleUiState(Modules.LAN, "fixture",
            statusMessage = UiMessage(R.string.lan_complete_rounds, 2, "12:00"))
        val vendor = OuiData.OUI.getValue("bc:ad:28")
        val ruleLabel = OuiData.ruleCompany(0x0E25)
        val patterns = OuiData.SSID_RULES.map { it.pattern.pattern }
        assertTrue("扫描完成" in state.statusText)
        assertEquals("高度可疑", Severity.HIGH.label)
        AppText.select(Locale.ENGLISH)
        assertEquals("Complete · Rounds: 2 · 12:00", state.statusText)
        assertEquals("Suspicious", Severity.HIGH.label)
        assertEquals("Hikvision", OuiData.OUI.getValue(vendor.prefix).vendor)
        assertEquals(vendor.vendor, OuiData.ruleVendor(vendor.prefix))
        assertEquals(ruleLabel, OuiData.ruleCompany(0x0E25))
        assertEquals(patterns, OuiData.SSID_RULES.map { it.pattern.pattern })
        assertEquals("Saved to My devices: 我的 100% Wi-Fi",
            msg(R.string.main_saved_to, RuleListType.WHITELIST.label, "我的 100% Wi-Fi"))
        AppText.select(Locale.SIMPLIFIED_CHINESE)
        assertEquals(vendor, OuiData.OUI.getValue(vendor.prefix))
        assertTrue("扫描完成" in state.statusText)
    }
}
