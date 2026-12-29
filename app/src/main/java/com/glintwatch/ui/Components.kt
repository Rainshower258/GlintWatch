package com.glintwatch.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glintwatch.R
import com.glintwatch.core.Bar
import com.glintwatch.core.Finding
import com.glintwatch.core.Metric
import com.glintwatch.core.RowItem
import com.glintwatch.core.RuleListType
import com.glintwatch.core.Severity
import com.glintwatch.i18n.msg

/** 深色巡检界面共用的颜色与严重程度映射。 */
object Sh {
    val Bg = Color(0xFF0A0F17)
    val Surface = Color(0xFF141B26)
    val Surface2 = Color(0xFF1B2433)
    val GlassFill = Color(0xCC151D29)
    val GlassDock = Color(0xEB111824)
    val GlassHighlightTop = Color(0x1EFFFFFF)
    val GlassHighlightBottom = Color(0x05FFFFFF)
    val Accent = Color(0xFF5BB5A8) // 柔海沫青，不刺眼
    val AccentSoft = Color(0x245BB5A8)
    val PrimaryBtn = Color(0xFF89BDD0) // 柔雾冰蓝主按键，去高光眩眼
    val PrimaryBtnText = Color(0xFF09131C)
    val Text = Color(0xFFE4ECF4)
    val Dim = Color(0xFF8B9BB0)
    val Line = Color(0x1EFFFFFF)

    val GlassBorder: Brush
        get() = Brush.verticalGradient(listOf(GlassHighlightTop, GlassHighlightBottom))

    fun of(s: Severity): Color = when (s) {
        Severity.INFO -> Color(0xFF8598AE)
        Severity.LOW -> Color(0xFF72A7D4)
        Severity.MEDIUM -> Color(0xFFD6A45C)
        Severity.HIGH -> Color(0xFFDC7B66)
        Severity.CRITICAL -> Color(0xFFD86675)
    }
}

val PillShape = RoundedCornerShape(999.dp)
val GlassCardShape = RoundedCornerShape(24.dp)
val InnerGlassShape = RoundedCornerShape(18.dp)

/** 半透明背景与顶部描边的通用卡片。 */
@Composable
fun SectionCard(
    title: String? = null,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    content: @Composable () -> Unit,
) {
    val fill = tint ?: Sh.GlassFill
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(GlassCardShape)
            .background(fill)
            .border(1.dp, Sh.GlassBorder, GlassCardShape)
            .padding(16.dp),
    ) {
        if (title != null) {
            Text(
                title,
                color = Sh.Text,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (subtitle != null) {
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = Sh.Dim, fontSize = 11.sp, lineHeight = 16.sp)
        }
        if (title != null || subtitle != null) Spacer(Modifier.height(10.dp))
        content()
    }
}

/** 柔光主操作胶囊按钮 */
@Composable
fun GlassPrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Sh.PrimaryBtn,
    textColor: Color = Sh.PrimaryBtnText,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(PillShape)
            .background(color)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = textColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** 柔光次级磨砂胶囊按钮 */
@Composable
fun GlassSecondaryButton(
    text: String,
    modifier: Modifier = Modifier,
    tint: Color = Color(0x14FFFFFF),
    textColor: Color = Sh.Text,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(PillShape)
            .background(tint)
            .border(1.dp, Sh.GlassBorder, PillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = textColor, fontSize = 12.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}

/** 页内胶囊分段条（网络 4 段 / 物理 3 段 / 记录 3 段） */
@Composable
fun LiquidSegmentBar(
    items: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(PillShape)
            .background(Color(0xB8111824))
            .border(1.dp, Sh.GlassBorder, PillShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEach { (id, label) ->
            val on = id == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(PillShape)
                    .background(if (on) Color(0x28FFFFFF) else Color.Transparent)
                    .then(
                        if (on) Modifier.border(1.dp, Sh.GlassBorder, PillShape) else Modifier,
                    )
                    .clickable { onSelect(id) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (on) Sh.Text else Sh.Dim,
                    fontSize = 12.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

data class DockItem(val id: String, val label: String, val icon: ImageVector)

/** 底部 4 栏悬浮柔雾玻璃底栏 */
@Composable
fun FloatingGlassDock(
    items: List<DockItem>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = PillShape,
        color = Sh.GlassDock,
        border = BorderStroke(1.dp, Sh.GlassBorder),
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                val active = item.id == selected
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(PillShape)
                        .background(if (active) Sh.AccentSoft else Color.Transparent)
                        .clickable { onSelect(item.id) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                        tint = if (active) Sh.Accent else Sh.Dim,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        item.label,
                        color = if (active) Sh.Text else Sh.Dim,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 右上角轻指引「?」圆按钮 */
@Composable
fun HelpPillButton(onClick: () -> Unit) {
    val description = msg(R.string.help)
    Box(
        modifier = Modifier
            .size(32.dp)
            .semantics { contentDescription = description }
            .clip(CircleShape)
            .background(Color(0x16FFFFFF))
            .border(1.dp, Sh.GlassBorder, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text("?", color = Sh.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 简洁三句轻指引弹窗（按需查看，不占主屏） */
@Composable
fun GuideDialog(title: String, tips: List<String>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Sh.Surface,
        shape = GlassCardShape,
        title = { Text(title, color = Sh.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tips.forEach { t ->
                    Text(t, color = Sh.Dim, fontSize = 12.sp, lineHeight = 18.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(msg(R.string.common_got_it), color = Sh.Accent)
            }
        },
    )
}

@Composable
fun SeverityBadge(severity: Severity, text: String? = null) {
    val c = Sh.of(severity)
    Box(
        Modifier
            .clip(PillShape)
            .background(c.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text ?: severity.label,
            color = c,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
fun MiniBar(fraction: Float, color: Color, height: Int = 6) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(PillShape)
            .background(Color(0x18FFFFFF)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(height.dp)
                .clip(PillShape)
                .background(color),
        )
    }
}

@Composable
fun MetricGrid(metrics: List<Metric>) {
    if (metrics.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        metrics.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { m ->
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(InnerGlassShape)
                            .background(Color(0x10FFFFFF))
                            .border(1.dp, Sh.GlassBorder, InnerGlassShape)
                            .padding(11.dp),
                    ) {
                        Text(m.label, color = Sh.Dim, fontSize = 10.sp)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            m.value,
                            color = if (m.severity == Severity.INFO) Sh.Text else Sh.of(m.severity),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                        )
                        if (m.hint != null) {
                            Spacer(Modifier.height(2.dp))
                            Text(m.hint, color = Sh.Dim, fontSize = 9.sp, lineHeight = 12.sp)
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun BarChart(bars: List<Bar>) {
    if (bars.isEmpty()) return
    val maxAbs = bars.maxOfOrNull { kotlin.math.abs(it.fraction) }?.coerceAtLeast(0.0001f) ?: 1f
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        bars.forEach { b ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    b.label,
                    color = Sh.Dim,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(54.dp),
                )
                Box(Modifier.weight(1f)) {
                    MiniBar(kotlin.math.abs(b.fraction) / maxAbs, Sh.of(b.severity))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    b.text,
                    color = Sh.Text,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.width(44.dp),
                )
            }
        }
    }
}

@Composable
fun ItemRow(
    row: RowItem,
    onSelect: ((RowItem) -> Unit)? = null,
    onQuickRule: ((RowItem, RuleListType) -> Unit)? = null,
    selected: Boolean = false,
) {
    var expanded by remember(row.id) { mutableStateOf(false) }
    val bg = when {
        selected -> Sh.AccentSoft
        row.isBlacklisted || row.severity.rank >= Severity.HIGH.rank -> Sh.of(row.severity).copy(alpha = 0.11f)
        else -> Color(0x0EFFFFFF)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(InnerGlassShape)
            .background(bg)
            .border(1.dp, Sh.GlassBorder, InnerGlassShape)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        row.title,
                        color = Sh.Text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (row.badge != null) {
                        Spacer(Modifier.width(6.dp))
                        SeverityBadge(row.severity, row.badge)
                    }
                }
                if (row.subtitle != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(row.subtitle, color = Sh.Dim, fontSize = 10.sp, lineHeight = 14.sp)
                }
            }
            if (row.trailing != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    row.trailing,
                    color = Sh.of(row.severity),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.End,
                    modifier = Modifier.widthIn(max = 110.dp),
                )
            }
        }
        if (row.fraction != null && row.fraction > 0f) {
            Spacer(Modifier.height(7.dp))
            MiniBar(row.fraction, Sh.of(row.severity), 4)
        }
        val canQuickRule = onQuickRule != null &&
            (row.quickIp != null || row.quickMac != null || row.quickKeyword != null)
        if (row.evidence.isNotEmpty() || (onSelect != null && row.selectable) || canQuickRule) {
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (row.evidence.isNotEmpty()) {
                    TextButtonPlain(if (expanded) msg(R.string.common_hide_details) else msg(R.string.common_details, row.evidence.size)) {
                        expanded = !expanded
                    }
                }
                if (onSelect != null && row.selectable) {
                    TextButtonPlain(msg(R.string.common_track)) { onSelect(row) }
                }
                if (canQuickRule && !row.isWhitelisted) {
                    TextButtonPlain(msg(R.string.common_mark_as_mine)) { onQuickRule!!(row, RuleListType.WHITELIST) }
                }
                if (canQuickRule && !row.isBlacklisted) {
                    TextButtonPlain(msg(R.string.common_watch)) { onQuickRule!!(row, RuleListType.BLACKLIST) }
                }
            }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                row.evidence.forEach {
                    Text("· $it", color = Sh.Dim, fontSize = 10.sp, lineHeight = 15.sp)
                }
            }
        }
    }
}

@Composable
fun TextButtonPlain(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = Sh.Text,
        fontSize = 11.sp,
        modifier = Modifier
            .clip(PillShape)
            .background(Color(0x16FFFFFF))
            .border(1.dp, Sh.GlassBorder, PillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
fun FindingCard(f: Finding, onLocate: (() -> Unit)? = null) {
    var expanded by remember(f.key, f.title) { mutableStateOf(false) }
    val c = Sh.of(f.severity)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(InnerGlassShape)
            .background(c.copy(alpha = 0.10f))
            .border(1.dp, Sh.GlassBorder, InnerGlassShape)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SeverityBadge(f.severity)
            Spacer(Modifier.width(6.dp))
            Text(msg(R.string.common_confidence, f.confidence), color = c, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            Spacer(Modifier.weight(1f))
            Text(moduleLabel(f.module), color = Sh.Dim, fontSize = 10.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(f.title, color = Sh.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(2.dp))
        Text(f.detail, color = Sh.Dim, fontSize = 11.sp, lineHeight = 16.sp)
        if (f.evidence.isNotEmpty() || onLocate != null) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (f.evidence.isNotEmpty()) {
                    TextButtonPlain(if (expanded) msg(R.string.common_hide_evidence) else msg(R.string.common_evidence, f.evidence.size)) {
                        expanded = !expanded
                    }
                }
                if (onLocate != null) {
                    TextButtonPlain(msg(R.string.common_view)) { onLocate() }
                }
            }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                f.evidence.forEach {
                    Text("· $it", color = Sh.Dim, fontSize = 10.sp, lineHeight = 15.sp)
                }
            }
        }
    }
}

private fun moduleLabel(id: String): String = when (id) {
    "wifi" -> msg(R.string.main_wi_fi)
    "ble" -> msg(R.string.main_bluetooth)
    "lan" -> msg(R.string.main_lan)
    "sweep" -> msg(R.string.common_quick_scan)
    "cell" -> msg(R.string.main_cellular)
    "mag" -> msg(R.string.common_magnetic)
    "ir" -> msg(R.string.common_ir_reflections)
    else -> id
}

@Composable
fun StatusPill(running: Boolean, text: String) {
    val c = if (running) Sh.Accent else Sh.Dim
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(c),
        )
        Spacer(Modifier.width(6.dp))
        Text(text, color = c, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

@Composable
fun KeyValue(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(k, color = Sh.Dim, fontSize = 11.sp, modifier = Modifier.width(88.dp))
        Text(v, color = Sh.Text, fontSize = 11.sp, modifier = Modifier.weight(1f))
    }
}
