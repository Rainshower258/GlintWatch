package com.glintwatch.ui

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.glintwatch.core.ModuleControl
import com.glintwatch.core.Modules
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glintwatch.RadarTarget
import com.glintwatch.core.Proximity
import com.glintwatch.core.RowItem
import com.glintwatch.core.Severity
import kotlinx.coroutines.delay

/** 用信号强度变化驱动寻踪页的图表和提示音。人体遮挡和多径反射均会影响读数。 */
@Composable
fun FinderScreen(
    bleRows: List<RowItem>,
    wifiRows: List<RowItem>,
    bleRunning: Boolean,
    wifiRunning: Boolean,
    requests: ModuleControl.Requests,
    onChannel: (String, Boolean) -> Unit,
    target: RadarTarget?,
    history: List<Int>,
    onSelect: (RadarTarget) -> Unit,
    onClear: () -> Unit,
    soundOn: Boolean,
    onSound: (Boolean) -> Unit,
    soundVolume: Int,
    onVolume: (Int) -> Unit,
    lostReason: String?,
    validUntilUs: Long?,
) {
    val latest = history.lastOrNull()
    // 远近感（颜色/档位/进度条/提示音）统一按平滑值，单次跳变不改变判断
    val smooth = if (target?.kind == Modules.WIFI) latest else Proximity.smoothed(history)
    val level = smooth?.let { Proximity.level(it) }
    val ctx = LocalContext.current
    // 只读，不改：提示音走闹钟通道，闹钟音量为 0 时如实提醒
    val alarmVol = remember(soundOn) {
        try {
            (ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager).getStreamVolume(AudioManager.STREAM_ALARM)
        } catch (_: RuntimeException) {
            -1
        }
    }

    Column(Modifier.fillMaxWidth()) {
        SectionCard(
            title = "信号寻踪",
            subtitle = "选一个目标锁定，然后拿着手机缓慢移动；读数变大＝更近",
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("声音提示（越近响得越快）", color = Sh.Text, fontSize = 12.sp)
                    Text("人体遮挡会造成明显衰减，可用身体做「遮罩」判断方位", color = Sh.Dim, fontSize = 10.sp)
                }
                Switch(checked = soundOn, onCheckedChange = onSound)
            }
            Text("关闭声音会停止本页开启的扫描。网络页开启的扫描会继续。", color = Sh.Dim, fontSize = 11.sp)
            for ((id, label) in listOf(Modules.BLE to "蓝牙", Modules.WIFI to "Wi-Fi")) {
                val running = if (id == Modules.BLE) bleRunning else wifiRunning
                val status = when {
                    id in requests.modules && running -> "扫描中 · 网络页已开启"
                    id in requests.modules -> "等待扫描 · 网络页已开启"
                    running -> "扫描中"
                    id in requests.finder -> "等待扫描"
                    else -> "已停止"
                }
                ToggleRow("寻踪${label}扫描", status, id in requests.finder) { onChannel(id, it) }
            }
            if (soundOn) {
                Spacer(Modifier.height(6.dp))
                ChoiceRow(
                    label = "提示音音量",
                    hint = "只调提示音本身，不改系统音量；声音走「闹钟」通道，媒体静音也能听到",
                    choices = listOf(25, 50, 75, 100),
                    selected = soundVolume,
                    suffix = "%",
                    onPick = onVolume,
                )
                if (alarmVol == 0) {
                    Text(
                        "系统闹钟音量为 0，提示音会听不到：请在系统里调高闹钟音量",
                        color = Sh.of(Severity.MEDIUM),
                        fontSize = 10.sp,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "注意：RSSI 只是相对强度，受手握姿势、墙面反射、人体遮挡影响很大，" +
                    "不能换算成距离。请多次往返移动取趋势，不要看单次跳变。",
                color = Sh.of(Severity.MEDIUM),
                fontSize = 10.sp,
                lineHeight = 14.sp,
            )
        }

        if (target == null) {
            SectionCard(title = "选择要寻踪的目标", subtitle = "来自蓝牙与 Wi-Fi 两个模块的实时列表") {
                Text("蓝牙设备（按信号强度）", color = Sh.Dim, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                if (bleRows.isEmpty()) {
                    Text(if (bleRunning) "正在等待蓝牙广播…" else "暂无结果，可在上方开启蓝牙扫描", color = Sh.Dim, fontSize = 11.sp)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    bleRows.take(14).forEach { r ->
                        CandidateRow(r, "ble") { onSelect(RadarTarget("ble", r.id, r.title)) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Wi-Fi 热点（按信号强度）", color = Sh.Dim, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                if (wifiRows.isEmpty()) {
                    Text(if (wifiRunning) "正在等待 Wi-Fi 扫描结果…" else "暂无结果，可在上方开启 Wi-Fi 扫描", color = Sh.Dim, fontSize = 11.sp)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    wifiRows.take(14).forEach { r ->
                        CandidateRow(r, "wifi") { onSelect(RadarTarget("wifi", r.id, r.title)) }
                    }
                }
            }
        } else {
            SectionCard(title = "已锁定：${target.label}", subtitle = "${if (target.kind == "ble") "BLE" else "Wi-Fi"} · ${target.id}") {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        latest?.let { "$it" } ?: "--",
                        color = level?.let { Sh.of(it.severity) } ?: Sh.Dim,
                        fontSize = 52.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(" dBm", color = Sh.Dim, fontSize = 14.sp, modifier = Modifier.padding(bottom = 10.dp))
                    Spacer(Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(trendText(history), color = trendColor(history), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("近 ${history.size} 次采样", color = Sh.Dim, fontSize = 10.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (lostReason != null) {
                    Spacer(Modifier.height(4.dp))
                    Text("目标信号丢失：$lostReason", color = Sh.of(Severity.HIGH), fontSize = 11.sp, lineHeight = 15.sp)
                    Spacer(Modifier.height(4.dp))
                }
                MiniBar(Proximity.fraction(smooth ?: -100), level?.let { Sh.of(it.severity) } ?: Sh.Dim, 8)
                if (level != null) {
                    Spacer(Modifier.height(4.dp))
                    val basis = if (target.kind == Modules.WIFI) "最近一次观测" else "最近 4 次平均"
                    Text("距离感：${level.label}（$basis $smooth dBm）", color = Sh.of(level.severity), fontSize = 11.sp)
                }
                Spacer(Modifier.height(12.dp))

                // 历史曲线
                val minV = (history.minOrNull() ?: -100) - 3
                val maxV = (history.maxOrNull() ?: -30) + 3
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Sh.Bg),
                ) {
                    if (history.size >= 2) {
                        val span = (maxV - minV).coerceAtLeast(1)
                        val path = Path()
                        history.forEachIndexed { i, v ->
                            val x = size.width * i / (history.size - 1).toFloat()
                            val y = size.height * (1f - (v - minV).toFloat() / span)
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, Sh.Accent, style = Stroke(width = 3f))
                        // 峰值参考线
                        val peak = history.max()
                        val py = size.height * (1f - (peak - minV).toFloat() / span)
                        drawLine(
                            Color.White.copy(alpha = 0.25f),
                            Offset(0f, py),
                            Offset(size.width, py),
                            strokeWidth = 1.5f,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("当前", latest?.toString() ?: "--")
                    Chip("最强", history.maxOrNull()?.toString() ?: "--")
                    Chip("最弱", history.minOrNull()?.toString() ?: "--")
                    Chip("均值", history.takeLast(20).average().takeIf { !it.isNaN() }?.toInt()?.toString() ?: "--")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onClear) { Text("重新选择目标", fontSize = 12.sp) }
            }

            SectionCard(title = "怎么用声光反馈找方向") {
                Text(
                    "① 把手机竖在胸前，缓慢转身。每个方向稍作停留，观察信号变化。\n" +
                        "② 朝读数较强的方向走几步，再换个位置重复观察。墙壁、家具和人体遮挡都会影响读数。\n" +
                        "③ 信号持续较强时，目视检查附近物件。提示音反映信号强弱，无法测出距离或方位。",
                    color = Sh.Dim,
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                )
            }
        }
        Spacer(Modifier.height(92.dp))
    }

    // 声音提示（越强节奏越快）
    val latestState = rememberUpdatedState(smooth)
    val volumeState = rememberUpdatedState(soundVolume)
    val lostState = rememberUpdatedState(lostReason)

    val deadline = rememberUpdatedState(validUntilUs)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val channelRunning = if (target?.kind == Modules.BLE) bleRunning else wifiRunning
    if (soundOn && target != null && channelRunning) {
        LaunchedEffect(target, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val beeper = Beeper()
                try {
                    while (true) {
                        val v = latestState.value
                        val fresh = target.kind != Modules.WIFI ||
                            SystemClock.elapsedRealtimeNanos() / 1000 < (deadline.value ?: 0L)
                        if (v != null && fresh && lostState.value == null) {
                            beeper.beep(volumeState.value / 100f)
                            delay(Proximity.beepIntervalMs(v))
                        } else {
                            delay(400)
                        }
                    }
                } finally {
                    beeper.release()
                }
            }
        }
    }
}

@Composable
private fun CandidateRow(r: RowItem, kind: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Sh.Surface2)
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (kind == "ble") "BLE" else "WiFi",
            color = Sh.Dim,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(34.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(r.title, color = Sh.Text, fontSize = 12.sp)
            Text(r.id, color = Sh.Dim, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
        }
        Text(r.trailing ?: "", color = Sh.of(r.severity), fontSize = 11.sp)
    }
}

@Composable
private fun Chip(label: String, value: String) {
    Column(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Sh.Surface2)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(label, color = Sh.Dim, fontSize = 9.sp)
        Text(value, color = Sh.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

/** 近 5 次与之前均值的差，判断"正在靠近 / 远离" */
private fun trendText(h: List<Int>): String {
    if (h.size < 6) return "采样中…"
    val recent = h.takeLast(5).average()
    val before = h.dropLast(5).takeLast(10).average()
    val d = recent - before
    return when {
        d > 4 -> "↑ 正在靠近"
        d < -4 -> "↓ 正在远离"
        else -> "→ 基本没动"
    }
}

private fun trendColor(h: List<Int>): Color {
    val t = trendText(h)
    return when {
        t.startsWith("↑") -> Sh.Accent
        t.startsWith("↓") -> Sh.of(Severity.LOW)
        else -> Sh.Dim
    }
}

