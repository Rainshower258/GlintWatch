package com.glintwatch.core

import com.glintwatch.scan.FingerprintSweep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SweepFindingsTest : LocalizedTest() {
    @Test
    fun changingRulesPreservesOriginalFingerprintAndItsEvidence() {
        val watched = CustomRule("rule", RuleListType.BLACKLIST, "示例规则", keyword = "示例")
        val item = FingerprintSweep.SweepItem(
            id = "sample", channel = "示例通道", deviceTitle = "示例设备", subtitle = "合成记录",
            subject = MatchSubject(texts = listOf("示例设备")), verdict = RuleVerdict(),
            hits = listOf(Hit("合成指纹", Severity.LOW, 30, "合成观察")),
        )
        val original = item.findings().single()
        val watchedItem = item.copy(verdict = CustomRulesEngine.evaluate(listOf(watched), item.subject))
        val mixed = watchedItem.findings()

        assertEquals(original, mixed.single { !it.fromUserRule })
        assertTrue(mixed.single { it.fromUserRule }.evidence.all { "合成观察" !in it })
        assertEquals(Score.overall(listOf(original)).score, Score.overall(mixed).score)
        assertTrue(watchedItem.copy(hits = emptyList()).findings().single().fromUserRule)
        assertTrue(watchedItem.copy(verdict = RuleVerdict(whitelistedBy = watched.copy(type = RuleListType.WHITELIST))).findings().isEmpty())
    }
}
