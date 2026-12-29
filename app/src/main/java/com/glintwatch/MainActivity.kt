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
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glintwatch.core.Modules
import com.glintwatch.core.Perms
import com.glintwatch.core.ReportStore
import com.glintwatch.core.RowItem
import com.glintwatch.core.RuleListType
import com.glintwatch.i18n.UiMessage
import com.glintwatch.i18n.msg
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
import com.glintwatch.ui.SettingsDialog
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
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    AppRoot(hub)
                }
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

private val dockItems get() = listOf(
    DockItem("home", msg(R.string.main_home), Icons.Outlined.Shield),
    DockItem("network", msg(R.string.main_network), Icons.Outlined.Wifi),
    DockItem("physical", msg(R.string.main_physical), Icons.Outlined.Radar),
    DockItem("records", msg(R.string.main_records), Icons.Outlined.Description),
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

    var dock by rememberSaveable { mutableStateOf("home") }
    var networkSub by rememberSaveable { mutableStateOf(Modules.LAN) }
    var physicalSub by rememberSaveable { mutableStateOf(Modules.IR) }
    var recordsSub by rememberSaveable { mutableStateOf("rules") }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }

    var soundOn by rememberSaveable { mutableStateOf(false) }
    var aggressive by remember { mutableStateOf(hub.lan.aggressive) }
    var lanRounds by remember { mutableStateOf(hub.lan.plannedRounds) }
    var finderVolume by rememberSaveable { mutableStateOf(25) }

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
                toast(msg(R.string.main_file_access_denied))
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
            performFileAction(msg(R.string.main_could_not_save_choose_another_location)) {
                withContext(Dispatchers.IO) {
                    val content = load()
                    val stream = ctx.contentResolver.openOutputStream(uri) ?: throw IOException(msg(R.string.main_open_stream_failed))
                    stream.bufferedWriter(Charsets.UTF_8).use { it.write(content) }
                }
                toast(msg(R.string.main_saved_to_device))
            }
        } else if (uri != null) toast(msg(R.string.main_export_interrupted_try_again))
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
            ctx.startActivity(Intent.createChooser(intent, msg(R.string.main_share_file)))
        } catch (e: Exception) {
            toast(msg(R.string.main_could_not_share_file, e.message ?: msg(R.string.main_no_app_available)))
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
            toast(msg(R.string.settings_unavailable))
        } catch (_: SecurityException) {
            toast(msg(R.string.settings_restricted))
        }
    }

    fun handleQuickRule(row: RowItem, type: RuleListType) {
        val msg = hub.quickAddRule(
            type = type,
            name = row.title.substringBefore(" · ").substringBefore(msg(R.string.open_parenthesis)).take(24),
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
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    when (dock) {
                        "home" -> msg(R.string.app_name)
                        "network" -> msg(R.string.network_title)
                        "physical" -> msg(R.string.main_physical_checks)
                        else -> msg(R.string.records_title)
                    },
                    color = Sh.Text,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                // 右上角紧凑状态胶囊
                val pillTxt = when {
                    env.missingPerms.isNotEmpty() -> msg(R.string.main_permissions)
                    runningModules.isNotEmpty() -> msg(R.string.main_active, runningModules.size)
                    env.wifiConnected -> msg(R.string.main_wi_fi_ready)
                    env.hasCellular -> msg(R.string.main_mobile_data)
                    else -> msg(R.string.main_offline)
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
                IconButton(onClick = { showSettings = true }) {
                    Icon(Icons.Outlined.Settings, contentDescription = msg(R.string.settings), tint = Sh.Text)
                }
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
                                Modules.LAN to msg(R.string.main_lan),
                                Modules.WIFI to msg(R.string.main_wi_fi),
                                Modules.BLE to msg(R.string.main_bluetooth),
                                Modules.CELL to msg(R.string.main_cellular),
                            ),
                            selected = networkSub,
                            onSelect = { networkSub = it },
                        )
                        Spacer(Modifier.height(8.dp))
                        when (networkSub) {
                            Modules.LAN -> ModuleScreen(
                                state = states[Modules.LAN] ?: emptyState(Modules.LAN, msg(R.string.main_local_network_check)),
                                guideLine = msg(R.string.lan_authorization),
                                onToggle = { hub.toggleModule(Modules.LAN) },
                                onQuickRule = ::handleQuickRule,
                                extra = {
                                    ChoiceRow(
                                        label = msg(R.string.main_scan_rounds),
                                        hint = msg(R.string.main_two_rounds_are_usually_enough),
                                        choices = LanScanner.ROUND_CHOICES,
                                        selected = lanRounds,
                                        suffix = msg(R.string.round_suffix),
                                    ) { n ->
                                        lanRounds = n
                                        hub.lan.plannedRounds = n
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    ToggleRow(
                                        label = msg(R.string.main_extended_port_scan),
                                        hint = msg(R.string.extended_scan_hint),
                                        checked = aggressive,
                                    ) { v ->
                                        aggressive = v
                                        hub.lan.aggressive = v
                                    }
                                },
                            )

                            Modules.WIFI -> ModuleScreen(
                                state = states[Modules.WIFI] ?: emptyState(Modules.WIFI, msg(R.string.main_nearby_wi_fi_networks)),
                                guideLine = msg(R.string.wifi_intro),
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
                                        msg(R.string.main_wi_fi_settings) to { openSystem(Settings.ACTION_WIFI_SETTINGS) },
                                        msg(R.string.main_sort_by_signal) to { hub.wifi.resortBySignal() },
                                    )
                                },
                            )

                            Modules.BLE -> ModuleScreen(
                                state = states[Modules.BLE] ?: emptyState(Modules.BLE, msg(R.string.main_nearby_bluetooth_devices)),
                                guideLine = msg(R.string.ble_intro),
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
                                        msg(R.string.main_enable_bluetooth) to {
                                            openSystem(BluetoothAdapter.ACTION_REQUEST_ENABLE)
                                        },
                                        msg(R.string.main_sort_by_signal) to { hub.ble.resortBySignal() },
                                    )
                                },
                            )

                            Modules.CELL -> ModuleScreen(
                                state = states[Modules.CELL] ?: emptyState(Modules.CELL, msg(R.string.main_cell_information)),
                                guideLine = msg(R.string.cell_intro),
                                onToggle = {
                                    toggleWithPermission(Modules.CELL)
                                },
                            )
                        }
                    }

                    "physical" -> {
                        LiquidSegmentBar(
                            items = listOf(
                                Modules.IR to msg(R.string.main_ir_lenses),
                                Modules.MAG to msg(R.string.main_magnetic),
                                "finder" to msg(R.string.main_tracker),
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
                                state = states[Modules.MAG] ?: emptyState(Modules.MAG, msg(R.string.main_magnetic_field_scan)),
                                guideLine = msg(R.string.mag_intro),
                                onToggle = { hub.toggleModule(Modules.MAG) },
                                extra = { ActionRow(msg(R.string.main_recalibrate) to { hub.mag.recalibrate() }) },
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
                            toast(msg(R.string.main_saved_to, it.type.label, it.name))
                        },
                        onDeleteRule = {
                            hub.rulesStore.remove(it)
                            toast(msg(R.string.main_rule_deleted))
                        },
                        onFlipRule = { hub.rulesStore.flipType(it) },
                        onSaveReport = { fmt, san ->
                            performFileAction(msg(R.string.report_save_failed)) {
                                val f = withContext(Dispatchers.IO) { hub.saveReport(fmt, san) }
                                toast(msg(R.string.main_created, f.name))
                            }
                        },
                        onShareReport = { name ->
                            if (ReportStore.isShareable(name)) {
                                val file = hub.reportStore.fileOf(name)
                                if (file.isFile) {
                                    val mime = if (name.endsWith(".json")) "application/json" else "text/markdown"
                                    shareFile(file, mime)
                                } else toast(msg(R.string.main_report_no_longer_exists))
                            }
                        },
                        onExportReportSaf = { name ->
                            saveToDevice(name) { hub.reportStore.read(name) }
                        },
                        onDeleteReport = { hub.reportStore.delete(it) },
                        onClearReports = { hub.reportStore.clearAll(); toast(msg(R.string.main_all_reports_cleared)) },
                        onShareLogs = { san ->
                            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                            performFileAction(msg(R.string.main_could_not_export_logs)) {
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
                        onClearAllLogs = { hub.logHub.clearAll(); toast(msg(R.string.main_all_logs_cleared)) },
                    )
                }
            }
        }

        FloatingGlassDock(
            items = dockItems,
            selected = dock,
            onSelect = { dock = it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding(),
        )
    }

    if (showSettings) {
        val languages = (ctx.applicationContext as GlintWatchApp).languages
        SettingsDialog(languages.selected, languages::select) { showSettings = false }
    }

    if (showGuide) {
        val (title, tips) = when (dock) {
            "home" -> msg(R.string.main_how_to_check_a_room) to listOf(
                msg(R.string.guide_home_step_1),
                msg(R.string.guide_home_step_2),
                msg(R.string.guide_home_step_3),
            )
            "network" -> msg(R.string.main_network_tips) to listOf(
                msg(R.string.guide_network_step_1),
                msg(R.string.guide_network_step_2),
                msg(R.string.guide_network_step_3),
            )
            "physical" -> msg(R.string.physical_tips) to listOf(
                msg(R.string.guide_physical_step_1),
                msg(R.string.guide_physical_step_2),
                msg(R.string.guide_physical_step_3),
            )
            else -> msg(R.string.main_lists_and_records) to listOf(
                msg(R.string.guide_records_step_1),
                msg(R.string.guide_records_step_2),
                msg(R.string.guide_records_step_3),
            )
        }
        GuideDialog(title = title, tips = tips) { showGuide = false }
    }
}

private fun emptyState(id: String, title: String) = com.glintwatch.core.ModuleUiState(
    id = id,
    title = title,
    statusMessage = UiMessage(R.string.main_idle),
)
