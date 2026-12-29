package com.glintwatch.ui

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.glintwatch.R
import com.glintwatch.RadarTarget
import com.glintwatch.core.ModuleControl
import com.glintwatch.core.Modules
import com.glintwatch.core.Proximity
import com.glintwatch.core.RowItem
import com.glintwatch.core.Severity
import com.glintwatch.i18n.msg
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
            title = msg(R.string.tracker_signal_tracker),
            subtitle = msg(R.string.tracker_intro),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(msg(R.string.tracker_audio_cues), color = Sh.Text, fontSize = 12.sp)
                    Text(msg(R.string.tracker_audio_hint), color = Sh.Dim, fontSize = 10.sp)
                }
                Switch(checked = soundOn, onCheckedChange = onSound)
            }
            Text(msg(R.string.tracker_audio_stop_hint), color = Sh.Dim, fontSize = 11.sp)
            for ((id, label) in listOf(Modules.BLE to msg(R.string.tracker_bluetooth), Modules.WIFI to "Wi-Fi")) {
                val running = if (id == Modules.BLE) bleRunning else wifiRunning
                val status = when {
                    id in requests.modules && running -> msg(R.string.tracker_scanning_network_tab_active)
                    id in requests.modules -> msg(R.string.tracker_waiting_network_tab_active)
                    running -> msg(R.string.lan_scanning)
                    id in requests.finder -> msg(R.string.tracker_waiting)
                    else -> msg(R.string.tracker_stopped)
                }
                ToggleRow(msg(R.string.tracker_track_via, label), status, id in requests.finder) { onChannel(id, it) }
            }
            if (soundOn) {
                Spacer(Modifier.height(6.dp))
                ChoiceRow(
                    label = msg(R.string.tracker_cue_volume),
                    hint = msg(R.string.tracker_volume_hint),
                    choices = listOf(25, 50, 75, 100),
                    selected = soundVolume,
                    suffix = "%",
                    onPick = onVolume,
                )
                if (alarmVol == 0) {
                    Text(
                        msg(R.string.tracker_alarm_muted),
                        color = Sh.of(Severity.MEDIUM),
                        fontSize = 10.sp,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                msg(R.string.tracker_rssi_limitations) +
                    msg(R.string.tracker_rssi_trends),
                color = Sh.of(Severity.MEDIUM),
                fontSize = 10.sp,
                lineHeight = 14.sp,
            )
        }

        if (target == null) {
            SectionCard(title = msg(R.string.tracker_choose_a_target), subtitle = msg(R.string.tracker_live_bluetooth_and_wi_fi_results)) {
                Text(msg(R.string.tracker_bluetooth_by_signal_strength), color = Sh.Dim, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                if (bleRows.isEmpty()) {
                    Text(if (bleRunning) msg(R.string.tracker_waiting_for_bluetooth_signals) else msg(R.string.tracker_no_results_turn_on_bluetooth_scanning), color = Sh.Dim, fontSize = 11.sp)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    bleRows.take(14).forEach { r ->
                        CandidateRow(r, "ble") { onSelect(RadarTarget("ble", r.id, r.title)) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(msg(R.string.tracker_wi_fi_by_signal_strength), color = Sh.Dim, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                if (wifiRows.isEmpty()) {
                    Text(if (wifiRunning) msg(R.string.tracker_waiting_for_wi_fi_results) else msg(R.string.tracker_no_results_turn_on_wi_fi), color = Sh.Dim, fontSize = 11.sp)
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    wifiRows.take(14).forEach { r ->
                        CandidateRow(r, "wifi") { onSelect(RadarTarget("wifi", r.id, r.title)) }
                    }
                }
            }
        } else {
            SectionCard(title = msg(R.string.tracker_tracking, target.label), subtitle = "${if (target.kind == "ble") "BLE" else "Wi-Fi"} · ${target.id}") {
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
                        Text(msg(R.string.tracker_last_samples, history.size), color = Sh.Dim, fontSize = 10.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (lostReason != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(msg(R.string.tracker_signal_lost, lostReason), color = Sh.of(Severity.HIGH), fontSize = 11.sp, lineHeight = 15.sp)
                    Spacer(Modifier.height(4.dp))
                }
                MiniBar(Proximity.fraction(smooth ?: -100), level?.let { Sh.of(it.severity) } ?: Sh.Dim, 8)
                if (level != null) {
                    Spacer(Modifier.height(4.dp))
                    val basis = if (target.kind == Modules.WIFI) msg(R.string.tracker_latest) else msg(R.string.tracker_sample_average)
                    Text(msg(R.string.tracker_signal_dbm, level.label, basis, smooth), color = Sh.of(level.severity), fontSize = 11.sp)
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
                    Chip(msg(R.string.tracker_now), latest?.toString() ?: "--")
                    Chip(msg(R.string.tracker_peak), history.maxOrNull()?.toString() ?: "--")
                    Chip(msg(R.string.tracker_low), history.minOrNull()?.toString() ?: "--")
                    Chip(msg(R.string.tracker_avg), history.takeLast(20).average().takeIf { !it.isNaN() }?.toInt()?.toString() ?: "--")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onClear) { Text(msg(R.string.tracker_change_target), fontSize = 12.sp) }
            }

            SectionCard(title = msg(R.string.tracker_how_to_follow_a_signal)) {
                Text(
                    msg(R.string.guide_tracker_step_1) +
                        msg(R.string.guide_tracker_step_2) +
                        msg(R.string.guide_tracker_step_3),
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
    if (h.size < 6) return msg(R.string.tracker_sampling)
    val recent = h.takeLast(5).average()
    val before = h.dropLast(5).takeLast(10).average()
    val d = recent - before
    return when {
        d > 4 -> msg(R.string.tracker_stronger)
        d < -4 -> msg(R.string.tracker_weaker)
        else -> msg(R.string.tracker_steady)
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

