package dev.yingzhou.app.convenience

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import dev.yingzhou.app.R
import dev.yingzhou.app.data.LibraryStore

/**
 * 桌面小组件「继续观看」（优化27 待拍板项落地，2026-12-23）。
 *
 * 只读本机历史最近一条真实记录（片名/集名/进度%），点按走既有
 * yingzhou://open/continue 深链续播；无历史时明示空态、点按进首页。
 * 另给直播/搜索两个直达键（同深链口径）。系统每 30 分钟刷新一次，
 * 不常驻进程、不联网。历史变化后的即时刷新未接（避免动 LibraryStore
 * 写路径），最迟下个刷新周期跟上，添加/点按时也会重绘。
 */
class ContinueWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
    ) {
        val entry = runCatching {
            LibraryStore(context).history()
                .firstOrNull { !it.isMetadataOnly && it.vodName.isNotBlank() }
        }.getOrNull()
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.widget_continue)
            if (entry == null) {
                views.setTextViewText(R.id.widget_title, "映舟 · 继续观看")
                views.setTextViewText(R.id.widget_subtitle, "还没有观看记录，点开映舟找片")
                views.setViewVisibility(R.id.widget_progress, android.view.View.GONE)
            } else {
                views.setTextViewText(R.id.widget_title, entry.vodName)
                views.setTextViewText(
                    R.id.widget_subtitle,
                    subtitle(entry.episodeName, entry.positionMs, entry.durationMs),
                )
                val percent = progressPercent(entry.positionMs, entry.durationMs)
                if (percent == null) {
                    views.setViewVisibility(R.id.widget_progress, android.view.View.GONE)
                } else {
                    views.setViewVisibility(R.id.widget_progress, android.view.View.VISIBLE)
                    views.setProgressBar(R.id.widget_progress, 100, percent, false)
                }
            }
            views.setOnClickPendingIntent(
                R.id.widget_root, openIntent(context, "continue", id))
            views.setOnClickPendingIntent(
                R.id.widget_live, openIntent(context, "live", id + 100_000))
            views.setOnClickPendingIntent(
                R.id.widget_search, openIntent(context, "search", id + 200_000))
            manager.updateAppWidget(id, views)
        }
    }

    private fun openIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("yingzhou://open/$action"))
            .setPackage(context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        /** 进度百分比：时长未知/进度为 0 回 null（不画假进度条）。 */
        fun progressPercent(positionMs: Long, durationMs: Long): Int? {
            if (durationMs <= 0 || positionMs <= 0) return null
            return (positionMs * 100 / durationMs).toInt().coerceIn(1, 99)
        }

        fun subtitle(episodeName: String, positionMs: Long, durationMs: Long): String {
            val percent = progressPercent(positionMs, durationMs)
            return listOfNotNull(
                episodeName.takeIf { it.isNotBlank() },
                percent?.let { "已看 $it%" },
            ).joinToString(" · ").ifBlank { "点按继续播放" }
        }
    }
}
