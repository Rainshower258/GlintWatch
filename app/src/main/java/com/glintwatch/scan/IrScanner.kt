package com.glintwatch.scan

import android.Manifest
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Range
import android.util.Size
import android.view.Surface
import com.glintwatch.core.AppLog
import com.glintwatch.core.Detector
import com.glintwatch.core.Finding
import com.glintwatch.core.GlintDetector
import com.glintwatch.core.Metric
import com.glintwatch.core.ModuleUiState
import com.glintwatch.core.Modules
import com.glintwatch.core.Perms
import com.glintwatch.core.RowItem
import com.glintwatch.core.Severity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.max

/**
 * 用相机亮度帧定位近红外点光源和手电照出的镜面反光。
 * 红外灵敏度取决于手机滤镜，玻璃、金属等表面也会产生反光。
 */
class IrScanner(private val ctx: Context) : Detector {

    override val id = Modules.IR
    override val title = "红外灯 / 镜头反光"

    enum class Mode(val label: String, val facing: Int) {
        IR_FRONT("红外模式·前摄（看 850/940nm 红外灯）", CameraCharacteristics.LENS_FACING_FRONT),
        IR_BACK("红外模式·后摄", CameraCharacteristics.LENS_FACING_BACK),
        GLINT("反光模式·后摄+手电（找镜片反光点）", CameraCharacteristics.LENS_FACING_BACK),
    }

    data class HotSpot(val nx: Float, val ny: Float, val value: Int)

    data class IrState(
        val running: Boolean = false,
        val available: Boolean = true,
        val unavailableReason: String? = null,
        val mode: Mode = Mode.IR_FRONT,
        val sensitivity: GlintDetector.Sensitivity = GlintDetector.Sensitivity.STANDARD,
        val status: String = "未启动",
        val gain: Float = 0f,
        val maxBlock: Int = 0,
        val medianBlock: Int = 0,
        val contrast: Int = 0,
        val alert: Boolean = false,
        val hotSpots: List<HotSpot> = emptyList(),
        val grid: List<Int> = emptyList(),
        val fps: Float = 0f,
        val exposureMs: Float = 0f,
        val iso: Int = 0,
        /** 画面过曝（全白）时无法判断亮点，要提示用户降增益 */
        val overexposed: Boolean = false,
        val log: List<String> = emptyList(),
    )

    private val _ir = MutableStateFlow(IrState())
    val ir: StateFlow<IrState> = _ir.asStateFlow()

    private val _state = MutableStateFlow(ModuleUiState(id = id, title = title))
    override val state: StateFlow<ModuleUiState> = _state.asStateFlow()

    private val camMgr = ctx.applicationContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    /** 相机资源、帧计数和 generation 均由 camHandler 串行管理。stop 保留线程，close 退出。 */
    private var camThreadStarted = false
    private val camThread by lazy {
        camThreadStarted = true
        HandlerThread("sh-camera").also { it.start() }
    }
    private val camHandler by lazy { Handler(camThread.looper) }

    /** 每次关闭 +1；回调带着旧代号回来，说明那次打开已经过期，直接把相机关掉 */
    private var generation = 0
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var previewSurface: Surface? = null
    private var requestBuilder: CaptureRequest.Builder? = null
    private var cameraId: String? = null
    private val log = ArrayDeque<String>()
    private var frames = 0
    private var lastFpsAt = 0L
    private var lastAnalysisAt = 0L
    private var streak = 0
    private var lastGlintLogAt = 0L

    /** 由 Compose 的 TextureView 提供预览 Surface */
    fun attachPreview(st: SurfaceTexture, w: Int, h: Int) {
        camHandler.post {
            // 换了预览 Surface 就必须重建会话
            closeCamera()
            previewSurface?.release()
            previewSurface = Surface(st)
            if (_ir.value.running) openCamera()
        }
    }

    /** TextureView 销毁时调用：不能继续拿着已销毁的 Surface 建会话 */
    fun detachPreview() {
        if (!camThreadStarted) return
        camHandler.post {
            closeCamera()
            previewSurface?.release()
            previewSurface = null
            if (_ir.value.running) openCamera()
        }
    }

    fun setMode(m: Mode) {
        if (_ir.value.mode == m) return
        _ir.update { it.copy(mode = m, status = "切换模式…", hotSpots = emptyList(), grid = emptyList()) }
        if (camThreadStarted) camHandler.post { if (_ir.value.running) openCamera() }
    }

    fun setGain(g: Float) {
        _ir.update { it.copy(gain = g.coerceIn(0f, 1f)) }
        if (camThreadStarted) camHandler.post { applyManual() }
    }

    fun setSensitivity(s: GlintDetector.Sensitivity) {
        if (_ir.value.sensitivity == s) return
        _ir.update { it.copy(sensitivity = s) }
        note("视觉灵敏度切换为：${s.label}")
    }

    override fun start() {
        if (_ir.value.running) return
        val unavailable = when {
            !Perms.granted(ctx, Manifest.permission.CAMERA) -> "未授予相机权限"
            camMgr == null -> "无法访问相机服务"
            else -> null
        }
        if (unavailable != null) {
            _ir.update { it.copy(available = false, unavailableReason = unavailable, status = unavailable) }
            _state.update {
                it.copy(running = false, available = false, unavailableReason = unavailable,
                    statusText = unavailable, findings = emptyList(), rows = emptyList(), metrics = emptyList())
            }
            return
        }
        _ir.update { it.copy(running = true, available = true, unavailableReason = null, status = "正在打开相机…") }
        // 若预览 Surface 尚未就绪（TextureView 在 running=true 后才挂载），等 attachPreview 到来再开相机，
        // 避免并发调用 openCamera 两次触发 Camera2 自驱逐（CONNECT -> EVICT）。
        camHandler.post { if (previewSurface != null) openCamera() }
    }

    override fun stop() {
        _ir.update { it.copy(running = false, status = "已停止") }
        _state.update { it.copy(running = false, statusText = "已停止") }
        if (camThreadStarted) {
            camHandler.post { closeCamera() }
        }
    }

    override fun close() {
        _ir.update { it.copy(running = false, status = "已停止") }
        _state.update { it.copy(running = false, statusText = "已停止") }
        if (camThreadStarted) {
            camHandler.post {
                closeCamera()
                previewSurface?.release()
                previewSurface = null
                camThread.quitSafely()
            }
        }
    }

    private fun pickCamera(mode: Mode): Pair<String, Size>? {
        val mgr = camMgr ?: return null
        val ids = try {
            mgr.cameraIdList
        } catch (_: Exception) {
            return null
        }
        for (idStr in ids) {
            try {
                val ch = mgr.getCameraCharacteristics(idStr)
                if (ch.get(CameraCharacteristics.LENS_FACING) != mode.facing) continue
                val map: StreamConfigurationMap =
                    ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: continue
                val sizes = map.getOutputSizes(ImageFormat.YUV_420_888) ?: continue
                if (sizes.isEmpty()) continue
                // 分析用 640x480 左右足够，越快越好
                val analysis = sizes.filter { it.width <= 1280 && it.height <= 960 }
                    .minByOrNull { kotlin.math.abs(it.width - 640) + kotlin.math.abs(it.height - 480) }
                    ?: sizes.minByOrNull { it.width * it.height }!!
                return idStr to analysis
            } catch (_: Exception) {
                continue
            }
        }
        return null
    }

    /** 只在 camHandler 线程调用。先关掉上一次（含正在打开中的），再开新的 */
    private fun openCamera() {
        val mgr = camMgr ?: return
        closeCamera()
        val gen = generation
        val mode = _ir.value.mode
        val picked = pickCamera(mode)
        if (picked == null) {
            markUnavailable("没有找到匹配的摄像头（${mode.label}）")
            return
        }
        val (idStr, analysisSize) = picked
        cameraId = idStr
        try {
            reader = ImageReader.newInstance(analysisSize.width, analysisSize.height, ImageFormat.YUV_420_888, 3)
            reader?.setOnImageAvailableListener({ r -> onFrame(r) }, camHandler)
            @Suppress("MissingPermission")
            mgr.openCamera(
                idStr,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (gen != generation) {
                            // 已停止或切过模式，释放迟到的回调持有的设备。
                            camera.close()
                            return
                        }
                        device = camera
                        createSession(gen)
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        if (gen != generation) return
                        device = null
                        closeCamera()
                        markUnavailable("相机已断开，可停止后重试")
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        if (gen != generation) return
                        device = null
                        closeCamera()
                        markUnavailable("相机打开失败（错误码 $error）")
                    }
                },
                camHandler,
            )
            note("已选择相机 $idStr，分析分辨率 ${analysisSize.width}x${analysisSize.height}")
        } catch (e: Exception) {
            closeCamera()
            markUnavailable("相机不可用（${e.javaClass.simpleName}）")
        }
    }

    private fun createSession(gen: Int) {
        val cam = device ?: return
        val surfaces = ArrayList<Surface>(2)
        previewSurface?.let { surfaces.add(it) }
        reader?.surface?.let { surfaces.add(it) }
        if (surfaces.isEmpty()) {
            note("没有可用的输出 Surface")
            return
        }
        try {
            val cb = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    if (gen != generation) {
                        s.close()
                        return
                    }
                    session = s
                    startRepeating()
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    if (gen != generation) return
                    closeCamera()
                    markUnavailable("相机会话配置失败")
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val cfg = SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    surfaces.map { OutputConfiguration(it) },
                    { r -> camHandler.post(r) },
                    cb,
                )
                cam.createCaptureSession(cfg)
            } else {
                @Suppress("DEPRECATION")
                cam.createCaptureSession(surfaces, cb, camHandler)
            }
        } catch (e: Exception) {
            closeCamera()
            markUnavailable("相机会话配置失败（${e.javaClass.simpleName}）")
        }
    }

    private fun startRepeating() {
        val cam = device ?: return
        val s = session ?: return
        try {
            val b = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            previewSurface?.let { b.addTarget(it) }
            reader?.surface?.let { b.addTarget(it) }
            b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            requestBuilder = b
            applyManualTo(b)
            s.setRepeatingRequest(b.build(), captureCallback, camHandler)
            _ir.update { it.copy(status = "实时检测中") }
        } catch (e: Exception) {
            closeCamera()
            markUnavailable("无法启动图像采集（${e.javaClass.simpleName}）")
        }
    }

    /** 手动长曝光 + 高增益：这是让红外灯亮起来的关键 */
    private fun applyManual() {
        val b = requestBuilder ?: return
        val s = session ?: return
        try {
            applyManualTo(b)
            s.setRepeatingRequest(b.build(), captureCallback, camHandler)
        } catch (e: Exception) {
            note("曝光设置未生效（${e.javaClass.simpleName}）")
        }
    }

    private fun applyManualTo(b: CaptureRequest.Builder) {
        val mgr = camMgr ?: return
        val idStr = cameraId ?: return
        val ch = mgr.getCameraCharacteristics(idStr)
        val mode = _ir.value.mode
        val gain = _ir.value.gain
        try {
            if (mode == Mode.GLINT) {
                // 反光模式：保持自动曝光（环境明亮才看得到反光），开手电
                b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                if (ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) {
                    b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
                }
                return
            }
            if (gain <= 0.01f) {
                // 默认自动曝光，避免固定长曝光造成画面过曝。
                b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                return
            }
            // 手动模式：曝光按增益的平方增长，保证滑块低端也能用（线性会让低端全过曝）
            val range: Range<Long>? = ch.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            val isoRange: Range<Int>? = ch.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val maxExp = range?.upper ?: 100_000_000L
            val lo = range?.lower ?: 1L
            val target = (maxExp * gain * gain).toLong().coerceIn(lo, maxExp)
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_OFF)
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, target)
            val isoLo = isoRange?.lower ?: 100
            val isoHi = isoRange?.upper ?: 3200
            val iso = (isoLo + (isoHi - isoLo) * gain).toInt()
            b.set(CaptureRequest.SENSOR_SENSITIVITY, iso)
        } catch (_: IllegalArgumentException) {
            // 某些相机仅支持自动曝光；同时恢复控制模式和 AE 模式。
            b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            _ir.update { it.copy(gain = 0f) }
            note("相机已切回自动曝光")
        }
    }

    /** 回读实际生效的曝光与 ISO：手动模式下让用户能看到"到底有没有生效" */
    private val captureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult,
        ) {
            val exp = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY)
            if (exp != null || iso != null) {
                _ir.update {
                    it.copy(
                        exposureMs = (exp ?: 0L) / 1_000_000f,
                        iso = iso ?: 0,
                    )
                }
            }
        }
    }

    // 帧分析

    private fun onFrame(r: ImageReader) {
        if (r !== reader || !_ir.value.running) return
        val image: Image = try {
            r.acquireLatestImage() ?: return
        } catch (e: RuntimeException) {
            markUnavailable("无法读取相机帧（${e.javaClass.simpleName}）")
            return
        }
        try {
            val now = SystemClock.elapsedRealtime()
            frames++
            if (lastFpsAt == 0L) lastFpsAt = now
            val fps = if (now - lastFpsAt >= 1000) {
                val f = frames * 1000f / (now - lastFpsAt)
                frames = 0
                lastFpsAt = now
                f
            } else {
                _ir.value.fps
            }
            // 分析限速到 ~6fps，省电也够用
            if (now - lastAnalysisAt < 160) {
                if (fps != _ir.value.fps) _ir.update { it.copy(fps = fps) }
                return
            }
            lastAnalysisAt = now

            val y = image.planes[0]
            val buf = y.buffer
            val w = image.width
            val h = image.height
            val rowStride = y.rowStride
            val pxStride = y.pixelStride
            val cols = GRID_COLS
            val rows = GRID_ROWS
            val bw = max(1, w / cols)
            val bh = max(1, h / rows)
            val grid = IntArray(cols * rows)
            for (by in 0 until rows) {
                for (bx in 0 until cols) {
                    var sum = 0
                    var n = 0
                    var yy = by * bh
                    while (yy < minOf((by + 1) * bh, h)) {
                        var xx = bx * bw
                        val rowBase = yy * rowStride
                        while (xx < minOf((bx + 1) * bw, w)) {
                            val idx = rowBase + xx * pxStride
                            if (idx < buf.limit()) {
                                sum += buf.get(idx).toInt() and 0xFF
                                n++
                            }
                            xx += 2
                        }
                        yy += 2
                    }
                    grid[by * cols + bx] = if (n > 0) sum / n else 0
                }
            }
            val sorted = grid.sortedArray()
            val median = sorted[sorted.size / 2]
            val st = _ir.value

            // 反光模式：细网格 maxPool + 严格反光阈值；
            // 红外模式：改用细网格 secondMaxPool（天然过滤 ISO 3200 单像素热噪点）+ detectIr，
            // 解决半米外几像素的小红外灯被 16×12 粗网格均值稀释成亮度 ~10 而无法触发的问题。
            val isGlint = st.mode == Mode.GLINT
            val fine = if (isGlint) {
                maxPool(buf, w, h, rowStride, pxStride)
            } else {
                secondMaxPool(buf, w, h, rowStride, pxStride)
            }
            val det = if (isGlint) {
                GlintDetector.detectGlint(fine, FINE_COLS, FINE_ROWS, st.sensitivity)
            } else {
                GlintDetector.detectIr(fine, FINE_COLS, FINE_ROWS, st.sensitivity)
            }
            val topSpot = det.glints.firstOrNull()
            val finePeak = fine.maxOrNull() ?: sorted.last()
            val mx = topSpot?.peak ?: if (isGlint) sorted.last() else finePeak
            val contrast = topSpot?.contrast ?: if (isGlint) 0 else (finePeak - median).coerceAtLeast(0)
            // 红外模式的热点图改由细网格按大格取最大值生成，这样半米外的小红外点在 16×12 热点图里也能清晰标红
            val displayGrid = if (isGlint) grid else downsampleMax(fine, FINE_COLS, FINE_ROWS, cols, rows)

            if (now - lastGlintLogAt >= 1000) {
                lastGlintLogAt = now
                val tag = if (isGlint) "glint" else "ir"
                val topStr = det.glints.take(3).joinToString(" ") {
                    "p${it.peak}/r${it.ringMean}/a${it.area}@%.2f,%.2f".format(it.nx, it.ny)
                }
                val tele = "[$tag/${st.sensitivity.label}] iso=${st.iso} exp=%.1fms bgMed=$median finePeak=$finePeak n=${det.glints.size} bigBright=${det.largestBrightArea} top=$topStr"
                    .format(st.exposureMs)
                AppLog.i(id, tele)
            }

            val spots = if (det.glints.isNotEmpty()) {
                det.glints.take(3).map { HotSpot(it.nx, it.ny, it.peak) }
            } else {
                displayGrid.mapIndexed { i, v -> i to v }
                    .sortedByDescending { it.second }
                    .take(3)
                    .map { (i, v) ->
                        val bx = i % cols
                        val by = i / cols
                        HotSpot((bx + 0.5f) / cols, (by + 0.5f) / rows, v)
                    }
            }

            // 整幅画面接近全白（median 很高）时，亮度差一定是 0，
            // 此时既不该报"发现亮点"，也不该让用户以为"环境安全"，而是明确提示过曝。
            val overexposed = median >= OVEREXPOSED_LEVEL
            // 红外模式在明亮环境里没有意义：灯管/窗户会产生大量孤立亮点。
            // 自动曝光会把暗房间也拉到中等亮度，所以不能只看画面中位数，
            // 需结合 AE 实际 ISO/快门判断——明亮环境 ISO 低、快门短。手动曝光与反光模式不做此限制。
            val brightAmbient = !isGlint && st.gain <= 0.01f &&
                st.iso in 1 until AMBIENT_BRIGHT_ISO && st.exposureMs in 0.01f..AMBIENT_BRIGHT_EXPOSURE_MS
            val hit = if (isGlint) {
                !overexposed && det.glints.isNotEmpty()
            } else {
                !overexposed && !brightAmbient && det.glints.isNotEmpty()
            }
            streak = if (hit) streak + 1 else 0
            val alert = streak >= 2

            _ir.update {
                it.copy(
                    available = true,
                    unavailableReason = null,
                    fps = fps,
                    maxBlock = mx,
                    medianBlock = median,
                    contrast = contrast,
                    alert = alert,
                    hotSpots = spots,
                    grid = displayGrid.toList(),
                    overexposed = overexposed,
                    status = when {
                        alert && isGlint -> "发现镜面反光点 ${det.glints.size} 个（局部对比 $contrast）"
                        alert -> "发现疑似红外点光源 ${det.glints.size} 个（峰值 $mx / 对比 $contrast）"
                        isGlint && det.largestBrightArea >= LARGE_BRIGHT_AREA ->
                            "只有手电照亮的大片光斑，未发现镜面反光点"
                        overexposed -> "画面过曝：请降低增益或关掉环境灯"
                        brightAmbient -> "环境太亮（ISO ${st.iso}），请关灯再测"
                        else -> "实时检测中 · 峰值 $mx · 对比 $contrast"
                    },
                )
            }
            publishSummary(mx, median, contrast, alert, overexposed, spots, isGlint)
        } catch (e: RuntimeException) {
            markUnavailable("帧分析暂不可用（${e.javaClass.simpleName}）")
        } finally {
            image.close()
        }
    }

    /** 舍弃过期检测结果，同一失败在恢复前只记录一次。 */
    private fun markUnavailable(reason: String) {
        if (!_ir.value.running || _ir.value.unavailableReason == reason) return
        streak = 0
        note(reason)
        _ir.update {
            it.copy(available = false, unavailableReason = reason, status = reason,
                alert = false, overexposed = false, grid = emptyList(), hotSpots = emptyList(),
                maxBlock = 0, medianBlock = 0, contrast = 0, fps = 0f)
        }
        _state.update {
            it.copy(running = _ir.value.running, available = false, unavailableReason = reason,
                statusText = reason, findings = emptyList(), rows = emptyList(), metrics = emptyList())
        }
    }

    private fun publishSummary(
        mx: Int,
        median: Int,
        contrast: Int,
        alert: Boolean,
        overexposed: Boolean,
        spots: List<HotSpot>,
        glintMode: Boolean,
    ) {
        val findings = ArrayList<Finding>()
        if (alert) {
            findings.add(
                Finding(
                    key = "ir:hotspot",
                    severity = Severity.MEDIUM,
                    confidence = 45,
                    title = if (glintMode) "发现镜面反光点（局部对比 $contrast）" else "画面中出现异常亮点（亮度差 $contrast）",
                    detail = "最亮区块 $mx，背景中位数 $median。在暗环境下这可能是红外补光灯；" +
                        "在开手电模式下，很可能是镜片/金属反光。请移动手机确认亮点是否随视角移动，" +
                        "并把镜头对准可疑位置复查。",
                    module = id,
                    evidence = spots.map { "热点(%.2f,%.2f) 亮度=%d".format(it.nx, it.ny, it.value) },
                )
            )
        }
        if (overexposed) {
            findings.add(
                Finding(
                    key = "ir:overexposed",
                    severity = Severity.LOW,
                    confidence = 80,
                    title = "画面过曝，当前无法判断亮点",
                    detail = "整幅画面已达最亮（背景亮度 $median/255），此时亮度差恒为 0。" +
                        "请把「曝光与增益」调到最左（自动）或关掉环境灯后重试。" +
                        "红外检测本来就应该在尽量暗的环境里做。",
                    module = id,
                )
            )
        }
        val metrics = listOf(
            Metric("模式", _ir.value.mode.label.substringBefore("（"), null),
            Metric(
                "曝光",
                if (_ir.value.gain <= 0.01f) "自动" else "手动 %.0f ms".format(_ir.value.exposureMs),
                "ISO ${_ir.value.iso}",
            ),
            Metric("最高亮度", "$mx", "区块均值 0-255"),
            Metric("背景亮度", "$median", "全画面中位数"),
            if (glintMode) {
                Metric("局部对比", "$contrast", "反光峰值与邻近背景的亮度差")
            } else {
                Metric("亮度差", "$contrast", "未检出候选点时，显示细网格峰值与画面中位数之差")
            },
            Metric("帧率", "%.1f fps".format(_ir.value.fps), "分析限速 ~6fps"),
        )
        val rows = spots.mapIndexed { i, s ->
            RowItem(
                id = "spot$i",
                title = "亮点 #${i + 1}",
                subtitle = "视野坐标 x=%.0f%% y=%.0f%%".format(s.nx * 100, s.ny * 100),
                trailing = "亮度 ${s.value}",
                severity = if (i == 0 && alert) Severity.MEDIUM else Severity.INFO,
            )
        }
        _state.update {
            it.copy(
                running = _ir.value.running,
                available = _ir.value.available,
                unavailableReason = _ir.value.unavailableReason,
                statusText = _ir.value.status,
                metrics = metrics,
                rowsTitle = "亮点排行（传感器视野坐标）",
                rows = rows,
                findings = findings,
                note = "把手机静置 2-3 秒让曝光稳定；红外模式建议在全黑环境下扫描。",
                tick = it.tick + 1,
                log = logSnapshot(),
            )
        }
    }

    /** 只在 camHandler 线程调用 */
    private fun closeCamera() {
        generation++
        streak = 0
        try {
            session?.close()
        } catch (e: RuntimeException) {
            note("释放相机会话失败（${e.javaClass.simpleName}）")
        }
        session = null
        try {
            device?.close()
        } catch (e: RuntimeException) {
            note("释放相机设备失败（${e.javaClass.simpleName}）")
        }
        device = null
        try {
            reader?.close()
        } catch (e: RuntimeException) {
            note("释放图像读取器失败（${e.javaClass.simpleName}）")
        }
        reader = null
        requestBuilder = null
    }

    /**
     * 红外细网格：每小块（约 4×4 像素）取**第 2 亮像素**。
     * - 孤立单像素热噪点（ISO 3200 常见）的第 2 亮仍接近背景黑，天然滤掉；
     * - 半米~2 米外的红外小灯至少覆盖 2×2~6×6 像素，第 2 亮仍保持高值，不被 40×40 均值稀释。
     */
    private fun secondMaxPool(buf: java.nio.ByteBuffer, w: Int, h: Int, rowStride: Int, px: Int): IntArray {
        val out = IntArray(FINE_COLS * FINE_ROWS)
        val bw = max(1, w / FINE_COLS)
        val bh = max(1, h / FINE_ROWS)
        val lim = buf.limit()
        for (by in 0 until FINE_ROWS) {
            for (bx in 0 until FINE_COLS) {
                var m1 = 0
                var m2 = 0
                val y1 = minOf((by + 1) * bh, h)
                val x1 = minOf((bx + 1) * bw, w)
                var yy = by * bh
                while (yy < y1) {
                    val base = yy * rowStride
                    var xx = bx * bw
                    while (xx < x1) {
                        val idx = base + xx * px
                        if (idx < lim) {
                            val v = buf.get(idx).toInt() and 0xFF
                            if (v >= m1) {
                                m2 = m1
                                m1 = v
                            } else if (v > m2) {
                                m2 = v
                            }
                        }
                        xx++
                    }
                    yy++
                }
                out[by * FINE_COLS + bx] = m2
            }
        }
        return out
    }

    /** 把细网格按大格取最大值，供 16×12 热点图清晰标出小点光源位置 */
    private fun downsampleMax(fine: IntArray, fw: Int, fh: Int, cols: Int, rows: Int): IntArray {
        val out = IntArray(cols * rows)
        val cw = max(1, fw / cols)
        val ch = max(1, fh / rows)
        for (by in 0 until rows) {
            for (bx in 0 until cols) {
                var m = 0
                for (yy in (by * ch) until minOf((by + 1) * ch, fh)) {
                    for (xx in (bx * cw) until minOf((bx + 1) * cw, fw)) {
                        val v = fine[yy * fw + xx]
                        if (v > m) m = v
                    }
                }
                out[by * cols + bx] = m
            }
        }
        return out
    }

    /** 细网格：每小块取最大值（2-3 像素的反光点取平均会被冲淡） */
    private fun maxPool(buf: java.nio.ByteBuffer, w: Int, h: Int, rowStride: Int, px: Int): IntArray {
        val out = IntArray(FINE_COLS * FINE_ROWS)
        val bw = max(1, w / FINE_COLS)
        val bh = max(1, h / FINE_ROWS)
        val lim = buf.limit()
        for (by in 0 until FINE_ROWS) {
            for (bx in 0 until FINE_COLS) {
                var m = 0
                val y1 = minOf((by + 1) * bh, h)
                val x1 = minOf((bx + 1) * bw, w)
                var yy = by * bh
                while (yy < y1) {
                    val base = yy * rowStride
                    var xx = bx * bw
                    while (xx < x1) {
                        val idx = base + xx * px
                        if (idx < lim) {
                            val v = buf.get(idx).toInt() and 0xFF
                            if (v > m) m = v
                        }
                        xx++
                    }
                    yy++
                }
                out[by * FINE_COLS + bx] = m
            }
        }
        return out
    }

    private fun note(s: String) {
        AppLog.i(id, s)
        val f = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
        synchronized(log) {
            log.addFirst("[${f.format(java.util.Date())}] $s")
            while (log.size > 50) log.removeLast()
        }
    }

    private fun logSnapshot(): List<String> = synchronized(log) { log.toList() }

    companion object {
        const val GRID_COLS = 16
        const val GRID_ROWS = 12

        /** 反光检测用的细网格 */
        const val FINE_COLS = 160
        const val FINE_ROWS = 120

        /** 细网格里"整片发亮"超过这么多格，提示是手电照到了近处平面 */
        const val LARGE_BRIGHT_AREA = 600

        /** 背景亮度中位数超过该值即认为整幅过曝，此时任何"亮点"结论都不可信 */
        const val OVEREXPOSED_LEVEL = 245

        /** 自动曝光下 ISO 低于此值且快门短于下一项，视为"环境明亮"，红外亮点不作结论 */
        const val AMBIENT_BRIGHT_ISO = 400
        const val AMBIENT_BRIGHT_EXPOSURE_MS = 25f
    }
}
