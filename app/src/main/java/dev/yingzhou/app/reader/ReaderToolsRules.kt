package dev.yingzhou.app.reader

import java.util.Base64

/**
 * 阅读工具纯规则（包C）：书签 / 替换净化 / 正文搜索 / 亮度·自动翻页·点击区 / 缓存管理。
 * 全部为无 Android 依赖的纯函数与模型，可单测；存储与 UI 分别在
 * [ReaderToolsStore] 与 ui/reader/ReaderToolsPanels.kt。
 * 设计只借鉴通用阅读器功能思路，独立实现，不含第三方代码。
 */

// ---------------------------------------------------------------- 书签

/** 一条书签。只存定位信息（组/章/偏移/比例）与摘录，不存章节 token/URL。 */
data class ReaderBookmark(
    val id: String,
    val groupIndex: Int,
    val episodeIndex: Int,
    val chapterTitle: String,
    val offset: Int,
    /** 章内比例 0..1，跨章跳转时正文长度未知，靠它落点。 */
    val fraction: Float,
    val excerpt: String,
    val note: String = "",
    val createdAt: Long = 0L,
)

object BookmarkRules {
    const val MAX_PER_BOOK = 200
    const val EXCERPT_CHARS = 60

    /** 在当前阅读位置生成书签；摘录取偏移附近正文并压平空白。 */
    fun create(
        id: String, groupIndex: Int, episodeIndex: Int, chapterTitle: String,
        text: String, offset: Int, note: String = "", createdAt: Long = 0L,
    ): ReaderBookmark {
        val safeOffset = offset.coerceIn(0, text.length)
        val from = (safeOffset - 12).coerceAtLeast(0)
        val excerpt = text.substring(from, (from + EXCERPT_CHARS).coerceAtMost(text.length))
            .replace(Regex("\\s+"), " ").trim()
        return ReaderBookmark(
            id = id.ifBlank { "bm-$createdAt-${groupIndex.coerceAtLeast(0)}-$episodeIndex-$safeOffset" },
            groupIndex = groupIndex.coerceAtLeast(0),
            episodeIndex = episodeIndex.coerceAtLeast(0),
            chapterTitle = chapterTitle.trim().take(120),
            offset = safeOffset,
            fraction = if (text.isEmpty()) 0f else (safeOffset.toFloat() / text.length).coerceIn(0f, 1f),
            excerpt = excerpt,
            note = note.trim().take(200),
            createdAt = createdAt,
        )
    }

    /** 同章同偏移视为重复，添加时替换旧条（更新备注/摘录）而非堆叠。 */
    fun add(list: List<ReaderBookmark>, bookmark: ReaderBookmark): List<ReaderBookmark> {
        // 满额淘汰最旧的（createdAt 最小），不按阅读位置裁——否则回第一章新增会被立刻裁掉。
        var kept = list.filterNot { it.sameSpot(bookmark) || it.id == bookmark.id }
        while (kept.size >= MAX_PER_BOOK) {
            val oldest = kept.minWithOrNull(compareBy({ it.createdAt }, { kept.indexOf(it) })) ?: break
            kept = kept - oldest
        }
        return sorted(kept + bookmark)
    }

    fun remove(list: List<ReaderBookmark>, id: String): List<ReaderBookmark> =
        list.filterNot { it.id == id }

    fun sorted(list: List<ReaderBookmark>): List<ReaderBookmark> =
        list.sortedWith(compareBy({ it.groupIndex }, { it.episodeIndex }, { it.offset }))

    private fun ReaderBookmark.sameSpot(other: ReaderBookmark): Boolean =
        groupIndex == other.groupIndex && episodeIndex == other.episodeIndex && offset == other.offset

    // 编解码：每行一条，字段 Base64，避免摘录/备注中的分隔符与换行污染存储。
    fun encode(list: List<ReaderBookmark>): String = list.joinToString("\n") { b ->
        listOf(
            b.id, b.groupIndex.toString(), b.episodeIndex.toString(), b.chapterTitle,
            b.offset.toString(), b.fraction.toString(), b.excerpt, b.note, b.createdAt.toString(),
        ).joinToString("\t") { field -> Base64.getEncoder().encodeToString(field.toByteArray(Charsets.UTF_8)) }
    }

    fun decode(raw: String?): List<ReaderBookmark> = raw.orEmpty().lines().mapNotNull { line ->
        if (line.isBlank()) return@mapNotNull null
        runCatching {
            val f = line.split('\t').map { String(Base64.getDecoder().decode(it), Charsets.UTF_8) }
            if (f.size != 9) return@mapNotNull null
            ReaderBookmark(
                id = f[0], groupIndex = f[1].toInt().coerceAtLeast(0),
                episodeIndex = f[2].toInt().coerceAtLeast(0), chapterTitle = f[3],
                offset = f[4].toInt().coerceAtLeast(0),
                fraction = f[5].toFloat().let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f },
                excerpt = f[6], note = f[7], createdAt = f[8].toLong(),
            )
        }.getOrNull()
    }.let { decoded ->
        // 旧档可能有空/重复 ID（remove 按 ID 删、列表 key 用 ID）：确定性修复，首条保留。
        val seen = HashSet<String>()
        sorted(decoded.map { b ->
            val base = b.id.ifBlank { "bm-${b.createdAt}-${b.groupIndex}-${b.episodeIndex}-${b.offset}" }
            var id = base; var n = 2
            while (!seen.add(id)) id = "$base-${n++}"
            if (id == b.id) b else b.copy(id = id)
        })
    }
}

// ---------------------------------------------------------------- 替换净化

/** 用户自定义替换对。isRegex=true 时 find 按正则、replacement 按字面量替换。 */
data class ReplaceRule(
    val id: String,
    val find: String,
    val replacement: String = "",
    val enabled: Boolean = true,
    val isRegex: Boolean = false,
)

object ReplaceRules {
    const val MAX_RULES = 100
    const val MAX_FIND_CHARS = 200
    const val MAX_REPLACEMENT_CHARS = 500
    const val MAX_GROWTH_CHARS = 262_144

    /** 规范化一条规则；find 为空返回 null（不入库）。 */
    fun normalize(rule: ReplaceRule): ReplaceRule? {
        // 正则超长直接拒绝，不截断——截断会把完整表达式变成以左括号结尾的坏正则。
        if (rule.isRegex && rule.find.length > MAX_FIND_CHARS) return null
        val find = rule.find.take(MAX_FIND_CHARS)
        if (find.isEmpty()) return null
        return rule.copy(find = find, replacement = rule.replacement.take(MAX_REPLACEMENT_CHARS))
    }

    fun upsert(list: List<ReplaceRule>, rule: ReplaceRule): List<ReplaceRule> {
        val clean = normalize(rule) ?: return list
        val at = list.indexOfFirst { it.id == clean.id }
        // 已有规则原位置更新：替换按顺序串行执行，挪到末尾会改变替换链语义。
        val merged = if (at < 0) list + clean
            else list.mapIndexedNotNull { i, r -> when { i == at -> clean; r.id == clean.id -> null; else -> r } }
        return merged.takeLast(MAX_RULES)
    }

    /** 正则是否可编译；字面量规则恒为 true。 */
    fun isValid(rule: ReplaceRule): Boolean =
        !rule.isRegex || runCatching { Regex(rule.find) }.isSuccess

    /**
     * 按顺序把启用的规则应用到正文。无效正则跳过，单条规则异常不影响其余规则，
     * 也不让正文变空屏：结果为空而原文非空时回退原文。
     */
    fun apply(text: String, rules: List<ReplaceRule>): String {
        if (text.isEmpty() || rules.none { it.enabled }) return text
        var result = text
        // 增长预算：多条 a→aa 类规则串行倍增可撑爆内存，超额跳过该条、其余继续。
        val budget = text.length + MAX_GROWTH_CHARS
        for (rule in rules) {
            if (!rule.enabled || rule.find.isEmpty()) continue
            val next = runCatching {
                if (rule.isRegex) result.replace(Regex(rule.find), Regex.escapeReplacement(rule.replacement))
                else result.replace(rule.find, rule.replacement)
            }.getOrDefault(result)
            if (next.length > budget) continue
            result = next
            if (result.isBlank() && text.isNotBlank()) return text
        }
        return result
    }

    /** 本章命中次数（供 UI 预览），无效正则计 0。 */
    fun countHits(text: String, rule: ReplaceRule): Int {
        if (text.isEmpty() || rule.find.isEmpty()) return 0
        return runCatching {
            if (rule.isRegex) Regex(rule.find).findAll(text).count()
            else {
                var count = 0; var from = 0
                while (true) {
                    val at = text.indexOf(rule.find, from); if (at < 0) break
                    count++; from = at + rule.find.length.coerceAtLeast(1)
                }
                count
            }
        }.getOrDefault(0)
    }

    fun encode(list: List<ReplaceRule>): String = list.joinToString("\n") { r ->
        listOf(r.id, r.find, r.replacement, r.enabled.toString(), r.isRegex.toString())
            .joinToString("\t") { field -> Base64.getEncoder().encodeToString(field.toByteArray(Charsets.UTF_8)) }
    }

    fun decode(raw: String?): List<ReplaceRule> = raw.orEmpty().lines().mapNotNull { line ->
        if (line.isBlank()) return@mapNotNull null
        runCatching {
            val f = line.split('\t').map { String(Base64.getDecoder().decode(it), Charsets.UTF_8) }
            if (f.size != 5) return@mapNotNull null
            normalize(ReplaceRule(f[0], f[1], f[2], f[3].toBoolean(), f[4].toBoolean()))
        }.getOrNull()
    }.take(MAX_RULES)
}

// ---------------------------------------------------------------- 正文搜索

data class ReaderTextHit(val offset: Int, val snippet: String)
data class ReaderTitleHit(val groupIndex: Int, val episodeIndex: Int, val title: String)

object ReaderSearchRules {
    const val MAX_HITS = 200
    const val SNIPPET_CHARS = 48

    /** 本章搜索：大小写不敏感、非重叠命中，带上下文片段。空关键词返回空。 */
    fun inChapter(text: String, keyword: String, maxHits: Int = MAX_HITS): List<ReaderTextHit> {
        val key = keyword.trim()
        if (key.isEmpty() || text.isEmpty() || maxHits <= 0) return emptyList()
        val hits = ArrayList<ReaderTextHit>()
        var from = 0
        while (hits.size < maxHits) {
            val at = text.indexOf(key, from, ignoreCase = true)
            if (at < 0) break
            val start = (at - 14).coerceAtLeast(0)
            val end = (at + key.length + SNIPPET_CHARS).coerceAtMost(text.length)
            hits += ReaderTextHit(at, text.substring(start, end).replace(Regex("\\s+"), " ").trim())
            from = at + key.length.coerceAtLeast(1)
        }
        return hits
    }

    /** 全书目录标题搜索：跨分组匹配章节名（未加载正文不搜，避免假装全书正文搜索）。 */
    fun inTitles(groups: List<List<String>>, keyword: String, maxHits: Int = MAX_HITS): List<ReaderTitleHit> {
        val key = keyword.trim()
        if (key.isEmpty() || maxHits <= 0) return emptyList()
        val hits = ArrayList<ReaderTitleHit>()
        groups.forEachIndexed { group, titles ->
            titles.forEachIndexed { index, title ->
                if (hits.size < maxHits && title.contains(key, ignoreCase = true)) {
                    hits += ReaderTitleHit(group, index, title)
                }
            }
        }
        return hits
    }

    /** 命中偏移转 seek 比例。 */
    fun fraction(offset: Int, textLength: Int): Float =
        if (textLength <= 0) 0f else (offset.toFloat() / textLength).coerceIn(0f, 1f)
}

// ---------------------------------------------------------------- 亮度 / 自动翻页 / 点击区

/** 阅读舒适设置：亮度（跟随系统或手动）、自动翻页间隔、专注标尺。点击区沿用 InkAction 9 宫格。 */
data class ReaderComfortSettings(
    val followSystemBrightness: Boolean = true,
    /** 手动亮度 0.05..1.0，仅 followSystemBrightness=false 时生效。 */
    val brightness: Float = 0.7f,
    val autoFlipEnabled: Boolean = false,
    /** 音量键翻页（py 小说/漫画）：音量-下一页、音量+上一页，默认开（同阅读专区）。 */
    val volumeKeyPage: Boolean = true,
    /** 自动翻页间隔秒，5..120。仅左右翻页模式生效；上下滚动用自动滚屏。 */
    val autoFlipSeconds: Int = 20,
    /** 专注标尺（Moon+ 式高亮带），默认关不扰人。 */
    val rulerEnabled: Boolean = false,
    /** 标尺带中心位置（视口高度比例），拖动定位后持久化。 */
    val rulerPosition: Float = ReadingRulerRules.DEFAULT_POSITION,
    /** 标尺带高（dp）。 */
    val rulerHeightDp: Int = ReadingRulerRules.DEFAULT_HEIGHT_DP,
) {
    fun normalized(): ReaderComfortSettings = copy(
        brightness = if (brightness.isFinite()) brightness.coerceIn(MIN_BRIGHTNESS, 1f) else 0.7f,
        autoFlipSeconds = autoFlipSeconds.coerceIn(5, 120),
        rulerPosition = ReadingRulerRules.clampPosition(rulerPosition),
        rulerHeightDp = ReadingRulerRules.clampHeightDp(rulerHeightDp),
    )

    companion object { const val MIN_BRIGHTNESS = 0.05f }
}

object ReaderComfortRules {
    /** 窗口亮度值：跟随系统返回 -1（WindowManager 默认），否则钳制后的手动值。 */
    fun windowBrightness(settings: ReaderComfortSettings): Float =
        if (settings.followSystemBrightness) -1f
        else settings.normalized().brightness

    sealed interface AutoFlipStep {
        /** seek 到该比例（下一页页首近似位置）。 */
        data class Seek(val fraction: Float) : AutoFlipStep
        /** 已在末页，翻到下一章。 */
        data object NextChapter : AutoFlipStep
        data object None : AutoFlipStep
    }

    /**
     * 自动翻页一步：[page] 为 1 起当前页，[pages] 总页数。
     * 未开启/非翻页模式/页数未知时不动作，避免与自动滚屏打架。
     */
    fun autoFlipStep(settings: ReaderComfortSettings, paged: Boolean, page: Int, pages: Int): AutoFlipStep {
        if (!settings.autoFlipEnabled || !paged || pages < 1) return AutoFlipStep.None
        val current = page.coerceIn(1, pages)
        return if (current >= pages) AutoFlipStep.NextChapter
        else AutoFlipStep.Seek((current.toFloat() / pages).coerceIn(0f, 1f))
    }

    /** 点击区预设（行优先 3x3）。每套都保留至少一处菜单。 */
    enum class ZonePreset(val label: String, val zones: List<InkAction>) {
        CLASSIC("经典三列", List(9) { listOf(InkAction.PREV, InkAction.MENU, InkAction.NEXT)[it % 3] }),
        RIGHT_HAND("右手翻页", listOf(
            InkAction.PREV, InkAction.PREV, InkAction.NEXT,
            InkAction.MENU, InkAction.MENU, InkAction.NEXT,
            InkAction.PREV, InkAction.MENU, InkAction.NEXT)),
        LEFT_HAND("左手翻页", listOf(
            InkAction.PREV, InkAction.NEXT, InkAction.NEXT,
            InkAction.PREV, InkAction.MENU, InkAction.MENU,
            InkAction.PREV, InkAction.MENU, InkAction.NEXT)),
        MENU_CENTER("中央菜单", listOf(
            InkAction.PREV, InkAction.PREV, InkAction.NEXT,
            InkAction.PREV, InkAction.MENU, InkAction.NEXT,
            InkAction.PREV, InkAction.NEXT, InkAction.NEXT)),
    }

    /** 校验点击区：9 格且含菜单才可用，否则回退经典三列。 */
    fun validZones(zones: List<InkAction>): List<InkAction> =
        if (zones.size == 9 && InkAction.MENU in zones) zones else ZonePreset.CLASSIC.zones

    fun presetOf(zones: List<InkAction>): ZonePreset? =
        ZonePreset.entries.firstOrNull { it.zones == zones }
}

// ---------------------------------------------------------------- 缓存管理

/** 一个已缓存章节文件的统计项（文件名是哈希，不含书名/token）。 */
data class CacheEntry(val name: String, val bytes: Long, val lastModified: Long)

data class CacheStats(
    val chapters: Int,
    val totalBytes: Long,
    val oldestAt: Long?,
    val newestAt: Long?,
    val largestBytes: Long,
) {
    /** 人读大小，如 12.3 MB。 */
    val humanSize: String get() = ReaderCacheRules.humanBytes(totalBytes)
}

object ReaderCacheRules {
    fun stats(entries: List<CacheEntry>): CacheStats {
        val valid = entries.filter { it.bytes >= 0 }
        return CacheStats(
            chapters = valid.size,
            totalBytes = valid.sumOf { it.bytes },
            oldestAt = valid.minOfOrNull { it.lastModified },
            newestAt = valid.maxOfOrNull { it.lastModified },
            largestBytes = valid.maxOfOrNull { it.bytes } ?: 0L,
        )
    }

    /**
     * 清理计划：保留最近 [keepNewest] 章且总量不超过 [maxBytes]（<=0 表示不限），
     * 返回应删除的条目（最旧优先）。不删最新一章，避免刚读的章被清掉。
     */
    fun cleanupPlan(entries: List<CacheEntry>, keepNewest: Int, maxBytes: Long = 0L): List<CacheEntry> {
        if (entries.size <= 1) return emptyList()
        val newestFirst = entries.sortedByDescending { it.lastModified }
        val keep = HashSet<String>()
        var keptBytes = 0L
        newestFirst.forEachIndexed { index, entry ->
            val withinCount = index < keepNewest.coerceAtLeast(1)
            val withinBytes = maxBytes <= 0 || keptBytes + entry.bytes <= maxBytes || keep.isEmpty()
            if (withinCount && withinBytes) { keep += entry.name; keptBytes += entry.bytes }
        }
        return entries.filter { it.name !in keep }.sortedBy { it.lastModified }
    }

    fun humanBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = listOf("KB", "MB", "GB")
        var value = bytes.toDouble() / 1024
        var unit = units[0]
        for (next in units.drop(1)) {
            if (value < 1024) break
            value /= 1024; unit = next
        }
        return if (value >= 100) "%.0f %s".format(value, unit) else "%.1f %s".format(value, unit)
    }
}
