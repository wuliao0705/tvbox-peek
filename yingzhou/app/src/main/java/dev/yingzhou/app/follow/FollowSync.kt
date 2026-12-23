package dev.yingzhou.app.follow

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.yingzhou.app.MainActivity
import dev.yingzhou.app.data.LibraryStore

// 作者：无聊
/**
 * 追剧低频检查调度（自主想法 28）：无 WorkManager 依赖（不为此加依赖），
 * 走「启动后延迟线程 + 进追剧中心时」两次触发，FollowCenterRules
 * .dueForCheck 判定到期（≥6h）才真同步。同步只用本机历史快照集数，
 * 不发网络请求、不回源探活——源站新集要等用户在该源看过/搜过后
 * 历史备注更新才感知得到，这一点在中心页文案明示，不冒充实时提醒。
 * 新集通知走系统通知（权限未授予只跳过通知，中心页徽标照常），
 * 提醒去重靠 lastNotifiedEpisode，通知后回写。
 */
object FollowSync {

    private const val CHANNEL_ID = "yingzhou_follow"

    /** 同步并通知新集；返回本次新发现有新集的条数。须后台线程调用。 */
    fun run(context: Context, force: Boolean = false): Int {
        val app = context.applicationContext
        val store = FollowStore(app)
        val items = store.list()
        if (items.isEmpty()) return 0
        val now = System.currentTimeMillis()
        if (!force && !FollowCenterRules.anyDue(items, now)) return 0
        val history = runCatching { LibraryStore(app).history() }
            .getOrDefault(emptyList())
        val result = FollowCenterRules.syncWithHistory(items, history, now)
        result.items.forEach { store.upsert(it) }
        val toNotify = result.items.filter { FollowRules.shouldNotify(it) }
        if (toNotify.isNotEmpty() && notify(app, toNotify)) {
            toNotify.forEach {
                store.upsert(it.copy(lastNotifiedEpisode = it.latestEpisode))
            }
        }
        return result.newlyUpdated.size
    }

    private fun notify(context: Context, items: List<FollowItem>): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return false
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, "追剧更新", NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = "追剧有新集时提醒" },
            )
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = android.net.Uri.parse("yingzhou://open/follow")
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (items.size == 1) "追剧更新"
            else "${items.size} 部追剧有更新"
        val body = items.take(3)
            .mapNotNull { FollowRules.notifyText(it).ifBlank { null } }
            .joinToString("\n")
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        return runCatching {
            manager.notify(CHANNEL_ID.hashCode(), notification); true
        }.getOrDefault(false)
    }
}
