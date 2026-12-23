package dev.yingzhou.app.convenience

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import dev.yingzhou.app.R

/**
 * 桌面快捷动态项（优化27-C）：静态四项在 res/xml/shortcuts.xml；
 * 这里把「继续播放」以同 id 动态覆盖，标题带最近一部真实片名
 * （长按一眼知道续哪部）。无可续播历史时撤掉动态项、回静态文案，
 * 不摆假片名。任何 ROM 拒绝都静默降级为静态快捷，不崩不弹错。
 */
object AppShortcuts {

    // 2026-12-23 路4 启动瘦身：此前每次 onStart 都全量重发动态快捷
    // （ShortcutManager IPC + 图标资源解析），标题没变也发。进程内
    // 记住上次已发布标题（含空=已撤），相同则跳过；进程重启后首发
    // 一次与系统侧对齐。调用方已移后台线程，这里再加锁防并发重发。
    @Volatile private var lastPublishedTitle: String? = null

    /** 是否需要（重新）发布：从未发布过、或标题（含空）变了。 */
    internal fun shouldPublish(lastPublished: String?, title: String): Boolean =
        lastPublished == null || lastPublished != title

    fun publishContinue(context: Context, latestTitle: String?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
        val title = latestTitle?.trim()?.take(24).orEmpty()
        synchronized(this) {
            if (!shouldPublish(lastPublishedTitle, title)) return
            // 先记账再发布：发布失败（ROM 拒绝）不反复重试刷 IPC，
            // 静态快捷兜底；标题变化时自然再发。
            lastPublishedTitle = title
        }
        runCatching {
            val manager = context.getSystemService(ShortcutManager::class.java) ?: return
            if (title.isBlank()) {
                manager.removeDynamicShortcuts(listOf("continue"))
                return
            }
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("yingzhou://open/continue"))
                .setPackage(context.packageName)
            val shortcut = ShortcutInfo.Builder(context, "continue")
                .setShortLabel("继续播放")
                .setLongLabel("继续播放《$title》")
                .setIcon(Icon.createWithResource(context, R.drawable.ic_shortcut_continue))
                .setIntent(intent)
                .build()
            manager.dynamicShortcuts = listOf(shortcut)
        }
    }
}
