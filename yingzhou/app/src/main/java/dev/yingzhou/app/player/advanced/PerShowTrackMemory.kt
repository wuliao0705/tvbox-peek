package dev.yingzhou.app.player.advanced

// 作者：无聊
// 学习 Stremio/Plex/Jellyfin 的 per-show 音轨/字幕记忆：按剧记住选择，
// 进同剧下一集自动恢复。存的是轨道描述符（语言/标签/编码等稳定特征），
// 不存 TrackGroup/index——换集后 group 对象必然失效，index 也会漂移。
// 匹配不到（失效轨）回退自动选择，绝不抛错、绝不硬套旧 override。
// 纯规则层，无 Android 依赖；存储见 PlaybackBehaviorPreferences.trackChoice，
// 恢复接线见 PlaybackService.applyPerShowTracks，保存接线见 PlaybackTrackDialog。

/** 一条轨道的稳定特征。空串/0 表示未知。label/id 已在采集侧脱敏截断。 */
data class TrackDescriptor(
    val language: String = "",
    val label: String = "",
    val id: String = "",
    val mimeType: String = "",
    val codecs: String = "",
    val channelCount: Int = 0,
    val roleFlags: Int = 0,
) {
    /** 归一化：小写、去空白、分隔符与控制字符剔除，保证可安全单行序列化。 */
    fun normalized(): TrackDescriptor = copy(
        language = clean(language).lowercase().replace('_', '-'),
        label = clean(label), id = clean(id),
        mimeType = clean(mimeType).lowercase(), codecs = clean(codecs).lowercase(),
        channelCount = channelCount.coerceIn(0, 64), roleFlags = roleFlags,
    )

    private fun clean(value: String): String =
        value.replace(Regex("[\\p{Cntrl}|]"), " ").trim().take(120)
}

enum class TrackMemoryMode { AUTO, OFF, PINNED }

data class SavedTrackChoice(
    val mode: TrackMemoryMode,
    val descriptor: TrackDescriptor? = null,
)

object PerShowTrackMemory {
    /** 候选轨道：descriptor + 是否受支持。顺序即播放器给出的顺序（平局取靠前者）。 */
    data class Candidate(val descriptor: TrackDescriptor, val supported: Boolean)

    private fun primaryLanguage(language: String): String =
        language.lowercase().replace('_', '-').substringBefore('-')
            .takeIf { it.isNotBlank() && it != "und" }.orEmpty()

    /**
     * 在候选里找与已存描述符最像的一条，返回其下标；无可信匹配返回 null（上层回退自动）。
     * 规则：不支持的轨永不选；已存语言已知时必须同语言（主子标签相同），
     * 语言对不上宁可回退也不错选（Plex/Jellyfin 同口径）；语言未知时必须标签相同，
     * 只靠 id 不够（"1"/"2" 这类 id 跨集无语义）。同语言多条时按
     * 标签 > id > 声道 > 编码 > mime > role 打分区分，平局取靠前一条，确定性结果。
     */
    fun match(saved: TrackDescriptor, candidates: List<Candidate>): Int? {
        val want = saved.normalized()
        val wantLang = primaryLanguage(want.language)
        var bestIndex: Int? = null
        var bestScore = -1
        candidates.forEachIndexed { index, candidate ->
            if (!candidate.supported) return@forEachIndexed
            val got = candidate.descriptor.normalized()
            val gotLang = primaryLanguage(got.language)
            val score: Int = when {
                wantLang.isNotEmpty() -> {
                    if (gotLang != wantLang) return@forEachIndexed
                    var s = 100
                    if (want.language == got.language) s += 10
                    if (want.label.isNotEmpty() && want.label.equals(got.label, true)) s += 40
                    if (want.id.isNotEmpty() && want.id == got.id) s += 20
                    if (want.channelCount > 0 && want.channelCount == got.channelCount) s += 15
                    if (want.codecs.isNotEmpty() && want.codecs == got.codecs) s += 10
                    if (want.mimeType.isNotEmpty() && want.mimeType == got.mimeType) s += 5
                    if (want.roleFlags != 0 && want.roleFlags == got.roleFlags) s += 5
                    s
                }
                want.label.isNotEmpty() -> {
                    if (!want.label.equals(got.label, true)) return@forEachIndexed
                    var s = 50
                    if (want.id.isNotEmpty() && want.id == got.id) s += 20
                    if (want.channelCount > 0 && want.channelCount == got.channelCount) s += 15
                    if (want.codecs.isNotEmpty() && want.codecs == got.codecs) s += 10
                    s
                }
                else -> return@forEachIndexed
            }
            if (score > bestScore) { bestScore = score; bestIndex = index }
        }
        return bestIndex
    }

    /** 单行序列化存 SharedPreferences：auto / off / pin|语言|标签|id|mime|编码|声道|role */
    fun encode(choice: SavedTrackChoice): String = when (choice.mode) {
        TrackMemoryMode.AUTO -> "auto"
        TrackMemoryMode.OFF -> "off"
        TrackMemoryMode.PINNED -> {
            val d = (choice.descriptor ?: TrackDescriptor()).normalized()
            listOf("pin", d.language, d.label, d.id, d.mimeType, d.codecs,
                d.channelCount.toString(), d.roleFlags.toString()).joinToString("|")
        }
    }

    /** 损坏/缺失返回 null（= 无记忆，上层按自动处理），不抛错。 */
    fun decode(raw: String?): SavedTrackChoice? {
        val text = raw?.trim().orEmpty()
        return when {
            text == "auto" -> SavedTrackChoice(TrackMemoryMode.AUTO)
            text == "off" -> SavedTrackChoice(TrackMemoryMode.OFF)
            text.startsWith("pin|") -> {
                val p = text.split('|')
                if (p.size != 8) return null
                val descriptor = TrackDescriptor(
                    language = p[1], label = p[2], id = p[3], mimeType = p[4],
                    codecs = p[5], channelCount = p[6].toIntOrNull() ?: 0,
                    roleFlags = p[7].toIntOrNull() ?: 0,
                ).normalized()
                // 语言与标签都未知时无从匹配，视为损坏记忆。
                if (primaryLanguage(descriptor.language).isEmpty() && descriptor.label.isEmpty()) null
                else SavedTrackChoice(TrackMemoryMode.PINNED, descriptor)
            }
            else -> null
        }
    }
}
