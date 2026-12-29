package com.glintwatch.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.glintwatch.R
import com.glintwatch.i18n.UiMessage

data class PermSpec(
    val name: String,
    val labelId: Int,
    val reasonId: Int,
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
            R.string.permission_precise_location,
            R.string.permission_android_treats_wi_fi_and_some,
        ),
        PermSpec(
            WIFI_NEARBY,
            R.string.permission_nearby_wi_fi_devices,
            R.string.permission_used_for_nearby_wi_fi_discovery,
            minSdk = 33,
        ),
        PermSpec(
            BT_SCAN,
            R.string.permission_bluetooth_scanning,
            R.string.permission_read_ble_broadcasts_to_look_for,
            minSdk = 31,
        ),
        PermSpec(
            BT_CONNECT,
            R.string.permission_bluetooth_connection,
            R.string.permission_read_bluetooth_status_and_names_of,
            minSdk = 31,
        ),
        PermSpec(
            Manifest.permission.BLUETOOTH,
            R.string.tracker_bluetooth,
            R.string.permission_required_for_bluetooth_scanning_before_android,
            maxSdk = 30,
        ),
        PermSpec(
            Manifest.permission.BLUETOOTH_ADMIN,
            R.string.permission_bluetooth_admin,
            R.string.permission_required_to_start_bluetooth_scans_before,
            maxSdk = 30,
        ),
        PermSpec(
            Manifest.permission.CAMERA,
            R.string.permission_camera,
            R.string.permission_preview_the_scene_to_check_for,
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
     * 返回 null 表示可用，否则返回"缺什么"的本地化说明。
     */
    fun wifiScanBlocker(ctx: Context): UiMessage? {
        if (!ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI)) return UiMessage(R.string.permission_this_phone_has_no_wi_fi)
        // Wi-Fi 关着但系统开了"始终允许扫描"（scan-only 模式）时，startScan/getScanResults 照常可用。
        if (!wifiOn(ctx) && airplaneOn(ctx)) {
            return UiMessage(R.string.permission_airplane_mode_paused_wi_fi_scanning)
        }
        if (!wifiOn(ctx) && !scanAlwaysAvailable(ctx)) {
            return UiMessage(R.string.permission_turn_on_wi_fi_or_wi)
        }
        if (!locationServicesOn(ctx)) return UiMessage(R.string.permission_turn_on_location_in_system_settings)
        if (missing(ctx).any { it.name == Manifest.permission.ACCESS_FINE_LOCATION }) return UiMessage(R.string.permission_precise_location_permission_required)
        if (Build.VERSION.SDK_INT >= 33 && !granted(ctx, WIFI_NEARBY)) return UiMessage(R.string.permission_nearby_wi_fi_devices_permission_required)
        return null
    }

    fun bleBlocker(ctx: Context): UiMessage? {
        if (!ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) return UiMessage(R.string.permission_this_phone_does_not_support_ble)
        if (Build.VERSION.SDK_INT >= 31 && !granted(ctx, BT_SCAN)) return UiMessage(R.string.permission_bluetooth_scan_permission_required)
        if (Build.VERSION.SDK_INT >= 31 && !granted(ctx, BT_CONNECT)) return UiMessage(R.string.permission_bluetooth_connection_permission_required)
        if (Build.VERSION.SDK_INT <= 30 && !granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION)) {
            return UiMessage(R.string.permission_ble_scanning_requires_precise_location_permission)
        }
        return null
    }
}
