package dev.yingzhou.app.player

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager

/**
 * 预载决策要用的真实环境（此前全 App 无计量网络判断，下一集预取
 * 在移动流量下也照下 8MB 头部）。只读系统状态，不申请新权限：
 * ACCESS_NETWORK_STATE 为普通权限，清单已有则直接可用，缺失时
 * runCatching 回 UNKNOWN 保守配额，绝不崩。
 */
object NetworkEnv {

    data class Snapshot(
        val network: PreloadPolicy.Network,
        /** 系统省流（限制后台流量）开启。 */
        val dataSaver: Boolean = false,
        val batteryPercent: Int = -1,
        val charging: Boolean = false,
        /** 弱网提示用（优化27-C）：系统验证能上网 / 需网页认证 / 下行带宽估计。 */
        val validated: Boolean = true,
        val captivePortal: Boolean = false,
        val downstreamKbps: Int = 0,
    )

    /** 纯分类（单测覆盖）：无网 > 计量 > Wi-Fi/非计量。 */
    internal fun classify(
        hasInternet: Boolean,
        wifiTransport: Boolean,
        metered: Boolean,
        known: Boolean = true,
    ): PreloadPolicy.Network = when {
        !known -> PreloadPolicy.Network.UNKNOWN
        !hasInternet -> PreloadPolicy.Network.OFFLINE
        metered -> PreloadPolicy.Network.METERED
        // 非计量以太网/热点共享等与 Wi-Fi 同待遇；wifiTransport 仅作记录位。
        else -> PreloadPolicy.Network.WIFI
    }

    fun read(context: Context): Snapshot {
        val app = context.applicationContext
        var network = PreloadPolicy.Network.UNKNOWN
        var dataSaver = false
        var validated = true
        var captivePortal = false
        var downstreamKbps = 0
        runCatching {
            val cm = app.getSystemService(ConnectivityManager::class.java)
            val active = cm?.activeNetwork
            val caps = active?.let { cm.getNetworkCapabilities(it) }
            network = if (cm == null) PreloadPolicy.Network.UNKNOWN else classify(
                hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
                wifiTransport = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true,
                metered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true,
            )
            dataSaver = cm?.restrictBackgroundStatus ==
                ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
            // 无 caps 时不误报未验证；有 caps 才认验证/认证/带宽信号。
            if (caps != null) {
                validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                captivePortal = caps.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
                downstreamKbps = caps.linkDownstreamBandwidthKbps
            }
        }
        var battery = -1
        var charging = false
        runCatching {
            val intent = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) battery = level * 100 / scale
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        }
        return Snapshot(network, dataSaver, battery, charging,
            validated, captivePortal, downstreamKbps)
    }
}
