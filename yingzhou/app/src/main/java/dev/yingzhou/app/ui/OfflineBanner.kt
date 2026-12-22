package dev.yingzhou.app.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.player.NetworkEnv
import dev.yingzhou.app.player.PreloadPolicy

/**
 * 离线提示纯规则：只有确证无网（OFFLINE）才提示，UNKNOWN（读不到系统状态）
 * 不误报；计量/Wi-Fi 不提示（省流另有口径，不与离线混谈）。
 */
object OfflineRules {
    fun shouldShow(network: PreloadPolicy.Network): Boolean =
        network == PreloadPolicy.Network.OFFLINE

    /** 横幅文案：说清现状 + 已保存内容可用 + 恢复后怎么办，不编造缓存承诺。 */
    fun bannerText(): String = "当前无网络 · 已保存的内容仍可看，恢复网络后点重试或刷新"

    /** 弱网具体化（优化27-C）：离线/需认证/未验证/低带宽分开说，
     *  正常与未知返回 null 不提示。判定在 gapfix.WeakNetworkRules。 */
    fun noticeText(snapshot: NetworkEnv.Snapshot): String? {
        val rules = dev.yingzhou.app.gapfix.WeakNetworkRules
        val notice = rules.notice(
            offline = shouldShow(snapshot.network),
            captivePortal = snapshot.captivePortal,
            validated = snapshot.validated,
            downstreamKbps = snapshot.downstreamKbps,
            known = snapshot.network != PreloadPolicy.Network.UNKNOWN,
        ) ?: return null
        return rules.bannerText(notice, snapshot.downstreamKbps)
    }
}

/**
 * 实时离线状态：初值读 [NetworkEnv]，之后注册默认网络回调随断/连翻转，
 * 不轮询。权限 ACCESS_NETWORK_STATE 清单已有；注册失败（极少数 ROM）
 * 回退为仅初值，绝不崩。页面离开即注销，不泄漏。
 */
@Composable
fun rememberIsOffline(): Boolean =
    OfflineRules.shouldShow(rememberNetworkSnapshot().network)

/** 当前网络提示文案（离线/弱网/需认证），正常为 null。 */
@Composable
fun rememberNetworkNotice(): String? =
    OfflineRules.noticeText(rememberNetworkSnapshot())

@Composable
private fun rememberNetworkSnapshot(): NetworkEnv.Snapshot {
    val context = LocalContext.current.applicationContext
    var snapshot by remember(context) { mutableStateOf(NetworkEnv.read(context)) }
    DisposableEffect(context) {
        val cm = runCatching {
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        }.getOrNull()
        if (cm == null) return@DisposableEffect onDispose { }
        fun refresh() {
            snapshot = NetworkEnv.read(context)
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = refresh()
            override fun onLost(network: Network) = refresh()
            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities,
            ) = refresh()
        }
        val registered = runCatching { cm.registerDefaultNetworkCallback(callback) }.isSuccess
        if (registered) refresh()
        onDispose { if (registered) runCatching { cm.unregisterNetworkCallback(callback) } }
    }
    return snapshot
}

/**
 * 网络横幅：调用方以 rememberNetworkNotice() 非空（或旧 rememberIsOffline）
 * 条件渲染，在线正常时零占位。文案随离线/弱网/需认证具体化；
 * 只提示不拦截：本地/已保存内容照常操作。
 */
@Composable
fun YzOfflineBanner(modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val text = rememberNetworkNotice() ?: OfflineRules.bannerText()
    Row(
        modifier.fillMaxWidth()
            .clip(YzShape.prowControl)
            .background(c.errorContainer.copy(alpha = .55f))
            .border(1.dp, c.error.copy(alpha = .35f), YzShape.prowControl)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(appGlyph("cloud-off"), contentDescription = null,
            modifier = Modifier.size(YzIcon.standard), tint = c.error)
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = c.onErrorContainer,
        )
    }
}
