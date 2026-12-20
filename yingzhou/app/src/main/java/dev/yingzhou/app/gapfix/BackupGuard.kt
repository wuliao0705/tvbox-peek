package dev.yingzhou.app.gapfix

/**
 * 备份导入守卫（纯逻辑）。
 *
 * 背景：DataBackup.parse 此前不查 backupVersion、无文本大小/条数上限、
 * 不钳制负数与未来时间。粘贴一份超大或被篡改的备份可把历史/收藏
 * 撑爆 SharedPreferences，或用未来时间戳永久压过本地新记录。
 * 本对象只做判定与钳制，不读文件、不碰存储，可单测。
 */
object BackupGuard {

    /** 粘贴导入的文本上限：历史 500 + 收藏 1000 条的正常备份远小于此。 */
    const val MAX_TEXT_CHARS = 2_000_000
    /** 历史条数天花板（与 LibraryStore 默认上限 500 一致；用户选 200/300 时合并再按其上限裁）。 */
    const val MAX_HISTORY = 500
    const val MAX_FAVORITES = 1000
    const val MAX_FIELD_CHARS = 2_000
    const val MAX_URL_CHARS = 8_000

    sealed interface Verdict {
        data object Ok : Verdict
        data class Reject(val reason: String) : Verdict
    }

    /**
     * @param version 备份里的 backupVersion，缺失传 0。
     * @param supportedVersion 当前 App 支持的最高备份版本。
     */
    fun checkText(textChars: Int, version: Int, supportedVersion: Int): Verdict {
        if (textChars <= 0) return Verdict.Reject("备份为空")
        if (textChars > MAX_TEXT_CHARS) return Verdict.Reject("备份过大（$textChars 字符），疑似粘贴了错误内容")
        if (version <= 0) return Verdict.Reject("备份缺少版本号，不是映舟备份")
        if (version > supportedVersion) {
            return Verdict.Reject("备份版本 $version 高于当前 App 支持的 $supportedVersion，请先升级 App 再导入")
        }
        return Verdict.Ok
    }

    /** 字段截断：防单条超长字符串撑爆存储；null 安全。 */
    fun field(value: String?, url: Boolean = false): String {
        val v = value ?: return ""
        val cap = if (url) MAX_URL_CHARS else MAX_FIELD_CHARS
        return if (v.length <= cap) v else v.substring(0, cap)
    }

    /** 集/组下标钳制到非负，避免负下标在选集 UI 里越界。 */
    fun index(value: Int): Int = value.coerceAtLeast(0)

    /** 进度钳制：非负，且不超过时长（时长未知=0 时只钳非负）。 */
    fun position(positionMs: Long, durationMs: Long): Long {
        val p = positionMs.coerceAtLeast(0)
        return if (durationMs > 0) p.coerceAtMost(durationMs) else p
    }

    fun duration(durationMs: Long): Long = durationMs.coerceAtLeast(0)

    /**
     * 时间戳钳制：负数归零；未来时间（时钟被改/篡改备份）钳到 now，
     * 避免一条未来记录在合并/排序里永久排第一、压过之后所有真实记录。
     * 允许 5 分钟时钟偏差。
     */
    fun timestamp(value: Long, now: Long): Long {
        if (value <= 0) return 0
        val skew = 5L * 60 * 1000
        return if (value > now + skew) now else value
    }

    /** 条数钳制：保留前 [cap] 条（导出时已按时间倒序，截尾即丢最旧）。 */
    fun <T> cap(items: List<T>, cap: Int): List<T> =
        if (items.size <= cap) items else items.subList(0, cap)
}
