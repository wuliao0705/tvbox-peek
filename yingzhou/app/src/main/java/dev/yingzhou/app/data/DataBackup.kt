package dev.yingzhou.app.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 数据备份：历史/收藏/追剧进度 + 接口链接 + 白名单设置导出为 JSON，
 * 可文件/剪贴板/分享导出，文件或粘贴恢复（优化27-C 扩分区）。
 *
 * 敏感口径（明示）：不导出网盘/书源/TG 登录凭据、Cookie、本地 py/js
 * 文件本体、壁纸文件、接口配置原文（ext 可能含网盘凭据）。接口只导
 * 名称+链接，链接本身可能带 token，备份文件请勿公开分享。设置只导
 * 下方白名单字段，逐字段写死，不整包复制 SharedPreferences。
 * 新分区为可选字段、版本号不升：旧版映舟读新备份仍能恢复历史收藏。
 */
object DataBackup {
    const val VERSION = 2
    const val MAX_INTERFACES = 50

    /** 接口引用：只名称+网络链接；本地文件接口不进备份。 */
    data class InterfaceRef(val label: String, val url: String)

    /** 白名单设置快照：外观/播放开关/搜索词，无任何凭据与本机路径。 */
    data class SettingsSnapshot(
        val themeMode: String = "system",
        val palette: String = "ocean",
        val fontScale: Float = .95f,
        val bottomBarStyle: String = "liquid",
        val accent: String = "",
        val glassEnabled: Boolean = true,
        val blindRatingEnabled: Boolean = false,
        val hiddenNav: List<String> = emptyList(),
        val navOrder: List<String> = emptyList(),
        val autoSwitchSource: Boolean = true,
        val adFilter: Boolean = true,
        val backgroundPlay: Boolean = false,
        val subtitleSizeSp: Float = 18f,
        val searchHistory: List<String> = emptyList(),
        // 外观补全（2026-12-26）：壁纸参数/主界面背景/区块清晰度/底栏
        // 设计/自定义配色/阅读壁纸。此前备份恢复后这些全回默认。
        // 可空 = 旧备份无此字段，恢复时不覆盖当前值。壁纸文件本身
        // 与历史路径是本机文件，不进备份（见文件头敏感口径）。
        val bottomBarLabelMode: String? = null,
        val bottomBarIconSize: String? = null,
        val bottomBarSelectedTile: Boolean? = null,
        val customLight: String? = null,
        val customDark: String? = null,
        val homeBackgroundMode: String? = null,
        val wallpaperOpacity: Float? = null,
        val wallpaperBlur: Float? = null,
        val wallpaperScrim: Float? = null,
        val blockOpacity: Float? = null,
        val readingWallpaper: Boolean? = null,
    ) {
        fun normalized(): SettingsSnapshot = copy(
            themeMode = themeMode.takeIf { it in setOf("system", "dark", "light", "schedule") } ?: "system",
            palette = palette.takeIf { it in setOf("teal", "ocean", "slate") } ?: "ocean",
            fontScale = if (fontScale.isFinite()) fontScale.coerceIn(.85f, 1.30f) else .95f,
            bottomBarStyle = bottomBarStyle.takeIf { it in setOf("liquid", "frosted", "minimal") } ?: "liquid",
            accent = accent.takeIf {
                it in setOf("", "rose", "violet", "amber", "emerald", "ocean", "teal", "slate")
            } ?: "",
            hiddenNav = dev.yingzhou.app.ui.NavTabs.normalizeHidden(hiddenNav).toList(),
            navOrder = if (navOrder.isEmpty()) emptyList() else dev.yingzhou.app.ui.NavTabs.normalizeOrder(navOrder),
            subtitleSizeSp = if (subtitleSizeSp.isFinite())
                subtitleSizeSp.coerceIn(10f, 48f) else 18f,
            searchHistory = searchHistory.map { it.trim().take(80) }
                .filter { it.isNotBlank() }.distinctBy { it.lowercase() }.take(30),
            bottomBarLabelMode = bottomBarLabelMode
                ?.takeIf { it in setOf("icon-text", "icon", "text") },
            bottomBarIconSize = bottomBarIconSize
                ?.takeIf { it in setOf("small", "normal", "large") },
            customLight = customLight?.takeIf { it.length <= 8192 },
            customDark = customDark?.takeIf { it.length <= 8192 },
            homeBackgroundMode = homeBackgroundMode
                ?.takeIf { it in setOf("carousel", "wallpaper") },
            wallpaperOpacity = wallpaperOpacity?.takeIf { it.isFinite() }
                ?.coerceIn(0f, 1f),
            wallpaperBlur = wallpaperBlur?.takeIf { it.isFinite() }
                ?.coerceIn(0f, 32f),
            wallpaperScrim = wallpaperScrim?.takeIf { it.isFinite() }
                ?.coerceIn(0f, .85f),
            blockOpacity = blockOpacity?.takeIf { it.isFinite() }
                ?.coerceIn(.05f, 1f),
        )
    }

    data class Bundle(
        val history: List<LibraryStore.HistoryEntry>,
        val favorites: List<LibraryStore.FavoriteEntry>,
        val follows: List<dev.yingzhou.app.follow.FollowItem> = emptyList(),
        /** 导出时刻（旧备份无此字段为 0）：恢复预览明示备份新旧，防拿旧档覆盖新进度。 */
        val exportedAt: Long = 0,
        val interfaces: List<InterfaceRef> = emptyList(),
        val settings: SettingsSnapshot? = null,
        /** 解析时跳过/修正了什么，恢复预览必须明示，不静默。 */
        val warnings: List<String> = emptyList(),
    ) {
        val isEmpty: Boolean get() = history.isEmpty() && favorites.isEmpty() &&
            follows.isEmpty() && interfaces.isEmpty() && settings == null
    }

    fun export(history: List<LibraryStore.HistoryEntry>,
        favorites: List<LibraryStore.FavoriteEntry>, exportedAt: Long): String =
        export(history, favorites, emptyList(), exportedAt)

    fun export(history: List<LibraryStore.HistoryEntry>,
        favorites: List<LibraryStore.FavoriteEntry>,
        follows: List<dev.yingzhou.app.follow.FollowItem>, exportedAt: Long): String =
        export(history, favorites, follows, exportedAt, emptyList(), null)

    fun export(history: List<LibraryStore.HistoryEntry>,
        favorites: List<LibraryStore.FavoriteEntry>,
        follows: List<dev.yingzhou.app.follow.FollowItem>, exportedAt: Long,
        interfaces: List<InterfaceRef>, settings: SettingsSnapshot?): String {
        val root = JSONObject()
        root.put("app", "yingzhou")
        root.put("backupVersion", VERSION)
        root.put("exportedAt", exportedAt)
        root.put("history", JSONArray().apply {
            history.forEach { e -> put(JSONObject().apply {
                put("sourceId", e.sourceId); put("vodId", e.vodId); put("vodName", e.vodName)
                put("vodPic", e.vodPic); put("vodRemarks", e.vodRemarks); put("typeName", e.typeName)
                put("groupIndex", e.groupIndex); put("episodeIndex", e.episodeIndex)
                put("episodeName", e.episodeName); put("episodeUrl", e.episodeUrl)
                put("positionMs", e.positionMs); put("durationMs", e.durationMs)
                put("updatedAt", e.updatedAt); put("vodTag", e.vodTag); put("entityId", e.entityId)
            }) }
        })
        root.put("favorites", JSONArray().apply {
            favorites.forEach { e -> put(JSONObject().apply {
                put("sourceId", e.sourceId); put("vodId", e.vodId); put("vodName", e.vodName)
                put("vodPic", e.vodPic); put("vodRemarks", e.vodRemarks); put("typeName", e.typeName)
                put("createdAt", e.createdAt); put("vodTag", e.vodTag); put("entityId", e.entityId)
            }) }
        })
        root.put("follows", JSONArray().apply {
            follows.forEach { e -> put(JSONObject().apply {
                put("key", e.key); put("title", e.title); put("cover", e.cover)
                put("sourceName", e.sourceName); put("latest", e.latestEpisode)
                put("watched", e.watchedEpisode); put("finished", e.finished)
                put("weekday", e.updateWeekday); put("checkedAt", e.lastCheckedAt)
                put("notified", e.lastNotifiedEpisode); put("addedAt", e.addedAt)
            }) }
        })
        // 接口只导名称+http(s) 链接（去重封顶）；配置原文/ext 永不导出。
        val cleanInterfaces = interfaces
            .map { InterfaceRef(it.label.trim().take(80), it.url.trim()) }
            .filter { UrlCodec.isHttpUrl(it.url) && it.url.length <= 2048 }
            .distinctBy { it.url }.take(MAX_INTERFACES)
        if (cleanInterfaces.isNotEmpty()) root.put("interfaces", JSONArray().apply {
            cleanInterfaces.forEach { e -> put(JSONObject().apply {
                put("label", e.label); put("url", e.url)
            }) }
        })
        settings?.normalized()?.let { s ->
            root.put("settings", JSONObject().apply {
                put("themeMode", s.themeMode); put("palette", s.palette)
                put("fontScale", s.fontScale.toDouble())
                put("bottomBarStyle", s.bottomBarStyle); put("accent", s.accent)
                put("glassEnabled", s.glassEnabled)
                put("blindRatingEnabled", s.blindRatingEnabled)
                put("hiddenNav", JSONArray(s.hiddenNav)); put("navOrder", JSONArray(s.navOrder))
                put("autoSwitchSource", s.autoSwitchSource)
                put("adFilter", s.adFilter); put("backgroundPlay", s.backgroundPlay)
                put("subtitleSizeSp", s.subtitleSizeSp.toDouble())
                put("searchHistory", JSONArray(s.searchHistory))
                s.bottomBarLabelMode?.let { put("bottomBarLabelMode", it) }
                s.bottomBarIconSize?.let { put("bottomBarIconSize", it) }
                s.bottomBarSelectedTile?.let { put("bottomBarSelectedTile", it) }
                s.customLight?.let { put("customLight", it) }
                s.customDark?.let { put("customDark", it) }
                s.homeBackgroundMode?.let { put("homeBackgroundMode", it) }
                s.wallpaperOpacity?.let { put("wallpaperOpacity", it.toDouble()) }
                s.wallpaperBlur?.let { put("wallpaperBlur", it.toDouble()) }
                s.wallpaperScrim?.let { put("wallpaperScrim", it.toDouble()) }
                s.blockOpacity?.let { put("blockOpacity", it.toDouble()) }
                s.readingWallpaper?.let { put("readingWallpaper", it) }
            })
        }
        return root.toString(2)
    }

    /**
     * 解析备份；格式不对返回 null。条目缺关键字段的跳过。
     * 经 gapfix.BackupGuard 守卫：查版本、限大小/条数、钳负数与未来时间，
     * 防超大/篡改备份撑爆存储或用未来时间戳压过本地记录。
     */
    fun parse(text: String): Bundle? {
        val guard = dev.yingzhou.app.gapfix.BackupGuard
        if (text.length > dev.yingzhou.app.gapfix.BackupGuard.MAX_TEXT_CHARS) return null
        val root = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return null
        if (root.optString("app") != "yingzhou") return null
        val version = root.optInt("backupVersion", 0)
        if (guard.checkText(text.length, version, VERSION)
                is dev.yingzhou.app.gapfix.BackupGuard.Verdict.Reject) return null
        // 已存在但类型错误的分区 = 损坏，禁止当空列表进入恢复（会误报恢复成功）。
        for (key in listOf("history", "favorites", "follows", "interfaces")) {
            if (root.has(key) && !root.isNull(key) && root.optJSONArray(key) == null) return null
        }
        if (root.has("settings") && !root.isNull("settings") &&
            root.optJSONObject("settings") == null) return null
        if (root.optJSONArray("history") == null && root.optJSONArray("favorites") == null &&
            root.optJSONArray("follows") == null && root.optJSONArray("interfaces") == null &&
            root.optJSONObject("settings") == null) return null
        val now = System.currentTimeMillis()
        val history = mutableListOf<LibraryStore.HistoryEntry>()
        root.optJSONArray("history")?.let { array ->
            // 先遍历全部（文本上限已守卫）、去重排序后再钳条数，上限后的有效记录不漏导。
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                if (o.optString("vodId").isBlank()) continue
                val duration = guard.duration(o.optLong("durationMs"))
                history += LibraryStore.HistoryEntry(
                    sourceId = guard.field(o.optString("sourceId")),
                    vodId = guard.field(o.optString("vodId")),
                    vodName = guard.field(o.optString("vodName")),
                    vodPic = guard.field(o.optString("vodPic"), url = true),
                    vodRemarks = guard.field(o.optString("vodRemarks")),
                    typeName = guard.field(o.optString("typeName")),
                    groupIndex = guard.index(o.optInt("groupIndex")),
                    episodeIndex = guard.index(o.optInt("episodeIndex")),
                    episodeName = guard.field(o.optString("episodeName")),
                    episodeUrl = guard.field(o.optString("episodeUrl"), url = true),
                    positionMs = guard.position(o.optLong("positionMs"), duration),
                    durationMs = duration,
                    updatedAt = guard.timestamp(o.optLong("updatedAt"), now),
                    vodTag = guard.field(o.optString("vodTag")),
                    entityId = guard.field(o.optString("entityId")))
            }
        }
        val favorites = mutableListOf<LibraryStore.FavoriteEntry>()
        root.optJSONArray("favorites")?.let { array ->
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                if (o.optString("vodId").isBlank()) continue
                favorites += LibraryStore.FavoriteEntry(
                    sourceId = guard.field(o.optString("sourceId")),
                    vodId = guard.field(o.optString("vodId")),
                    vodName = guard.field(o.optString("vodName")),
                    vodPic = guard.field(o.optString("vodPic"), url = true),
                    vodRemarks = guard.field(o.optString("vodRemarks")),
                    typeName = guard.field(o.optString("typeName")),
                    createdAt = guard.timestamp(o.optLong("createdAt"), now),
                    vodTag = guard.field(o.optString("vodTag")),
                    entityId = guard.field(o.optString("entityId")))
            }
        }
        val followsByKey = LinkedHashMap<String, dev.yingzhou.app.follow.FollowItem>()
        root.optJSONArray("follows")?.let { array ->
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val key = guard.field(o.optString("key"))
                val title = guard.field(o.optString("title"))
                if (key.isBlank() || title.isBlank()) continue
                val item = dev.yingzhou.app.follow.FollowItem(
                    key = key, title = title,
                    cover = guard.field(o.optString("cover"), url = true),
                    sourceName = guard.field(o.optString("sourceName")),
                    latestEpisode = guard.index(o.optInt("latest")),
                    watchedEpisode = guard.index(o.optInt("watched")),
                    finished = o.optBoolean("finished"),
                    updateWeekday = o.optInt("weekday").coerceIn(0, 7),
                    lastCheckedAt = guard.timestamp(o.optLong("checkedAt"), now),
                    lastNotifiedEpisode = guard.index(o.optInt("notified")),
                    addedAt = guard.timestamp(o.optLong("addedAt"), now))
                val old = followsByKey[key]
                followsByKey[key] = if (old == null) item else item.copy(
                    latestEpisode = maxOf(old.latestEpisode, item.latestEpisode),
                    watchedEpisode = maxOf(old.watchedEpisode, item.watchedEpisode),
                    addedAt = listOf(old.addedAt, item.addedAt).filter { it > 0 }.minOrNull() ?: 0)
            }
        }
        // 接口分区：坏链接跳过并计数明示，超上限截断明示，不静默少导。
        val warnings = mutableListOf<String>()
        val interfaces = mutableListOf<InterfaceRef>()
        root.optJSONArray("interfaces")?.let { array ->
            var skipped = 0
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i)
                val url = o?.optString("url")?.trim().orEmpty()
                if (o == null || !UrlCodec.isHttpUrl(url) || url.length > 2048) { skipped++; continue }
                interfaces += InterfaceRef(guard.field(o.optString("label")), url)
            }
            if (skipped > 0) warnings += "接口有 $skipped 条链接不合法，已跳过"
            val deduped = interfaces.distinctBy { it.url }
            if (deduped.size > MAX_INTERFACES)
                warnings += "接口超过 $MAX_INTERFACES 个，只恢复前 $MAX_INTERFACES 个"
            interfaces.clear(); interfaces += deduped.take(MAX_INTERFACES)
        }
        // 设置分区：只认白名单字段，值越界归一化并明示修正过。
        val settings = root.optJSONObject("settings")?.let { o ->
            fun strings(key: String): List<String> {
                val array = o.optJSONArray(key) ?: return emptyList()
                return (0 until array.length()).map { array.optString(it) }
            }
            val raw = SettingsSnapshot(
                themeMode = o.optString("themeMode", "system"),
                palette = o.optString("palette", "ocean"),
                fontScale = o.optDouble("fontScale", .95).toFloat(),
                bottomBarStyle = o.optString("bottomBarStyle", "liquid"),
                accent = o.optString("accent"),
                glassEnabled = o.optBoolean("glassEnabled", true),
                blindRatingEnabled = o.optBoolean("blindRatingEnabled", false),
                hiddenNav = strings("hiddenNav"), navOrder = strings("navOrder"),
                autoSwitchSource = o.optBoolean("autoSwitchSource", true),
                adFilter = o.optBoolean("adFilter", true),
                backgroundPlay = o.optBoolean("backgroundPlay", false),
                subtitleSizeSp = o.optDouble("subtitleSizeSp", 18.0).toFloat(),
                searchHistory = strings("searchHistory"),
                bottomBarLabelMode = o.optString("bottomBarLabelMode")
                    .takeIf { o.has("bottomBarLabelMode") },
                bottomBarIconSize = o.optString("bottomBarIconSize")
                    .takeIf { o.has("bottomBarIconSize") },
                bottomBarSelectedTile = if (o.has("bottomBarSelectedTile"))
                    o.optBoolean("bottomBarSelectedTile", true) else null,
                customLight = o.optString("customLight")
                    .takeIf { o.has("customLight") },
                customDark = o.optString("customDark")
                    .takeIf { o.has("customDark") },
                homeBackgroundMode = o.optString("homeBackgroundMode")
                    .takeIf { o.has("homeBackgroundMode") },
                wallpaperOpacity = if (o.has("wallpaperOpacity"))
                    o.optDouble("wallpaperOpacity").toFloat() else null,
                wallpaperBlur = if (o.has("wallpaperBlur"))
                    o.optDouble("wallpaperBlur").toFloat() else null,
                wallpaperScrim = if (o.has("wallpaperScrim"))
                    o.optDouble("wallpaperScrim").toFloat() else null,
                blockOpacity = if (o.has("blockOpacity"))
                    o.optDouble("blockOpacity").toFloat() else null,
                readingWallpaper = if (o.has("readingWallpaper"))
                    o.optBoolean("readingWallpaper", true) else null,
            )
            raw.normalized().also {
                if (it != raw) warnings += "设置里有超出范围的值，已按安全范围修正"
            }
        }
        // 备份内重复 (sourceId,vodId) 去重，规则与合并导入一致。
        val merge = dev.yingzhou.app.gapfix.LibraryMerge
        return Bundle(merge.mergeHistory(emptyList(), history),
            merge.mergeFavorites(emptyList(), favorites),
            followsByKey.values.sortedByDescending { it.addedAt }.take(500),
            exportedAt = guard.timestamp(root.optLong("exportedAt"), now),
            interfaces = interfaces, settings = settings, warnings = warnings)
    }
}
