package dev.yingzhou.app.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * 播放通知权限（优化26-B）：Manifest 早声明了 POST_NOTIFICATIONS，但全 App
 * 从未运行时申请——Android 13+ 上后台播放的媒体通知被系统静默压掉，
 * 通知栏/锁屏没有播放控制，用户只会觉得「后台播放不好用」。
 * 口径：不在冷启动索权；用户开启后台播放时顺势申请一次，设置行常驻
 * 显示真实状态，未授权点按申请、被永久拒绝点按去系统设置。
 */
internal object NotificationPermissionRules {
    /** Android 13（API 33）起通知需运行时授权；以下版本声明即生效。 */
    fun needsRuntimeRequest(sdkInt: Int, granted: Boolean): Boolean =
        sdkInt >= 33 && !granted

    fun statusText(sdkInt: Int, granted: Boolean, permanentlyDenied: Boolean): String = when {
        granted || sdkInt < 33 -> "已允许 · 后台播放时通知栏可暂停/切集"
        permanentlyDenied -> "未允许 · 点按去系统设置打开，后台播放才有通知控制"
        else -> "未允许 · 点按申请，后台播放才有通知栏控制"
    }
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun notificationGranted(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
        context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

/**
 * 通知权限状态行。requestSignal 变化（用户刚开启后台播放）且未授权时
 * 自动弹一次系统申请；平时只展示状态、点按处理，不反复打扰。
 */
@Composable
internal fun NotificationPermissionRow(requestSignal: Int = 0) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(notificationGranted(context)) }
    var askedOnce by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { result ->
        granted = result
        askedOnce = true
    }
    // 从系统设置回来即刷新真实状态，不显示过期「未允许」。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = notificationGranted(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(requestSignal) {
        if (requestSignal > 0 &&
            NotificationPermissionRules.needsRuntimeRequest(Build.VERSION.SDK_INT, granted)) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val permanentlyDenied = askedOnce && !granted &&
        Build.VERSION.SDK_INT >= 33 &&
        context.findActivity()?.let {
            !ActivityCompat.shouldShowRequestPermissionRationale(
                it, Manifest.permission.POST_NOTIFICATIONS)
        } == true
    SettingsNavigationRow(
        "播放通知",
        NotificationPermissionRules.statusText(
            Build.VERSION.SDK_INT, granted, permanentlyDenied),
        onClick = {
            when {
                granted || Build.VERSION.SDK_INT < 33 -> Unit
                permanentlyDenied -> runCatching {
                    context.startActivity(Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)))
                }
                else -> launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        icon = "speaker")
}
