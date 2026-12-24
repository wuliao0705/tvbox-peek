package dev.yingzhou.app.data

import android.content.Context
import dev.yingzhou.app.data.identity.IdentityWiring
import org.json.JSONObject
import java.security.MessageDigest

/**
 * 点播线路取址健康落库（线路D，2026-12-24）：起播择优/自愈换线的
 * 历史成功率与最近失败时间来源。此前 SourceCandidateRanker 只有纯
 * 规则，successRate/lastFailedAtMs 无人回写、恒为中性分。
 *
 * 键 = SHA-256(sourceId|线路名) 截断：线路名是源给的分组名（如
 * 「线路1」「夸克」），同一源内即线路身份；不落 vodId/episode token，
 * 健康按线路累计而非按片（换片同线路质量可迁移）。
 * 样本窗口 [WINDOW_MS] 过期重计，旧坏线不被永久拉黑；封顶
 * [MAX_LINES] 条删最久未更新。记录口径是「取址成败」
 * （PlayerViewModel.resolve），首帧/播放中报错未接此表。
 */
class LineHealthStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    data class Sample(
        val attempts: Int = 0,
        val successes: Int = 0,
        val failures: Int = 0,
        val lastOkMs: Long = 0,
        val lastFailMs: Long = 0,
        val updatedMs: Long = 0,
    ) {
        fun toLineHealth(nowMs: Long): IdentityWiring.LineHealth =
            if (attempts <= 0 || nowMs - updatedMs > WINDOW_MS) IdentityWiring.LineHealth()
            else IdentityWiring.LineHealth(
                successRate = shrunkSuccessRate(successes, attempts),
                lastFailedAtMs = lastFailMs,
            )
    }

    fun sample(sourceId: String, lineName: String): Sample? =
        decode(prefs.getStringSafe(key(sourceId, lineName), null))

    /** 一组线路的健康摘要（下标→健康），供 IdentityWiring 择优/自愈。 */
    fun healthFor(
        sourceId: String,
        groups: List<PlayGroup>,
        nowMs: Long = System.currentTimeMillis(),
    ): Map<Int, IdentityWiring.LineHealth> = groups.indices.associateWith { index ->
        sample(sourceId, groups[index].name)?.toLineHealth(nowMs)
            ?: IdentityWiring.LineHealth()
    }

    fun recordSuccess(sourceId: String, lineName: String, nowMs: Long = System.currentTimeMillis()) =
        record(sourceId, lineName, success = true, nowMs = nowMs)

    fun recordFailure(sourceId: String, lineName: String, nowMs: Long = System.currentTimeMillis()) =
        record(sourceId, lineName, success = false, nowMs = nowMs)

    @Synchronized
    private fun record(sourceId: String, lineName: String, success: Boolean, nowMs: Long) {
        if (sourceId.isBlank() || lineName.isBlank()) return
        val k = key(sourceId, lineName)
        val old = decode(prefs.getStringSafe(k, null))
        val base = if (old == null || nowMs - old.updatedMs > WINDOW_MS) Sample() else old
        val next = base.copy(
            attempts = (base.attempts + 1).coerceAtMost(MAX_ATTEMPTS),
            successes = base.successes + if (success) 1 else 0,
            failures = base.failures + if (success) 0 else 1,
            lastOkMs = if (success) nowMs else base.lastOkMs,
            lastFailMs = if (success) base.lastFailMs else nowMs,
            updatedMs = nowMs,
        )
        val editor = prefs.edit().putString(k, encode(next))
        val all = prefs.all
        if (all.size >= MAX_LINES) {
            val stamps = all.entries.associate { (key, value) ->
                key to (decode(value as? String)?.updatedMs ?: 0L)
            }.toMutableMap()
            stamps[k] = nowMs
            keysToPrune(stamps, MAX_LINES).forEach { editor.remove(it) }
        }
        editor.apply()
    }

    companion object {
        const val PREFS = "yingzhou_line_health"
        const val MAX_LINES = 500
        const val MAX_ATTEMPTS = 100
        const val WINDOW_MS = 14L * 24 * 3600 * 1000

        /**
         * 成功率贝叶斯收缩：先验 0.7×3 个伪样本与择优中性分对齐，
         * 单次成功不直接满分、单次失败不直接判死。
         */
        fun shrunkSuccessRate(successes: Int, attempts: Int): Double? =
            if (attempts <= 0) null
            else (successes.coerceIn(0, attempts) + 2.1) / (attempts + 3.0)

        fun key(sourceId: String, lineName: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$sourceId|$lineName".toByteArray(Charsets.UTF_8))
            return "l_" + digest.joinToString("") { "%02x".format(it) }.take(24)
        }

        fun encode(s: Sample): String = JSONObject().apply {
            put("a", s.attempts); put("s", s.successes); put("f", s.failures)
            put("ok", s.lastOkMs); put("bad", s.lastFailMs); put("u", s.updatedMs)
        }.toString()

        fun decode(text: String?): Sample? {
            if (text.isNullOrBlank()) return null
            val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
            return Sample(
                attempts = o.optInt("a").coerceIn(0, MAX_ATTEMPTS),
                successes = o.optInt("s").coerceIn(0, MAX_ATTEMPTS),
                failures = o.optInt("f").coerceIn(0, MAX_ATTEMPTS),
                lastOkMs = o.optLong("ok").coerceAtLeast(0),
                lastFailMs = o.optLong("bad").coerceAtLeast(0),
                updatedMs = o.optLong("u").coerceAtLeast(0),
            )
        }

        fun keysToPrune(updatedMsByKey: Map<String, Long>, keep: Int): List<String> {
            if (updatedMsByKey.size <= keep) return emptyList()
            return updatedMsByKey.entries.sortedBy { it.value }
                .take(updatedMsByKey.size - keep).map { it.key }
        }
    }
}
