package dev.yingzhou.app.jar

import android.app.Application
import android.content.Context
import android.content.ContextWrapper

/**
 * Guard 打包 JAR（如 aiwex 的 wexguard）的宿主 Context 契约：
 * 其 `Init.init(Context)` 内部直接把参数强转 `Application` 并存下，
 * 内层 spider 也按 FongMi/TVBox 壳的惯例拿到 Application。
 * 映舟浏览路径为防配置中心 startActivity 崩溃包了一层 ContextWrapper，
 * 把包装层传给 Guard 即在 check-cast 处抛 ClassCastException，
 * 表现为「Guard 初始化失败」。故 Init 一律传真 Application，
 * Guard 站的 spider.init 也传真 Application；普通站保留包装层。
 */
object GuardHostContext {

    fun isGuardApi(api: String): Boolean = api.contains("Guard", ignoreCase = true)

    /** 沿 ContextWrapper 链解包到真 Application；解不到回落 applicationContext。 */
    fun unwrapApplication(context: Context): Context {
        var current: Context? = context
        while (current is ContextWrapper && current !is Application) {
            current = current.baseContext
        }
        if (current is Application) return current
        val app = context.applicationContext
        return if (app is Application) app else context
    }

    /** Guard 站传 Application，其余传带 NEW_TASK 的包装层。 */
    fun <T> spiderContext(wrapped: T, application: T, api: String): T =
        if (isGuardApi(api)) application else wrapped
}
