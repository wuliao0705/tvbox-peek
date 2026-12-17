// app/src/main/java/dev/yingzhou/app/music/MusicAuditRules.kt
package dev.yingzhou.app.music

/**
 * 听歌交叉审计补漏。
 *
 * 10 个公开函数，21 条独立规则。
 * 仅依赖 Kotlin 标准库，不持有播放器、队列、时钟或其他可变业务状态。
 *
 * 接入约定：
 * 1. MusicPlayer.kt、MusicRepository.kt 文件名按源码中的同名类推定。
 * 2. 所有集合参数均应传入稳定快照，禁止在计算期间修改底层集合。
 * 3. 并发校验与状态提交须由调用方在同一串行执行区间内完成。
 *    单独调用纯函数不能保证跨线程原子性。
 * 4. 队列 key 使用 MusicSong.key 原值，不自行拼接或修改大小写。
 * 5. 搜索及自建歌单写入宿主未包含在源码切片中，
 *    相应规则仅提供接入入口，不假设宿主类及函数存在。
 */
object MusicAuditRules {

    const val IGNORE = "IGNORE"
    const val STOP = "STOP"
    const val RETRY = "RETRY"
    const val SKIP = "SKIP"

    private const val MAX_STREAM_RETRIES = 2
    private const val MAX_FAILED_SONGS = 3

    private const val MAX_LRC_INPUT = 262_144
    private const val MAX_LRC_LINE = 2_048
    private const val MAX_TAGS_PER_LINE = 16
    private const val MAX_EXPANDED_LINES = 4_096
    private const val MAX_LRC_OUTPUT = 524_288
    private const val MAX_LRC_TIME_EXCLUSIVE = 60_000_000L
    private const val MAX_LRC_OFFSET_MS = 60_000L

    private const val MAX_QUALITY_TOKEN = 64
    private const val MAX_LIBRARY_INPUT = 4_096
    private const val MAX_LIBRARY_TEXT = 128
    private const val MAX_URL_LENGTH = 8_192

    private const val DAY_MS = 86_400_000L

    private val TIME_TAG = Regex(
        """\[[+-]?[0-9]+:[^\[\]]*\]"""
    )

    private val VALID_TIME_TAG = Regex(
        """\[([0-9]{1,3}):([0-5][0-9])(?:[.:]([0-9]{1,3}))?\]"""
    )

    private val OFFSET_TAG = Regex(
        """\[offset:([+-]?[0-9]+)\]""",
        RegexOption.IGNORE_CASE
    )

    private val WORD_TAG = Regex(
        """<[0-9]{1,3}:[0-9]{2}(?:[.:][0-9]{1,3})?>"""
    )

    private val WEB_URL = Regex(
        """(https?)://([a-z0-9.-]+)(?::([0-9]{1,5}))?([/?#].*)?""",
        RegexOption.IGNORE_CASE
    )

    // ------------------------------------------------------------
    // 一、队列并发修改
    // ------------------------------------------------------------

    /**
     * D-Y01 P0
     *
     * 治旧队列弹窗、延迟点击、异步删除误删其他歌曲。
     *
     * 返回当前快照中允许删除的真实下标。
     * 返回 -1 表示请求过期、目标不存在或不可安全删除。
     *
     * expectedRevision 为发起操作时捕获的队列结构版本。
     * actualRevision 为提交操作前读取的最新结构版本。
     *
     * 插入、删除、重排、替换队列、清空队列均须推进结构版本。
     * 版本不得因重新加载相同歌曲列表而复用，防止 ABA 问题。
     *
     * 建议接入 MusicPlayer.kt#removeFromQueue。
     * 同时在 playQueue、playNext、addToQueue、
     * removeFromQueue、clearQueueExceptCurrent、stop 更新结构版本。
     *
     * 不使用 playGeneration 代替队列结构版本，两者变化条件不同。
     */
    fun removalIndex(
        queueKeys: List<String>,
        currentIndex: Int,
        targetKey: String,
        expectedRevision: Long,
        actualRevision: Long
    ): Int {
        if (expectedRevision < 0L) return -1
        if (expectedRevision != actualRevision) return -1

        val currentKey = queueKeys.getOrNull(currentIndex) ?: return -1

        if (currentKey.isBlank()) return -1
        if (currentKey == targetKey) return -1

        return uniqueKeyIndex(queueKeys, targetKey)
    }

    /**
     * D-Y02 P0
     *
     * 治重复 key 下 indexOfFirst 误删第一条，以及空标识误匹配。
     * 只有目标在当前快照中恰好出现一次时才允许返回下标。
     */
    private fun uniqueKeyIndex(
        keys: List<String>,
        targetKey: String
    ): Int {
        if (targetKey.isBlank()) return -1

        var found = -1

        keys.forEachIndexed { index, key ->
            if (key == targetKey) {
                if (found >= 0) return -1
                found = index
            }
        }

        return found
    }

    // ------------------------------------------------------------
    // 二、随机防重复
    // ------------------------------------------------------------

    /**
     * D-Y03 P0
     *
     * 治队列重排后旧失败下标指向其他歌曲，以及重复 key
     * 在随机候选池中占据多个位置。
     *
     * 返回排除下标集合，交给现有 MusicQueueNav.nextIndex。
     * 本函数不生成随机数，不负责选择下一首。
     *
     * failedKeys 为本轮已失败歌曲的稳定 key 集合。
     * recentKeys 按从旧到新排列，由调用方维护有限播放历史。
     *
     * 建议接入 MusicPlayer.kt#next 的 SHUFFLE 自动切歌分支。
     * 现有 nextIndex 仅在 auto=true 时读取 excludedIndices。
     * 手动切歌如需使用本规则，调用方需显式处理该差异。
     *
     * 当前下标失效时排除全部候选，避免从损坏快照继续播放。
     */
    fun shuffleExclusions(
        queueKeys: List<String>,
        currentIndex: Int,
        failedKeys: Set<String>,
        recentKeys: List<String>
    ): Set<Int> {
        val currentKey = queueKeys.getOrNull(currentIndex)

        if (currentKey.isNullOrBlank()) {
            return queueKeys.indices.toSet()
        }

        val eligible = mutableMapOf<String, Int>()

        queueKeys.forEachIndexed { index, key ->
            if (
                key.isNotBlank() &&
                key != currentKey &&
                key !in failedKeys &&
                key !in eligible
            ) {
                eligible[key] = index
            }
        }

        val allowed = leastRecentIndices(eligible, recentKeys)

        return queueKeys.indices.filterTo(HashSet<Int>()) {
            it !in allowed
        }
    }

    /**
     * D-Y04 P1
     *
     * 治随机模式 A→B→A 短周期重复。
     *
     * 优先保留近期未出现的全部歌曲，供原有随机逻辑抽取。
     * 如果全部候选均出现过，仅恢复最久未播放的候选。
     * 同一 key 多次出现时，以最后一次出现的位置为准。
     *
     * 不恢复当前歌曲、失败歌曲及重复 key。
     */
    private fun leastRecentIndices(
        eligible: Map<String, Int>,
        recentKeys: List<String>
    ): Set<Int> {
        if (eligible.isEmpty()) return emptySet()

        val lastPlayed = mutableMapOf<String, Int>()

        recentKeys.forEachIndexed { index, key ->
            if (key in eligible) {
                lastPlayed[key] = index
            }
        }

        val oldest = eligible.keys.minOfOrNull {
            lastPlayed[it] ?: -1
        } ?: return emptySet()

        val allowed = HashSet<Int>()

        for ((key, index) in eligible) {
            if ((lastPlayed[key] ?: -1) == oldest) {
                allowed.add(index)
            }
        }

        return allowed
    }

    // ------------------------------------------------------------
    // 三、播放器失败审计
    // ------------------------------------------------------------

    /**
     * D-Y05 P0
     *
     * 治旧取链请求、同曲重播旧错误及同一播放尝试的重复终态回调。
     *
     * 每次独立取链或播放尝试获得一个新的正 Long 代次。
     * consumedThrough 初始为 0，表示已经处理到的最大失败代次。
     *
     * eventAttempt 必须来自事件所属请求或媒体绑定的原始代次。
     * 在回调到达时临时读取当前代次无法识别旧事件。
     */
    private fun isFreshFailure(
        eventAttempt: Long,
        activeAttempt: Long,
        consumedThrough: Long
    ): Boolean {
        return eventAttempt > 0L &&
            consumedThrough >= 0L &&
            eventAttempt == activeAttempt &&
            eventAttempt > consumedThrough
    }

    /**
     * D-Y06 P0
     *
     * 治暂停期间失败自动出声、同曲无限重试、重复扣减失败预算。
     *
     * 返回值：
     * IGNORE 忽略旧事件或已处理事件。
     * STOP 停止本次自动播放流程，保持或落下暂停意图。
     * RETRY 同一歌曲换用另一条合法可用播放地址。
     * SKIP 使用已经计算好的 nextKey 对应候选。
     *
     * failedKeys 是记录当前失败之前的本轮失败歌曲集合。
     * retriesUsed 是当前歌曲已经执行的换源重试次数。
     * retryableStream 仅在属于当前尝试的有效直链播放失败时传 true。
     * 取链无结果及不可重试错误传 false。
     *
     * 权益限制应由 mediaBlockReason 直接拦截并提示，
     * 不得通过本函数对受限内容发起重试。
     *
     * 建议接入 MusicPlayer.kt#onPlayerError、onFailure。
     *
     * 非 IGNORE 结果须在同一串行区间登记 eventAttempt 已消费。
     * RETRY 时推进尝试代次并增加 retriesUsed。
     * 最终失败的歌曲按 key 记一次，不能每次换链失败都记一首。
     *
     * STATE_READY 可能紧接着再次报错。
     * 连败记录应在确认实际播放取得稳定进展或用户主动重新点歌时重置。
     */
    fun failureAction(
        eventAttempt: Long,
        activeAttempt: Long,
        consumedThrough: Long,
        wantPlay: Boolean,
        currentKey: String,
        failedKeys: Set<String>,
        retriesUsed: Int,
        retryableStream: Boolean,
        nextKey: String?
    ): String {
        if (
            !isFreshFailure(
                eventAttempt,
                activeAttempt,
                consumedThrough
            )
        ) {
            return IGNORE
        }

        if (!wantPlay) return STOP
        if (currentKey.isBlank()) return STOP
        if (currentKey in failedKeys) return STOP

        if (retriesUsed !in 0..MAX_STREAM_RETRIES) {
            return STOP
        }

        if (failedKeys.size >= MAX_FAILED_SONGS) {
            return STOP
        }

        if (
            retryableStream &&
            retriesUsed < MAX_STREAM_RETRIES
        ) {
            return RETRY
        }

        return if (
            canSkipFailure(currentKey, failedKeys, nextKey)
        ) {
            SKIP
        } else {
            STOP
        }
    }

    /**
     * D-Y07 P0
     *
     * 治连续失败第三首仍跳歌、顺序队尾无下一首，
     * 或下一候选已经在本轮失败却再次被尝试。
     *
     * 在当前歌曲尚未加入 failedKeys 时计算预算，
     * 使用比较而非 size + 1，避免整数加法边界问题。
     */
    private fun canSkipFailure(
        currentKey: String,
        failedKeys: Set<String>,
        nextKey: String?
    ): Boolean {
        if (failedKeys.size >= MAX_FAILED_SONGS - 1) {
            return false
        }

        if (nextKey.isNullOrBlank()) return false
        if (nextKey == currentKey) return false
        if (nextKey in failedKeys) return false

        return true
    }

    // ------------------------------------------------------------
    // 四、时长兜底
    // ------------------------------------------------------------

    /**
     * D-Y08 P0
     *
     * 治 durationSec 为负、播放器暂时返回未知时长、
     * 秒转毫秒发生 Int 溢出及异常最大值污染进度条。
     *
     * 优先级：
     * 当前播放器有效时长 > 同次播放已确认时长 > 插件声明时长。
     *
     * 0 表示时长未知，调用方此时应禁用按比例计算的进度拖动。
     * Long.MAX_VALUE 按异常哨兵值处理。
     *
     * lastKnownMs 只允许来自同一首歌曲的同次播放。
     * 切歌时必须传 0，避免继承上一首时长。
     *
     * 建议接入 MusicPlayer.kt#playAtInternal、
     * onPlaybackStateChanged、startTicker。
     */
    fun durationMs(
        declaredSec: Int,
        observedMs: Long,
        lastKnownMs: Long = 0L
    ): Long {
        if (observedMs > 0L && observedMs < Long.MAX_VALUE) {
            return observedMs
        }

        if (lastKnownMs > 0L && lastKnownMs < Long.MAX_VALUE) {
            return lastKnownMs
        }

        return declaredSec.coerceAtLeast(0).toLong() * 1_000L
    }

    // ------------------------------------------------------------
    // 五、歌词输入审计
    // ------------------------------------------------------------

    /**
     * D-Y09 P0
     *
     * 治超长原文、多时间戳展开膨胀及异常歌词造成的内存压力。
     *
     * 返回可直接交给现有 LrcParser.parse / merge 的规范化 LRC。
     * 输出已经应用歌词文件的 offset，不能再次补加原 offset。
     * 用户设置中的歌词同步偏移仍由播放器独立处理。
     *
     * 防护阈值按 UTF-16 字符单元计算：
     * 原文最多 262144，单行最多 2048。
     * 单行最多 16 个数字时间标签。
     * 展开去重后最多 4096 行，输出预算最多 524288。
     *
     * 原文或总展开量超过预算时返回空串，允许走歌词回退流程。
     * 单行超长或标签过多时只丢弃问题行。
     *
     * 建议接入 MusicPlayer.kt#playAtInternal 的歌词合并位置。
     * 原文与翻译分别审计后，再传入 LrcParser.merge。
     * 如仓库提前调用 MusicLyric.hasTimedLines，也应在该判断前审计。
     */
    fun auditedLrc(
        raw: String?,
        durationMs: Long = 0L
    ): String {
        if (raw == null || raw.isEmpty()) return ""
        if (raw.length > MAX_LRC_INPUT) return ""

        val lines = raw.lineSequence()
            .filter { it.length in 1..MAX_LRC_LINE }
            .toList()

        if (lines.isEmpty()) return ""

        val offsetMs = globalOffsetMs(lines)

        val rows = mutableMapOf<Long, LinkedHashSet<String>>()

        var expandedLines = 0
        var expandedUnits = 0

        for (line in lines) {
            val tags = TIME_TAG.findAll(line)
                .take(MAX_TAGS_PER_LINE + 1)
                .map { it.value }
                .toList()

            if (tags.isEmpty()) continue
            if (tags.size > MAX_TAGS_PER_LINE) continue

            val withoutTime = TIME_TAG.replace(line, "")
            val withoutOffset = OFFSET_TAG.replace(withoutTime, "")
            val text = WORD_TAG.replace(withoutOffset, "").trim()

            // 标签移除后意外拼成新的控制标签时舍弃该行，
            // 避免下游解析器再次解释时间或 offset。
            if (TIME_TAG.containsMatchIn(text)) continue
            if (OFFSET_TAG.containsMatchIn(text)) continue

            for (tag in tags) {
                val timeMs = stampMs(
                    tag = tag,
                    offsetMs = offsetMs,
                    durationMs = durationMs
                ) ?: continue

                val bucket = rows.getOrPut(timeMs) {
                    LinkedHashSet<String>()
                }

                if (!bucket.add(text)) continue

                expandedLines++

                // 最长规范时间标签占 12 个字符，另计一个换行符。
                expandedUnits += text.length + 13

                if (
                    expandedLines > MAX_EXPANDED_LINES ||
                    expandedUnits > MAX_LRC_OUTPUT
                ) {
                    return ""
                }
            }
        }

        return renderLrc(rows)
    }

    /**
     * D-Y10 P0
     *
     * 治负时间戳、秒数达到 60、四位及以上分钟、
     * 非法小数精度和歌曲结束后仍有歌词。
     *
     * 支持 [m:ss]、[mm:ss.xx]、[mmm:ss:xxx]。
     * 一位小数按百毫秒，两位按十毫秒，三位按毫秒。
     *
     * offset 生效后落到零点之前的行直接丢弃，
     * 避免大量负时间行同时挤在 0ms。
     *
     * 已知正时长时采用 [0, durationMs) 播放区间。
     * 未知时长时使用现有三位分钟格式能表达的最大范围。
     */
    private fun stampMs(
        tag: String,
        offsetMs: Long,
        durationMs: Long
    ): Long? {
        val match = VALID_TIME_TAG.matchEntire(tag) ?: return null
        val groups = match.groupValues

        val minutes = groups[1].toLongOrNull() ?: return null
        val seconds = groups[2].toLongOrNull() ?: return null

        val fraction = groups[3]
            .padEnd(3, '0')
            .toLongOrNull() ?: return null

        val timeMs =
            (minutes * 60L + seconds) * 1_000L + fraction + offsetMs

        if (timeMs !in 0L until MAX_LRC_TIME_EXCLUSIVE) {
            return null
        }

        if (durationMs > 0L && timeMs >= durationMs) {
            return null
        }

        return timeMs
    }

    /**
     * D-Y11 P1
     *
     * 治 offset 写在歌词末尾、重复出现及极大数字造成的整体偏移。
     *
     * 全文采用最后一个可解析的 offset。
     * 超出 Long 范围的声明忽略，不覆盖此前有效声明。
     * 与现有 LrcParser 的偏移上限保持一致，限制在正负 60 秒。
     */
    private fun globalOffsetMs(
        lines: List<String>
    ): Long {
        var result = 0L

        for (line in lines) {
            for (match in OFFSET_TAG.findAll(line)) {
                val value = match.groupValues[1]
                    .toLongOrNull() ?: continue

                result = value.coerceIn(
                    -MAX_LRC_OFFSET_MS,
                    MAX_LRC_OFFSET_MS
                )
            }
        }

        return result
    }

    /**
     * D-Y12 P1
     *
     * 治歌词时间乱序、完全重复行及同刻空行覆盖有效正文。
     *
     * 时间升序输出。
     * 同一时间的不同正文按首次出现顺序保留。
     * 同刻存在正文时删除空行，纯空行时间点保留一条间奏。
     */
    private fun renderLrc(
        rows: Map<Long, Set<String>>
    ): String = buildString {
        for (timeMs in rows.keys.sorted()) {
            val texts = rows.getValue(timeMs)

            val minutes = (timeMs / 60_000L)
                .toString()
                .padStart(2, '0')

            val seconds = ((timeMs / 1_000L) % 60L)
                .toString()
                .padStart(2, '0')

            val fraction = (timeMs % 1_000L)
                .toString()
                .padStart(3, '0')

            val prefix = "[$minutes:$seconds.$fraction]"

            for (text in texts) {
                if (text.isEmpty() && texts.size > 1) continue

                if (isNotEmpty()) append('\n')

                append(prefix)
                append(text)
            }
        }
    }

    // ------------------------------------------------------------
    // 六、音质声明审计
    // ------------------------------------------------------------

    /**
     * D-Y13 P1
     *
     * 治平台音质声明大小写及 24bit 别名不一致。
     *
     * 白名单与给定 MusicQuality.RANK 中的可识别档位对应。
     * 不计算排名、不选择音质、不生成降档链。
     * 未知声明返回 null，禁止猜测其音质等级。
     */
    private fun qualityId(
        token: String
    ): String? {
        return when (val id = token.lowercase()) {
            "24bit", "flac24", "24-bit" -> "flac24bit"

            "128k",
            "192k",
            "320k",
            "flac",
            "flac24bit",
            "hires",
            "atmos",
            "atmos_plus",
            "master",
            "dolby",
            "spatial" -> id

            else -> null
        }
    }

    /**
     * D-Y14 P0
     *
     * 治未知音质全部过滤后变成空列表，
     * 触发现有 downgradeChain 的默认档位探测。
     *
     * 返回值具有三种明确语义：
     *
     * 空 Map    插件确实没有声明音质。
     * null      插件提供了声明，但没有任何可识别档位。
     * 非空 Map  规范档位到插件首次有效原始拼写的映射。
     *
     * 同一规范档位保留首次声明的大小写及别名，
     * 便于区分大小写的插件按原始 token 请求。
     *
     * 建议接入 MusicRepository.kt#mediaSource。
     * 返回 null 时应提示音质声明无法识别，不能转为空列表。
     * 非空时可将 keys.toList() 交给现有 MusicQuality.pick。
     * 实际请求仍须通过公开免费权限检查。
     */
    fun qualityTokens(
        declared: List<String?>
    ): Map<String, String>? {
        if (declared.isEmpty()) return emptyMap()

        val result = mutableMapOf<String, String>()

        for (raw in declared) {
            if (raw == null) continue
            if (raw.length > MAX_QUALITY_TOKEN) continue

            val token = raw.trim()

            if (token.isEmpty()) continue

            val id = qualityId(token) ?: continue

            if (id !in result) {
                result[id] = token
            }
        }

        return result.takeIf { it.isNotEmpty() }
    }

    // ------------------------------------------------------------
    // 七、搜索与歌单名称
    // ------------------------------------------------------------

    /**
     * D-Y15 P1
     *
     * 治全角空格、NBSP、零宽空格、BOM、换行、制表符
     * 混入搜索词及歌单名称导致空搜或视觉同名。
     *
     * 连续分隔字符折叠为一个普通空格。
     * 不改变文字大小写、标点和正常 Emoji 连接符。
     */
    private fun foldSpaces(
        value: String
    ): String = buildString {
        var pendingSpace = false

        for (char in value) {
            val separator =
                char.isWhitespace() ||
                    char.isISOControl() ||
                    char == '\u3000' ||
                    char == '\u00A0' ||
                    char == '\u200B' ||
                    char == '\uFEFF'

            if (separator) {
                pendingSpace = isNotEmpty()
                continue
            }

            if (pendingSpace) {
                append(' ')
                pendingSpace = false
            }

            append(char)
        }
    }

    /**
     * D-Y16 P1
     *
     * 治自建歌单同名覆盖、大小写重名及编辑自身时被迫改名。
     *
     * 搜索时仅传 raw，返回规整后的关键词。
     * 自建歌单创建时传入 playlistTitlesById。
     * 重命名时额外传入 editingId，排除自身记录。
     *
     * 冲突时依次追加 （2）、（3）、（4） 等后缀。
     * 对空白输入、过长输入、追加后缀后超限的名称返回 null。
     * 采用拒绝超长输入的策略，避免截断代理对或误合并搜索词。
     *
     * 建议接入 MusicAuditRules.kt#libraryText 作为共同输入入口，
     * 分别在调用脚本 search 前、创建或重命名自建歌单写库前调用。
     * 歌单实际更新必须按稳定 id 执行，不能按标题覆盖。
     *
     * 并发创建时，名称校验与写库须处于同一串行区间。
     */
    fun libraryText(
        raw: String?,
        playlistTitlesById: Map<String, String> = emptyMap(),
        editingId: String? = null
    ): String? {
        if (raw == null || raw.length > MAX_LIBRARY_INPUT) {
            return null
        }

        val base = foldSpaces(raw)

        if (base.length !in 1..MAX_LIBRARY_TEXT) {
            return null
        }

        if (playlistTitlesById.isEmpty()) {
            return base
        }

        val occupied = HashSet<String>()

        for ((id, title) in playlistTitlesById) {
            if (id == editingId) continue

            occupied.add(foldSpaces(title).lowercase())
        }

        if (base.lowercase() !in occupied) {
            return base
        }

        var number = 2L

        while (true) {
            val suffix = "（$number）"

            if (base.length + suffix.length > MAX_LIBRARY_TEXT) {
                return null
            }

            val candidate = base + suffix

            if (candidate.lowercase() !in occupied) {
                return candidate
            }

            number++
        }
    }

    // ------------------------------------------------------------
    // 八、封面与播放地址
    // ------------------------------------------------------------

    /**
     * D-Y17 P0
     *
     * 治空 URL、非网络协议、空主机、异常端口、
     * 内嵌控制字符及用户信息形式的地址误入候选链。
     *
     * 采用保守的 HTTP/HTTPS 主机名语法检查。
     * 支持普通 ASCII 域名及 IPv4 形式的主机部分。
     * 不接受 IPv6 字面量或未经 ASCII 编码的国际化域名。
     *
     * 协议与主机名转为小写，去掉默认端口及 fragment。
     * 保留路径、查询参数的大小写及原始转义。
     *
     * 本规则只审计地址文本格式，不证明地址可访问，
     * 也不能证明内容授权状态或替代网络层的地址校验。
     */
    private fun webUrl(
        raw: String?
    ): String? {
        if (raw == null || raw.length !in 1..MAX_URL_LENGTH) {
            return null
        }

        val value = raw.trim()

        if (value.isEmpty()) return null

        if (
            value.any {
                it.isWhitespace() ||
                    it.isISOControl() ||
                    it == '\\' ||
                    it == '\u200B' ||
                    it == '\uFEFF'
            }
        ) {
            return null
        }

        val groups = WEB_URL.matchEntire(value)
            ?.groupValues ?: return null

        val scheme = groups[1].lowercase()
        val host = groups[2].lowercase()

        if (host.length !in 1..253) return null

        if (
            host.split('.').any { label ->
                label.isEmpty() ||
                    label.length > 63 ||
                    label.startsWith("-") ||
                    label.endsWith("-")
            }
        ) {
            return null
        }

        val port = groups[3].toIntOrNull()

        if (port != null && port !in 1..65_535) {
            return null
        }

        val portPart = when {
            port == null -> ""
            scheme == "http" && port == 80 -> ""
            scheme == "https" && port == 443 -> ""
            else -> ":$port"
        }

        val suffix = groups[4].substringBefore('#')

        return "$scheme://$host$portPart$suffix"
    }

    /**
     * D-Y18 P1
     *
     * 治插件返回 null、空封面、重复图片，
     * 以及异步补图完成后重新引入先前加载失败的图片。
     *
     * incoming 为本次补图结果，existing 为当前候选链。
     * failed 为当前歌曲、当前播放轮次确认失败的封面地址。
     *
     * 优先保留新候选，再补充旧候选。
     * URL 规整后按首次出现顺序去重。
     * 候选全部失效时返回空列表，由界面显示占位图。
     *
     * 建议接入 MusicPlayer.kt#playAtInternal 的封面合并分支，
     * 以及 MusicPlayer.kt#onCoverFailed。
     *
     * 进入本函数前仍须核对歌曲 key 和播放代次。
     * 非空结果才允许回写本地封面。
     */
    fun coverCandidates(
        incoming: List<String?>,
        existing: List<String?>,
        failed: Set<String>
    ): List<String> {
        val blocked = failed.mapNotNullTo(HashSet<String>()) {
            webUrl(it)
        }

        val result = LinkedHashSet<String>()

        for (batch in listOf(incoming, existing)) {
            for (raw in batch) {
                val url = webUrl(raw) ?: continue

                if (url !in blocked) {
                    result.add(url)
                }
            }
        }

        return result.toList()
    }

    /**
     * D-Y19 P0
     *
     * 治非用户自备脚本、公开免费状态不明、付费或会员限制，
     * 以及插件未返回播放地址却继续创建媒体请求。
     *
     * 返回 null 表示本轮检查通过。
     * 返回非空字符串表示禁止交给播放器，并可直接用于用户提示。
     *
     * userProvidedScript 必须来自可信的本地导入记录。
     * verifiedPublicFree 必须来自经过确认的公开免费状态。
     * restricted 汇总付费、会员及其他播放权限限制。
     * 权限未知时保守拦截，不能根据 URL 是否可访问推断授权。
     *
     * 建议接入 MusicRepository.kt#mediaSource 的候选校验位置，
     * 并在 MusicPlayer.kt#playAtInternal 创建媒体项前复核。
     *
     * 脚本来源及权限检查也应在执行取链请求前完成。
     * 权益拦截不得通过换源或降档继续尝试受限内容。
     * 检查通过后使用 url.trim()，保留原始路径和查询参数。
     */
    fun mediaBlockReason(
        userProvidedScript: Boolean,
        verifiedPublicFree: Boolean?,
        restricted: Boolean?,
        url: String?
    ): String? {
        return when {
            !userProvidedScript ->
                "仅支持用户自行导入的音源脚本"

            restricted == true ->
                "该内容存在付费或会员限制，暂不支持播放"

            restricted == null || verifiedPublicFree != true ->
                "未能确认该内容公开免费，已停止播放请求"

            url.isNullOrBlank() ->
                "音源未返回播放地址，请选择其他公开免费内容"

            webUrl(url) == null ->
                "音源返回的播放地址格式无效"

            else -> null
        }
    }

    // ------------------------------------------------------------
    // 九、睡眠定时
    // ------------------------------------------------------------

    /**
     * D-Y20 P1
     *
     * 治 23:59 设置次日 00:10 时计算出负时间。
     *
     * 参数均为本地当天零点起的毫秒数，合法范围为 [0, 86400000)。
     * 目标早于设置时刻时视为次日。
     * 目标恰好等于设置时刻时立即到期。
     *
     * 使用固定 24 小时日内间隔语义。
     * 涉及夏令时或指定历法日期时，应由调用方先完成日期换算。
     */
    private fun delayWithinDayMs(
        armedMsOfDay: Long,
        targetMsOfDay: Long
    ): Long? {
        if (armedMsOfDay !in 0L until DAY_MS) {
            return null
        }

        if (targetMsOfDay !in 0L until DAY_MS) {
            return null
        }

        return if (targetMsOfDay >= armedMsOfDay) {
            targetMsOfDay - armedMsOfDay
        } else {
            DAY_MS - armedMsOfDay + targetMsOfDay
        }
    }

    /**
     * D-Y21 P0
     *
     * 治睡眠定时设置后修改系统时间造成提前或延迟暂停，
     * 以及取消、重设后旧定时回调误暂停新播放。
     *
     * armedMsOfDay 与 targetMsOfDay 在设置定时时捕获一次。
     * armedElapsedMs 与 nowElapsedMs 必须来自同一单调时钟，
     * 且该时钟应计入设备休眠时间。
     *
     * timerId 为本任务代次，activeTimerId 为当前有效任务代次。
     * 每次重新设置须使用新代次，取消时 activeTimerId 置 null。
     *
     * 返回 null 表示任务失效、已取消或时间参数非法。
     * 返回 0 表示应立即执行暂停。
     * 返回正值表示剩余等待毫秒数。
     *
     * 建议由独立睡眠定时任务调用本函数，
     * 到期时在同一串行区间核对并消费 timerId，
     * 然后调用 MusicPlayer.kt#pause。
     * MusicPlayer.kt#stop、release 时使原定时任务失效。
     *
     * 不依赖 startTicker，因为播放器暂停或缓冲时 ticker 可能停止。
     */
    fun sleepRemainingMs(
        timerId: Long,
        activeTimerId: Long?,
        armedMsOfDay: Long,
        targetMsOfDay: Long,
        armedElapsedMs: Long,
        nowElapsedMs: Long
    ): Long? {
        if (timerId < 0L || timerId != activeTimerId) {
            return null
        }

        if (
            armedElapsedMs < 0L ||
            nowElapsedMs < armedElapsedMs
        ) {
            return null
        }

        val delayMs = delayWithinDayMs(
            armedMsOfDay,
            targetMsOfDay
        ) ?: return null

        // 先计算已过去时间，避免 armedElapsedMs + delayMs 溢出。
        val elapsedMs = nowElapsedMs - armedElapsedMs

        return (delayMs - elapsedMs).coerceAtLeast(0L)
    }
}
