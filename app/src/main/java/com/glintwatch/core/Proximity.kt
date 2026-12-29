package com.glintwatch.core

import com.glintwatch.R
import com.glintwatch.i18n.msg
import kotlin.math.roundToInt

/** 将信号强度映射为提示音间隔和显示档位。阈值只表示相对强弱。 */
object Proximity {

    /** (RSSI, 间隔毫秒) 锚点，中间线性插值 */
    private val ANCHORS = listOf(
        -90 to 1200L,
        -60 to 700L,
        -50 to 450L,
        -40 to 250L,
        -35 to 100L,
    )

    /** 取最近四个有效读数的均值，减少短时波动。 */
    fun smoothed(history: List<Int>): Int? =
        if (history.isEmpty()) null else history.takeLast(4).average().roundToInt()

    fun beepIntervalMs(rssi: Int): Long {
        if (rssi <= ANCHORS.first().first) return ANCHORS.first().second
        if (rssi >= ANCHORS.last().first) return ANCHORS.last().second
        for (i in 0 until ANCHORS.size - 1) {
            val (r0, t0) = ANCHORS[i]
            val (r1, t1) = ANCHORS[i + 1]
            if (rssi in r0..r1) {
                val f = (rssi - r0).toDouble() / (r1 - r0)
                return (t0 + (t1 - t0) * f).roundToInt().toLong()
            }
        }
        return ANCHORS.last().second
    }

    enum class Level(private val labelId: Int, val severity: Severity) {
        FAR(R.string.signal_weak, Severity.INFO),
        NEAR(R.string.signal_moderate, Severity.LOW),
        CLOSE(R.string.signal_strong, Severity.MEDIUM),
        TOUCH(R.string.signal_very_strong, Severity.HIGH);

        val label: String get() = msg(labelId)
    }

    fun level(rssi: Int): Level = when {
        rssi >= -35 -> Level.TOUCH
        rssi >= -45 -> Level.CLOSE
        rssi >= -60 -> Level.NEAR
        else -> Level.FAR
    }

    /** 进度条：−95 为空，−35 满格 */
    fun fraction(rssi: Int): Float = ((rssi + 95).coerceIn(0, 60)) / 60f
}
