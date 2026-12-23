package dev.yingzhou.app.diagnostics

import java.util.concurrent.atomic.AtomicLong

// 统一错误模型落地（统一错误模型规范-20261222 §1/§2/§3，优化28 登记缺失）。
// 五态契约：数据面任一时刻只处一态，禁止空列表冒充错误、转圈冒充终态。
// 本文件纯逻辑无 Android 依赖，单测可直接跑；呈现见 ui/UiErrorBlock.kt。

/** 页面级五态。已取消不算错误态（静默回上一态）。 */
enum class PageState { LOADING, CONTENT, PARTIAL, EMPTY, ERROR }

/** 真空四分型：每类主行动不同，禁止同一句「暂无数据」。 */
enum class EmptyKind(val title: String, val hint: String, val actionLabel: String) {
    NOT_CONFIGURED("还没有配置", "先添加接口或导入文件，这里就会有内容。", "去配置"),
    TRULY_EMPTY("这里还没有内容", "去发现页看看，有喜欢的再回来。", "去发现"),
    FILTERED("筛选后没有结果", "当前筛选条件太窄，清掉筛选再看。", "清筛选"),
    NO_MATCH("没有匹配到", "换个关键词，或检查名称有没有写错。", "换个词"),
}

/** 重试作用域：只重失败部分是默认，整页重试是最后手段。 */
enum class RetryScope { NONE, FAILED_ONLY, ALL, RECONFIGURE }

/**
 * 统一错误：code 稳定可查、kind 复用 HumanError 分类、scope 标作用域、
 * sourceName 只放脱敏后的源名/主机、traceId 关联日志供用户报障引用。
 * 文案三层：title 对象+结果 / detail 原因+范围+旧内容去向 / 主按钮 ≤6 字。
 */
data class UiError(
    val code: String,
    val kind: HumanError.Kind,
    val scope: String,
    val sourceName: String = "",
    val title: String,
    val detail: String = "",
    val retryable: Boolean = true,
    val retryScope: RetryScope = if (retryable) RetryScope.ALL else RetryScope.NONE,
    val traceId: String = UiErrors.newTraceId(),
) {
    /** 主行动文案：不可重试不给假重试键。 */
    val primaryActionLabel: String get() = when (retryScope) {
        RetryScope.FAILED_ONLY -> "重试失败部分"
        RetryScope.ALL -> "重试"
        RetryScope.RECONFIGURE -> "去配置"
        RetryScope.NONE -> ""
    }

    /** 记一条脱敏日志并返回自身，界面 traceId 与日志条目可对应。 */
    fun logged(): UiError {
        AppLog.record(
            "界面错误", "$scope · $code", level = "WARN",
            detail = listOf(sourceName, "trace=$traceId").filter { it.isNotBlank() }
                .joinToString(" · "),
        )
        return this
    }
}

object UiErrors {
    private val seq = AtomicLong(0)

    /** 短 traceId：时间低位 + 序号，用户口头报障能念、日志能 grep。 */
    fun newTraceId(nowMs: Long = System.currentTimeMillis()): String =
        "yz" + (nowMs and 0xFFFFF).toString(36) + "-" +
            (seq.incrementAndGet() and 0xFFF).toString(36)

    /** HumanError.Kind → 稳定错误码；HTTP 带状态码细分。 */
    fun codeOf(kind: HumanError.Kind, httpCode: Int? = null): String = when (kind) {
        HumanError.Kind.NETWORK -> "net.unreachable"
        HumanError.Kind.TIMEOUT -> "net.timeout"
        HumanError.Kind.DNS -> "net.dns"
        HumanError.Kind.TLS -> "net.tls"
        HumanError.Kind.HTTP -> "http.${httpCode ?: "error"}"
        HumanError.Kind.STORAGE -> "data.storage"
        HumanError.Kind.PERMISSION -> "perm.denied"
        HumanError.Kind.PARSE -> "parse.bad"
        HumanError.Kind.TOO_LARGE -> "data.too_large"
        HumanError.Kind.MEMORY -> "sys.memory"
        HumanError.Kind.CANCELLED -> "op.cancelled"
        HumanError.Kind.UNKNOWN -> "op.unknown"
    }

    /** 哪些 kind 值得重试：权限/损坏/过大重试多少次都一样，给配置出路。 */
    fun retryableOf(kind: HumanError.Kind, httpCode: Int? = null): Boolean = when (kind) {
        HumanError.Kind.NETWORK, HumanError.Kind.TIMEOUT, HumanError.Kind.DNS,
        HumanError.Kind.TLS, HumanError.Kind.MEMORY, HumanError.Kind.UNKNOWN -> true
        HumanError.Kind.HTTP -> httpCode == 429 || (httpCode ?: 0) >= 500
        HumanError.Kind.STORAGE, HumanError.Kind.PERMISSION, HumanError.Kind.PARSE,
        HumanError.Kind.TOO_LARGE, HumanError.Kind.CANCELLED -> false
    }

    fun fromThrowable(
        error: Throwable,
        scope: String,
        action: String,
        sourceName: String = "",
        partial: Boolean = false,
        hasOldContent: Boolean = false,
    ): UiError {
        val human = HumanError.humanize(error, action)
        val httpCode = Regex("""(?i)\bHTTP\s*([45]\d\d)\b""")
            .find(error.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        val retryable = retryableOf(human.kind, httpCode)
        val detail = buildString {
            append(human.hint)
            if (hasOldContent) append(if (isEmpty()) "" else "；").append("已保留上次内容")
        }
        return UiError(
            code = codeOf(human.kind, httpCode),
            kind = human.kind,
            scope = scope,
            sourceName = LogRedaction.text(sourceName, 40),
            title = HumanError.sanitize(human.title, action),
            detail = HumanError.sanitize(detail, ""),
            retryable = retryable,
            retryScope = when {
                partial && retryable -> RetryScope.FAILED_ONLY
                retryable -> RetryScope.ALL
                human.kind == HumanError.Kind.PERMISSION -> RetryScope.RECONFIGURE
                else -> RetryScope.NONE
            },
        )
    }

    /** 旧字符串错误迁移入口：已有的人话保留，裸文案换成带行动的说法。 */
    fun fromMessage(
        message: String,
        detail: String = "",
        scope: String,
        fallbackTitle: String,
        sourceName: String = "",
        partial: Boolean = false,
    ): UiError {
        val bare = message.trim() in setOf(
            "加载失败", "暂无数据", "出错了", "请求失败", "网络错误", "失败")
        val title = if (bare || message.isBlank()) fallbackTitle
            else HumanError.sanitize(message, fallbackTitle)
        return UiError(
            code = "op.unknown", kind = HumanError.Kind.UNKNOWN, scope = scope,
            sourceName = LogRedaction.text(sourceName, 40),
            title = title,
            detail = HumanError.sanitize(detail, ""),
            retryable = true,
            retryScope = if (partial) RetryScope.FAILED_ONLY else RetryScope.ALL,
        )
    }

    /**
     * 五态判定（规范 §1）：有成功项必是 PARTIAL/CONTENT，永不降级成空；
     * 全部失败才 ERROR；成功无数据才 EMPTY；首载无旧内容才 LOADING 全屏。
     */
    fun pageState(
        loading: Boolean,
        itemCount: Int,
        successCount: Int,
        failureCount: Int,
    ): PageState = when {
        itemCount > 0 && failureCount > 0 -> PageState.PARTIAL
        itemCount > 0 -> PageState.CONTENT
        successCount > 0 && failureCount > 0 -> PageState.PARTIAL
        failureCount > 0 && successCount == 0 && !loading -> PageState.ERROR
        loading -> PageState.LOADING
        else -> PageState.EMPTY
    }

    /** 部分成功汇总文案：明示 S 成功 F 失败，不写「未找到」。 */
    fun partialSummary(successCount: Int, failureCount: Int): String =
        "$successCount 个来源成功，$failureCount 个失败；成功的结果已在下面。"

    /** 慢任务呈现：超 8 秒给已等待秒数与取消出路，禁止无限转圈。 */
    fun loadingLabel(base: String, elapsedMs: Long, progress: String = ""): String {
        val head = if (progress.isNotBlank()) "$base（$progress）" else base
        return if (elapsedMs >= 8_000) "$head · 已等待 ${elapsedMs / 1000} 秒，可继续等待或返回"
            else head
    }
}

/**
 * 同作用域重试单飞（规范 §3）：连点不发多请求；手动重试不受退避拦截，
 * 但进行中重复触发直接拒绝。纯逻辑，调用方在 finally 里 release。
 */
class RetryGate {
    private val inFlight = mutableSetOf<String>()

    @Synchronized fun tryAcquire(scope: String): Boolean = inFlight.add(scope)
    @Synchronized fun release(scope: String) { inFlight.remove(scope) }
    @Synchronized fun isBusy(scope: String): Boolean = scope in inFlight
}
