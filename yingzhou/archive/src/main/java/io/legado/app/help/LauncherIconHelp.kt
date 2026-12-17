package io.legado.app.help

import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import io.legado.app.R
import io.legado.app.ui.welcome.*
import io.legado.app.utils.toastOnUi
import splitties.init.appCtx

/**
 * Created by GKF on 2018/2/27.
 * 更换图标
 */
object LauncherIconHelp {
    private val packageManager: PackageManager = appCtx.packageManager
    private val componentNames = arrayListOf(
        ComponentName(appCtx, Launcher1::class.java.name),
        ComponentName(appCtx, Launcher2::class.java.name),
        ComponentName(appCtx, Launcher3::class.java.name),
        ComponentName(appCtx, Launcher4::class.java.name),
        ComponentName(appCtx, Launcher5::class.java.name),
        ComponentName(appCtx, Launcher6::class.java.name),
        ComponentName(appCtx, Launcher7::class.java.name)
    )

    fun changeIcon(icon: String?) {
        // 映舟嵌入补丁：Launcher1-7 图标别名已从 Manifest 摘除（桌面图标归映舟），
        // 对不存在的组件调用 setComponentEnabledSetting 会抛异常，此功能在嵌入版禁用。
        appCtx.toastOnUi(R.string.change_icon_error)
    }
}
