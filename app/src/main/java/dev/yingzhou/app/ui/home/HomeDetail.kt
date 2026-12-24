package dev.yingzhou.app.ui.home

import androidx.compose.runtime.Immutable
import org.json.JSONObject

/** Single source of bounds, labels, and defaults for the editor and theme reader. */
data class DetailField(val key: String, val label: String, val low: Double = 0.0, val high: Double = 0.0,
    val default: Double = 0.0, val choices: List<String> = emptyList(), val color: Boolean = false)

val detailFields = listOf(
    DetailField("heroWidth", "轮播宽度比例", 0.45, 1.0, 0.82),
    DetailField("heroGapDp", "轮播间距", -36.0, 24.0, 8.0),
    DetailField("heroRadiusDp", "轮播圆角", 0.0, 36.0, 12.0),
    DetailField("heroShadowDp", "轮播阴影", 0.0, 16.0, 0.0),
    DetailField("heroDim", "轮播文字渐变强度", 0.45, 1.0, 0.86),
    DetailField("heroTitleSp", "轮播标题字号", 12.0, 30.0, 18.0),
    DetailField("heroMetaSp", "轮播副文字号", 10.0, 18.0, 12.0),
    DetailField("heroIntervalSec", "自动轮播秒数", 0.0, 15.0, 0.0),
    DetailField("indicator", "指示器", choices = listOf("count", "dots", "bar", "none")),
    DetailField("heroAlign", "轮播文字对齐", choices = listOf("start", "center", "end")),
    DetailField("pageInsetDp", "页面水平边距", 4.0, 28.0, 16.0),
    DetailField("columnGapDp", "网格列间距", 2.0, 22.0, 12.0),
    DetailField("rowGapDp", "网格行间距", 2.0, 28.0, 18.0),
    DetailField("wideColumns", "宽屏网格列数", 3.0, 8.0, 5.0),
    DetailField("coverRatio", "封面宽高比", 0.55, 2.0, 0.667),
    DetailField("cardRadius", "卡片圆角", 0.0, 32.0, 8.0),
    DetailField("cardShadowDp", "卡片阴影", 0.0, 16.0, 0.0),
    DetailField("cardPaddingDp", "卡片文字内边距", 0.0, 16.0, 2.0),
    DetailField("cardOpacity", "卡片底色不透明度", 0.4, 1.0, 0.9),
    DetailField("cardTitleSp", "卡片标题字号", 10.0, 22.0, 13.0),
    DetailField("cardMetaSp", "卡片副文字号", 9.0, 17.0, 11.0),
    DetailField("cardLines", "标题行数", choices = listOf("one", "two", "three")),
    // 优化46：视频卡下方简介行数。auto=两行（默认，完整简介）；密排主题可 one/none。
    DetailField("cardSynopsis", "卡片简介行数", choices = listOf("auto", "two", "one", "none")),
    DetailField("cardAlign", "标题对齐", choices = listOf("start", "center", "end")),
    DetailField("cardWeight", "标题字重", choices = listOf("medium", "normal", "bold")),
    DetailField("badge", "角标位置", choices = listOf("bottom", "topStart", "topEnd", "below", "none")),
    DetailField("badgeRadiusDp", "角标圆角", 0.0, 24.0, 4.0),
    DetailField("badgePaddingDp", "角标横向内边距", 2.0, 12.0, 5.0),
    DetailField("badgeSp", "角标字号", 9.0, 16.0, 11.0),
    DetailField("badgeOpacity", "角标不透明度", 0.45, 1.0, 0.55),
    DetailField("tagStyle", "一级标签样式", choices = listOf("fill", "outline", "underline")),
    DetailField("tagRadiusDp", "标签圆角", 0.0, 28.0, 16.0),
    DetailField("tagHeightDp", "标签高度", 34.0, 60.0, 36.0),
    DetailField("tagPaddingDp", "标签水平内边距", 4.0, 24.0, 12.0),
    DetailField("tagGapDp", "标签间距", 2.0, 20.0, 8.0),
    DetailField("tagShadowDp", "标签阴影", 0.0, 10.0, 0.0),
    DetailField("tagBorderDp", "标签边宽", 0.0, 2.0, 0.0),
    DetailField("tagSp", "标签字号", 11.0, 20.0, 13.0),
    DetailField("filterSp", "二级选项字号", 10.0, 17.0, 13.0),
    DetailField("filterLabelSp", "二级标题字号", 10.0, 16.0, 11.0),
    DetailField("filterRadiusDp", "二级选项圆角", 0.0, 24.0, 16.0),
    DetailField("filterHeightDp", "二级行高", 36.0, 54.0, 40.0),
    // 二级分类位置/布局（主题可改）：belowRail=分类轨下、aboveRail=分类轨上、
    // button=收进「筛选」按键点开展开；rows=维度行横滑、wrap=展开平铺、
    // grid=等宽网格（每行 filterColumns 个）。未写 filterLayout 时兼容
    // 旧顶层 filterStyle 映射，见 CategoryDisplayRules.filterLayout。
    DetailField("filterPlacement", "二级筛选位置", choices = listOf("belowRail", "aboveRail", "button")),
    DetailField("filterLayout", "二级筛选布局", choices = listOf("rows", "wrap", "grid")),
    DetailField("filterColumns", "二级网格列数", 2.0, 5.0, 4.0),
    DetailField("filterGapDp", "二级选项间距", 2.0, 16.0, 6.0),
    // 主界面分类小显示：tiles=小图块横滑、chips=小胶囊条、none=不显示
    // （沉浸形态已有全部分类图块不重复；用户设置另有总开关）。
    DetailField("tagMiniStyle", "分类小显示样式", choices = listOf("tiles", "chips", "none")),
    DetailField("tagMiniHeightDp", "分类小显示高度", 44.0, 96.0, 64.0),
    DetailField("tagMiniSp", "分类小显示字号", 11.0, 16.0, 12.5),
    // 整页沉浸背景（不只轮播大图）：ambient=当前片目氛围图铺满整页、
    // glow=主题色光晕、none=无；用户设置另有总开关。
    DetailField("backdropStyle", "沉浸背景样式", choices = listOf("ambient", "glow", "none")),
    DetailField("backdropOpacity", "沉浸背景强度", 0.0, 0.6, 0.28),
    DetailField("sourceSp", "站源名字号", 11.0, 18.0, 13.0),
    DetailField("sourceMetaSp", "站源说明字号", 10.0, 16.0, 11.0),
    DetailField("heroInk", "轮播标题色", color = true),
    DetailField("cardFill", "卡片底色", color = true),
    DetailField("cardInk", "卡片标题色", color = true),
    DetailField("cardMetaInk", "卡片副文色", color = true),
    DetailField("badgeFill", "角标底色", color = true),
    DetailField("badgeInk", "角标文字色", color = true),
    DetailField("tagFill", "标签底色", color = true),
    DetailField("tagInk", "标签文字色", color = true),
    DetailField("activeFill", "选中底色", color = true),
    DetailField("activeInk", "选中字体色", color = true),
    DetailField("tagStroke", "标签边框色", color = true),
    // 二级筛选配色（主题可改，auto=跟随全局配色，渲染时做可读性校正）。
    DetailField("filterFill", "二级选项底色", color = true),
    DetailField("filterInk", "二级选项字色", color = true),
    DetailField("filterActiveFill", "二级选中底色", color = true),
    DetailField("filterActiveInk", "二级选中字色", color = true),
    DetailField("filterStroke", "二级选项边框色", color = true),
 ).associateBy { it.key }

/**
 * 字段只通过校验后的新实例更新。
 * 私有 Map 不向外暴露，字段值仅保存 String 和 Double。
 */
@Immutable
class HomeDetail private constructor(private val fields: Map<String, Any>) {
    constructor() : this(emptyMap())
    fun has(key: String) = fields.containsKey(key)
    val active get() = fields.isNotEmpty()
    fun n(key: String, fallback: Float? = null): Float = (fields[key] as? Number)?.toFloat()
        ?.takeIf { it.isFinite() }
        ?: fallback?.takeIf { it.isFinite() }
        ?: detailFields.getValue(key).default.toFloat()
    fun s(key: String) = fields[key] as? String ?: detailFields.getValue(key).choices.firstOrNull() ?: "auto"
    fun edit(key: String, value: Any?): HomeDetail {
        if (value == null) {
            if (!fields.containsKey(key)) return this
            return HomeDetail(fields - key)
        }
        val validated = checked(key, value)
        if (fields[key] == validated) return this
        return HomeDetail(fields + (key to validated))
    }
    fun json() = JSONObject().also { j -> fields.forEach { (k, v) -> j.put(k, v) } }
    override fun equals(other: Any?) = other is HomeDetail && fields == other.fields
    override fun hashCode() = fields.hashCode()
    companion object {
        private val rgb = Regex("#[0-9a-fA-F]{6}")
        private fun checked(key: String, value: Any): Any {
            val field = requireNotNull(detailFields[key]) { "未知的首页细节字段 $key" }
            if (field.color || field.choices.isNotEmpty()) {
                require(value is String && (if (field.color) value == "auto" || value.matches(rgb) else value in field.choices)) { "${field.label}格式无效" }
                return value
            }
            require(value is Number && value.toDouble() in field.low..field.high) { "${field.label}超出范围" }
            return value.toDouble()
        }
        fun parse(home: JSONObject): HomeDetail {
            if (!home.has("detail")) return HomeDetail()
            val j = requireNotNull(home.optJSONObject("detail")) { "home.detail 需要对象" }
            return HomeDetail(j.keys().asSequence().associateWith { checked(it, j.get(it)) })
        }
    }
}
