package dev.yingzhou.app.ui.drama

// 作者：无聊
/**
* 短剧细节规则（D组深化，纯逻辑可单测）。
* 只合法公开源：不内置红果解密脚本、不绕付费/会员；涉及付费墙与解密特征
* 一律拦截提示。建议接入：DramaFeed（预加载/滑动）、DramaSession（续播/
* 下一集）、DramaBrowse（选集/筛选）、DramaStage（手势/倍速文案）。
*/
internal object DramaDetailRules {

// D-S01 预加载窗口：当前集前后各预取，流量模式只预取下一集。
fun preloadIndices(current: Int, total: Int, metered: Boolean): List<Int> {
if (total <= 0 || current!in 0 until total) return emptyList()
val range = if (metered) listOf(current + 1) else listOf(current + 1, current + 2, current - 1)
return range.filter { it in 0 until total}.distinct()
}

// D-S02 快速滑过不触发加载：停留太短视为路过，不拉流不计已看。
fun shouldLoadOnSettle(dwellMs: Long, flingVelocity: Float): Boolean =
dwellMs >= 350L && kotlin.math.abs(flingVelocity) < 4_000f

// D-S03 计入已看阈值：看过 3 秒或过半（短集）才记历史。
fun countsAsWatched(watchedMs: Long, durationMs: Long): Boolean =
watchedMs >= 3_000L || (durationMs > 0L && watchedMs * 2 >= durationMs)

// D-S04 自动播放互斥：同一时刻只允许一个集在播，取可见面积最大者。
fun pickAutoplayIndex(visibleRatios: List<Float>): Int {
var best = -1
var bestRatio = 0.6f
visibleRatios.forEachIndexed { i, r -> if (r > bestRatio) { bestRatio = r; best = i}}
return best
}

// D-S05 集号解析：EP12/第12集/S01E02/12 全角数字都认，解析不出返回 null。
fun parseEpisodeNumber(raw: String): Int? {
val t = raw.map { c -> if (c in '０'..'９') '0' + (c - '０') else c}.joinToString("")
Regex("(?i)S\\d{1,2}E(\\d{1,4})").find(t)?.let { return it.groupValues[1].toIntOrNull()}
Regex("第\\s*(\\d{1,4})\\s*[集话回]").find(t)?.let { return it.groupValues[1].toIntOrNull()}
Regex("(?i)\\bEP?\\s*(\\d{1,4})\\b").find(t)?.let { return it.groupValues[1].toIntOrNull()}
return t.trim().toIntOrNull()?.takeIf { it in 1..9999}
}

// D-S06 缺集检测：选集列表跳号时列出缺的集号，UI 提示源不全而非假装连贯。
fun missingEpisodes(numbers: List<Int>): List<Int> {
val set = numbers.filter { it > 0}.toSet()
if (set.size < 2) return emptyList()
return (set.min()..set.max()).filter { it!in set}
}

// D-S07 选集网格分组：每组 30 集，标签 1-30/31-60，末组按实际。
fun episodeGroups(total: Int, perGroup: Int = 30): List<Pair<Int, Int>> {
if (total <= 0) return emptyList()
val step = perGroup.coerceAtLeast(1)
return (1..total step step).map { start -> start to minOf(start + step - 1, total)}
}

// D-S08 完结判定：标题/备注含全集完结标记，或已更新集数达到宣称总集数。
fun isFinished(remark: String, updated: Int, claimedTotal: Int): Boolean {
val marks = listOf("全集", "完结", "大结局", "已完结", "全剧终")
if (marks.any { remark.contains(it)}) return true
return claimedTotal > 0 && updated >= claimedTotal
}

// D-S09 最新集角标：更新中显示更至第X集，完结显示全X集。
fun updateBadge(updated: Int, finished: Boolean): String = when {
updated <= 0 -> ""
finished -> "全${updated}集"
else -> "更至第${updated}集"
}

// D-S10 续播位置：靠前从头、片尾 15 秒内视为看完跳下一集（返回 -1）。
fun resumePositionMs(savedMs: Long, durationMs: Long): Long = when {
savedMs < 5_000L -> 0L
durationMs > 0L && savedMs > durationMs - 15_000L -> -1L
else -> savedMs
}

// D-S11 历史去重上限：同剧只留最新一条，上限裁剪防历史无限涨。
fun pushHistory(historyKeys: List<String>, key: String, cap: Int = 100): List<String> {
if (key.isBlank()) return historyKeys
return (listOf(key) + historyKeys.filter { it!= key}).take(cap.coerceAtLeast(1))
}

// D-S12 追剧更新红点：最新集大于上次看到的集数才亮，已看完不亮。
fun hasUpdate(lastSeenEpisode: Int, latestEpisode: Int): Boolean =
latestEpisode > lastSeenEpisode && lastSeenEpisode >= 0

// D-S13 付费墙文案拦截：出现解锁/付费观看等标记时提示走官方渠道，不尝试绕过。
fun paywallHint(text: String): String? {
val marks = listOf("付费解锁", "开通会员", "充值观看", "付费观看", "vip专享", "会员专享")
val hit = marks.firstOrNull { text.lowercase().contains(it)}?: return null
return "该内容标注「$hit」，映舟只播合法公开源，请走官方渠道观看"
}

// D-S14 解密脚本特征拦截：含解密/破解红果等特征的脚本不准入短剧专区。
fun isDecryptScript(header: String): Boolean {
val t = header.lowercase()
val marks = listOf("红果解密", "解密红果", "破解红果", "hongguo decrypt", "decrypt_hongguo")
return marks.any { t.contains(it)}
}

// D-S15 公开源准入：脚本大小合理且含公开接口方法才准入，空/超大直接拒。
fun isAdmissibleScript(sizeBytes: Long, hasHome: Boolean, hasDetailOrPlayer: Boolean): Boolean =
sizeBytes in 1L..2_097_152L && hasHome && hasDetailOrPlayer

// D-S16 来源健康冷却：连续失败冷却递增，避免反复打坏源拖慢专区打开。
fun sourceCooldownMs(consecutiveFailures: Int): Long = when {
consecutiveFailures <= 0 -> 0L
consecutiveFailures == 1 -> 60_000L
consecutiveFailures == 2 -> 300_000L
else -> 1_800_000L
}

// D-S17 重复剧合并键：标题去季标记/空格/标点后归一，同剧多源合并展示。
fun mergeKey(title: String): String = title
.replace(Regex("第\\s*[0-9一二三四五六七八九十]+\\s*[季部]"), "")
.lowercase().filter { it.isLetterOrDigit()}

// D-S18 标题清洗：去首尾标记与多余空格，空标题兜底未命名。
fun cleanTitle(raw: String): String {
val t = raw.replace('　', ' ').replace(Regex("\\s+"), " ").trim()
.trim('【', '】', '[', ']', ' ')
return t.ifBlank { "未命名短剧"}
}

// D-S19 空结果兜底文案：区分无源/无结果/筛选过严，给可操作提示。
fun emptyHint(hasSource: Boolean, hasFilter: Boolean, keyword: String): String = when {
!hasSource -> "还没有短剧来源，去添加合法公开源"
keyword.isNotBlank() -> "没找到「${keyword.trim()}」，换个关键词试试"
hasFilter -> "当前筛选下没有短剧，放宽筛选试试"
else -> "暂时没有短剧，下拉刷新试试"
}

// D-S20 倍速记忆钳制：短剧倍速只认 0.75..3.0 常用档。
fun snapSpeed(speed: Float): Float {
val steps = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f)
if (!speed.isFinite()) return 1.0f
return steps.minByOrNull { kotlin.math.abs(it - speed)}?: 1.0f
}

// D-S21 手势进度预览文案：拖动时显示目标时间与增减秒数。
fun seekPreviewText(targetMs: Long, deltaMs: Long): String {
val t = maxOf(0L, targetMs) / 1000
val sign = if (deltaMs >= 0) "+" else "-"
return "%d:%02d（%s%d秒）".format(t / 60, t % 60, sign, kotlin.math.abs(deltaMs) / 1000)
}

// D-S22 清晰度上限：流量模式封顶 720p，省流量封顶 480p。
fun qualityCapHeight(metered: Boolean, dataSaver: Boolean): Int = when {
dataSaver -> 480
metered -> 720
else -> Int.MAX_VALUE
}

// D-S23 弱网提示分级：卡顿次数决定提示强度，不一卡就弹窗打扰。
fun stallHint(stallCount: Int): String? = when {
stallCount < 2 -> null
stallCount < 4 -> "网络有点慢，已自动降低清晰度"
else -> "网络很慢，建议切换网络或稍后再看"
}

// D-S24 下一集倒计时取消条件：用户有任何操作/已暂停/无下一集都取消自动跳。
fun shouldAutoNext(hasNext: Boolean, playing: Boolean, userInteracted: Boolean): Boolean =
hasNext && playing &&!userInteracted

// D-S25 收藏分组排序：追更中的排前面，其次按最近观看降序，稳定不乱跳。
fun sortFavorites(items: List<Triple<String, Boolean, Long>>): List<String> =
items.sortedWith(compareByDescending<Triple<String, Boolean, Long>> { it.second}
.thenByDescending { it.third}).map { it.first}
}
