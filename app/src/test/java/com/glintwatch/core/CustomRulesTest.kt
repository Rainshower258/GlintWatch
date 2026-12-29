package com.glintwatch.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 规则样例使用文档地址、本地管理 MAC 和合成端口。
 */
class CustomRulesTest : LocalizedTest() {

    @Test
    fun radioRuleAlertsKeepFingerprintEvidenceAndScoreIndependent() {
        val rule = CustomRule("fixture", RuleListType.BLACKLIST, "示例关注项", keyword = "fixture")
        val hit = Hit("示例指纹", Severity.LOW, 40, "示例广播特征")
        val blacklist = RuleVerdict(blacklistedBy = listOf(rule))
        for (module in listOf(Modules.WIFI, Modules.BLE)) {
            fun findings(verdict: RuleVerdict, hits: List<Hit>) =
                verdict.radioFindings(module, "fixture-id", "fixture", "示例观测", hits)

            val independent = findings(RuleVerdict(), listOf(hit))
            val mixed = findings(blacklist, listOf(hit))
            assertEquals(independent.single(), mixed.single { !it.fromUserRule })
            assertEquals(listOf(hit.evidence), independent.single().evidence)
            assertEquals(Score.overall(independent).score, Score.overall(mixed).score)
            assertTrue(mixed.single { it.fromUserRule }.evidence.single().contains(rule.name))
            val ruleOnly = findings(blacklist, emptyList())
            assertTrue(ruleOnly.single().fromUserRule)
            assertEquals(0, Score.overall(ruleOnly).score)
            val exempt = blacklist.copy(whitelistedBy = rule.copy(type = RuleListType.WHITELIST))
            assertTrue(findings(exempt, listOf(hit)).isEmpty())
        }
    }

    @Test
    fun allowsSingleFieldWithOthersBlankAndAutoNames() {
        val byIp = (CustomRulesEngine.create(RuleListType.WHITELIST, "", rawIp = "192.0.2.10") as CustomRulesEngine.CreateResult.Ok).rule
        assertEquals("192.0.2.10", byIp.name)
        assertTrue(CustomRulesEngine.matches(byIp, MatchSubject(ip = "192.0.2.10", ports = listOf(49152))))
        assertFalse(CustomRulesEngine.matches(byIp, MatchSubject(ip = "192.0.2.11", ports = listOf(49152))))

        val byPort = (CustomRulesEngine.create(RuleListType.BLACKLIST, "示例端口", rawPort = "49152") as CustomRulesEngine.CreateResult.Ok).rule
        assertTrue(CustomRulesEngine.matches(byPort, MatchSubject(ip = "192.0.2.12", ports = listOf(80, 49152))))
        assertFalse(CustomRulesEngine.matches(byPort, MatchSubject(ip = "192.0.2.12", ports = listOf(80))))

        val byOui = (CustomRulesEngine.create(RuleListType.WHITELIST, "示例前缀", rawMacOrOui = "02-00-0A") as CustomRulesEngine.CreateResult.Ok).rule
        assertEquals("02:00:0a", byOui.macOrOui)
        assertTrue(CustomRulesEngine.matches(byOui, MatchSubject(mac = "02:00:0a:00:00:01")))
        assertFalse(CustomRulesEngine.matches(byOui, MatchSubject(mac = "02:00:0b:00:00:01")))

        val byKw = (CustomRulesEngine.create(RuleListType.BLACKLIST, "可疑前缀", rawKeyword = "EXAMPLE_") as CustomRulesEngine.CreateResult.Ok).rule
        assertTrue(CustomRulesEngine.matches(byKw, MatchSubject(texts = listOf("example_01"))))
        assertFalse(CustomRulesEngine.matches(byKw, MatchSubject(texts = listOf("OTHER_01"))))
    }

    @Test
    fun rejectsEmptyOrInvalidInputs() {
        assertTrue(CustomRulesEngine.create(RuleListType.WHITELIST, "空规则") is CustomRulesEngine.CreateResult.Err)
        assertTrue(CustomRulesEngine.create(RuleListType.WHITELIST, "", rawIp = "999.1.1.1") is CustomRulesEngine.CreateResult.Err)
        assertTrue(CustomRulesEngine.create(RuleListType.WHITELIST, "", rawPort = "70000") is CustomRulesEngine.CreateResult.Err)
        assertTrue(CustomRulesEngine.create(RuleListType.WHITELIST, "", rawMacOrOui = "zz:11:22") is CustomRulesEngine.CreateResult.Err)
    }

    @Test
    fun combinedFieldsUseAndAndWhitelistOverridesBlacklist() {
        val black = (CustomRulesEngine.create(RuleListType.BLACKLIST, "黑名单端口", rawPort = "49153") as CustomRulesEngine.CreateResult.Ok).rule
        val white = (CustomRulesEngine.create(RuleListType.WHITELIST, "示例设备", rawIp = "198.51.100.10", rawPort = "49153") as CustomRulesEngine.CreateResult.Ok).rule

        // 同时匹配两项时，白名单优先。
        val v1 = CustomRulesEngine.evaluate(listOf(black, white), MatchSubject(ip = "198.51.100.10", ports = listOf(49153)))
        assertTrue(v1.isWhitelisted)
        assertFalse(v1.isBlacklisted)
        assertEquals("示例设备", v1.whitelistedBy?.name)

        // 地址变化后，仅端口规则仍然匹配。
        val v2 = CustomRulesEngine.evaluate(listOf(black, white), MatchSubject(ip = "198.51.100.11", ports = listOf(49153)))
        assertFalse(v2.isWhitelisted)
        assertTrue(v2.isBlacklisted)
        assertEquals("黑名单端口", v2.blacklistedBy.first().name)
    }

    @Test
    fun serializationRoundTripPreservesSpecialCharacters() {
        val r1 = (CustomRulesEngine.create(RuleListType.WHITELIST, "示例\\字段\t名称", rawIp = "203.0.113.10", id = "id1") as CustomRulesEngine.CreateResult.Ok).rule
        val r2 = (CustomRulesEngine.create(RuleListType.BLACKLIST, "自定义端口", rawPort = "49154", rawKeyword = "cam", id = "id2") as CustomRulesEngine.CreateResult.Ok).rule
        val raw = CustomRulesEngine.serialize(listOf(r1, r2))
        val back = CustomRulesEngine.deserialize(raw)
        assertEquals(listOf(r1, r2), back)
    }
}
