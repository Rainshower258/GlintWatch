package com.glintwatch.core

import com.glintwatch.R
import com.glintwatch.i18n.msg

/** 检测相对邻域更亮的点光源。通过积分图计算窗口均值，合并四邻域候选格，按面积和外环对比度筛选。 */
object GlintDetector {

    data class Glint(
        /** 质心，0..1 归一化坐标（传感器原始方向） */
        val nx: Float,
        val ny: Float,
        val peak: Int,
        val ringMean: Int,
        val area: Int,
    ) {
        val contrast: Int get() = peak - ringMean
    }

    data class Result(
        /** 按局部对比度从高到低 */
        val glints: List<Glint>,
        /** 最大的"整片发亮"区域面积（格），用于提示"光斑来自手电照亮的平面" */
        val largestBrightArea: Int,
    )

    /** 反光点自身亮度下限：手电打到微凸镜片的高光通常接近饱和，较高下限可过滤金属边框微弱高光 */
    const val MIN_PEAK = 220

    /** 比周围窗口均值亮出这么多才算"锐" */
    const val MIN_LOCAL_CONTRAST = 70

    /** 窗口半径（格）：窗口为 (2R+1)²，也是外环宽度 */
    const val RADIUS = 4

    /** 限制连通亮区的面积，排除大片反光。单位为细网格的格数。 */
    const val MAX_AREA = 16

    enum class Sensitivity(private val labelId: Int) {
        CONSERVATIVE(R.string.sensitivity_low),
        STANDARD(R.string.sensitivity_standard),
        SENSITIVE(R.string.sensitivity_high);

        val label: String get() = msg(labelId)
    }

    /** 统计"整片发亮"用的亮度门槛 */
    const val BRIGHT_LEVEL = 200

    /**
     * 红外点光源检测标准参数（配合 160×120 `secondMaxPool` 抗高 ISO 单像素热噪）：
     * [IR_MAX_AREA] 限制亮区面积，过滤门缝或屏幕漏光。
     */
    const val IR_MIN_PEAK = 120
    const val IR_MIN_LOCAL_CONTRAST = 55
    const val IR_MAX_AREA = 64

    fun detectIr(g: IntArray, w: Int, h: Int, sensitivity: Sensitivity = Sensitivity.STANDARD): Result =
        when (sensitivity) {
            Sensitivity.CONSERVATIVE -> detect(g, w, h, minPeak = 155, minLocalContrast = 75, maxArea = 48)
            Sensitivity.STANDARD -> detect(g, w, h, IR_MIN_PEAK, IR_MIN_LOCAL_CONTRAST, IR_MAX_AREA)
            Sensitivity.SENSITIVE -> detect(g, w, h, minPeak = 92, minLocalContrast = 40, maxArea = 80)
        }

    fun detectGlint(g: IntArray, w: Int, h: Int, sensitivity: Sensitivity = Sensitivity.STANDARD): Result =
        when (sensitivity) {
            Sensitivity.CONSERVATIVE -> detect(g, w, h, minPeak = 235, minLocalContrast = 88, maxArea = 12)
            Sensitivity.STANDARD -> detect(g, w, h, MIN_PEAK, MIN_LOCAL_CONTRAST, MAX_AREA)
            Sensitivity.SENSITIVE -> detect(g, w, h, minPeak = 195, minLocalContrast = 55, maxArea = 24)
        }

    fun detect(
        g: IntArray,
        w: Int,
        h: Int,
        minPeak: Int = MIN_PEAK,
        minLocalContrast: Int = MIN_LOCAL_CONTRAST,
        maxArea: Int = MAX_AREA,
    ): Result {
        require(g.size == w * h)
        // 积分图：O(1) 求任意窗口和
        val integ = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var row = 0L
            for (x in 0 until w) {
                row += g[y * w + x]
                integ[(y + 1) * (w + 1) + (x + 1)] = integ[y * (w + 1) + (x + 1)] + row
            }
        }
        fun boxMean(x0: Int, y0: Int, x1: Int, y1: Int): Int {
            val a = maxOf(0, x0)
            val b = maxOf(0, y0)
            val c = minOf(w - 1, x1)
            val d = minOf(h - 1, y1)
            val s = integ[(d + 1) * (w + 1) + (c + 1)] - integ[b * (w + 1) + (c + 1)] -
                integ[(d + 1) * (w + 1) + a] + integ[b * (w + 1) + a]
            return (s / ((c - a + 1).toLong() * (d - b + 1))).toInt()
        }

        val cand = BooleanArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val v = g[y * w + x]
                if (v < minPeak) continue
                if (v - boxMean(x - RADIUS, y - RADIUS, x + RADIUS, y + RADIUS) >= minLocalContrast) {
                    cand[y * w + x] = true
                }
            }
        }

        val glints = ArrayList<Glint>()
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        for (start in 0 until w * h) {
            if (!cand[start] || seen[start]) continue
            var sp = 0
            stack[sp++] = start
            seen[start] = true
            var area = 0
            var peak = 0
            var sx = 0L
            var sy = 0L
            var minX = w
            var minY = h
            var maxX = -1
            var maxY = -1
            val members = ArrayList<Int>()
            while (sp > 0) {
                val i = stack[--sp]
                members.add(i)
                val x = i % w
                val y = i / w
                area++
                peak = maxOf(peak, g[i])
                sx += x
                sy += y
                minX = minOf(minX, x); maxX = maxOf(maxX, x)
                minY = minOf(minY, y); maxY = maxOf(maxY, y)
                val nb = intArrayOf(i - 1, i + 1, i - w, i + w)
                for ((k, j) in nb.withIndex()) {
                    if (j < 0 || j >= w * h) continue
                    if (k == 0 && x == 0) continue
                    if (k == 1 && x == w - 1) continue
                    if (cand[j] && !seen[j]) {
                        seen[j] = true
                        stack[sp++] = j
                    }
                }
            }
            if (area > maxArea) continue
            // 外环：外扩 RADIUS 的包围盒里、不属于本块的格子
            val inBlob = members.toHashSet()
            var ringSum = 0L
            var ringN = 0
            for (y in maxOf(0, minY - RADIUS)..minOf(h - 1, maxY + RADIUS)) {
                for (x in maxOf(0, minX - RADIUS)..minOf(w - 1, maxX + RADIUS)) {
                    val i = y * w + x
                    if (i in inBlob) continue
                    ringSum += g[i]
                    ringN++
                }
            }
            if (ringN == 0) continue
            val ring = (ringSum / ringN).toInt()
            if (peak - ring < minLocalContrast) continue
            glints.add(
                Glint(
                    nx = (sx.toFloat() / area + 0.5f) / w,
                    ny = (sy.toFloat() / area + 0.5f) / h,
                    peak = peak,
                    ringMean = ring,
                    area = area,
                ),
            )
        }

        return Result(glints.sortedByDescending { it.contrast }, largestComponent(g, w, h))
    }

    private fun largestComponent(g: IntArray, w: Int, h: Int): Int {
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        var best = 0
        for (start in 0 until w * h) {
            if (g[start] < BRIGHT_LEVEL || seen[start]) continue
            var sp = 0
            stack[sp++] = start
            seen[start] = true
            var area = 0
            while (sp > 0) {
                val i = stack[--sp]
                area++
                val x = i % w
                if (x > 0 && g[i - 1] >= BRIGHT_LEVEL && !seen[i - 1]) { seen[i - 1] = true; stack[sp++] = i - 1 }
                if (x < w - 1 && g[i + 1] >= BRIGHT_LEVEL && !seen[i + 1]) { seen[i + 1] = true; stack[sp++] = i + 1 }
                if (i - w >= 0 && g[i - w] >= BRIGHT_LEVEL && !seen[i - w]) { seen[i - w] = true; stack[sp++] = i - w }
                if (i + w < w * h && g[i + w] >= BRIGHT_LEVEL && !seen[i + w]) { seen[i + w] = true; stack[sp++] = i + w }
            }
            best = maxOf(best, area)
        }
        return best
    }
}
