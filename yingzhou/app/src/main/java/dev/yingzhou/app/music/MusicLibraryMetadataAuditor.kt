package dev.yingzhou.app.music

import java.text.Normalizer

/**
 * 本地音乐元数据审计纯逻辑。
 * 思路参考 mardous/BoomingMusic（GPL-3.0，本地音乐播放器），只借鉴口径，不复制代码。
 * 只输出审计结果，不写回标签、不整理或删除文件；规范化只用于比较，不改原始值。
 */
object MusicLibraryMetadataAuditor {

    data class Track(val id: String, val title: String?, val artist: String?,
                     val album: String?, val disc: Int?, val trackNo: Int?,
                     val durationMs: Long?, val fingerprint: String?)

    enum class Issue { MISSING_TITLE, MISSING_ARTIST, INVALID_DURATION,
                       CONFIRMED_DUPLICATE, SUSPECTED_DUPLICATE, TRACK_ORDER_CONFLICT }

    data class Finding(val trackId: String, val issue: Issue, val detail: String)

    private fun norm(s: String?): String =
        Normalizer.normalize((s ?: "").trim(), Normalizer.Form.NFC)
            .replace(Regex("\\s+"), " ").lowercase()

    /**
     * 规则：指纹一致才确认重复，仅元数据相似只疑似（不得触发删除）；
     * 曲序冲突只在同专辑同碟号内判，缺碟号不报冲突；
     * 缺字段/坏时长逐条记诊断不中断整批；结果按 trackId+issue 稳定排序。
     */
    fun audit(tracks: List<Track>): List<Finding> {
        val out = mutableListOf<Finding>()
        for (t in tracks) {
            if (norm(t.title).isEmpty()) out += Finding(t.id, Issue.MISSING_TITLE, "")
            if (norm(t.artist).isEmpty()) out += Finding(t.id, Issue.MISSING_ARTIST, "")
            if (t.durationMs != null && t.durationMs <= 0L)
                out += Finding(t.id, Issue.INVALID_DURATION, t.durationMs.toString())
        }
        val byFingerprint = tracks.filter { !it.fingerprint.isNullOrBlank() }
            .groupBy { it.fingerprint!! }
        for ((fp, group) in byFingerprint) {
            if (group.size > 1) for (t in group)
                out += Finding(t.id, Issue.CONFIRMED_DUPLICATE, fp)
        }
        val confirmedIds = out.filter { it.issue == Issue.CONFIRMED_DUPLICATE }
            .map { it.trackId }.toSet()
        val byMeta = tracks.filter { norm(it.title).isNotEmpty() }
            .groupBy { norm(it.title) + "|" + norm(it.artist) + "|" + norm(it.album) }
        for ((key, group) in byMeta) {
            if (group.size > 1) for (t in group) {
                if (t.id !in confirmedIds)
                    out += Finding(t.id, Issue.SUSPECTED_DUPLICATE, key)
            }
        }
        val bySlot = tracks.filter {
            norm(it.album).isNotEmpty() && it.disc != null && it.trackNo != null
        }.groupBy { norm(it.album) + "|" + it.disc + "|" + it.trackNo }
        for ((key, group) in bySlot) {
            if (group.size > 1) for (t in group)
                out += Finding(t.id, Issue.TRACK_ORDER_CONFLICT, key)
        }
        return out.sortedWith(compareBy({ it.trackId }, { it.issue.name }, { it.detail }))
    }
}
