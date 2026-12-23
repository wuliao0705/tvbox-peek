package dev.yingzhou.app.ui.plugin

import android.Manifest
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.MainActivity
import dev.yingzhou.app.convenience.AppEntry
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.plugin.InstalledPlugin
import dev.yingzhou.app.plugin.PluginGuardRules
import dev.yingzhou.app.plugin.PluginHostApi
import dev.yingzhou.app.plugin.PluginHostServices
import dev.yingzhou.app.plugin.PluginRuntime
import dev.yingzhou.app.push.PushMode
import dev.yingzhou.app.push.PushPayload
import dev.yingzhou.app.push.PushPlayback
import dev.yingzhou.app.ui.appearance.AppearanceState
import dev.yingzhou.app.ui.appearance.AppearanceStore
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// 作者：无聊
// 宿主能力 API v2 执行层（优化40：宿主只留核心，能力面受控开放）。
// 运行时已做版本+权限门控，这里做参数校验与真执行：播放走推送直链
// 同一链路（PushPlayback 交接确认）、详情/搜索/收藏页走 AppEntry
// 统一入口、收藏历史读 LibraryStore 真数据、下载走系统
// DownloadManager 落 App 专属目录、通知带插件名防冒名+限频、
// 主题走 AppearanceStore 同一落盘。失败一律抛人话，不假成功。

class AndroidPluginHostServices(context: Context) : PluginHostServices {
    private val app = context.applicationContext

    override fun execute(plugin: InstalledPlugin, capability: String,
                         args: JSONObject): JSONObject = when (capability) {
        "playback.playUrl" -> playUrl(plugin, args)
        "playback.openDetail" -> {
            val sourceId = args.optString("sourceId").trim()
            val vodId = args.optString("vodId").trim()
            require(sourceId.isNotBlank() && sourceId.length <= 256 &&
                vodId.isNotBlank() && vodId.length <= 256) {
                "openDetail 需要 sourceId 与 vodId（推荐池条目自带）"
            }
            AppEntry.request(AppEntry.Request.Detail(
                sourceId, vodId, args.optBoolean("resume", false)))
            JSONObject().put("accepted", true)
        }
        "playback.openSearch" -> {
            val keyword = PluginHostApi.cleanText(args.optString("keyword"), 80)
            AppEntry.request(AppEntry.Request.Search(keyword))
            JSONObject().put("accepted", true).put("keyword", keyword)
        }
        "playback.continue" -> {
            AppEntry.request(AppEntry.Request.Continue)
            JSONObject().put("accepted", true)
        }
        "library.favorites" -> JSONObject().put("list",
            JSONArray(favorites().take(limit(args)).map { it.toJson() }))
        "library.history" -> JSONObject().put("list",
            JSONArray(history().take(limit(args)).map { it.toJson() }))
        "library.pool" -> JSONObject().put("list", JSONArray(
            PluginHostApi.mergePool(favorites(), history(), limit(args, 100))
                .map { it.toJson() }))
        "library.write" -> libraryWrite(args)
        "library.open" -> {
            AppEntry.request(
                if (args.optString("tab") == "history") AppEntry.Request.History
                else AppEntry.Request.Favorites)
            JSONObject().put("accepted", true)
        }
        "download.enqueue" -> enqueueDownload(plugin, args)
        "download.status" -> downloadStatus(plugin, args)
        "notify.send" -> notify(plugin, args)
        "theme.read" -> themeJson()
        "theme.write" -> writeTheme(args)
        "reading.open" -> {
            AppEntry.request(AppEntry.Request.Reading)
            JSONObject().put("accepted", true)
        }
        else -> throw IllegalStateException("宿主未实现能力 $capability")
    }

    /** Python 只读快照：只给已授予能力的数据，封顶与 JS limit 同口径。 */
    override fun snapshot(plugin: InstalledPlugin,
                          negotiation: PluginHostApi.Negotiation): JSONObject {
        val out = JSONObject()
        if (negotiation.supports("library.favorites"))
            out.put("favorites", JSONArray(favorites().take(50).map { it.toJson() }))
        if (negotiation.supports("library.history"))
            out.put("history", JSONArray(history().take(50).map { it.toJson() }))
        if (negotiation.supports("library.pool"))
            out.put("pool", JSONArray(PluginHostApi
                .mergePool(favorites(), history(), 100).map { it.toJson() }))
        if (negotiation.supports("theme.read")) out.put("theme", themeJson())
        return out
    }

    private fun limit(args: JSONObject, default: Int = 50): Int =
        PluginHostApi.clampLimit(args.optInt("limit", 0), default)

    // ---- 播放 ----

    private fun checkPublicUrl(plugin: InstalledPlugin, url: String) {
        PluginHostApi.urlShapeError(url)?.let { throw IllegalStateException(it) }
        val domains = plugin.manifest.networkDomains
        if (domains.isNotEmpty()) {
            val host = runCatching { Uri.parse(url).host?.lowercase() }
                .getOrNull().orEmpty()
            require(PluginGuardRules.hostAllowed(domains, host)) {
                "插件只能访问声明域名：${domains.joinToString()}"
            }
        }
        require(PluginRuntime.isPublicHttpUrl(url)) {
            "插件只能播放公网 http/https 直链（内网/环回地址拒绝）"
        }
    }

    private fun playUrl(plugin: InstalledPlugin, args: JSONObject): JSONObject {
        val url = args.optString("url").trim()
        checkPublicUrl(plugin, url)
        val title = PluginHostApi.cleanText(args.optString("title"), 80)
        val headers = mutableMapOf<String, String>()
        args.optJSONObject("headers")?.let { obj ->
            obj.keys().forEach { key ->
                if (key.lowercase() !in setOf("host", "cookie", "authorization",
                        "content-length") && headers.size < 16)
                    headers[key.take(64)] = obj.optString(key).take(512)
            }
        }
        // 同步交接确认：播放服务真接受才回 playing，失败抛人话。
        // 调用方在 IO 线程（插件运行时口径），runBlocking 不堵主线程。
        val item = runBlocking {
            PushPlayback.play(app, PushPayload(url, title, headers = headers),
                url, PushMode.DIRECT)
        }
        return JSONObject().put("playing", true).put("title", item.title)
    }

    // ---- 收藏/历史/推荐池 ----

    private fun favorites(): List<PluginHostApi.PoolEntry> =
        AppGraph.library.favorites().map { e ->
            PluginHostApi.PoolEntry(e.sourceId, e.vodId, e.vodName, e.vodPic,
                e.vodRemarks, e.typeName, inFavorite = true, updatedAt = e.createdAt)
        }

    private fun history(): List<PluginHostApi.PoolEntry> =
        AppGraph.library.history().filter { it.vodId.isNotBlank() }.map { e ->
            PluginHostApi.PoolEntry(e.sourceId, e.vodId, e.vodName, e.vodPic,
                e.vodRemarks, e.typeName, episodeName = e.episodeName,
                positionMs = e.positionMs, durationMs = e.durationMs,
                updatedAt = e.updatedAt)
        }

    private fun libraryWrite(args: JSONObject): JSONObject {
        val sourceId = args.optString("sourceId").trim()
        val vodId = args.optString("vodId").trim()
        require(sourceId.isNotBlank() && sourceId.length <= 256 &&
            vodId.isNotBlank() && vodId.length <= 256) {
            "library 写操作需要 sourceId 与 vodId"
        }
        val library = AppGraph.library
        return when (args.optString("op")) {
            "isFavorite" -> JSONObject()
                .put("isFavorite", library.isFavorite(sourceId, vodId))
            "setFavorite" -> {
                if (args.optBoolean("favorite", true)) {
                    val title = PluginHostApi.cleanText(
                        args.optString("title"), 120)
                    require(title.isNotBlank()) { "收藏需要 title" }
                    library.addFavorite(LibraryStore.FavoriteEntry(
                        sourceId = sourceId, vodId = vodId, vodName = title,
                        vodPic = PluginHostApi.cleanText(args.optString("cover"), 512),
                        vodRemarks = PluginHostApi.cleanText(
                            args.optString("remarks"), 120),
                        typeName = PluginHostApi.cleanText(
                            args.optString("typeName"), 40),
                        createdAt = System.currentTimeMillis()))
                } else library.removeFavorite(sourceId, vodId)
                JSONObject().put("isFavorite", library.isFavorite(sourceId, vodId))
            }
            "removeHistory" -> {
                library.removeHistory(sourceId, vodId)
                JSONObject().put("removed", true)
            }
            else -> throw IllegalStateException("未知 library 写操作")
        }
    }

    // ---- 下载（系统 DownloadManager，落 App 专属目录）----

    private val downloadPrefs by lazy {
        app.getSharedPreferences("yz_plugin_downloads", Context.MODE_PRIVATE)
    }

    private fun ownedDownloadIds(pluginId: String): MutableSet<Long> =
        downloadPrefs.getString(pluginId, "").orEmpty()
            .split(',').mapNotNull { it.toLongOrNull() }.toMutableSet()

    private fun enqueueDownload(plugin: InstalledPlugin,
                                args: JSONObject): JSONObject {
        val url = args.optString("url").trim()
        checkPublicUrl(plugin, url)
        val title = PluginHostApi.cleanText(args.optString("title"), 80)
            .ifBlank { plugin.manifest.name }
        val fileName = PluginHostApi.safeFileName(
            args.optString("fileName").ifBlank {
                Uri.parse(url).lastPathSegment.orEmpty() })
        val manager = app.getSystemService(DownloadManager::class.java)
            ?: throw IllegalStateException("系统下载服务不可用")
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(title)
            .setDescription("映舟插件「${plugin.manifest.name}」下载")
            .setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            // App 专属下载目录（分区存储口径），按插件分夹互不覆盖。
            .setDestinationInExternalFilesDir(app,
                Environment.DIRECTORY_DOWNLOADS,
                "yingzhou-plugins/" +
                    plugin.manifest.id.replace(Regex("[^a-zA-Z0-9._-]"), "_") +
                    "/" + fileName)
        val id = manager.enqueue(request)
        val owned = ownedDownloadIds(plugin.manifest.id)
        owned += id
        downloadPrefs.edit().putString(plugin.manifest.id,
            owned.toList().takeLast(50).joinToString(",")).apply()
        return JSONObject().put("id", id).put("fileName", fileName)
    }

    private fun downloadStatus(plugin: InstalledPlugin,
                               args: JSONObject): JSONObject {
        val id = args.optLong("id", -1)
        require(id > 0 && id in ownedDownloadIds(plugin.manifest.id)) {
            "只能查询本插件发起的下载"
        }
        val manager = app.getSystemService(DownloadManager::class.java)
            ?: throw IllegalStateException("系统下载服务不可用")
        manager.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
            if (!cursor.moveToFirst()) return JSONObject().put("id", id)
                .put("status", "unknown")
            val status = when (cursor.getInt(cursor.getColumnIndexOrThrow(
                DownloadManager.COLUMN_STATUS))) {
                DownloadManager.STATUS_PENDING -> "pending"
                DownloadManager.STATUS_RUNNING -> "running"
                DownloadManager.STATUS_PAUSED -> "paused"
                DownloadManager.STATUS_SUCCESSFUL -> "success"
                DownloadManager.STATUS_FAILED -> "failed"
                else -> "unknown"
            }
            return JSONObject().put("id", id).put("status", status)
                .put("bytesDownloaded", cursor.getLong(cursor.getColumnIndexOrThrow(
                    DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)))
                .put("totalBytes", cursor.getLong(cursor.getColumnIndexOrThrow(
                    DownloadManager.COLUMN_TOTAL_SIZE_BYTES)))
                .put("reason", cursor.getInt(cursor.getColumnIndexOrThrow(
                    DownloadManager.COLUMN_REASON)))
        }
    }

    // ---- 通知（带插件名防冒名 + 单插件限频）----

    private fun notify(plugin: InstalledPlugin, args: JSONObject): JSONObject {
        val body = PluginHostApi.cleanText(args.optString("body"), 500)
        val title = PluginHostApi.cleanText(args.optString("title"), 60)
        require(body.isNotBlank() || title.isNotBlank()) { "通知标题/正文不能都空" }
        val now = System.currentTimeMillis()
        val last = lastNotifyAt[plugin.manifest.id] ?: 0L
        require(now - last >= NOTIFY_MIN_INTERVAL_MS) {
            "通知太频繁，请稍后再发（单插件 10 秒一条）"
        }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                app, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED)
            throw IllegalStateException("系统通知权限未授予，插件通知发不出去")
        val manager = app.getSystemService(NotificationManager::class.java)
            ?: throw IllegalStateException("系统通知服务不可用")
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "插件通知",
                NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "已启用插件发送的通知" })
        val intent = Intent(app, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(app, plugin.manifest.id.hashCode(),
            intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            // 标题恒带插件名，插件冒充不了系统/映舟通知。
            .setContentTitle("「${plugin.manifest.name}」" +
                title.ifBlank { "插件通知" })
            .setContentText(body.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pending).setAutoCancel(true).build()
        manager.notify(plugin.manifest.id.hashCode() + notifySeq.incrementAndGet(),
            notification)
        lastNotifyAt[plugin.manifest.id] = now
        return JSONObject().put("sent", true)
    }

    // ---- 主题 ----

    private fun themeJson(): JSONObject {
        val state = AppearanceStore.get(app).state.value
        return JSONObject().put("mode", state.themeMode)
            .put("palette", state.palette).put("accent", state.accent)
            .put("glass", state.glassEnabled).put("fontScale", state.fontScale)
            .put("accentOptions", JSONArray(AppearanceState.ACCENT_KEYS.sorted()))
            .put("modes", JSONArray(listOf("system", "dark", "light", "schedule")))
    }

    private fun writeTheme(args: JSONObject): JSONObject {
        val mode = args.optString("mode").trim()
        val hasAccent = args.has("accent")
        val accent = args.optString("accent").trim()
        require(mode.isBlank() || mode in setOf("system", "dark", "light", "schedule")) {
            "mode 须为 system/dark/light/schedule"
        }
        require(!hasAccent || accent.isBlank() ||
            accent in AppearanceState.ACCENT_KEYS) {
            "accent 须为 ${AppearanceState.ACCENT_KEYS.sorted().joinToString()} 或空（跟随主题）"
        }
        require(mode.isNotBlank() || hasAccent) { "theme.set 需要 mode 或 accent" }
        val saved = AppearanceStore.get(app).update { state ->
            state.copy(
                themeMode = mode.ifBlank { state.themeMode },
                accent = if (hasAccent) accent else state.accent)
        }
        if (!saved) throw IllegalStateException("主题保存失败，请重试")
        return themeJson()
    }

    companion object {
        private const val CHANNEL_ID = "yz_plugin_notify"
        private const val NOTIFY_MIN_INTERVAL_MS = 10_000L
        private val lastNotifyAt = ConcurrentHashMap<String, Long>()
        private val notifySeq = AtomicInteger(0)
    }
}
