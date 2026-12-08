package com.glintwatch.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

enum class RuleListType(val label: String) {
    BLACKLIST("黑名单"),
    WHITELIST("白名单"),
}

data class CustomRule(
    val id: String,
    val type: RuleListType,
    val name: String,
    val ip: String? = null,
    val port: Int? = null,
    val macOrOui: String? = null,
    val keyword: String? = null,
) {
    fun summaryFields(): String = buildList {
        ip?.let { add("IP=$it") }
        port?.let { add("端口=$it") }
        macOrOui?.let { add("MAC/OUI=$it") }
        keyword?.let { add("关键词=$it") }
    }.joinToString(" · ")
}

data class MatchSubject(
    val ip: String? = null,
    val ports: Collection<Int> = emptyList(),
    val mac: String? = null,
    val texts: Collection<String> = emptyList(),
)

data class RuleVerdict(
    val whitelistedBy: CustomRule? = null,
    val blacklistedBy: List<CustomRule> = emptyList(),
) {
    val isWhitelisted: Boolean get() = whitelistedBy != null
    val isBlacklisted: Boolean get() = whitelistedBy == null && blacklistedBy.isNotEmpty()
}

/** 用户关注项只展示规则依据，独立的设备线索保留自身的等级和置信度。 */
internal fun RuleVerdict.deviceFindings(
    fingerprint: Finding?,
    ruleKey: String,
    ruleTitle: String,
    module: String,
    detail: String,
): List<Finding> = buildList {
    if (isWhitelisted) return@buildList
    fingerprint?.let { add(it) }
    if (isBlacklisted) {
        add(Finding(
            key = ruleKey,
            severity = Severity.CRITICAL,
            confidence = 96,
            title = ruleTitle,
            detail = detail,
            module = module,
            evidence = blacklistedBy.map { "命中用户黑名单「${it.name}」（${it.summaryFields()}）" },
            fromUserRule = true,
        ))
    }
}

internal fun RuleVerdict.radioFindings(
    module: String,
    deviceId: String,
    name: String,
    detail: String,
    hits: List<Hit>,
): List<Finding> {
    val source = if (module == Modules.WIFI) "Wi-Fi" else "BLE"
    val strongest = hits.maxWithOrNull(compareBy<Hit> { it.severity.rank }.thenBy { it.confidence })
    val fingerprint = strongest?.takeUnless { it.severity == Severity.INFO }?.let {
        Finding(
            key = "$module:$deviceId:${it.label}",
            severity = it.severity,
            confidence = it.confidence,
            title = "$source：${it.label}（$name）",
            detail = detail,
            module = module,
            evidence = hits.map { hit -> hit.evidence },
        )
    }
    return deviceFindings(fingerprint, "$module:rule:$deviceId", "命中关注规则（$source）：$name", module, detail)
}

/** 一条规则内的已填字段须全部匹配。白名单优先，黑名单命中单独列为关注线索。 */
object CustomRulesEngine {

    sealed class CreateResult {
        data class Ok(val rule: CustomRule) : CreateResult()
        data class Err(val message: String) : CreateResult()
    }

    private val MAC_OR_OUI_RE = Regex("^([0-9a-f]{2}:){2,5}[0-9a-f]{2}$")

    fun create(
        type: RuleListType,
        rawName: String,
        rawIp: String = "",
        rawPort: String = "",
        rawMacOrOui: String = "",
        rawKeyword: String = "",
        id: String = UUID.randomUUID().toString().take(8),
    ): CreateResult {
        val ip = rawIp.trim().ifEmpty { null }
        if (ip != null && Net.ipv4ToLong(ip) == null) {
            return CreateResult.Err("IP 格式无效，请输入 IPv4 地址（如 192.0.2.1）")
        }

        val portStr = rawPort.trim().ifEmpty { null }
        val port = if (portStr != null) {
            val p = portStr.toIntOrNull()
            if (p == null || p !in 1..65535) {
                return CreateResult.Err("端口必须是 1–65535 的整数")
            }
            p
        } else {
            null
        }

        val macRaw = rawMacOrOui.trim().ifEmpty { null }
        val macOrOui = if (macRaw != null) {
            val norm = macRaw.lowercase().replace('-', ':')
            if (!MAC_OR_OUI_RE.matches(norm)) {
                return CreateResult.Err("MAC/OUI 格式无效，例：00:00:5e 或 00:00:5e:00:53:01")
            }
            norm
        } else {
            null
        }

        val keyword = rawKeyword.trim().ifEmpty { null }

        if (ip == null && port == null && macOrOui == null && keyword == null) {
            return CreateResult.Err("请至少填写 IP、端口、MAC/OUI 或名称关键词中的任意一项")
        }

        val autoName = buildList {
            if (ip != null && port != null) add("$ip:$port")
            else {
                ip?.let { add(it) }
                port?.let { add("端口 $it") }
            }
            macOrOui?.let { add(it) }
            keyword?.let { add(it) }
        }.joinToString(" / ")

        val finalName = rawName.trim().ifEmpty { autoName }
        return CreateResult.Ok(
            CustomRule(
                id = id,
                type = type,
                name = finalName,
                ip = ip,
                port = port,
                macOrOui = macOrOui,
                keyword = keyword,
            ),
        )
    }

    fun matches(rule: CustomRule, subject: MatchSubject): Boolean {
        if (rule.ip == null && rule.port == null && rule.macOrOui == null && rule.keyword == null) {
            return false
        }
        if (rule.ip != null) {
            if (subject.ip == null || !subject.ip.equals(rule.ip, ignoreCase = true)) return false
        }
        if (rule.port != null) {
            if (rule.port !in subject.ports) return false
        }
        if (rule.macOrOui != null) {
            val norm = Fingerprint.normalizeMac(subject.mac) ?: return false
            if (norm != rule.macOrOui && !norm.startsWith("${rule.macOrOui}:")) return false
        }
        if (rule.keyword != null) {
            val hit = subject.texts.any { it.isNotBlank() && it.contains(rule.keyword, ignoreCase = true) }
            if (!hit) return false
        }
        return true
    }

    /** 评估目标命中的黑白名单：白名单优先豁免 */
    fun evaluate(rules: List<CustomRule>, subject: MatchSubject): RuleVerdict {
        if (rules.isEmpty()) return RuleVerdict()
        for (r in rules) {
            if (r.type == RuleListType.WHITELIST && matches(r, subject)) {
                return RuleVerdict(whitelistedBy = r)
            }
        }
        val blacks = rules.filter { it.type == RuleListType.BLACKLIST && matches(it, subject) }
        return RuleVerdict(blacklistedBy = blacks)
    }

    /** 每行存一条规则，字段用制表符分隔。 */
    fun serialize(rules: List<CustomRule>): String = rules.joinToString("\n") { r ->
        listOf(
            r.id,
            r.type.name,
            r.name,
            r.ip.orEmpty(),
            r.port?.toString().orEmpty(),
            r.macOrOui.orEmpty(),
            r.keyword.orEmpty(),
        ).joinToString("\t") { esc(it) }
    }

    fun deserialize(raw: String?): List<CustomRule> {
        if (raw.isNullOrBlank()) return emptyList()
        val out = ArrayList<CustomRule>()
        for (line in raw.split('\n')) {
            if (line.isBlank()) continue
            val cols = line.split('\t').map { unesc(it) }
            if (cols.size < 7) continue
            val type = RuleListType.entries.firstOrNull { it.name == cols[1] } ?: continue
            val res = create(
                type = type,
                rawName = cols[2],
                rawIp = cols[3],
                rawPort = cols[4],
                rawMacOrOui = cols[5],
                rawKeyword = cols[6],
                id = cols[0].ifBlank { UUID.randomUUID().toString().take(8) },
            )
            if (res is CreateResult.Ok) out.add(res.rule)
        }
        return out
    }

    private fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\t", "\\t")
        .replace("\n", "\\n")
        .replace("\r", "")

    private fun unesc(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val n = s[i + 1]) {
                    't' -> sb.append('\t')
                    'n' -> sb.append('\n')
                    '\\' -> sb.append('\\')
                    else -> sb.append(n)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}

/**
 * SharedPreferences 持久化存储，主线程/后台协程并发安全（不可变 List 快照）。
 */
class CustomRulesStore(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val _rules = MutableStateFlow(CustomRulesEngine.deserialize(prefs.getString(KEY_RULES, null)))
    val rules: StateFlow<List<CustomRule>> = _rules.asStateFlow()

    fun add(rule: CustomRule) {
        synchronized(lock) {
            val next = listOf(rule) + _rules.value.filterNot { it.id == rule.id }
            save(next)
        }
    }

    fun remove(id: String) {
        synchronized(lock) {
            save(_rules.value.filterNot { it.id == id })
        }
    }

    fun flipType(id: String) {
        synchronized(lock) {
            val next = _rules.value.map { r ->
                if (r.id == id) {
                    r.copy(type = if (r.type == RuleListType.BLACKLIST) RuleListType.WHITELIST else RuleListType.BLACKLIST)
                } else {
                    r
                }
            }
            save(next)
        }
    }

    /** 黑名单里用户指定的端口（非默认端口也会被局域网扫到） */
    fun extraLanPorts(): Set<Int> = _rules.value
        .filter { it.type == RuleListType.BLACKLIST }
        .mapNotNull { it.port }
        .toSet()

    /** 黑名单里用户指定的特定 IP */
    fun extraLanIps(): Set<String> = _rules.value
        .filter { it.type == RuleListType.BLACKLIST }
        .mapNotNull { it.ip }
        .toSet()

    private fun save(list: List<CustomRule>) {
        _rules.value = list
        prefs.edit().putString(KEY_RULES, CustomRulesEngine.serialize(list)).apply()
    }

    companion object {
        private const val PREFS_NAME = "glintwatch_custom_rules"
        private const val KEY_RULES = "rules_v1"
    }
}
