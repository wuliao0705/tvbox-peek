package dev.yingzhou.app.data

import android.content.Context
import dev.yingzhou.app.AppGraph

/**
 * 备份恢复执行（优化27-C）：设置页预览确认与快捷导入共用同一条链，
 * 不再两处各写一份（旧快捷导入只恢复历史收藏、还逐条 upsert）。
 *
 * 顺序与回滚口径：
 * 1. 历史/收藏合并落盘失败即停，不继续、不谎报；
 * 2. 追剧/设置/接口各自独立，失败逐项明示、已成功的不回滚
 *    （合并恢复本身幂等，可整份重跑补齐）；
 * 3. 设置应用前留旧快照，应用抛错恢复旧外观/播放开关；
 * 4. 接口逐个走 SubscriptionRepository.importUrl——导入预检、
 *    失败不覆盖、历史快照回滚全复用 0.16.36 既有机制；
 *    已有同链接跳过不重复导入。
 */
object BackupRestore {

    /** 当前白名单设置快照（导出用）：只读明确字段，不碰凭据存储。 */
    fun captureSettings(context: Context): DataBackup.SettingsSnapshot {
        val appearance = dev.yingzhou.app.ui.appearance.AppearanceStore.get(context).state.value
        val playback = dev.yingzhou.app.player.advanced
            .PlaybackAdvancedPreferences(context).read()
        val search = runCatching {
            dev.yingzhou.app.ui.home.SearchHistoryStore().entries.value
        }.getOrDefault(emptyList())
        return DataBackup.SettingsSnapshot(
            themeMode = appearance.themeMode, palette = appearance.palette,
            fontScale = appearance.fontScale, bottomBarStyle = appearance.bottomBarStyle,
            accent = appearance.accent, glassEnabled = appearance.glassEnabled,
            blindRatingEnabled = appearance.blindRatingEnabled,
            hiddenNav = appearance.hiddenNav.toList(), navOrder = appearance.navOrder,
            autoSwitchSource = playback.autoSwitchSource, adFilter = playback.adFilter,
            backgroundPlay = playback.backgroundPlay,
            subtitleSizeSp = playback.subtitleSizeSp, searchHistory = search,
            bottomBarLabelMode = appearance.bottomBarLabelMode,
            bottomBarIconSize = appearance.bottomBarIconSize,
            bottomBarSelectedTile = appearance.bottomBarSelectedTile,
            customLight = appearance.customLight,
            customDark = appearance.customDark,
            homeBackgroundMode = appearance.homeBackgroundMode,
            wallpaperOpacity = appearance.wallpaperOpacity,
            wallpaperBlur = appearance.wallpaperBlur,
            wallpaperScrim = appearance.wallpaperScrim,
            blockOpacity = appearance.blockOpacity,
            readingWallpaper = dev.yingzhou.app.reader
                .ReaderUiPreferences(context).useAppWallpaper,
        ).normalized()
    }

    /** 当前网络接口引用（导出用）：本地文件接口不导出。 */
    fun captureInterfaces(): List<DataBackup.InterfaceRef> =
        AppGraph.content.subscriptions.all()
            .filter { !it.importedFromFile }
            .map { DataBackup.InterfaceRef(it.label, it.url) }

    data class Summary(val message: String, val librarySaved: Boolean)

    suspend fun apply(context: Context, bundle: DataBackup.Bundle): Summary {
        val libraryOk = runCatching {
            AppGraph.library.mergeImport(bundle.history, bundle.favorites)
        }.getOrDefault(false)
        if (!libraryOk) return Summary(
            "恢复未完成：历史与收藏未能保存，未继续恢复其余内容，请重试", false)

        val parts = mutableListOf(
            "历史 ${bundle.history.size} 条 · 收藏 ${bundle.favorites.size} 条")
        if (bundle.follows.isNotEmpty()) {
            val follows = runCatching {
                dev.yingzhou.app.follow.FollowStore(context).importAll(bundle.follows)
            }.getOrDefault(-1)
            parts += if (follows >= 0) "追剧 $follows 条"
            else "追剧未能导入（可整份备份重新恢复一次）"
        }
        bundle.settings?.let { settings ->
            parts += if (applySettings(context, settings)) "设置已恢复"
            else "设置恢复失败，已保留恢复前的设置"
        }
        if (bundle.interfaces.isNotEmpty()) {
            parts += importInterfaces(bundle.interfaces)
        }
        if (bundle.warnings.isNotEmpty()) parts += bundle.warnings.joinToString("；")
        return Summary("已恢复：" + parts.joinToString(" · ") + "（与现有合并）", true)
    }

    private fun applySettings(context: Context, s: DataBackup.SettingsSnapshot): Boolean {
        val store = dev.yingzhou.app.ui.appearance.AppearanceStore.get(context)
        val beforeAppearance = store.state.value
        val playbackPrefs = dev.yingzhou.app.player.advanced
            .PlaybackAdvancedPreferences(context)
        val beforePlayback = playbackPrefs.read()
        val beforeReadingWallpaper = dev.yingzhou.app.reader
            .ReaderUiPreferences(context).useAppWallpaper
        return runCatching {
            val appearanceOk = store.update {
                it.copy(themeMode = s.themeMode, palette = s.palette,
                    fontScale = s.fontScale, bottomBarStyle = s.bottomBarStyle,
                    accent = s.accent, glassEnabled = s.glassEnabled,
                    blindRatingEnabled = s.blindRatingEnabled,
                    hiddenNav = s.hiddenNav.toSet(),
                    navOrder = if (s.navOrder.isEmpty()) it.navOrder else s.navOrder,
                    // 可空字段旧备份无值时保留当前，不回默认覆盖。
                    bottomBarLabelMode = s.bottomBarLabelMode ?: it.bottomBarLabelMode,
                    bottomBarIconSize = s.bottomBarIconSize ?: it.bottomBarIconSize,
                    bottomBarSelectedTile = s.bottomBarSelectedTile
                        ?: it.bottomBarSelectedTile,
                    customLight = s.customLight ?: it.customLight,
                    customDark = s.customDark ?: it.customDark,
                    homeBackgroundMode = s.homeBackgroundMode
                        ?: it.homeBackgroundMode,
                    wallpaperOpacity = s.wallpaperOpacity ?: it.wallpaperOpacity,
                    wallpaperBlur = s.wallpaperBlur ?: it.wallpaperBlur,
                    wallpaperScrim = s.wallpaperScrim ?: it.wallpaperScrim,
                    blockOpacity = s.blockOpacity ?: it.blockOpacity)
            }
            check(appearanceOk) { "外观设置落盘失败" }
            s.readingWallpaper?.let {
                dev.yingzhou.app.reader.ReaderUiPreferences(context)
                    .useAppWallpaper = it
            }
            playbackPrefs.write(beforePlayback.copy(
                autoSwitchSource = s.autoSwitchSource, adFilter = s.adFilter,
                backgroundPlay = s.backgroundPlay, subtitleSizeSp = s.subtitleSizeSp))
            if (s.searchHistory.isNotEmpty()) runCatching {
                val historyStore = dev.yingzhou.app.ui.home.SearchHistoryStore()
                val merged = (s.searchHistory + historyStore.entries.value)
                    .distinctBy { it.lowercase() }.take(30)
                historyStore.restore(merged)
            }
            true
        }.getOrElse {
            // 回滚：外观与播放开关恢复到应用前，搜索词合并无害不回滚。
            runCatching { store.update { beforeAppearance } }
            runCatching { playbackPrefs.write(beforePlayback) }
            runCatching {
                dev.yingzhou.app.reader.ReaderUiPreferences(context)
                    .useAppWallpaper = beforeReadingWallpaper
            }
            false
        }
    }

    private suspend fun importInterfaces(
        interfaces: List<DataBackup.InterfaceRef>,
    ): String {
        val repo = AppGraph.content.subscriptions
        repo.awaitLoaded()
        val existing = repo.all().map { it.url.trim() }.toMutableSet()
        var added = 0; var skipped = 0; val failed = mutableListOf<String>()
        for (ref in interfaces) {
            if (ref.url.trim() in existing) { skipped++; continue }
            runCatching { repo.importUrl(ref.url, ref.label) }
                .onSuccess { added++; existing += ref.url.trim() }
                .onFailure {
                    failed += (ref.label.ifBlank { "未命名接口" } + "：" +
                        dev.yingzhou.app.diagnostics.HumanError
                            .sanitize(it.message, "导入失败"))
                }
        }
        return buildString {
            append("接口新增 $added 个")
            if (skipped > 0) append(" · 已有跳过 $skipped 个")
            if (failed.isNotEmpty()) append(" · 失败 ${failed.size} 个（" +
                failed.take(3).joinToString("；") +
                (if (failed.size > 3) "等" else "") + "，原有接口未受影响）")
        }
    }
}
