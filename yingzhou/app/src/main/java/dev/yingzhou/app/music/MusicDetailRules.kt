package dev.yingzhou.app.music

// 作者：无聊
/**
* 听歌细节规则（D组深化，纯逻辑可单测）。
* 只播用户自备脚本的公开免费内容；这里只做队列/播放/歌词/元数据等体验规则，
* 不取链、不绕付费。建议接入：MusicPlayer（队列/失败/续播）、MusicZoneScreen
* （搜索/歌单文案）、MusicSongDetail（歌词/音质提示）。
*/
object MusicDetailRules {

// D-M01 下一首插队：已在队列则移到当前下一首，不重复插入同一首。
fun insertNext(queueKeys: List<String>, currentIndex: Int, key: String): List<String> {
if (key.isBlank() || queueKeys.isEmpty()) return queueKeys
val cur = currentIndex.coerceIn(0, queueKeys.lastIndex)
if (queueKeys[cur] == key) return queueKeys
val rest = queueKeys.filterIndexed { i, k -> i == cur || k!= key}
val at = (rest.indexOf(queueKeys[cur]) + 1).coerceAtMost(rest.size)
return rest.toMutableList().apply { add(at, key)}
}

// D-M02 随机播放顺序可复现：同种子同顺序，当前歌固定在首位避免切歌跳走。
fun shuffleOrder(size: Int, currentIndex: Int, seed: Long): List<Int> {
if (size <= 0) return emptyList()
val cur = currentIndex.coerceIn(0, size - 1)
val others = (0 until size).filter { it!= cur}.toMutableList()
var s = if (seed == 0L) 0x9E3779B97F4A7C15uL.toLong() else seed
for (i in others.lastIndex downTo 1) {
s = s * 6364136223846793005L + 1442695040888963407L
val j = ((s ushr 33) % (i + 1)).toInt().let { if (it < 0) -it else it}
val tmp = others[i]; others[i] = others[j]; others[j] = tmp
}
return listOf(cur) + others
}

// D-M03 历史回退栈：上一首按真实播放历史走，不按队列下标猜；上限裁剪。
fun pushHistory(history: List<String>, key: String, cap: Int = 100): List<String> {
if (key.isBlank()) return history
if (history.lastOrNull() == key) return history
return (history + key).takeLast(cap.coerceAtLeast(1))
}

// D-M04 队列上限裁剪：保当前与之后，优先丢当前之前最旧的。
fun trimQueue(queueKeys: List<String>, currentIndex: Int, cap: Int): Pair<List<String>, Int> {
val limit = cap.coerceAtLeast(1)
if (queueKeys.size <= limit) return queueKeys to currentIndex.coerceIn(0, maxOf(0, queueKeys.lastIndex))
val cur = currentIndex.coerceIn(0, queueKeys.lastIndex)
var dropBefore = minOf(cur, queueKeys.size - limit)
var kept = queueKeys.drop(dropBefore)
var newCur = cur - dropBefore
if (kept.size > limit) kept = kept.take(limit)
if (newCur >= kept.size) newCur = kept.lastIndex
return kept to newCur
}

// D-M05 连续失败熔断：连跳超过阈值停下报错，避免整队坏链无限跳歌耗流量。
fun shouldStopAfterFailures(consecutiveFailures: Int, queueSize: Int): Boolean =
consecutiveFailures >= 5 || (queueSize > 0 && consecutiveFailures >= queueSize)

// D-M06 卡顿重试退避：指数退避封顶，避免弱网下狂重试。
fun retryDelayMs(attempt: Int): Long {
val a = attempt.coerceIn(0, 6)
return minOf(30_000L, 1_000L shl a)
}

// D-M07 断点续播阈值：太靠前从头、太靠尾视为听完，都不续。
fun resumePositionMs(savedMs: Long, durationMs: Long): Long {
if (savedMs < 5_000L) return 0L
if (durationMs > 0L && savedMs > durationMs - 10_000L) return 0L
return savedMs
}

// D-M08 倍速档位钳制到常用档，避免滑杆飘出 0.37x 这种怪值。
fun snapSpeed(speed: Float): Float {
val steps = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
if (!speed.isFinite()) return 1.0f
return steps.minByOrNull { kotlin.math.abs(it - speed)}?: 1.0f
}

// D-M09 睡眠定时渐弱：最后 30 秒音量线性降到 0，不突然掐断。
fun sleepVolumeFactor(remainMs: Long): Float = when {
remainMs <= 0L -> 0f
remainMs >= 30_000L -> 1f
else -> remainMs / 30_000f
}

// D-M10 睡眠定时选项归一：只认预设分钟数，自定义钳到 5..180。
fun normalizeSleepMinutes(minutes: Int): Int =
if (minutes <= 0) 0 else minutes.coerceIn(5, 180)

// D-M11 流量模式音质上限：移动网络封顶 320k，省流量模式封顶 192k。
fun qualityCapRank(metered: Boolean, dataSaver: Boolean): Int = when {
dataSaver -> 2
metered -> 3
else -> Int.MAX_VALUE
}

// D-M12 弱网降档建议：连续卡顿达阈值建议降一档，已最低档不再降。
fun suggestDowngrade(currentRank: Int, stallCount: Int): Int =
if (stallCount >= 3 && currentRank > 1) currentRank - 1 else currentRank

// D-M13 无损体积估算（MB，保留一位）：点播前提示耗流量。
fun estimateSizeMb(durationSec: Int, bitrateKbps: Int): Double {
if (durationSec <= 0 || bitrateKbps <= 0) return 0.0
val mb = durationSec.toDouble() * bitrateKbps / 8.0 / 1024.0
return kotlin.math.round(mb * 10) / 10.0
}

// D-M14 逐字/行歌词进度：当前行内 0..1，下一行时间缺失用行时长兜底。
fun lyricLineProgress(nowMs: Long, lineStartMs: Long, nextStartMs: Long): Float {
val end = if (nextStartMs > lineStartMs) nextStartMs else lineStartMs + 4_000L
if (nowMs <= lineStartMs) return 0f
if (nowMs >= end) return 1f
return (nowMs - lineStartMs).toFloat() / (end - lineStartMs).toFloat()
}

// D-M15 间奏判定：相邻歌词间隔超 8 秒视为间奏，可显示呼吸点而非空白。
fun isInterlude(prevLineMs: Long, nextLineMs: Long, nowMs: Long): Boolean =
nextLineMs - prevLineMs > 8_000L && nowMs in (prevLineMs + 2_000L)..(nextLineMs - 1_000L)

// D-M16 纯音乐判定：无带时间戳正文行或正文全是标记词。
fun isInstrumental(lines: List<String>): Boolean {
val texts = lines.map { it.trim()}.filter { it.isNotEmpty()}
if (texts.isEmpty()) return true
val marks = listOf("纯音乐", "instrumental", "伴奏", "off vocal", "karaoke")
return texts.all { t -> marks.any { t.lowercase().contains(it)}}
}

// D-M17 歌词偏移步进钳制：500ms 步进、±5s 封顶（与 LyricSettings 一致）。
fun clampLyricOffset(offsetMs: Long): Long {
val stepped = kotlin.math.round(offsetMs / 500.0).toLong() * 500L
return stepped.coerceIn(-5_000L, 5_000L)
}

// D-M18 搜索关键词归一：全角空格/多空格/首尾空白统一，空搜不发请求。
fun normalizeKeyword(raw: String): String =
raw.replace('　', ' ').replace(Regex("\\s+"), " ").trim()

// D-M19 多源结果去重合并：同歌名+艺人只留先到（高优先级源）一条。
fun dedupeSearchKeys(items: List<Pair<String, String>>): List<Pair<String, String>> {
val seen = HashSet<String>()
return items.filter { (title, artist) ->
val key = normalizeKeyword(title).lowercase() + "|" + normalizeKeyword(artist).lowercase()
title.isNotBlank() && seen.add(key)
}
}

// D-M20 收藏去重键归一：忽略大小写与多余空格，同歌不同源不重复收藏。
fun favoriteKey(title: String, artist: String): String =
normalizeKeyword(title).lowercase() + "|" + normalizeKeyword(artist).lowercase()

// D-M21 最近播放：新播置顶、去重、上限裁剪。
fun pushRecent(recent: List<String>, key: String, cap: Int = 50): List<String> {
if (key.isBlank()) return recent
return (listOf(key) + recent.filter { it!= key}).take(cap.coerceAtLeast(1))
}

// D-M22 标题清洗：去掉/官方版等尾巴标记，保留歌名本体。
fun cleanTitle(raw: String): String {
var t = normalizeKeyword(raw)
t = t.replace(Regex("(?i)[\\[)）]*(mv|official|官方|高清|完整版|音频)[^\\]】)）]*[\\]】)）]"), "")
return normalizeKeyword(t).ifBlank { normalizeKeyword(raw)}
}

// D-M23 未知艺人/专辑兜底文案，不显示空串或 null 字样。
fun displayArtist(artist: String): String =
normalizeKeyword(artist).takeIf { it.isNotEmpty() &&!it.equals("null", true)}?: "未知艺人"

// D-M24 时长格式化：m:ss，超一小时 h:mm:ss，负数/0 显示 --:--。
fun formatDuration(durationSec: Int): String {
if (durationSec <= 0) return "--:--"
val h = durationSec / 3600
val m = (durationSec % 3600) / 60
val s = durationSec % 60
return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

// D-M25 音源健康冷却：连续失败越多冷却越久，成功清零（调用方传 0）。
fun sourceCooldownMs(consecutiveFailures: Int): Long = when {
consecutiveFailures <= 0 -> 0L
consecutiveFailures == 1 -> 30_000L
consecutiveFailures == 2 -> 120_000L
else -> 600_000L
}

// D-M26 空链判定：空串/空白/非 http(s) 都视为取链失败，走降档而非硬播。
fun isPlayableUrl(url: String): Boolean {
val u = url.trim()
return (u.startsWith("http://") || u.startsWith("https://")) && u.length > 10 &&!u.contains(' ')
}

// D-M27 队列位置文案（无障碍播报）：第 3 首，共 20 首。
fun queuePositionText(index: Int, size: Int): String =
if (size <= 0) "队列为空" else "第 ${(index + 1).coerceIn(1, size)} 首，共 $size 首"

// D-M28 封面尺寸升级：常见缩略图参数换大图，无参数原样返回。
fun upgradeCoverUrl(url: String): String {
val u = url.trim()
if (u.isEmpty()) return u
return u.replace(Regex("(?i)([?&](?:w|width|size)=)\\d+"), "$1" + "800")
.replace(Regex("(?i)/\\d{2,4}x\\d{2,4}/"), "/800x800/")
}
}
