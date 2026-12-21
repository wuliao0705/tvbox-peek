package dev.yingzhou.app.player

/**
 * 多协议下载任务队列纯逻辑（何时执行、失败后何时重试）。
 * 思路参考 Gopeed/Ketch 的公开产品概念，只借鉴调度口径，不复制代码；
 * 缓存配额仍归 DownloadCachePolicy，两者不共享职责。
 * 只调度公开合法可访问内容，不处理加密流解密或付费墙。
 */
object DownloadTaskQueue {
    enum class State { QUEUED, RUNNING, WAITING_RETRY, DONE, FAILED, CANCELLED }
    enum class ErrorKind { NETWORK, TIMEOUT, SERVER_5XX, RATE_LIMITED, NOT_FOUND, FORBIDDEN, UNSUPPORTED, CANCELLED_BY_USER, UNKNOWN }

    data class Task(
        val id: String,
        val priority: Int = 0,
        val state: State = State.QUEUED,
        val attempts: Int = 0,
        val maxRetries: Int = 3,
        val createdAtMillis: Long = 0L,
        val nextRetryAtMillis: Long = 0L,
    )

    private val retryable = setOf(
        ErrorKind.NETWORK, ErrorKind.TIMEOUT, ErrorKind.SERVER_5XX,
        ErrorKind.RATE_LIMITED, ErrorKind.UNKNOWN,
    )

    fun isRetryable(kind: ErrorKind): Boolean = kind in retryable

    /** 指数退避：2s 起翻倍，封顶 5 分钟；限流类至少等 30s。 */
    fun backoffMillis(attempts: Int, kind: ErrorKind): Long {
        val exp = (2_000L shl attempts.coerceIn(0, 8)).coerceAtMost(300_000L)
        return if (kind == ErrorKind.RATE_LIMITED) maxOf(exp, 30_000L) else exp
    }

    /**
     * 按并发上限挑下一批可跑任务：优先级高先、同级先来先跑；
     * WAITING_RETRY 未到退避时间不跑；终态不跑。runningCount 已占名额。
     */
    fun nextRunnable(tasks: List<Task>, runningCount: Int, maxConcurrent: Int, nowMillis: Long): List<Task> {
        val slots = (maxConcurrent - runningCount).coerceAtLeast(0)
        if (slots == 0) return emptyList()
        return tasks.filter {
            it.state == State.QUEUED ||
                (it.state == State.WAITING_RETRY && it.nextRetryAtMillis <= nowMillis)
        }.sortedWith(compareByDescending<Task> { it.priority }.thenBy { it.createdAtMillis }.thenBy { it.id })
            .take(slots)
    }

    /** 失败转移：可重试且未耗尽预算进 WAITING_RETRY，否则 FAILED 终态。 */
    fun onFailure(task: Task, kind: ErrorKind, nowMillis: Long): Task {
        if (kind == ErrorKind.CANCELLED_BY_USER) return task.copy(state = State.CANCELLED)
        val attempts = task.attempts + 1
        return if (isRetryable(kind) && attempts <= task.maxRetries) {
            task.copy(
                state = State.WAITING_RETRY, attempts = attempts,
                nextRetryAtMillis = nowMillis + backoffMillis(attempts - 1, kind),
            )
        } else {
            task.copy(state = State.FAILED, attempts = attempts)
        }
    }

    fun onSuccess(task: Task): Task = task.copy(state = State.DONE)
    fun cancel(task: Task): Task =
        if (task.state == State.DONE || task.state == State.FAILED) task else task.copy(state = State.CANCELLED)

    fun isTerminal(state: State): Boolean =
        state == State.DONE || state == State.FAILED || state == State.CANCELLED
}
