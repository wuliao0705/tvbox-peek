package dev.yingzhou.app.data

import android.content.Context
import org.json.JSONObject
import java.security.MessageDigest

/**
 * 直播线路健康分本机存储（吸收 F2 接线，2026-12-23）。
 *
 * 此前 LiveChannelHealthRules / LiveFailoverPolicy 只有纯规则无消费端：
 * 没人回写播放结果、选线也不看健康分。本存储补回写与读取两端：
 * 播放页出画/报错时 record，直播页选线时读 score 排序/避开坏线。
 *
 * 隐私：线路键 = SHA-256(siteId|vodId) 截断，vodId 是流地址可能带
 * token，不把原文落进本文件；只存计数与时间。封顶 [MAX_LINES] 条，
 * 超限删最久未更新的。窗口衰减：样本超过 [WINDOW_MS] 未更新视为
 * 过期，读取时按无样本（中性 50）处理，避免旧坏线被永久拉黑。
 */
class LiveHealthStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 一条线路的实测样本（与 LiveChannelHealthRules.LineStats 对齐）。 */
    data class Sample(
        val attempts: Int = 0,
        val successes: Int = 0,
        val failures: Int = 0,
        val lastOkMs: Long = 0,
        val lastFailMs: Long = 0,
        val updatedMs: Long = 0,
    ) {
        fun toStats(lineId: String, nowMs: Long): LiveChannelHealthRules.LineStats =
            LiveChannelHealthRules.LineStats(
                lineId = lineId,
                attempts = attempts,
                successes = successes,
                lastSuccessAgoMs = if (lastOkMs > 0) (nowMs - lastOkMs).coerceAtLeast(0) else null,
            )

        fun score(nowMs: Long): Int =
            if (attempts <= 0 || nowMs - updatedMs > WINDOW_MS) NEUTRAL_SCORE
            else LiveChannelHealthRules.score(toStats("", nowMs))
    }

    fun sample(siteId: String, vodId: String): Sample? =
        decode(prefs.getStringSafe(key(siteId, vodId), null))

    fun score(siteId: String, vodId: String, nowMs: Long = System.currentTimeMillis()): Int =
        sample(siteId, vodId)?.score(nowMs) ?: NEUTRAL_SCORE

    /** 是否有足够样本判定坏线（避免一次偶发失败就避开用户选的线）。 */
    fun isKnownBad(siteId: String, vodId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val s = sample(siteId, vodId) ?: return false
        return s.attempts >= MIN_ATTEMPTS_TO_JUDGE && s.score(nowMs) < BAD_SCORE &&
            nowMs - s.updatedMs <= WINDOW_MS
    }

    fun recordSuccess(siteId: String, vodId: String, nowMs: Long = System.currentTimeMillis()) =
        record(siteId, vodId, success = true, nowMs = nowMs)

    fun recordFailure(siteId: String, vodId: String, nowMs: Long = System.currentTimeMillis()) =
        record(siteId, vodId, success = false, nowMs = nowMs)

    @Synchronized
    private fun record(siteId: String, vodId: String, success: Boolean, nowMs: Long) {
        if (siteId.isBlank() || vodId.isBlank()) return
        val k = key(siteId, vodId)
        val old = decode(prefs.getStringSafe(k, null))
        // 过期样本重新计数：线路质量会变，旧账不压新账。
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
        // 封顶修剪：条目数超限删最久未更新（本次写入最新，不误删）。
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
        const val PREFS = "yingzhou_live_health"
        const val MAX_LINES = 300
        const val MAX_ATTEMPTS = 50
        const val WINDOW_MS = 14L * 24 * 3600 * 1000
        const val NEUTRAL_SCORE = 50
        const val BAD_SCORE = 35
        const val MIN_ATTEMPTS_TO_JUDGE = 2

        /** 线路键：哈希截断，不落流地址原文。 */
        fun key(siteId: String, vodId: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("$siteId|$vodId".toByteArray(Charsets.UTF_8))
            return "h_" + digest.joinToString("") { "%02x".format(it) }.take(24)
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

        /** 超限时要删的键：最久未更新优先，保留 [keep] 条。 */
        fun keysToPrune(updatedMsByKey: Map<String, Long>, keep: Int): List<String> {
            if (updatedMsByKey.size <= keep) return emptyList()
            return updatedMsByKey.entries.sortedBy { it.value }
                .take(updatedMsByKey.size - keep).map { it.key }
        }

        /**
         * 选线决策（纯逻辑）：用户上次线路不是已知坏线就尊重它；
         * 是坏线且有明显更好的候选（分差 ≥20 或候选无样本中性分）
         * 才换。返回要播的 vodId。scores 与候选同序。
         */
        fun pickLine(candidateIds: List<String>, scores: List<Int>,
            knownBad: List<Boolean>, preferredId: String): String? {
            if (candidateIds.isEmpty()) return null
            val preferredIndex = candidateIds.indexOf(preferredId)
            if (preferredIndex < 0) return candidateIds.first()
            if (!knownBad.getOrElse(preferredIndex) { false }) return preferredId
            val preferredScore = scores.getOrElse(preferredIndex) { NEUTRAL_SCORE }
            val bestIndex = candidateIds.indices
                .filter { it != preferredIndex }
                .maxByOrNull { scores.getOrElse(it) { NEUTRAL_SCORE } }
                ?: return preferredId
            val bestScore = scores.getOrElse(bestIndex) { NEUTRAL_SCORE }
            return if (bestScore - preferredScore >= 20) candidateIds[bestIndex]
            else preferredId
        }
    }
}
