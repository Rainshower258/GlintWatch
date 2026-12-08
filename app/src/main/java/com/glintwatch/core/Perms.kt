package com.glintwatch.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

data class PermSpec(
    val name: String,
    val label: String,
    val reason: String,
    val minSdk: Int = Build.VERSION_CODES.M,
    val maxSdk: Int = Int.MAX_VALUE,
)

object Perms {

    val WIFI_NEARBY = "android.permission.NEARBY_WIFI_DEVICES"
    val BT_SCAN = "android.permission.BLUETOOTH_SCAN"
    val BT_CONNECT = "android.permission.BLUETOOTH_CONNECT"

    private val ALL = listOf(
        PermSpec(
            Manifest.permission.ACCESS_FINE_LOCATION,
            "精确位置",
            "Android 把 Wi-Fi/蓝牙扫描结果归类为位置信息，缺少此权限将拿不到任何扫描列表。",
        ),
        PermSpec(
            WIFI_NEARBY,
            "附近 Wi-Fi 设备",
            "Android 13+ 扫描周边 Wi-Fi 所需的专用权限。",
            minSdk = 33,
        ),
        PermSpec(
            BT_SCAN,
            "附近蓝牙设备（扫描）",
            "扫描 BLE 广播，用于发现针孔摄像头/信标。",
            minSdk = 31,
        ),
        PermSpec(
            BT_CONNECT,
            "附近蓝牙设备（连接信息）",
            "读取蓝牙开关状态与已配对设备名。",
            minSdk = 31,
        ),
        PermSpec(
            Manifest.permission.BLUETOOTH,
            "蓝牙",
            "Android 12 以下扫描蓝牙所需权限。",
            maxSdk = 30,
        ),
        PermSpec(
            Manifest.permission.BLUETOOTH_ADMIN,
            "蓝牙管理",
            "Android 12 以下发起蓝牙扫描所需权限。",
            maxSdk = 30,
        ),
        PermSpec(
            Manifest.permission.CAMERA,
            "相机",
            "红外灯/镜头反光视觉检测需要预览画面。",
        ),
    )

    /** 当前系统版本真正需要申请的权限 */
    fun needed(): List<PermSpec> = ALL.filter {
        Build.VERSION.SDK_INT >= it.minSdk && Build.VERSION.SDK_INT <= it.maxSdk
    }

    /** Android 12 起申请精确位置时，系统要求同次请求包含粗略位置。 */
    fun requestFor(ctx: Context, module: String? = null): Array<String> {
        val location = Manifest.permission.ACCESS_FINE_LOCATION
        val wifi = setOf(location, WIFI_NEARBY)
        val ble = if (Build.VERSION.SDK_INT >= 31) setOf(BT_SCAN, BT_CONNECT) else setOf(location)
        val required = when (module) {
            Modules.WIFI -> wifi
            Modules.BLE -> ble
            Modules.CELL -> setOf(location)
            Modules.IR -> setOf(Manifest.permission.CAMERA)
            "sweep" -> wifi + ble
            null -> needed().map { it.name }.toSet()
            else -> emptySet()
        }
        val result = missing(ctx).map { it.name }.filter { it in required }.toMutableList()
        if (Build.VERSION.SDK_INT >= 31 && location in result) result.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        return result.toTypedArray()
    }

    fun granted(ctx: Context, perm: String): Boolean =
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    /** 对当前系统版本而言"声明了但不存在"的权限（例如 33 以下的 NEARBY_WIFI_DEVICES）不算缺失 */
    fun missing(ctx: Context): List<PermSpec> = needed().filter { !granted(ctx, it.name) }

    fun has(ctx: Context, perm: String, minSdk: Int = 0): Boolean {
        if (Build.VERSION.SDK_INT < minSdk) return true
        return granted(ctx, perm)
    }

    /** 定位总开关：Wi-Fi 扫描结果依赖它，关掉就什么都扫不到 */
    fun locationServicesOn(ctx: Context): Boolean {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lm.isLocationEnabled
            } else {
                @Suppress("DEPRECATION")
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        } catch (_: RuntimeException) {
            false
        }
    }

    fun scanAlwaysAvailable(ctx: Context): Boolean {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return false
        return try {
            @Suppress("DEPRECATION")
            wm.isScanAlwaysAvailable
        } catch (_: RuntimeException) {
            false
        }
    }

    fun wifiOn(ctx: Context): Boolean {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return false
        return try {
            wm.isWifiEnabled
        } catch (_: RuntimeException) {
            false
        }
    }

    fun airplaneOn(ctx: Context): Boolean = try {
        Settings.Global.getInt(ctx.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
    } catch (_: RuntimeException) {
        false
    }

    /**
     * Wi-Fi 扫描可用性的完整前置条件。
     * 返回 null 表示可用，否则返回"缺什么"的中文说明。
     */
    fun wifiScanBlocker(ctx: Context): String? {
        if (!ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI)) return "本机无 Wi-Fi 硬件"
        // Wi-Fi 关着但系统开了"始终允许扫描"（scan-only 模式）时，startScan/getScanResults 照常可用。
        if (!wifiOn(ctx) && airplaneOn(ctx)) {
            return "飞行模式下系统暂停了 WLAN 扫描：可在飞行模式里手动打开 Wi-Fi（不需要连上任何网络）"
        }
        if (!wifiOn(ctx) && !scanAlwaysAvailable(ctx)) {
            return "Wi-Fi 开关未打开，系统「始终允许扫描 WLAN」也关着：打开其中任意一个即可（不需要连上任何网络）"
        }
        if (!locationServicesOn(ctx)) return "系统「定位服务」总开关未打开：Android 要求开启后才能返回 Wi-Fi 扫描列表"
        if (missing(ctx).any { it.name == Manifest.permission.ACCESS_FINE_LOCATION }) return "未授予「精确位置」权限"
        if (Build.VERSION.SDK_INT >= 33 && !granted(ctx, WIFI_NEARBY)) return "未授予「附近 Wi-Fi 设备」权限"
        return null
    }

    fun bleBlocker(ctx: Context): String? {
        if (!ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) return "本机无 BLE 硬件"
        if (Build.VERSION.SDK_INT >= 31 && !granted(ctx, BT_SCAN)) return "未授予「附近蓝牙设备（扫描）」权限"
        if (Build.VERSION.SDK_INT >= 31 && !granted(ctx, BT_CONNECT)) return "未授予「附近蓝牙设备（连接信息）」权限"
        if (Build.VERSION.SDK_INT <= 30 && !granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION)) {
            return "Android 12 以下扫描 BLE 需要「精确位置」权限"
        }
        return null
    }
}
