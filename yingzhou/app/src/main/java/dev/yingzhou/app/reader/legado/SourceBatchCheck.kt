package dev.yingzhou.app.reader.legado

import android.content.Context
import dev.yingzhou.app.subscription.TvBoxJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import dev.yingzhou.app.data.getStringSafe

/**
 * 批量校验引擎：并发可调、分项开关（搜索校验/发现）、可取消、行内结果
 * 持久化、respondTime 回写源 JSON。校验走 uiAwait=false，触发验证码的源
 * 快速失败并标注需人工验证，不堵队列。独立实现，只学 Archive 逻辑。
 */
object SourceBatchCheck {
    private val progressLock = Any()
    data class Options(
        val concurrency: Int = 5,
        val checkSearch: Boolean = true,
        val checkExplore: Boolean = false,
    ) {
        fun normalized() = copy(concurrency = concurrency.coerceIn(1, 16),
            checkSearch = checkSearch || !checkExplore)
    }

    data class Result(
        val sourceId: String,
        val ok: Boolean,
        val summary: String,
        val respondMs: Int,
        val checkedAt: Long,
        /** search / explore / search+explore / error */
        val kind: String,
    )

    data class Progress(val done: Int, val total: Int, val ok: Int, val failed: Int)

    /**
     * Run checks for [ids] (Legado sources only). [onResult] fires per source
     * as it finishes so the UI row updates live; cancellation stops queued
     * work and interrupts in-flight checks. Returns completed results only.
     */
    suspend fun run(
        ids: List<String>,
        options: Options,
        onResult: (Result) -> Unit = {},
        onProgress: (Progress) -> Unit = {},
    ): List<Result> = coroutineScope {
        val opts = options.normalized()
        val targets = ids.distinct().take(3000)
        val semaphore = Semaphore(opts.concurrency)
        var done = 0; var ok = 0
        val results = targets.map { id ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val result = checkOne(id, opts)
                    synchronized(progressLock) {
                        done++; if (result.ok) ok++
                        onProgress(Progress(done, targets.size, ok, done - ok))
                    }
                    onResult(result)
                    result
                }
            }
        }.awaitAll()
        // respondTime 回写：单事务批量，只写测得的耗时（失败也写，排序才有意义）。
        withContext(Dispatchers.IO) {
            runCatching { LegadoStore.setRespondTimes(results.associate { it.sourceId to it.respondMs }) }
        }
        results
    }

    private suspend fun checkOne(sourceId: String, opts: Options): Result {
        val started = System.currentTimeMillis()
        val parts = mutableListOf<String>()
        var allOk = true
        var kind = ""
        try {
            if (opts.checkSearch) {
                kind = "search"
                val verdict = withTimeoutOrNull(70_000) { BookRules.checkSource(sourceId) }
                if (verdict == null) { allOk = false; parts += "搜索校验超时" }
                else {
                    if (!verdict.ok) allOk = false
                    parts += verdict.summary
                }
            }
            if (opts.checkExplore) {
                kind = if (kind.isEmpty()) "explore" else "search+explore"
                val home = withTimeoutOrNull(70_000) {
                    TvBoxJson.home(BookRules.explore(sourceId, uiAwait = false))
                }
                if (home == null) { allOk = false; parts += "发现超时" }
                else {
                    val exploreOk = home.classes.isNotEmpty() || home.list.isNotEmpty()
                    if (!exploreOk) allOk = false
                    parts += "发现 ${home.classes.size} 分类 · ${home.list.size} 本"
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            allOk = false
            parts += classifyFailure(e.message)
            if (kind.isEmpty()) kind = "error"
        }
        val elapsed = (System.currentTimeMillis() - started).coerceIn(1, 600_000).toInt()
        return Result(sourceId, allOk, parts.joinToString("；").take(300), elapsed,
            System.currentTimeMillis(), kind.ifEmpty { "error" })
    }

    /** Honest failure wording; interaction gates are not "source dead". */
    fun classifyFailure(message: String?): String {
        val text = message.orEmpty()
        return when {
            text.contains("interaction") || text.contains("验证") || text.contains("登录") ->
                "需要人工验证/登录后重试（批量校验不弹窗）"
            text.contains("超时") || text.contains("timeout", true) -> "请求超时"
            text.contains("network") || text.contains("网络") -> "网络请求失败"
            text.isBlank() -> "校验失败"
            else -> text.take(160)
        }
    }

    // ---- 行内结果持久化（重启保留，纯编解码可单测） ----
    fun encode(results: Collection<Result>): String {
        val array = JSONArray()
        results.take(3000).forEach { r ->
            array.put(JSONObject().put("id", r.sourceId).put("ok", r.ok)
                .put("summary", r.summary.take(300)).put("ms", r.respondMs)
                .put("at", r.checkedAt).put("kind", r.kind))
        }
        return JSONObject().put("version", 1).put("results", array).toString()
    }

    fun decode(text: String?): Map<String, Result> {
        if (text.isNullOrBlank() || text.length > 4_000_000) return emptyMap()
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return emptyMap()
        if (root.optInt("version") != 1) return emptyMap()
        val array = root.optJSONArray("results") ?: return emptyMap()
        val out = LinkedHashMap<String, Result>()
        for (i in 0 until minOf(array.length(), 3000)) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.optString("id").takeIf { it.isNotBlank() && it.length <= 256 } ?: continue
            out[id] = Result(id, o.optBoolean("ok"), o.optString("summary").take(300),
                o.optInt("ms").coerceIn(0, 600_000), o.optLong("at").coerceAtLeast(0),
                o.optString("kind").take(32))
        }
        return out
    }

    fun mergeResults(old: Map<String, Result>, fresh: Collection<Result>): Map<String, Result> =
        (old + fresh.associateBy { it.sourceId }).entries
            .sortedByDescending { it.value.checkedAt }.take(3000)
            .associate { it.key to it.value }
}

/** Persisted batch-check results, one JSON blob in private prefs. */
class SourceCheckStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("source_check_v1", Context.MODE_PRIVATE)

    fun load(): Map<String, SourceBatchCheck.Result> =
        SourceBatchCheck.decode(prefs.getStringSafe("results", null))

    fun save(results: Map<String, SourceBatchCheck.Result>) {
        prefs.edit().putString("results", SourceBatchCheck.encode(results.values)).apply()
    }
}
