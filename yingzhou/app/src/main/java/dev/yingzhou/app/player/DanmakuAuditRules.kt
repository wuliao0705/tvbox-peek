// app/src/main/java/dev/yingzhou/app/player/DanmakuAuditRules.kt
package dev.yingzhou.app.player

/**
 * 映舟 D 组交叉审计规则。
 *
 * 实现 D-X01 至 D-X12。
 *
 * 仅依赖 Kotlin 标准库，可独立进行 JVM 单元测试。
 * 不读取系统时间，不访问网络，不持有全局可变业务状态。
 *
 * D-X05 的发送记录由调用方持有，检查及写入在同一个锁内进行。
 *
 * 接入位置依据提供的源码切片推定同名文件。
 * 听歌和短剧未提供完整源码，因此只注明业务接入时机，
 * 不假设已有的播放器、仓库、脚本执行器或页面类名。
 */
object DanmakuAuditRules {

    /**
     * 十进制 RGB 最多八位，最终仍须验证数值上限。
     */
    private val decimalRgb = Regex("""[0-9]{1,8}""")

    /**
     * 仅接受明确标记的六位十六进制 RGB。
     * 避免把透明度或其他高位数据误当成 RGB。
     */
    private val hexadecimalRgb = Regex("""(?:#|0[xX])([0-9a-fA-F]{6})""")

    /**
     * 仅用于比较键，不用于修改展示原文。
     *
     * Z 为空间分隔符。
     * Cc 为控制字符。
     * Cf 包括零宽空格、连接符、方向控制符及 BOM。
     * Cs 处理孤立代理项。
     * 另外处理组合字素连接符和常见变体选择符。
     */
    private val ignoredKeyChars = Regex(
        """[\p{Z}\p{Cc}\p{Cf}\p{Cs}\u034F\u180B-\u180D\u180F\uFE00-\uFE0F\x{E0100}-\x{E01EF}]+"""
    )

    /**
     * LRC 单个时间标签。
     * 限制分钟位数，避免超长数字进入数值计算。
     */
    private val lyricTimeTag = Regex(
        """\[([0-9]{1,15}):([0-5][0-9])(?:\.([0-9]{1,3}))?\]"""
    )

    /**
     * D-X01 修复乱序时间戳、原始负时间、偏移溢出和无效弹幕抢占去重窗口。
     *
     * 返回原始索引与最终媒体时间组成的列表。
     * 同毫秒记录保持输入相对顺序，不在此处去重。
     *
     * 原始负时间一律丢弃，不允许通过正偏移变成合法时间。
     * 偏移秒数沿用 DanmakuPrefs.normalized 的 -120 至 120 范围。
     * 正偏移可能超出 Long 上限时直接丢弃该记录。
     *
     * 建议接入 DanmakuMatcher.kt 的 DanmakuPrefs.apply 调用入口，
     * 在 DanmakuFilterRules.apply 之前完成时间校验和重排。
     * 多源场景也应在 DanmakuMerger.kt 的 merge 之前排除无效时间。
     *
     * 调用方按照返回索引取得原记录并写入返回的最终时间。
     * 后续继续调用 DanmakuPrefs.apply 时应将 offsetSec 设为 0，
     * 避免同一偏移被应用两次。
     *
     * 时间复杂度 O(n log n)，额外空间 O(n)。
     */
    fun timelineOrder(
        timesMs: List<Long>,
        offsetSec: Int
    ): List<Pair<Int, Long>> {
        if (timesMs.isEmpty()) return emptyList()

        val deltaMs = offsetSec.coerceIn(-120, 120).toLong() * 1_000L
        val valid = ArrayList<Pair<Int, Long>>(timesMs.size)

        timesMs.forEachIndexed { index, rawMs ->
            if (rawMs < 0L) return@forEachIndexed

            if (deltaMs > 0L && rawMs > Long.MAX_VALUE - deltaMs) {
                return@forEachIndexed
            }

            // 原始时间非负，负偏移最多为 120000ms，不会向下溢出。
            val shiftedMs = rawMs + deltaMs

            if (shiftedMs >= 0L) {
                valid.add(index to shiftedMs)
            }
        }

        // Kotlin 的 sortedBy 是稳定排序，不通过时间差进行比较。
        return valid.sortedBy { it.second }
    }

    /**
     * D-X02 修复超大颜色值转 Int 后溢出、负颜色和高位污染。
     *
     * 支持十进制 0 至 16777215、#RRGGBB、0xRRGGBB 和 0XRRGGBB。
     * 不接受带符号数字、三位颜色、八位 ARGB 及其他非完整格式。
     *
     * 返回值处于 0x000000 至 0xFFFFFF。
     * 非法输入返回 null，调用方可统一回退到 0xFFFFFF。
     *
     * 原始字段限制为 32 个 UTF-16 单元，避免异常超长字段参与解析。
     *
     * 建议接入 DanmuApi.kt 对应评论响应的颜色字段读取位置，
     * 在任何颜色值转 Int 或附加透明度之前调用。
     * 当前切片未提供实际评论颜色解析函数。
     */
    fun parseRgb24(raw: String?): Int? {
        if (raw == null || raw.length !in 1..32) return null

        val value = raw.trim()
        if (value.isEmpty()) return null

        val hex = hexadecimalRgb.matchEntire(value)
        if (hex != null) {
            return hex.groupValues[1].toIntOrNull(16)
        }

        if (!decimalRgb.matches(value)) return null

        val decimal = value.toIntOrNull() ?: return null
        return decimal.takeIf { it in 0..0xFFFFFF }
    }

    /**
     * D-X03 修复按 UTF-16 下标截断时切断代理对的问题。
     *
     * 一个有效代理对占一个 Unicode 码点预算。
     * 孤立高代理项或低代理项替换为 U+FFFD，并占一个码点预算。
     * maxPoints 小于等于 0 时返回空字符串。
     *
     * 此规则按 Unicode 码点截断，不保证完整保留由多个码点
     * 构成的家庭 Emoji、肤色组合或组合音标字素簇。
     *
     * 建议接入 DanmakuFilterRules.kt 的 apply 对应展示文本处理阶段，
     * 或歌词展示及发送输入的长度限制阶段。
     * 原 Rules.maxLength 为 0 表示不限长度，调用方应直接跳过截断。
     * 需要完整文本进行屏蔽判断时，应先执行屏蔽判断。
     *
     * 时间复杂度与实际读取的 UTF-16 单元数量成正比。
     */
    fun takeCodePoints(text: String, maxPoints: Int): String {
        if (maxPoints <= 0 || text.isEmpty()) return ""

        return buildString {
            var index = 0
            var points = 0

            while (index < text.length && points < maxPoints) {
                val first = text[index]
                index++

                when {
                    first in '\uD800'..'\uDBFF' &&
                        index < text.length &&
                        text[index] in '\uDC00'..'\uDFFF' -> {
                        append(first)
                        append(text[index])
                        index++
                    }

                    first in '\uD800'..'\uDFFF' -> {
                        append('\uFFFD')
                    }

                    else -> {
                        append(first)
                    }
                }

                points++
            }
        }
    }

    /**
     * D-X04 修复插入零宽字符制造重复弹幕及不可见空弹幕的问题。
     *
     * 比较键忽略空白、格式控制字符、孤立代理项和变体选择符，
     * 并使用 Kotlin 的区域无关小写转换。
     *
     * 只用于同文比较、发送判重和不可见内容检查。
     * 原始展示文本必须保留，尤其是含 ZWJ 的组合 Emoji。
     *
     * 此规则有意将 "A B" 与 "AB" 归为同一个比较键。
     * 不建议直接用比较键替换白名单规则或展示文本。
     *
     * 建议接入 DanmakuFilterRules.kt 的 apply 和 keepDedupe，
     * 以及 DanmakuMerger.kt 的 norm 调用位置。
     * 比较键为空时直接拒绝该条记录。
     */
    fun messageKey(text: String): String {
        if (text.isEmpty()) return ""
        return ignoredKeyChars.replace(text, "").lowercase()
    }

    /**
     * D-X05 修复连续点击、同毫秒并发发送和时钟回拨引起的重复发送。
     *
     * 返回 true 表示已原子占用本次发送资格。
     * 返回 false 表示本次禁止提交。
     *
     * sentAt 必须由同一用户、同一媒体发送会话共同持有。
     * 使用同一个 Map 实例作为锁，调用方不可绕过该锁并发修改记录。
     * 建议使用空 HashMap 初始化，会话结束时整体释放。
     *
     * nowMs 应来自同一单调时钟。
     * 同一份记录在使用期间应保持相同的 windowMs。
     * 时间回拨或负窗口直接拒绝。
     *
     * 窗口采用半开区间，恰好到达窗口边界允许重新发送。
     * 窗口为 0 时仍阻止同文在同一毫秒重复占用发送资格。
     * 被拒绝的点击不会刷新已接受记录的时间。
     *
     * 发送输入的保护上限为 4096 个 UTF-16 单元。
     * 每次成功占用时清理已过期记录。
     *
     * 建议接入公开弹幕发送请求提交之前，并先通过 D-X12。
     * 当前切片没有提供发送函数，因此不假定其宿主类名。
     *
     * 此规则只负责客户端发送防重，不替代服务端幂等处理。
     */
    fun reserveSend(
        sentAt: MutableMap<String, Long>,
        text: String,
        nowMs: Long,
        windowMs: Long
    ): Boolean {
        if (nowMs < 0L || windowMs < 0L) return false
        if (text.length !in 1..4_096) return false

        val key = messageKey(text)
        if (key.isEmpty()) return false

        val effectiveWindow = windowMs.coerceAtLeast(1L)

        return synchronized(sentAt) {
            // 保证后面的时间减法只在两个有序非负 Long 之间发生。
            if (sentAt.values.any { it < 0L || it > nowMs }) {
                return@synchronized false
            }

            val previous = sentAt[key]

            if (previous != null && nowMs - previous < effectiveWindow) {
                return@synchronized false
            }

            sentAt.entries.removeAll { entry ->
                nowMs - entry.value >= effectiveWindow
            }

            sentAt[key] = nowMs
            true
        }
    }

    /**
     * D-X06 修复 seek 回退后旧消费游标导致漏播，以及同时间戳漏项。
     *
     * 输入必须是按时间非递减排列的有效媒体时间列表。
     * 弹幕可使用 D-X01 的最终时间序列。
     *
     * 返回第一条时间大于等于目标位置的索引。
     * 若目标位置晚于全部记录，返回列表长度。
     * 负目标位置按 0 处理。
     *
     * 与普通 binarySearch 不同，重复时间戳始终返回最左侧索引。
     *
     * 建议接入 DanmakuMatcher.kt 的 DanmakuPrefs.apply 结果消费方，
     * 在明确 seek、重新加载或媒体切换时重新计算游标。
     * 同时清理上一段播放留下的展示状态及播放期消费状态。
     *
     * 不应在每次普通进度回调时重置游标，否则会导致重复消费。
     *
     * 随机访问列表上的时间复杂度为 O(log n)。
     */
    fun seekIndex(sortedMs: List<Long>, targetMs: Long): Int {
        val target = targetMs.coerceAtLeast(0L)

        var low = 0
        var high = sortedMs.size

        while (low < high) {
            val middle = low + (high - low) / 2

            if (sortedMs[middle] < target) {
                low = middle + 1
            } else {
                high = middle
            }
        }

        return low
    }

    /**
     * D-X07 修复异常倍速、暂停、极端时间跨度及多帧累计舍入漂移。
     *
     * anchorMs 为最近一次可信的媒体时间。
     * elapsedMs 为同一锚点之后经过的实际时间。
     * playbackRate 为媒体播放倍速，与弹幕自身滚动速度相互独立。
     *
     * 本规则采用以下明确的本地保护策略。
     * 负锚点归零。
     * 非正经过时间、非有限倍速及非正倍速保持锚点不动。
     * 有限正倍速限制在 0.25 至 4.0 倍，精度为千分之一倍。
     * 计算结果超过 Long 上限时饱和到 Long.MAX_VALUE。
     *
     * 通过整秒部分和剩余毫秒部分分开计算，避免先乘后除溢出。
     * 每次从同一锚点计算，避免每帧取整造成长期漂移。
     *
     * 建议接入 DanmakuMatcher.kt 的 DanmakuPrefs.apply 结果调度方，
     * 以及听歌歌词和短剧字幕的媒体时钟估算位置。
     * seek、暂停恢复或倍速变化时应重新建立锚点。
     * 已有可信媒体位置时优先使用该位置。
     */
    fun projectMediaMs(
        anchorMs: Long,
        elapsedMs: Long,
        playbackRate: Double
    ): Long {
        val anchor = anchorMs.coerceAtLeast(0L)

        if (elapsedMs <= 0L) return anchor

        if (!playbackRate.isFinite() || playbackRate <= 0.0) {
            return anchor
        }

        val boundedRate = playbackRate.coerceIn(0.25, 4.0)
        val milliRate = (boundedRate * 1_000.0 + 0.5).toLong()

        val wholeSeconds = elapsedMs / 1_000L
        val remainderMs = elapsedMs % 1_000L

        // remainderMs 最大 999，milliRate 最大 4000，乘法安全。
        val tailMs = remainderMs * milliRate / 1_000L
        val remaining = Long.MAX_VALUE - anchor

        if (tailMs > remaining) return Long.MAX_VALUE

        // 先除后比较，避免 wholeSeconds * milliRate 提前溢出。
        if (wholeSeconds > (remaining - tailMs) / milliRate) {
            return Long.MAX_VALUE
        }

        return anchor + wholeSeconds * milliRate + tailMs
    }

    /**
     * D-X08 修复空源聚合、部分失败与合法空结果混淆的问题。
     *
     * counts 中每个元素代表一个已通过来源准入检查的独立来源。
     * null 表示尚未完成。
     * 负数表示加载失败。
     * 0 表示成功完成且无记录。
     * 正数表示成功返回的有效记录数。
     *
     * 返回状态的含义如下。
     *
     * NO_SOURCE  没有可用来源。
     * LOADING    仍在等待，尚无可展示结果。
     * PARTIAL    已有可展示结果，其他来源仍在加载或已经失败。
     * READY      全部成功且存在有效结果。
     * EMPTY      全部成功且均为空。
     * FAILED     全部失败。
     * INCOMPLETE 已全部完成，部分成功为空，部分失败。
     *
     * 只有 EMPTY 能确认所有参与来源都没有记录。
     * FAILED 与 INCOMPLETE 不应被解释为内容不存在。
     * 不累加来源数量，避免多个 Int.MAX_VALUE 计数相加溢出。
     *
     * 建议接入 DanmakuMerger.kt 的 merge 调用方。
     * 在将各来源结果压平之前保留每个来源的完成状态。
     * 听歌脚本和短剧公开源聚合入口可复用同一规则。
     */
    fun aggregateState(counts: List<Int?>): String {
        if (counts.isEmpty()) return "NO_SOURCE"

        var pending = false
        var failed = false
        var succeeded = false
        var hasItems = false

        for (count in counts) {
            when {
                count == null -> {
                    pending = true
                }

                count < 0 -> {
                    failed = true
                }

                else -> {
                    succeeded = true

                    if (count > 0) {
                        hasItems = true
                    }
                }
            }
        }

        return when {
            hasItems && (pending || failed) -> "PARTIAL"
            hasItems -> "READY"
            pending -> "LOADING"
            failed && succeeded -> "INCOMPLETE"
            failed -> "FAILED"
            else -> "EMPTY"
        }
    }

    /**
     * D-X09 修复全角季集标记、数字、空格及括号无法被原正则识别的问题。
     *
     * 将 U+FF01 至 U+FF5E 映射为对应的 ASCII 可打印字符。
     * 将全角空格 U+3000 映射为普通空格。
     * 保留汉字、中文数字、Emoji 及其他字符。
     *
     * 不在这里删除年份、标点或画质信息，避免提前破坏季集标记。
     * 具备幂等性，多次执行结果相同。
     *
     * 建议接入 DanmakuMatcher.kt 的 cleanTitle、episodeNumber、
     * seasonNumber 和 score 的原始输入位置。
     * 目标标题、目标集名、候选标题应采用相同的归一化方式。
     */
    fun foldTitleWidth(raw: String): String {
        if (raw.isEmpty()) return ""

        return buildString(raw.length) {
            for (char in raw) {
                when (char) {
                    '\u3000' -> append(' ')

                    in '\uFF01'..'\uFF5E' -> {
                        append((char.code - 0xFEE0).toChar())
                    }

                    else -> append(char)
                }
            }
        }
    }

    /**
     * D-X10 修复 LRC 歌词小数位换算错误、非法秒数和分钟乘法溢出。
     *
     * 支持单个完整时间标签。
     * [01:02]     对应 62000ms。
     * [01:02.3]   对应 62300ms。
     * [01:02.03]  对应 62030ms。
     * [01:02.003] 对应 62003ms。
     *
     * 分钟为 1 至 15 位 ASCII 数字。
     * 秒数必须为两位且处于 00 至 59。
     * 小数部分允许一至三位，按十进制秒的含义补齐到毫秒。
     *
     * 不完整标签、元数据标签、多标签整行及越界时间返回 null。
     * 多时间标签歌词应由调用方逐个提取标签后分别调用。
     *
     * 建议在听歌业务取得合法公开免费歌词之后，
     * 于歌词时间标签解析阶段调用本函数。
     * 当前切片未提供听歌歌词解析文件名及函数名。
     */
    fun parseLyricTimeMs(tag: String): Long? {
        // 最大格式为左括号、15 位分钟、冒号、2 位秒、
        // 小数点、3 位毫秒及右括号，共 24 个字符。
        if (tag.length !in 6..24) return null

        val match = lyricTimeTag.matchEntire(tag) ?: return null
        val groups = match.groupValues

        val minutes = groups[1].toLongOrNull() ?: return null
        val seconds = groups[2].toLongOrNull() ?: return null

        val fraction = groups[3]
            .padEnd(3, '0')
            .toLongOrNull() ?: return null

        val tailMs = seconds * 1_000L + fraction

        if (minutes > (Long.MAX_VALUE - tailMs) / 60_000L) {
            return null
        }

        return minutes * 60_000L + tailMs
    }

    /**
     * D-X11 修复短剧自动连播时乱序、缺集、串季和重复集号误选。
     *
     * rows 中每个 Pair 的 first 为季号，second 为集号。
     * 返回目标记录在原始列表中的位置，不要求列表已经排序。
     *
     * 只允许自动选择同季且集号恰好加一的唯一记录。
     * 不跨季、不跳过缺集、不根据原列表相邻位置猜测下一集。
     * 季号或集号未知时停止自动选择。
     * 发现多个同季同集候选时返回 null，交由用户明确选择。
     *
     * 输入列表必须是同一部作品内已经通过 D-X12 的合法公开剧集。
     * 调用方应先完成标题、季号、集号的元数据确认。
     *
     * 建议在短剧当前集正常播放结束后的自动连播决策位置调用。
     * 当前切片未提供短剧播放列表的文件名及函数名。
     */
    fun nextDramaIndex(
        season: Int,
        episode: Int,
        rows: List<Pair<Int, Int>>
    ): Int? {
        if (season <= 0 || episode <= 0) return null
        if (episode == Int.MAX_VALUE) return null
        if (rows.isEmpty()) return null

        val targetEpisode = episode + 1
        var foundIndex: Int? = null

        for ((index, row) in rows.withIndex()) {
            if (row.first != season) continue
            if (row.second != targetEpisode) continue

            if (foundIndex != null) {
                // 同季同集存在多个结果，不能静默猜测来源。
                return null
            }

            foundIndex = index
        }

        return foundIndex
    }

    /**
     * D-X12 修复来源权限缺失、来源性质错误或访问限制不明仍继续加载。
     *
     * domain 仅接受以下三个固定值。
     * music    听歌。
     * drama    短剧。
     * danmaku  弹幕。
     *
     * legalPublic 为 true 表示调用方已确认来源合法且公开可访问。
     * free 为 true 表示已确认目标内容免费。
     * restricted 为 true 表示存在付费、会员、访问授权限制、
     * 需额外解密或其他不允许直接公开访问的条件。
     * userScript 为 true 表示音乐来源使用用户自行提供的脚本。
     * publicApi 为 true 表示弹幕使用已确认的公开接口。
     *
     * 返回 null 表示通过本次规则检查。
     * 返回非空字符串表示立即拦截，可将该字符串用于用户提示。
     *
     * 必填证据未知时阻止继续加载。
     * 音乐必须使用用户自备脚本并且内容合法公开免费。
     * 短剧只允许合法公开免费来源，不接受需解密的内容。
     * 弹幕只允许已确认的公开接口。
     *
     * 建议接入 DanmuApi.kt 的 fongmiUrl、searchAnimeUrl、
     * bangumiUrl、commentUrl、commentByVideoUrl 的调用入口，
     * 以及听歌脚本执行和短剧来源加载之前。
     *
     * 本函数不会根据 URL 字样推断版权或授权状态。
     * 判定参数必须来自调用方可信的来源配置及权限核验结果，
     * 不应直接采信未经核验的远端自声明字段。
     */
    fun sourceBlockReason(
        domain: String,
        legalPublic: Boolean?,
        free: Boolean?,
        restricted: Boolean?,
        userScript: Boolean? = null,
        publicApi: Boolean? = null
    ): String? {
        return when {
            domain != "music" &&
                domain != "drama" &&
                domain != "danmaku" -> {
                "无法确认来源所属业务，已停止加载"
            }

            legalPublic != true -> {
                "未确认来源合法且公开，已停止加载"
            }

            free != true -> {
                "仅支持已确认免费的公开内容"
            }

            restricted != false -> {
                "不支持付费、会员、需解密或访问条件不明的内容"
            }

            domain == "music" && userScript != true -> {
                "听歌仅支持用户自备脚本提供的公开免费内容"
            }

            domain == "danmaku" && publicApi != true -> {
                "弹幕仅支持已确认的公开接口"
            }

            else -> null
        }
    }
}
