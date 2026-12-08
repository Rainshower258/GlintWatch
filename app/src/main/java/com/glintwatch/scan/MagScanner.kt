package com.glintwatch.scan

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
    override val title = "磁场异常扫描"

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
                    note("基线已建立：%.1f µT".format(b))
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
                it.copy(available = false, unavailableReason = "本机没有磁力计（磁场传感器）", statusText = "不可用")
            }
            return
        }
        if (!sm.registerListener(listener, s, SensorManager.SENSOR_DELAY_GAME)) {
            _state.update { it.copy(running = false, available = false, unavailableReason = "磁力计注册失败", statusText = "不可用") }
            return
        }
        note("磁力计已启动，正在采集基线（约 2 秒）")
        job = scope.launch {
            _state.update { it.copy(running = true, available = true, unavailableReason = null, statusText = "正在采集磁场…") }
            while (true) {
                try {
                    publish()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Exception) {
                    Crash.log(id, t)
                    note("汇总异常：${Crash.describe(t)}")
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
        _state.update { it.copy(running = false, statusText = "已停止") }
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
        note("已请求重新校准：请把手机拿到远离可疑物体的位置保持 2 秒")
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
                    note("检测到磁场异常：偏离基线 %.0f µT".format(dev))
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
                    title = if (active) "磁场异常：偏离基线 %.0f µT".format(dev)
                    else "刚才出现过磁场异常（最大偏离 %.0f µT，%s）".format(lastAnomalyDev, at),
                    detail = "当前位置磁场强度 %.1f µT，基线 %.1f µT。".format(cur, base) +
                        "可能是磁吸支架、扬声器、金属结构或电机；也可能是摄像头的磁吸/马达。" +
                        "请缓慢移动手机复测，确认异常点是否可重复定位。",
                    module = id,
                    evidence = listOf(
                        "当前 %.1f µT / 基线 %.1f µT / 峰值 %.1f µT".format(cur, base, peak),
                        "最大偏离 %.1f µT（%s）".format(lastAnomalyDev, at),
                        "阈值 %.0f µT 且持续 >1.5s".format(THRESHOLD_UT),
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
                    title = "强磁场区域（%.0f µT）".format(cur),
                    detail = "强度远超地磁(约 25-65 µT)，通常是磁铁或大电流设备。请确认是否来自手机自身的扬声器。",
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
        rows.add(RowItem(id = "cur", title = "当前磁场", trailing = "%.1f µT".format(cur), severity = sevOf(dev)))
        rows.add(
            RowItem(
                id = "base",
                title = "动态基线",
                trailing = "%.1f µT".format(base),
                subtitle = if (cal) "由最近 40 个采样取中位数" else "正在建立…",
            )
        )
        rows.add(RowItem(id = "dev", title = "偏离基线", trailing = "%.1f µT".format(dev), severity = sevOf(dev)))
        rows.add(
            RowItem(
                id = "peak",
                title = "本次峰值",
                trailing = "%.1f µT".format(peak),
                subtitle = if (peakAt > 0) "出现在 ${stamp(peakAt)}" else null,
            )
        )
        rows.add(
            RowItem(
                id = "thr",
                title = "异常阈值",
                trailing = "%.0f µT".format(THRESHOLD_UT),
                subtitle = "超过并持续 1.5s 判定为异常",
            )
        )

        val metrics = listOf(
            Metric("当前磁场", "%.1f µT".format(cur), "地磁正常值约 25-65 µT"),
            Metric("偏离基线", "%.1f µT".format(dev), "越大越异常"),
            Metric("峰值", "%.1f µT".format(peak), if (peakAt > 0) stamp(peakAt) else null),
            Metric("状态", if (!cal) "校准中" else if (dev > THRESHOLD_UT) "异常" else "正常",
                if (!cal) "请把手机静止放置 2 秒" else null),
        )

        _state.update {
            it.copy(
                running = true,
                available = true,
                unavailableReason = null,
                statusText = if (!cal) "正在建立基线…" else "实时采样中 · 异常阈值 " + "%.0f µT".format(THRESHOLD_UT),
                metrics = metrics,
                barsTitle = "磁场强度时间序列（纵轴 %.1f–%.1f µT，每格 ~30ms）".format(lo, hi),
                bars = bars,
                rowsTitle = "读数",
                rows = rows,
                findings = findings,
                note = "方法：握手机中部（避开自带扬声器磁铁），贴着墙面/插座/装饰物缓慢平移，" +
                    "看到读数突然跳变就停下细查。磁异常只说明有磁性物体，不等于摄像头。",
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
