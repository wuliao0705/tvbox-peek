package dev.yingzhou.app.jar

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.os.Build

/**
 * JAR spider 宿主身份兼容层。
 *
 * 部分接口的 spider 在 init(Context) 里按 context.packageName 做宿主白名单
 * （只认 TVBox/FongMi 等已知宿主包名），映舟真实包名不在名单内时站点
 * 导入成功却全线空结果（“导入没生效”）。这里给 spider 传一个包装
 * Context：文件/缓存/服务等全部委托真实 Context，仅包名呈现为已知
 * TVBox 宿主包名，ApplicationInfo 同步改名（副本，不动系统对象）。
 *
 * 边界：PackageManager 是抽象类无法完整代理，spider 若用
 * packageManager.getPackageInfo(呈现包名) 查签名/版本仍会查不到；
 * 签名校验类白名单同样过不了。这两类需接口作者放行映舟包名。
 */
class SpiderHostContext(base: Context) : ContextWrapper(base.applicationContext) {
    override fun getPackageName(): String = PRESENTED_PACKAGE
    override fun getOpPackageName(): String = PRESENTED_PACKAGE
    override fun getApplicationInfo(): ApplicationInfo =
        ApplicationInfo(super.getApplicationInfo()).apply { packageName = PRESENTED_PACKAGE }
    override fun getApplicationContext(): Context = this
    override fun createPackageContext(packageName: String, flags: Int): Context =
        if (packageName == PRESENTED_PACKAGE) this else super.createPackageContext(packageName, flags)

    companion object {
        /** FongMi TV 宿主包名，catvod 生态白名单最常见的一项。 */
        const val PRESENTED_PACKAGE = "com.fongmi.android.tv"
        fun wrap(context: Context): Context =
            if (context is SpiderHostContext) context else SpiderHostContext(context)
        @Suppress("unused") private val sdk = Build.VERSION.SDK_INT
    }
}
