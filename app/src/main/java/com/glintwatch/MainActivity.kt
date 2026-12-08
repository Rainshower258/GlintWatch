package com.glintwatch

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glintwatch.core.Modules
import com.glintwatch.core.Perms
import com.glintwatch.core.ReportStore
import com.glintwatch.core.RowItem
import com.glintwatch.core.RuleListType
import com.glintwatch.scan.IrScanner
import com.glintwatch.scan.LanScanner
import com.glintwatch.ui.ActionRow
import com.glintwatch.ui.ChoiceRow
import com.glintwatch.ui.DockItem
import com.glintwatch.ui.FinderScreen
import com.glintwatch.ui.FloatingGlassDock
import com.glintwatch.ui.GuideDialog
import com.glintwatch.ui.HelpPillButton
import com.glintwatch.ui.IrScreen
import com.glintwatch.ui.LiquidSegmentBar
import com.glintwatch.ui.ModuleScreen
import com.glintwatch.ui.OverviewScreen
import com.glintwatch.ui.PillShape
import com.glintwatch.ui.RecordsScreen
import com.glintwatch.ui.Sh
import com.glintwatch.ui.ToggleRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private lateinit var hub: DetectorHub

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hub = ViewModelProvider(this)[DetectorHubViewModel::class.java].hub
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Sh.Accent,
                    background = Sh.Bg,
                    surface = Sh.Surface,
                    onPrimary = Sh.PrimaryBtnText,
                    onBackground = Sh.Text,
                    onSurface = Sh.Text,
                ),
            ) {
                AppRoot(hub)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (::hub.isInitialized) hub.onForeground()
    }

    override fun onStop() {
        super.onStop()
        if (::hub.isInitialized) hub.onBackground()
    }
}

private val DOCK_ITEMS = listOf(
    DockItem("home", "巡检", Icons.Outlined.Shield),
    DockItem("network", "网络", Icons.Outlined.Wifi),
    DockItem("physical", "物理", Icons.Outlined.Radar),
    DockItem("records", "记录", Icons.Outlined.Description),
)

@Composable
private fun AppRoot(hub: DetectorHub) {
    val states by hub.states.collectAsStateWithLifecycle()
    val runningModules by hub.runningModules.collectAsStateWithLifecycle()
    val customRules by hub.rulesStore.rules.collectAsStateWithLifecycle()
    val sweepState by hub.sweep.state.collectAsStateWithLifecycle()
    val reports by hub.reportStore.reports.collectAsStateWithLifecycle()
    val logEntries by hub.logHub.entries.collectAsStateWithLifecycle()
    val logSessions by hub.logHub.sessions.collectAsStateWithLifecycle()
    val summary by hub.summary.collectAsStateWithLifecycle()
    val findings by hub.allFindings.collectAsStateWithLifecycle()
    val env by hub.env.collectAsStateWithLifecycle()
    val tracking by hub.tracking.collectAsStateWithLifecycle()
    val target = tracking.target
    val irState by hub.ir.ir.collectAsStateWithLifecycle()

    var dock by remember { mutableStateOf("home") }
    var networkSub by remember { mutableStateOf(Modules.LAN) }
    var physicalSub by remember { mutableStateOf(Modules.IR) }
    var recordsSub by remember { mutableStateOf("rules") }
    var showGuide by remember { mutableStateOf(false) }

    var soundOn by rememberSaveable { mutableStateOf(false) }
    var aggressive by remember { mutableStateOf(hub.lan.aggressive) }
    var lanRounds by remember { mutableStateOf(hub.lan.plannedRounds) }
    var finderVolume by remember { mutableStateOf(25) }

    val scope = rememberCoroutineScope()
    var pendingExport by remember { mutableStateOf<(() -> String)?>(null) }

    val ctx = LocalContext.current
    fun toast(msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

    fun performFileAction(failure: String, action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (_: IOException) {
                toast(failure)
            } catch (_: SecurityException) {
                toast("系统拒绝文件访问")
            }
        }
    }

    var pendingModule by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingFinder by rememberSaveable { mutableStateOf(false) }
    fun startRequestedModule(module: String, finder: Boolean) {
        when {
            finder -> hub.setFinderChannel(module, true)
            module == "sweep" -> hub.sweep.start()
            else -> hub.enableModule(module)
        }
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hub.onPermissionsChanged()
        val module = pendingModule
        val finder = pendingFinder
        pendingModule = null
        pendingFinder = false
        if (module != null && Perms.requestFor(ctx, module).isEmpty()) startRequestedModule(module, finder)
    }

    val safLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val load = pendingExport
        pendingExport = null
        if (uri != null && load != null) {
            performFileAction("保存失败，请重新选择位置") {
                withContext(Dispatchers.IO) {
                    val content = load()
                    val stream = ctx.contentResolver.openOutputStream(uri) ?: throw IOException("无法打开写入流")
                    stream.bufferedWriter(Charsets.UTF_8).use { it.write(content) }
                }
                toast("已保存到手机")
            }
        } else if (uri != null) toast("导出已中断，请重试")
    }

    fun saveToDevice(name: String, load: () -> String) {
        pendingExport = load
        safLauncher.launch(name)
    }

    fun shareFile(file: File, mime: String) {
        try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(intent, "分享文件"))
        } catch (e: Exception) {
            toast("无法分享：${e.message ?: "未找到分享目标"}")
        }
    }

    fun askPerms() {
        val names = Perms.requestFor(ctx)
        if (names.isNotEmpty()) permLauncher.launch(names)
    }

    fun openSystem(action: String) {
        try {
            ctx.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: android.content.ActivityNotFoundException) {
            toast("设备未提供此设置页面")
        } catch (_: SecurityException) {
            toast("系统限制打开此设置页面")
        }
    }

    fun handleQuickRule(row: RowItem, type: RuleListType) {
        val msg = hub.quickAddRule(
            type = type,
            name = row.title.substringBefore(" · ").substringBefore("（").take(24),
            ip = row.quickIp,
            port = row.quickPort,
            mac = row.quickMac,
            keyword = row.quickKeyword,
        )
        if (msg != null) toast(msg)
    }

    fun startWithPermission(module: String, finder: Boolean = false) {
        val missing = Perms.requestFor(ctx, module)
        if (missing.isEmpty()) {
            startRequestedModule(module, finder)
        } else {
            pendingFinder = finder
            pendingModule = module
            permLauncher.launch(missing)
        }
    }

    val requests by hub.requests.collectAsStateWithLifecycle()
    fun toggleWithPermission(module: String) {
        if (module in requests.modules) hub.disableModule(module) else startWithPermission(module)
    }

    // 离开「物理 → 红外视觉」页即释放相机
    LaunchedEffect(dock, physicalSub) {
        if (!(dock == "physical" && physicalSub == Modules.IR)) hub.stopIr()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Sh.Bg)
            .statusBarsPadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            // 顶栏显示当前权限和扫描状态
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    when (dock) {
                        "home" -> "寻光哨"
                        "network" -> "网络排查"
                        "physical" -> "物理排查"
                        else -> "名单与记录"
                    },
                    color = Sh.Text,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                // 右上角紧凑状态胶囊
                val pillTxt = when {
                    env.missingPerms.isNotEmpty() -> "缺权限"
                    runningModules.isNotEmpty() -> "运行中 ${runningModules.size}"
                    env.wifiConnected -> "Wi-Fi 就绪"
                    env.hasCellular -> "仅流量"
                    else -> "离线"
                }
                Text(
                    pillTxt,
                    color = if (runningModules.isNotEmpty()) Sh.Accent else Sh.Dim,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clip(PillShape)
                        .background(Color(0x14FFFFFF))
                        .border(1.dp, Sh.GlassBorder, PillShape)
                        .clickable { if (env.missingPerms.isNotEmpty()) askPerms() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
                Spacer(Modifier.width(8.dp))
                HelpPillButton { showGuide = true }
            }

                Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp),
            ) {
                when (dock) {
                    "home" -> OverviewScreen(
                        env = env,
                        summary = summary,
                        states = states,
                        sweep = sweepState,
                        findings = findings,
                        runningCount = runningModules.size,
                        onRequestPerms = { askPerms() },
                        onStartQuickSweep = {
                            startWithPermission("sweep")
                        },
                        onStopQuickSweep = { hub.sweep.stop() },
                        onStopAll = { hub.stopAllUser() },
                        onGoNetwork = { sub -> networkSub = sub; dock = "network" },
                        onGoPhysical = { sub -> physicalSub = sub; dock = "physical" },
                        onGoRecords = { sub -> recordsSub = sub; dock = "records" },
                        onLocateModule = { mod ->
                            when (mod) {
                                Modules.LAN, Modules.WIFI, Modules.BLE, Modules.CELL -> {
                                    networkSub = mod; dock = "network"
                                }
                                Modules.IR, Modules.MAG -> {
                                    physicalSub = mod; dock = "physical"
                                }
                                else -> {
                                    recordsSub = "rules"; dock = "records"
                                }
                            }
                        },
                    )

                    "network" -> {
                        LiquidSegmentBar(
                            items = listOf(
                                Modules.LAN to "同网设备",
                                Modules.WIFI to "附近热点",
                                Modules.BLE to "蓝牙设备",
                                Modules.CELL to "基站",
                            ),
                            selected = networkSub,
                            onSelect = { networkSub = it },
                        )
                        Spacer(Modifier.height(8.dp))
                        when (networkSub) {
                            Modules.LAN -> ModuleScreen(
                                state = states[Modules.LAN] ?: emptyState(Modules.LAN, "同网摄像头排查"),
                                guideLine = "仅在自有或获授权 Wi-Fi 下使用，扫满轮数自动停止",
                                onToggle = { hub.toggleModule(Modules.LAN) },
                                onQuickRule = ::handleQuickRule,
                                extra = {
                                    ChoiceRow(
                                        label = "扫描轮数",
                                        hint = "默认 2 轮即可，扫满自动停止",
                                        choices = LanScanner.ROUND_CHOICES,
                                        selected = lanRounds,
                                        suffix = " 轮",
                                    ) { n ->
                                        lanRounds = n
                                        hub.lan.plannedRounds = n
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    ToggleRow(
                                        label = "深度端口扫描",
                                        hint = "额外排查 443/8443/8800/9527 等 16 个端口",
                                        checked = aggressive,
                                    ) { v ->
                                        aggressive = v
                                        hub.lan.aggressive = v
                                    }
                                },
                            )

                            Modules.WIFI -> ModuleScreen(
                                state = states[Modules.WIFI] ?: emptyState(Modules.WIFI, "附近 Wi-Fi 热点"),
                                guideLine = "识别可疑摄像头配网热点与陌生直连设备",
                                onToggle = {
                                    toggleWithPermission(Modules.WIFI)
                                },
                                requestedHere = Modules.WIFI in requests.modules,
                                requestedByFinder = Modules.WIFI in requests.finder,
                                selectedId = target?.id,
                                onSelectTarget = { hub.selectTarget(it); physicalSub = "finder"; dock = "physical" },
                                onQuickRule = ::handleQuickRule,
                                extra = {
                                    ActionRow(
                                        "Wi-Fi 设置" to { openSystem(Settings.ACTION_WIFI_SETTINGS) },
                                        "按信号重排" to { hub.wifi.resortBySignal() },
                                    )
                                },
                            )

                            Modules.BLE -> ModuleScreen(
                                state = states[Modules.BLE] ?: emptyState(Modules.BLE, "附近蓝牙广播"),
                                guideLine = "发现配网中的蓝牙摄像头或未知近距信标",
                                onToggle = {
                                    toggleWithPermission(Modules.BLE)
                                },
                                requestedHere = Modules.BLE in requests.modules,
                                requestedByFinder = Modules.BLE in requests.finder,
                                selectedId = target?.id,
                                onSelectTarget = { hub.selectTarget(it); physicalSub = "finder"; dock = "physical" },
                                onQuickRule = ::handleQuickRule,
                                extra = {
                                    ActionRow(
                                        "打开蓝牙" to {
                                            openSystem(BluetoothAdapter.ACTION_REQUEST_ENABLE)
                                        },
                                        "按信号重排" to { hub.ble.resortBySignal() },
                                    )
                                },
                            )

                            Modules.CELL -> ModuleScreen(
                                state = states[Modules.CELL] ?: emptyState(Modules.CELL, "蜂窝基站信息"),
                                guideLine = "查看手机当前驻留的运营商基站与频段",
                                onToggle = {
                                    toggleWithPermission(Modules.CELL)
                                },
                            )
                        }
                    }

                    "physical" -> {
                        LiquidSegmentBar(
                            items = listOf(
                                Modules.IR to "找红外/镜片",
                                Modules.MAG to "磁场贴墙",
                                "finder" to "靠近寻踪",
                            ),
                            selected = physicalSub,
                            onSelect = { physicalSub = it },
                        )
                        Spacer(Modifier.height(8.dp))
                        when (physicalSub) {
                            Modules.IR -> IrScreen(
                                st = irState,
                                onToggle = { toggleWithPermission(Modules.IR) },
                                onMode = { m: IrScanner.Mode -> hub.ir.setMode(m) },
                                onGain = { hub.ir.setGain(it) },
                                onSensitivity = { hub.ir.setSensitivity(it) },
                                texRef = { st -> hub.ir.attachPreview(st, 0, 0) },
                                texGone = { hub.ir.detachPreview() },
                            )

                            Modules.MAG -> ModuleScreen(
                                state = states[Modules.MAG] ?: emptyState(Modules.MAG, "磁场贴墙扫描"),
                                guideLine = "握住手机中部，贴着插座与摆件缓慢平移",
                                onToggle = { hub.toggleModule(Modules.MAG) },
                                extra = { ActionRow("重新校准基线" to { hub.mag.recalibrate() }) },
                            )

                            "finder" -> FinderScreen(
                                bleRows = states[Modules.BLE]?.rows.orEmpty(),
                                wifiRows = states[Modules.WIFI]?.rows.orEmpty(),
                                bleRunning = states[Modules.BLE]?.running == true,
                                wifiRunning = states[Modules.WIFI]?.running == true,
                                requests = requests,
                                onChannel = { id, enabled ->
                                    if (enabled) startWithPermission(id, finder = true)
                                    else hub.setFinderChannel(id, false)
                                },
                                target = target,
                                history = tracking.history,
                                onSelect = { hub.selectTarget(it) },
                                onClear = { hub.selectTarget(null) },
                                soundOn = soundOn,
                                onSound = { enabled ->
                                    soundOn = enabled
                                    if (!enabled) {
                                        if (pendingFinder) pendingModule = null
                                        hub.stopFinderScans()
                                    }
                                },
                                soundVolume = finderVolume,
                                onVolume = { finderVolume = it },
                                lostReason = tracking.lostReason,
                                validUntilUs = tracking.validUntilUs,
                            )
                        }
                    }

                    "records" -> RecordsScreen(
                        subTab = recordsSub,
                        onSubTab = { recordsSub = it },
                        sweep = sweepState,
                        rules = customRules,
                        reports = reports,
                        logEntries = logEntries,
                        logSessions = logSessions,
                        onStartSweep = { hub.sweep.start() },
                        onStopSweep = { hub.sweep.stop() },
                        onClearSweep = { hub.sweep.clearResults() },
                        onAddRule = {
                            hub.rulesStore.add(it)
                            toast("已保存到${it.type.label}：${it.name}")
                        },
                        onDeleteRule = {
                            hub.rulesStore.remove(it)
                            toast("已删除规则")
                        },
                        onFlipRule = { hub.rulesStore.flipType(it) },
                        onSaveReport = { fmt, san ->
                            performFileAction("报告保存失败，请检查存储空间") {
                                val f = withContext(Dispatchers.IO) { hub.saveReport(fmt, san) }
                                toast("已生成：${f.name}")
                            }
                        },
                        onShareReport = { name ->
                            if (ReportStore.isShareable(name)) {
                                val file = hub.reportStore.fileOf(name)
                                if (file.isFile) {
                                    val mime = if (name.endsWith(".json")) "application/json" else "text/markdown"
                                    shareFile(file, mime)
                                } else toast("报告文件已不存在")
                            }
                        },
                        onExportReportSaf = { name ->
                            saveToDevice(name) { hub.reportStore.read(name) }
                        },
                        onDeleteReport = { hub.reportStore.delete(it) },
                        onClearReports = { hub.reportStore.clearAll(); toast("已清空全部报告") },
                        onShareLogs = { san ->
                            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                            performFileAction("日志导出失败") {
                                val f = withContext(Dispatchers.IO) {
                                    hub.logHub.writeExportFile("glintwatch-logs-$stamp.txt", san)
                                }
                                shareFile(f, "text/plain")
                            }
                        },
                        onExportLogsSaf = { san ->
                            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                            saveToDevice("glintwatch-logs-$stamp.txt") { hub.logHub.exportAllText(san) }
                        },
                        onDeleteLogSession = { hub.logHub.deleteSession(it) },
                        onClearAllLogs = { hub.logHub.clearAll(); toast("已清空全部日志") },
                    )
                }
            }
        }

        FloatingGlassDock(
            items = DOCK_ITEMS,
            selected = dock,
            onSelect = { dock = it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding(),
        )
    }

    if (showGuide) {
        val (title, tips) = when (dock) {
            "home" -> "怎么快速排查房间" to listOf(
                "1. 在自有或获授权的 Wi-Fi 下，点「一键快速排查」筛一遍常见联网摄像头。",
                "2. 再进「物理 → 找红外/镜片」，关灯扫插座、烟感、路由器与床对面摆件。",
                "3. 手机查不到纯离线无红外 SD 卡设备；发现可疑物请保留现场，勿遮挡或拆卸消防、电气设施。",
            )
            "network" -> "网络排查小贴士" to listOf(
                "1. 「同网设备」仅用于自有或获管理员授权的局域网，无需外网。",
                "2. 扫出自己或酒店已知设备，点「标为自己设备」即可跳过报警。",
                "3. 扫出陌生热点或蓝牙广播，点「去寻踪」就能边走边找位置。",
            )
            "physical" -> "物理排查小贴士" to listOf(
                "1. 红外模式请全黑使用，优先选「前摄红外」；可用电视/风扇遥控器长按测试镜头。",
                "2. 手电反光下螺丝与玻璃也会反光，左右轻移手机看亮斑是否来自小孔。",
                "3. 磁场扫描请握住手机中部，避开自带扬声器磁铁。",
            )
            else -> "名单与记录说明" to listOf(
                "1. 添加名单时只需填 IP、端口、MAC 前缀或关键词中的任意一项。",
                "2. 扫描报告可留证分享；导出时默认开启脱敏，自动隐藏真实热点与完整地址。",
                "3. 运行日志默认全保留（20 MB 上限自动保护），可随时单条删除或一键清空。",
            )
        }
        GuideDialog(title = title, tips = tips) { showGuide = false }
    }
}

private fun emptyState(id: String, title: String) = com.glintwatch.core.ModuleUiState(
    id = id,
    title = title,
    statusText = "未启动",
)
