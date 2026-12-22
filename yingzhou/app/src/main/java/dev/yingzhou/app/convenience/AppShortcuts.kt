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

    fun publishContinue(context: Context, latestTitle: String?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
        runCatching {
            val manager = context.getSystemService(ShortcutManager::class.java) ?: return
            val title = latestTitle?.trim()?.take(24).orEmpty()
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
