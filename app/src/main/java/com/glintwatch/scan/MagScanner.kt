package com.glintwatch.scan

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.glintwatch.R
import com.glintwatch.core.AppLog
import com.glintwatch.core.Bar
import com.glintwatch.core.Crash
import com.glintwatch.core.Detector
import com.glintwatch.core.Finding
import com.glintwatch.core.Metric
import com.glintwatch.core.ModuleUiState
import com.glintwatch.core.Modules
import com.glintwatch.core.RowItem
import com.glintwatch.core.Severity
import com.glintwatch.i18n.UiMessage
import com.glintwatch.i18n.msg
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sqrt

/** 通过磁力计记录相对环境基线的持续偏移。金属结构、扬声器和磁吸附件均可影响读数。 */
class MagScanner(private val ctx: Context) : Detector {

    override val id = Modules.MAG
    override val title get() = msg(R.string.mag_magnetic_field_scan)

    private val _state = MutableStateFlow(ModuleUiState(id = id, title = title))
    override val state: StateFlow<ModuleUiState> = _state.asStateFlow()

    private val sm = ctx.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    /** 主线程用新列表替换采样窗口。发布协程通过 volatile 引用读取完整快照。 */
    @Volatile
    private var history: List<Float> = emptyList()

    @Volatile
    private var baselineWindow: List<Float> = emptyList()

    @Volatile
    private var peak = 0f

    @Volatile
    private var peakAt = 0L

    @Volatile
    private var baseline = 0f

    @Volatile
    private var calibrated = false

    @Volatile
    private var cur = 0f

    /** 只由 publish 协程读写；主线程想清零时设 resetRequested，由 publish 自己执行 */
    private var overSince = 0L
    private var reported = false

    /** 最近一次异常（publish 协程独占）：异常结束后结论再保留 ANOMALY_HOLD_MS，扫过去也看得见 */
    private var lastAnomalyAt = 0L
    private var lastAnomalyDev = 0f

    @Volatile
    private var resetRequested = false
    private val log = ArrayDeque<String>()

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val m = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
            cur = m
            history = (history + m).takeLast(90)
            if (!calibrated) {
                val win = (baselineWindow + m).takeLast(40)
                baselineWindow = win
                if (win.size >= 40) {
                    val b = median(win)
                    baseline = b
                    calibrated = true
                    note(msg(R.string.mag_baseline_set_t, b))
                }
            }
            if (m > peak) {
                peak = m
                peakAt = System.currentTimeMillis()
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    override fun start() {
        if (job?.isActive == true) return
        val s = sm?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        if (s == null) {
            _state.update {
                it.copy(available = false, unavailableReason = UiMessage(R.string.mag_this_phone_has_no_magnetic_field), statusMessage = UiMessage(R.string.report_unavailable))
            }
            return
        }
        if (!sm.registerListener(listener, s, SensorManager.SENSOR_DELAY_GAME)) {
            _state.update { it.copy(running = false, available = false, unavailableReason = UiMessage(R.string.mag_could_not_start_the_magnetometer), statusMessage = UiMessage(R.string.report_unavailable)) }
            return
        }
        note(msg(R.string.mag_magnetometer_active_measuring_baseline_about_seconds))
        job = scope.launch {
            _state.update { it.copy(running = true, available = true, unavailableReason = null, statusMessage = UiMessage(R.string.mag_measuring_magnetic_field)) }
            while (true) {
                try {
                    publish()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Exception) {
                    Crash.log(id, t)
                    note(msg(R.string.ble_summary_error, Crash.describe(t)))
                }
                delay(150)
            }
        }
    }

    override fun stop() {
        try {
            sm?.unregisterListener(listener)
        } catch (e: RuntimeException) {
            Crash.log(id, e)
        }
        job?.cancel()
        job = null
        _state.update { it.copy(running = false, statusMessage = UiMessage(R.string.tracker_stopped)) }
    }

    override fun close() {
        stop()
        scope.cancel()
    }

    /** 界面上的"重新校准基线"按钮 */
    fun recalibrate() {
        calibrated = false
        baselineWindow = emptyList()
        peak = 0f
        peakAt = 0L
        resetRequested = true
        note(msg(R.string.mag_recalibrating_hold_the_phone_still_away))
    }

    private fun publish() {
        val now = System.currentTimeMillis()
        if (resetRequested) {
            resetRequested = false
            reported = false
            overSince = 0L
            lastAnomalyAt = 0L
            lastAnomalyDev = 0f
        }
        val cal = calibrated
        val base = baseline
        val dev = if (cal) abs(cur - base) else 0f

        val findings = ArrayList<Finding>()
        // 偏移须持续 1.5 秒才触发。恢复后保留最近的提示，便于用户回看。
        val active: Boolean
        if (dev > THRESHOLD_UT) {
            if (overSince == 0L) overSince = now
            active = now - overSince > 1500
            if (active) {
                if (!reported) {
                    reported = true
                    note(msg(R.string.mag_magnetic_anomaly_t_from_baseline, dev))
                }
                lastAnomalyAt = now
                lastAnomalyDev = maxOf(lastAnomalyDev, dev)
            }
        } else {
            active = false
            overSince = 0L
            reported = false
        }
        if (lastAnomalyAt != 0L && now - lastAnomalyAt < ANOMALY_HOLD_MS) {
            val at = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(lastAnomalyAt))
            findings.add(
                Finding(
                    key = "mag:anomaly",
                    severity = Severity.MEDIUM,
                    confidence = 42,
                    title = if (active) msg(R.string.mag_magnetic_field_deviates_by_t, dev)
                    else msg(R.string.mag_recent_magnetic_anomaly_peak_deviation_t, lastAnomalyDev, at),
                    detail = msg(R.string.mag_current_field_t_baseline_t, cur, base) +
                        msg(R.string.mag_possible_sources_include_mounts_speakers_metal) +
                        msg(R.string.mag_move_slowly_over_the_area_again),
                    module = id,
                    evidence = listOf(
                        msg(R.string.mag_now_t_baseline_t_peak_t, cur, base, peak),
                        msg(R.string.mag_peak_deviation_t_at, lastAnomalyDev, at),
                        msg(R.string.mag_threshold_t_for_over_s, THRESHOLD_UT),
                    ),
                ),
            )
        } else if (!active) {
            lastAnomalyDev = 0f
        }
        if (cur > 300f) {
            findings.add(
                Finding(
                    key = "mag:strong",
                    severity = Severity.LOW,
                    confidence = 30,
                    title = msg(R.string.mag_strong_magnetic_field_t, cur),
                    detail = msg(R.string.mag_this_exceeds_the_typical_earth_field),
                    module = id,
                )
            )
        }

        // 纵轴随当前采样窗口缩放。设置最小跨度以免放大传感器噪声。
        val hist = history
        val lo0 = (hist.minOrNull() ?: 0f)
        val hi0 = (hist.maxOrNull() ?: 0f)
        val mid = (lo0 + hi0) / 2f
        val span = (hi0 - lo0).coerceAtLeast(MIN_BAR_SPAN)
        val lo = mid - span / 2f
        val hi = mid + span / 2f
        val bars = hist.mapIndexed { i, v ->
            Bar(
                label = if (i % 15 == 0) "${hist.size - i}" else "",
                fraction = ((v - lo) / (hi - lo)).coerceIn(0f, 1f),
                text = "",
                severity = if (cal && abs(v - base) > THRESHOLD_UT) Severity.MEDIUM else Severity.INFO,
            )
        }

        val rows = ArrayList<RowItem>()
        rows.add(RowItem(id = "cur", title = msg(R.string.mag_field), trailing = "%.1f µT".format(cur), severity = sevOf(dev)))
        rows.add(
            RowItem(
                id = "base",
                title = msg(R.string.mag_baseline),
                trailing = "%.1f µT".format(base),
                subtitle = if (cal) msg(R.string.mag_median_of_the_last_samples) else msg(R.string.mag_measuring),
            )
        )
        rows.add(RowItem(id = "dev", title = msg(R.string.mag_deviation), trailing = "%.1f µT".format(dev), severity = sevOf(dev)))
        rows.add(
            RowItem(
                id = "peak",
                title = msg(R.string.mag_session_peak),
                trailing = "%.1f µT".format(peak),
                subtitle = if (peakAt > 0) msg(R.string.mag_at, stamp(peakAt)) else null,
            )
        )
        rows.add(
            RowItem(
                id = "thr",
                title = msg(R.string.mag_threshold),
                trailing = "%.0f µT".format(THRESHOLD_UT),
                subtitle = msg(R.string.mag_must_stay_above_this_for_s),
            )
        )

        val metrics = listOf(
            Metric(msg(R.string.mag_field), "%.1f µT".format(cur), msg(R.string.mag_earth_field_typically_t)),
            Metric(msg(R.string.mag_deviation), "%.1f µT".format(dev), msg(R.string.mag_larger_changes_stand_out)),
            Metric(msg(R.string.mag_peak), "%.1f µT".format(peak), if (peakAt > 0) stamp(peakAt) else null),
            Metric(msg(R.string.cell_status), if (!cal) msg(R.string.mag_calibrating) else if (dev > THRESHOLD_UT) msg(R.string.mag_anomaly) else msg(R.string.mag_normal),
                if (!cal) msg(R.string.mag_hold_still_for_seconds) else null),
        )

        _state.update {
            it.copy(
                running = true,
                available = true,
                unavailableReason = null,
                statusMessage = if (!cal) UiMessage(R.string.mag_measuring_baseline) else UiMessage(R.string.mag_live_threshold, THRESHOLD_UT),
                metrics = metrics,
                barsTitle = msg(R.string.mag_magnetic_field_t_ms_per_step, lo, hi),
                bars = bars,
                rowsTitle = msg(R.string.mag_readings),
                rows = rows,
                findings = findings,
                note = msg(R.string.mag_hold_the_phone_near_the_middle) +
                    msg(R.string.mag_pause_at_sudden_changes_and_check),
                tick = it.tick + 1,
                log = logSnapshot(),
            )
        }
    }

    private fun sevOf(dev: Float): Severity = when {
        dev > THRESHOLD_UT * 2 -> Severity.MEDIUM
        dev > THRESHOLD_UT -> Severity.LOW
        else -> Severity.INFO
    }

    private fun stamp(t: Long): String =
        java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(t))

    private fun note(s: String) {
        AppLog.i(id, s)
        synchronized(log) {
            log.addFirst("[${stamp(System.currentTimeMillis())}] $s")
            while (log.size > 40) log.removeLast()
        }
    }

    private fun logSnapshot(): List<String> = synchronized(log) { log.toList() }

    private fun median(list: List<Float>): Float {
        if (list.isEmpty()) return 0f
        val s = list.sorted()
        return s[s.size / 2]
    }

    companion object {
        /** 判定阈值（微特斯拉）。地磁约 25-65 µT，40 µT 的突变在手扫时区分度较好。 */
        const val THRESHOLD_UT = 40f

        /** 异常结束后结论保留多久 */
        const val ANOMALY_HOLD_MS = 60_000L

        /** 时间序列图的最小纵轴跨度，防止把噪声放大成"异常波动" */
        const val MIN_BAR_SPAN = 4f
    }
}
