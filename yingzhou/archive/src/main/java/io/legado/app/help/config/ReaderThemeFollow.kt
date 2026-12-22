package io.legado.app.help.config

import androidx.core.graphics.toColorInt
import io.legado.app.utils.getPrefString
import splitties.init.appCtx

/**
 * 正文配色跟随映舟主题（17）。
 *
 * 映舟进阅读前把日/夜正文目标色投影到默认 prefs
 * （yzReadBg/yzReadText/yzReadAccent 及 Night 后缀）。
 * 这里只在当前预设仍是出厂色时替换：用户在「界面」里自选的
 * 正文底色/字色/强调色（非出厂值）与背景图一律不覆盖，
 * 删掉投影键或改回自选色即恢复原样，不写回 readConfig 文件。
 */
object ReaderThemeFollow {

    // 出厂预设（assets/defaultData/readConfig.json + Config 默认值）的
    // 底色/字色/强调色，归一化为 #AARRGGBB 大写后比对。
    private val stockBgDay = setOf(
        "#FFEEEEEE", "#FFFFFFFF", "#FFDDC090", "#FFC2D8AA",
        "#FFDBB8E2", "#FFABCEE0", "#FFC0EDC6"
    )
    private val stockBgNight = setOf("#FF000000", "#FF3C3F43")
    private val stockTextDay = setOf(
        "#FF3E3D3B", "#FF0B0B0B", "#FF000000", "#FF3E3422",
        "#FF596C44", "#FF68516C", "#FF3D4C54"
    )
    private val stockTextNight = setOf(
        "#FFADADAD", "#FFFFFFFF", "#FFDCDFE1",
        "#FF88C16F", "#FFF6AEAE", "#FF90BFF5"
    )
    private val stockAccentDay = setOf("#FFE53935")
    private val stockAccentNight = setOf("#FFFE4D55")

    /** 归一化颜色串：#RGB/#RRGGBB/#AARRGGBB 统一成 #AARRGGBB 大写，非法返回 null。 */
    fun normalize(raw: String?): String? {
        val value = raw?.trim()?.removePrefix("#") ?: return null
        if (value.isEmpty() || value.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) {
            return null
        }
        val argb = when (value.length) {
            3 -> "FF" + value.map { "$it$it" }.joinToString("")
            6 -> "FF$value"
            8 -> value
            else -> return null
        }
        return "#" + argb.uppercase()
    }

    fun isStockBg(raw: String?, night: Boolean): Boolean =
        normalize(raw) in if (night) stockBgNight else stockBgDay

    fun isStockText(raw: String?, night: Boolean): Boolean =
        normalize(raw) in if (night) stockTextNight else stockTextDay

    fun isStockAccent(raw: String?, night: Boolean): Boolean =
        normalize(raw) in if (night) stockAccentNight else stockAccentDay

    /** 纯替换判定：出厂色且有投影目标色才替换，否则原样返回。 */
    fun followBg(raw: String, night: Boolean, projected: String?): String =
        if (isStockBg(raw, night)) normalize(projected) ?: raw else raw

    fun followText(raw: String, night: Boolean, projected: String?): String =
        if (isStockText(raw, night)) normalize(projected) ?: raw else raw

    fun followAccent(raw: String, night: Boolean, projected: String?): String =
        if (isStockAccent(raw, night)) normalize(projected) ?: raw else raw

    private fun projected(key: String, night: Boolean): String? =
        appCtx.getPrefString(if (night) key + "Night" else key)

    /** 当前底色串（仅纯色背景 bgType==0 时调用方才走这里）。 */
    fun bgStr(raw: String, night: Boolean): String =
        followBg(raw, night, projected("yzReadBg", night))

    fun textColor(raw: String, night: Boolean): Int =
        followText(raw, night, projected("yzReadText", night)).toColorInt()

    fun accentColor(raw: String, night: Boolean): Int =
        followAccent(raw, night, projected("yzReadAccent", night)).toColorInt()
}
