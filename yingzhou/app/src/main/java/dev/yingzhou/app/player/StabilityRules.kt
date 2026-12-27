package dev.yingzhou.app.player

// 作者：无聊
/**
 * 稳定性纯逻辑（2026-12-18 审计）：播放自动恢复决策、弹幕静默口径、
 * 不可信弹幕时间/请求头校验、有界记忆表。无 Android 依赖，可单测。
 *
 * 背景真问题：旧恢复逻辑只以「错误文本 + 集身份」为 effect 键。
 * 取址重试失败后 session.error 文本不变、身份不变，effect 不再重跑，
 * recoveryNotice 永久停在「正在自动重试…」，且它非空时诊断遮罩被压住，
 * 用户既看不到失败原因也没有重试/换线按钮（无限重试假象 + 弹窗挡路）。
 * 决策抽到这里后，调用方必须把 resolving 也纳入 effect 键，
 * resolving 翻转即重跑决策，GIVE_UP 时清提示让诊断浮出。
 */
object PlaybackRecoveryRules {
    enum class Action { NO_ACTION, WAIT, RETRY_SAME_LINE, SWITCH_LINE, GIVE_UP }

    /** 同线自动重取址次数（签名过期/瞬时断网）。 */
    const val MAX_SAME_LINE_RETRIES = 1

    /** 自动换线最多条数，已试坏线不重复试（由调用方维护 tried 集合）。 */
    const val MAX_LINE_SWITCHES = 3

    /** 恢复记忆表上限：长看多集不无限涨（每集一条 attempt/tried）。 */
    const val MAX_REMEMBERED_EPISODES = 32

    /**
     * @param attempt 本集已执行的自动恢复步数（0=还没恢复过）。
     * 任何输入下步数都有界：attempt 超过 1+3 必 GIVE_UP，不存在无限重试。
     */
    fun decide(
        attempt: Int,
        resolving: Boolean,
        hasProblem: Boolean,
        autoSwitchSource: Boolean,
        hasAlternativeLine: Boolean,
    ): Action = when {
        !hasProblem -> Action.NO_ACTION
        resolving -> Action.WAIT
        attempt < MAX_SAME_LINE_RETRIES -> Action.RETRY_SAME_LINE
        attempt < MAX_SAME_LINE_RETRIES + MAX_LINE_SWITCHES &&
            autoSwitchSource && hasAlternativeLine -> Action.SWITCH_LINE
        else -> Action.GIVE_UP
    }

    /** 恢复动作前等待（给瞬时故障留喘息，也避免失败风暴连打源站）。 */
    fun delayMs(action: Action): Long = when (action) {
        Action.RETRY_SAME_LINE -> 1_200L
        Action.SWITCH_LINE -> 800L
        else -> 0L
    }

    /** NO_ACTION/GIVE_UP 必须清掉「正在自动重试」提示，否则诊断被永久压住。 */
    fun shouldClearNotice(action: Action): Boolean =
        action == Action.NO_ACTION || action == Action.GIVE_UP

    /** 按插入序淘汰最旧条目，把记忆表压回上限内（LinkedHashMap 语义）。 */
    fun <K, V> trimEldest(map: MutableMap<K, V>, limit: Int = MAX_REMEMBERED_EPISODES) {
        if (limit <= 0) {
            map.clear()
            return
        }
        while (map.size > limit) {
            val eldest = map.keys.firstOrNull() ?: break
            map.remove(eldest)
        }
    }
}

/**
 * 弹幕静默口径：弹幕是锦上添花，匹配不到/未配置/加载失败一律静默，
 * 只在功能面板里留一行状态，绝不弹窗、不进播放反馈条、不挡播放。
 * （核查结论：TMDB 详情「未匹配」是详情页内联卡，弹幕状态只在功能面板；
 * 播放页底部条是播放失败/下一集/磁力状态，与弹幕无关。）
 */
object DanmakuStabilityRules {
    /** 来源弹幕整链预算：超时放弃弹幕，播放不受影响。 */
    const val SOURCE_BUDGET_MS = 30_000L

    /** 弹幕服务匹配整链预算（候选查询 + 最多 3 条候选拉取共享）。
     *  31 回归修复：12s 太紧，本机 danmu-api 首次匹配要现查上游源，
     *  常超 12s 被静默超时吞掉表现为「弹幕播放不了」；放宽到 45s，
     *  弹幕迟到仍可上屏，不挡播放。 */
    const val SERVICE_BUDGET_MS = 45_000L

    /**
     * 自动加载单轮预算（GoodBoy 思路）：放宽到 18s 给本机 danmu-api
     * 首次现查上游留时间，又不让一轮挂死几十秒；失败后按
     * [AUTO_RETRY_DELAYS_MS] 再试三轮，后轮多半命中上游缓存。
     * 手动重载不走此预算，仍用上面的整链全预算。首帧让路在调用方
     * （等首帧/READY 再拉），预算放宽不抢首帧。
     */
    const val AUTO_BUDGET_MS = 18_000L

    /** 自动加载失败后的重试间隔：3s / 8s / 20s 共三轮，之后静默放弃。 */
    val AUTO_RETRY_DELAYS_MS: List<Long> = listOf(3_000L, 8_000L, 20_000L)

    /** 第 [retryIndex] 轮重试（0 起）前等待；超出三轮返回 null 表示不再重试。 */
    fun autoRetryDelayMs(retryIndex: Int): Long? = AUTO_RETRY_DELAYS_MS.getOrNull(retryIndex)

    /**
     * 是否值得自动重试：已加载到（过滤前）或根本没可重试的来源
     * （无来源弹幕且聚合关/未配置服务）时不重试——重试也不会变出配置。
     * 判定看过滤前结果，防用户过滤规则把弹幕滤空被误判加载失败反复重搜。
     */
    fun shouldAutoRetry(
        retryIndex: Int,
        loadedEmpty: Boolean,
        hasSourceDanmaku: Boolean,
        aggregateEnabled: Boolean,
        hasServiceBase: Boolean,
    ): Boolean = loadedEmpty && autoRetryDelayMs(retryIndex) != null &&
        (hasSourceDanmaku || (aggregateEnabled && hasServiceBase))

    /** 起点宽容：源站弹幕时间略早于 0（片头对齐误差）时钳到 0 而不是丢弃。 */
    const val START_TOLERANCE_MS = 2_000L

    /** 单条弹幕时间上限（12 小时）：超限视为脏数据丢弃。 */
    const val MAX_TIME_MS = 12L * 3_600_000L

    /** 弹幕相关状态永不以弹窗/遮罩形式出现。 */
    fun surfaceAsPopup(status: String): Boolean = false

    /** 秒（Double，可能 NaN/Infinity/负数/天文数字）→ 合法毫秒或 null。
     *  起点 2 秒宽容：[-2s, 0) 钳到 0（对齐误差），更早仍是脏数据。 */
    fun validTimeMs(seconds: Double): Long? {
        if (!seconds.isFinite()) return null
        val ms = (seconds * 1000.0).toLong()
        return validTimeMsValue(ms)
    }

    /** 已是毫秒的时间值校验（progress 字段可能为 Long.MAX_VALUE 等脏值）。
     *  同样带起点 2 秒宽容：[-2000, 0) 钳到 0。 */
    fun validTimeMsValue(ms: Long): Long? = when {
        ms in -START_TOLERANCE_MS until 0L -> 0L
        ms in 0..MAX_TIME_MS -> ms
        else -> null
    }

    /**
     * 请求头白名单校验：源站给的 header 名/值不可信，
     * 含 CRLF/冒号/空格的名会让 OkHttp 抛 IllegalArgumentException，
     * 含 CRLF 的值有请求走私风险，一律丢弃该头而不是整链失败。
     */
    fun headerAllowed(name: String, value: String): Boolean {
        if (name.isEmpty() || name.length > 128) return false
        if (!name.all { it in HEADER_NAME_CHARS }) return false
        return value.none { it == '\r' || it == '\n' || it == '\u0000' }
    }

    private val HEADER_NAME_CHARS: Set<Char> =
        (('a'..'z') + ('A'..'Z') + ('0'..'9') + "!#$%&'*+-.^_`|~".toList()).toSet()
}

/**
 * 内核自动回退链（优化23 稳定性，清单30 修订）：解码/格式类错误换内核
 * 可能解开（Exo 解不了的编码 IJK/MPV 常能解，反之亦然），网络/HTTP/DRM
 * 类换内核无用、归线路恢复管，不在此抢。无错误事件的卡死由
 * [KernelWatchdogRules] 在内核层转成 ERROR_CODE_TIMEOUT 再进本链。
 *
 * 链有界：同一集每个内核最多试一次（调用方维护 tried 集合，
 * 手动选集清零）。清单30 起手动切到的内核失败也给自动出路：
 * IJK/MPV 失败先一键式自动回 Exo、再试另一个核，不再把用户停在
 * 手动核的失败页上（旧口径「尊重手动选择不擅自再切」已废止，
 * 真机反馈即是切 IJK 失败后无路可走）。回退全程有 Toast 明示，
 * 链尽头才发布原错误，播放页同线重试/换线恢复照常接手，不静默。
 */
object KernelFallbackRules {
    /** 全部内核 id（优化40：以内核插件注册表声明为单源）。 */
    val ALL: List<String> =
        dev.yingzhou.app.plugin.KernelPlugins.DECLARATIONS.map { it.kernelId }

    private val KERNEL_CLASS_ERRORS = setOf(
        // 看门狗超时（prepare 卡住/黑屏无首帧/缓冲停滞且无 onError）：
        // 换内核可能解开，进回退链；纯网络超时由 IJK 映射为
        // IO_NETWORK_CONNECTION_TIMEOUT，不走这里，不抢线路恢复。
        "ERROR_CODE_TIMEOUT",
        "ERROR_CODE_DECODER_INIT_FAILED",
        "ERROR_CODE_DECODER_QUERY_FAILED",
        "ERROR_CODE_DECODING_FAILED",
        "ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES",
        "ERROR_CODE_DECODING_FORMAT_UNSUPPORTED",
        "ERROR_CODE_AUDIO_TRACK_INIT_FAILED",
        "ERROR_CODE_AUDIO_TRACK_WRITE_FAILED",
        "ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED",
        "ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED",
        "ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED",
    )

    fun isKernelClassError(errorCodeName: String): Boolean =
        errorCodeName in KERNEL_CLASS_ERRORS

    /**
     * 下一个可试内核：Exo 失败先 IJK（兼容面广）再 MPV；
     * IJK/MPV 失败先回 Exo（起播与系统解码最稳）再另一个。
     * 已试过/不可用（库未就绪）跳过；无可试返回 null 表示链尽头。
     */
    fun nextKernel(currentId: String, tried: Set<String>, available: Set<String>): String? =
        // 优化40：回退链走内核插件注册表；available 由调用方喂
        // 「可用且启用」集，停用的内核插件不进链（注册表内再过滤一遍）。
        dev.yingzhou.app.plugin.KernelPlugins.fallbackChain(
            currentId, emptySet(), available, tried).firstOrNull()

    /**
     * 是否启动/继续自动回退。
     * @param currentId 当前失败内核；[preferredId] 用户首选（保留参数
     * 供调用方签名兼容与日志口径，清单30 起不再作闸门：手动切核、
     * 杜比自动切核、设置改首选后当前核与首选不一致，失败都同样给
     * 自动回退出路，IJK/MPV 先回 Exo）；
     * @param viaFallback 本集当前内核是否由自动回退到达（同上，
     * 不再作闸门；第三跳 Exo→IJK→MPV 只受 tried 有界约束，
     * 第二跳失败时 decide(current=ijk, tried={exo,ijk}) 直达 mpv，
     * 经 rollback 恢复 Exo 后 Exo 再报错同样直达 mpv）；
     * @param tried 本集已试内核（含当前）；[available] 本机可用内核。
     */
    fun decide(
        errorCodeName: String,
        currentId: String,
        preferredId: String,
        viaFallback: Boolean,
        tried: Set<String>,
        available: Set<String>,
    ): String? {
        if (!isKernelClassError(errorCodeName)) return null
        return nextKernel(currentId, tried + currentId, available)
    }

    fun displayName(id: String): String =
        dev.yingzhou.app.plugin.KernelPlugins.displayName(id)
}

/**
 * 断网恢复自动重试（优化23 稳定性）：网络类错误先同线即时重试一次
 * （PlaybackService 既有）；仍失败或确证离线时武装一次性网络恢复监听，
 * 网络回来自动同集同位重试一次。等待有界、只触发一次、用户已暂停/
 * 已切集/已手动重试成功则不触发——绝不自己出声、绝不无限重试。
 * 失败全程有具体提示（武装时与恢复时各 Toast 一次，错误诊断照常发布）。
 */
object NetworkRecoveryRules {
    /** 武装后最长等待：超过视为用户已离开本集，注销监听。 */
    const val ARM_TIMEOUT_MS = 5 * 60_000L

    /** 网络恢复后稍等再重试，给 DNS/路由就绪留时间。 */
    const val REGAIN_DELAY_MS = 800L

    private val NETWORK_ERRORS = setOf(
        "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
        "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT",
    )

    fun isNetworkError(errorCodeName: String): Boolean =
        errorCodeName in NETWORK_ERRORS

    /**
     * 错误发生时下一步：确证离线时即时重试必失败，直接武装等恢复；
     * 在线瞬时故障先即时重试一次，第二次仍网络错才武装。
     */
    enum class Next { IMMEDIATE_RETRY, ARM_REGAIN, NONE }

    fun next(errorCodeName: String, offline: Boolean, immediateRetried: Boolean): Next = when {
        !isNetworkError(errorCodeName) -> Next.NONE
        // 确证离线（含即时重试期间掉网）：等网络恢复再重试。
        offline -> Next.ARM_REGAIN
        !immediateRetried -> Next.IMMEDIATE_RETRY
        // 在线仍连不上多半是源站问题，归播放页重试/换线恢复，不在此空等。
        else -> Next.NONE
    }

    /**
     * 网络恢复回调触发时是否真重试：同集、用户没暂停、仍有错误、
     * 服务未销毁/不在换核过渡/未定时暂停，全部满足才重试。
     */
    fun shouldFire(
        sameEpisode: Boolean,
        playWhenReady: Boolean,
        hasError: Boolean,
        destroyed: Boolean,
        transitioning: Boolean,
        sleepExpired: Boolean,
    ): Boolean = sameEpisode && playWhenReady && hasError &&
        !destroyed && !transitioning && !sleepExpired
}

/**
 * IJK onError 的 what/extra 分映射（清单30 根因6）：旧版一律映射
 * DECODER_INIT_FAILED，网络/TLS/HTTP 失败被误标解码、网络恢复与
 * 换线恢复永远轮不到、诊断日志还丢 what/extra 原文。
 *
 * what 取 IMediaPlayer 常量口径（与 Android MediaPlayer 同值）：
 * 1=UNKNOWN、100=SERVER_DIED、200=NOT_VALID_FOR_PROGRESSIVE_PLAYBACK。
 * extra 既有 MediaPlayer 的 -1004/-1007/-1010/-110，也可能透传
 * FFmpeg AVERROR（负的 MKTAG，如 HTTP_NOT_FOUND=-875574520）与
 * errno 负值（-104 连接重置等）。映射只决定错误类与处置路线，
 * what/extra 原文由调用方写 trace/AppLog 与错误文案，不在此丢弃。
 */
object IjkErrorRules {
    enum class Category { NETWORK, HTTP, CONTAINER, DECODER, UNKNOWN }

    data class Mapped(
        val errorCodeName: String,
        val category: Category,
        /** 硬解在用时是否值得先关 mediacodec 软解重试一档再上抛。 */
        val softRetryEligible: Boolean,
    )

    // IMediaPlayer what 值。
    private const val WHAT_UNKNOWN = 1
    private const val WHAT_SERVER_DIED = 100
    private const val WHAT_NOT_VALID_FOR_PROGRESSIVE = 200

    // MediaPlayer extra 值。
    private const val EXTRA_IO = -1004
    private const val EXTRA_MALFORMED = -1007
    private const val EXTRA_UNSUPPORTED = -1010
    private const val EXTRA_TIMED_OUT = -110

    // FFmpeg AVERROR（MKTAG 负值，3.4 起稳定）。
    private const val AVERROR_INVALIDDATA = -1094995529
    private const val AVERROR_EOF = -541478725
    private const val AVERROR_DECODER_NOT_FOUND = -1128613112
    private const val AVERROR_DEMUXER_NOT_FOUND = -1296385272
    private const val AVERROR_PROTOCOL_NOT_FOUND = -1330794744
    private const val AVERROR_STREAM_NOT_FOUND = -1381258232
    private const val AVERROR_HTTP_BAD_REQUEST = -808465656
    private const val AVERROR_HTTP_UNAUTHORIZED = -825242872
    private const val AVERROR_HTTP_FORBIDDEN = -858797304
    private const val AVERROR_HTTP_NOT_FOUND = -875574520
    private const val AVERROR_HTTP_OTHER_4XX = -883959544
    private const val AVERROR_HTTP_SERVER_ERROR = -1007088672

    private val HTTP_EXTRAS = setOf(
        AVERROR_HTTP_BAD_REQUEST, AVERROR_HTTP_UNAUTHORIZED,
        AVERROR_HTTP_FORBIDDEN, AVERROR_HTTP_NOT_FOUND,
        AVERROR_HTTP_OTHER_4XX, AVERROR_HTTP_SERVER_ERROR,
    )

    // errno 负值：连接类归网络恢复，软解重试无用。
    private val NETWORK_ERRNOS = setOf(
        -5,   // EIO
        -32,  // EPIPE
        -101, // ENETUNREACH
        -104, // ECONNRESET
        -111, // ECONNREFUSED
    )

    fun map(what: Int, extra: Int): Mapped = when {
        what == WHAT_SERVER_DIED -> Mapped(
            "ERROR_CODE_DECODING_FAILED", Category.DECODER, softRetryEligible = true)
        what == WHAT_NOT_VALID_FOR_PROGRESSIVE -> Mapped(
            "ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED", Category.CONTAINER,
            softRetryEligible = false)
        extra == EXTRA_TIMED_OUT -> Mapped(
            "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT", Category.NETWORK,
            softRetryEligible = false)
        extra == EXTRA_IO || extra in NETWORK_ERRNOS -> Mapped(
            "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED", Category.NETWORK,
            softRetryEligible = false)
        extra in HTTP_EXTRAS -> Mapped(
            "ERROR_CODE_IO_BAD_HTTP_STATUS", Category.HTTP,
            softRetryEligible = false)
        extra == -2 -> Mapped( // ENOENT：地址/文件不存在
            "ERROR_CODE_IO_FILE_NOT_FOUND", Category.NETWORK,
            softRetryEligible = false)
        extra == -13 -> Mapped( // EACCES
            "ERROR_CODE_IO_NO_PERMISSION", Category.NETWORK,
            softRetryEligible = false)
        extra == AVERROR_EOF -> Mapped(
            "ERROR_CODE_IO_UNSPECIFIED", Category.NETWORK,
            softRetryEligible = false)
        // ijk 探测判畸形/不认容器多为老 FFmpeg 兼容面，映射为
        // CONTAINER_UNSUPPORTED 进内核回退链换核试（Exo 的
        // CONTAINER_MALFORMED 仍不进链，归换线恢复，两者不混）。
        extra == EXTRA_MALFORMED || extra == AVERROR_INVALIDDATA ||
            extra == AVERROR_DEMUXER_NOT_FOUND ||
            extra == AVERROR_PROTOCOL_NOT_FOUND ||
            extra == AVERROR_STREAM_NOT_FOUND -> Mapped(
            "ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED", Category.CONTAINER,
            softRetryEligible = false)
        extra == EXTRA_UNSUPPORTED || extra == AVERROR_DECODER_NOT_FOUND -> Mapped(
            "ERROR_CODE_DECODING_FORMAT_UNSUPPORTED", Category.DECODER,
            softRetryEligible = true)
        what == WHAT_UNKNOWN && extra == 0 -> Mapped(
            "ERROR_CODE_DECODER_INIT_FAILED", Category.UNKNOWN,
            softRetryEligible = true)
        // 未知 what/extra：保留旧行为进回退链（换核可能解开），
        // 原文在 trace 里，下轮真机日志可据此扩映射表。
        else -> Mapped(
            "ERROR_CODE_DECODING_FAILED", Category.UNKNOWN,
            softRetryEligible = true)
    }

    /** 软解重试一档的闩锁：硬解在用、类别值得、且本集还没重试过。 */
    fun shouldSoftRetry(mapped: Mapped, hardwareDecoding: Boolean, softRetried: Boolean): Boolean =
        mapped.softRetryEligible && hardwareDecoding && !softRetried
}

/**
 * 内核看门狗（清单30 根因1）：IJK 卡 prepare（一直缓冲）、prepared
 * 但不出画（黑屏/有声无画）、播放中缓冲停滞时往往不发 onError，
 * 旧链只挂 onPlayerError 就永远不回退。内核层周期 tick 用本规则
 * 判定，超时先软解重试一档（硬解嫌疑时）或转成内核类错误上抛，
 * 由既有回退链换核。纯逻辑，计时与状态采集在 IjkKernel。
 *
 * 计时口径：调用方只累计 playWhenReady 期间的时长（暂停冻结基准），
 * 暂停/切集/停止不处置。无 Surface 且位置在推进（后台听声/纯音频）
 * 不判黑屏；有 Surface 却无首帧，哪怕声音在走也判黑屏。
 */
object KernelWatchdogRules {
    /** 换核后等新 Surface 到达再 prepare 的上限，超时先无面起播
     *  （后台/纯音频不能无限等面），面迟到仍可中途绑定。 */
    const val SURFACE_WAIT_MS = 800L
    const val LIVE_SURFACE_WAIT_MS = 500L

    /** prepare 无 prepared 的超时（点播/直播/软解重试档）。 */
    const val PREPARE_TIMEOUT_MS = 15_000L
    const val LIVE_PREPARE_TIMEOUT_MS = 10_000L
    const val SOFT_PREPARE_TIMEOUT_MS = 10_000L

    /** prepared 后无首帧的黑屏超时。 */
    const val FIRST_FRAME_TIMEOUT_MS = 8_000L
    const val LIVE_FIRST_FRAME_TIMEOUT_MS = 6_000L

    /** 出过首帧后缓冲停滞（位置不推进）的超时；比起播档宽，
     *  弱网正常缓冲不误杀，处置是换核而非同核重试。 */
    const val BUFFERING_STALL_MS = 20_000L
    const val LIVE_BUFFERING_STALL_MS = 12_000L

    const val TICK_MS = 500L

    enum class Action { NONE, SOFT_RETRY, FAIL }
    enum class Reason { NONE, PREPARE_TIMEOUT, NO_FIRST_FRAME, BUFFERING_STALL }

    data class Verdict(val action: Action, val reason: Reason)

    private val NONE = Verdict(Action.NONE, Reason.NONE)

    fun surfaceWaitMs(live: Boolean): Long =
        if (live) LIVE_SURFACE_WAIT_MS else SURFACE_WAIT_MS

    fun prepareTimeoutMs(live: Boolean, softAttempt: Boolean): Long = when {
        softAttempt -> SOFT_PREPARE_TIMEOUT_MS
        live -> LIVE_PREPARE_TIMEOUT_MS
        else -> PREPARE_TIMEOUT_MS
    }

    fun firstFrameTimeoutMs(live: Boolean): Long =
        if (live) LIVE_FIRST_FRAME_TIMEOUT_MS else FIRST_FRAME_TIMEOUT_MS

    fun bufferingStallMs(live: Boolean): Long =
        if (live) LIVE_BUFFERING_STALL_MS else BUFFERING_STALL_MS

    /**
     * @param prepareElapsedMs 自 prepare 请求起累计（playWhenReady）时长，
     *  含等 Surface 的时间；[sincePreparedMs] prepared 后累计时长；
     * @param bufferingElapsedMs 当前一轮连续缓冲或位置停滞累计时长
     *  （调用方取两者较大值：缓冲事件可能缺失，位置停滞是兜底信号）；
     * @param positionAdvancing 近几秒位置是否在推进（调用方判定）。
     */
    fun decide(
        live: Boolean,
        playWhenReady: Boolean,
        prepared: Boolean,
        firstFrame: Boolean,
        buffering: Boolean,
        hasSurface: Boolean,
        prepareElapsedMs: Long,
        sincePreparedMs: Long,
        bufferingElapsedMs: Long,
        positionAdvancing: Boolean,
        hardwareDecoding: Boolean,
        softRetried: Boolean,
        softAttempt: Boolean,
    ): Verdict {
        if (!playWhenReady) return NONE
        val reason = when {
            !prepared && prepareElapsedMs >= prepareTimeoutMs(live, softAttempt) ->
                Reason.PREPARE_TIMEOUT
            prepared && !firstFrame && hasSurface &&
                sincePreparedMs >= firstFrameTimeoutMs(live) ->
                Reason.NO_FIRST_FRAME
            prepared && !firstFrame && !hasSurface && !positionAdvancing &&
                sincePreparedMs >= firstFrameTimeoutMs(live) ->
                Reason.NO_FIRST_FRAME
            // 缓冲事件缺失时位置停滞同样算停滞（buffering 仅作
            // 调用方日志口径，不作闸门，防无事件卡死漏检）。
            firstFrame && !positionAdvancing &&
                bufferingElapsedMs >= bufferingStallMs(live) ->
                Reason.BUFFERING_STALL
            else -> Reason.NONE
        }
        if (reason == Reason.NONE) return NONE
        // 硬解嫌疑（prepare 卡住/黑屏）先软解重试一档；播放中途
        // 缓冲停滞多为网络，同核重 prepare 无益，直接上抛换核。
        val soft = hardwareDecoding && !softRetried &&
            reason != Reason.BUFFERING_STALL
        return Verdict(if (soft) Action.SOFT_RETRY else Action.FAIL, reason)
    }
}

/**
 * MPV end-file 错误码分映射（mpv_error，libmpv client.h 稳定值）：
 * 旧版一律 DECODER_INIT_FAILED，格式/音频/视频输出失败与加载失败
 * 不分，诊断日志看不出是哪一层、软解重试也不敢做。映射只决定
 * 错误类与处置路线，原文码由调用方写 trace。
 * -13 LOADING_FAILED 含义含糊（网络/容器/权限都可能），保留旧行为
 * 进内核回退链（有界，链尽头播放页换线恢复照常接手）；
 * -17 UNKNOWN_FORMAT / -18 UNSUPPORTED 是容器/编码面，换核可能解开；
 * -14 AO_INIT / -15 VO_INIT 是输出层，硬解在用时先软解重试一档。
 */
object MpvErrorRules {
    data class Mapped(
        val errorCodeName: String,
        /** 硬解在用时是否值得先关 hwdec 软解重试一档再上抛。 */
        val softRetryEligible: Boolean,
    )

    fun map(error: Int): Mapped = when (error) {
        -14 -> Mapped("ERROR_CODE_AUDIO_TRACK_INIT_FAILED", softRetryEligible = true)
        -15 -> Mapped("ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED", softRetryEligible = true)
        -17, -18 -> Mapped(
            "ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED", softRetryEligible = false)
        -16 -> Mapped("ERROR_CODE_IO_FILE_NOT_FOUND", softRetryEligible = false)
        else -> Mapped("ERROR_CODE_DECODER_INIT_FAILED", softRetryEligible = true)
    }

    /** 软解重试一档的闩锁：硬解在用、类别值得、且本集还没重试过。 */
    fun shouldSoftRetry(mapped: Mapped, hardwareDecoding: Boolean, softRetried: Boolean): Boolean =
        mapped.softRetryEligible && hardwareDecoding && !softRetried
}
