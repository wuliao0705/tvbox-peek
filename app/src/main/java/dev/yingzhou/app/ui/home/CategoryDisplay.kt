package dev.yingzhou.app.ui.home

// 作者：无聊
import android.content.Context
import dev.yingzhou.app.data.getStringSafe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * 分类显示（主界面分类小显示 + 点分类动态进入 + 二级筛选按键）：
 * 用户偏好与主题分工——
 * - 本文件是「用户设置」真源：进分类几卡一行、动态效果档位、
 *   分类小显示/沉浸背景/筛选默认展开开关。设置页与首页功能区
 *   都改这里，首页/分类页实时读同一 StateFlow，不重启生效。
 * - 主题（HomeDetail detail 字段）管长相：二级分类位置
 *   （filterPlacement）、布局（filterLayout/filterColumns）、
 *   颜色（filterFill 等）、字号（filterSp/filterLabelSp）、
 *   分类小显示样式（tagMini*）、整页沉浸背景（backdrop*）。
 * 纯规则在 [CategoryDisplayRules]，可单测；存储只落本机偏好，
 * 不进主题文件、不碰数据源/分类 id/分页/播放链路。
 */

/** 动态效果档位：关 / 轻柔 / 灵动。系统减少动画恒优先于档位。 */
enum class CategoryMotionTier(val key: String, val label: String) {
    OFF("off", "关闭"),
    SUBTLE("subtle", "轻柔"),
    EXPRESSIVE("expressive", "灵动");

    companion object {
        fun of(raw: String?): CategoryMotionTier =
            entries.firstOrNull { it.key == raw?.trim() } ?: EXPRESSIVE
    }
}

data class CategoryDisplayPrefs(
    /** 进入分类后几卡一行：0=跟随主题，2/3/4=用户指定（手机竖屏）。 */
    val columnsPerRow: Int = 0,
    val motionTier: CategoryMotionTier = CategoryMotionTier.EXPRESSIVE,
    /** 主界面分类小显示（精选首页小图块/小胶囊条）开关。 */
    val showMiniCategories: Boolean = true,
    /** 整页沉浸背景开关（主题 backdropStyle 决定样式，此处总闸）。 */
    val immersiveBackdrop: Boolean = true,
    /** 二级筛选为按键式（filterPlacement=button）时进分类默认展开。 */
    val filterDefaultExpanded: Boolean = false,
) {
    fun normalized(): CategoryDisplayPrefs = copy(
        columnsPerRow = if (columnsPerRow in 2..4) columnsPerRow else 0,
    )

    fun toJson(): String = JSONObject()
        .put("columnsPerRow", normalized().columnsPerRow)
        .put("motionTier", motionTier.key)
        .put("showMiniCategories", showMiniCategories)
        .put("immersiveBackdrop", immersiveBackdrop)
        .put("filterDefaultExpanded", filterDefaultExpanded)
        .toString()

    /** 设置行/功能区状态文案：只报真实当前值。 */
    fun statusLabel(): String =
        (if (columnsPerRow == 0) "跟随主题列数" else "分类 $columnsPerRow 卡一行") +
            " · 动效${motionTier.label}" +
            if (showMiniCategories) " · 分类小显示开" else " · 分类小显示关"

    companion object {
        fun parse(text: String?): CategoryDisplayPrefs {
            if (text.isNullOrBlank()) return CategoryDisplayPrefs()
            return runCatching {
                val j = JSONObject(text)
                CategoryDisplayPrefs(
                    columnsPerRow = j.optInt("columnsPerRow", 0),
                    motionTier = CategoryMotionTier.of(j.optString("motionTier", "")),
                    showMiniCategories = j.optBoolean("showMiniCategories", true),
                    immersiveBackdrop = j.optBoolean("immersiveBackdrop", true),
                    filterDefaultExpanded = j.optBoolean("filterDefaultExpanded", false),
                ).normalized()
            }.getOrDefault(CategoryDisplayPrefs())
        }
    }
}

/** 一次分类进入的动效计划（纯数值，渲染层照此执行）。 */
data class CategoryMotionPlan(
    val enabled: Boolean,
    val enterMs: Int,
    val staggerMs: Int,
    val maxStaggerItems: Int,
    val scaleFrom: Float,
    val slideDp: Float,
) {
    /** 第 index 张卡的入场延迟：封顶，长列表尾部不越等越久。 */
    fun delayMs(index: Int): Int =
        if (!enabled) 0 else index.coerceIn(0, maxStaggerItems) * staggerMs

    companion object {
        val NONE = CategoryMotionPlan(false, 0, 0, 0, 1f, 0f)
    }
}

object CategoryDisplayRules {

    /**
     * 动效计划：档位 × 系统减少动画。减少动画或关档恒 NONE
     * （信息靠静态层级承载）；轻柔只淡入+微升，灵动加缩放与
     * 更明显的错峰。时长对齐 YzMotion 阶梯（medium 档）。
     */
    fun motionPlan(tier: CategoryMotionTier, reducedMotion: Boolean): CategoryMotionPlan =
        when {
            reducedMotion || tier == CategoryMotionTier.OFF -> CategoryMotionPlan.NONE
            tier == CategoryMotionTier.SUBTLE ->
                CategoryMotionPlan(true, enterMs = 250, staggerMs = 18,
                    maxStaggerItems = 8, scaleFrom = 0.985f, slideDp = 10f)
            else ->
                CategoryMotionPlan(true, enterMs = 350, staggerMs = 32,
                    maxStaggerItems = 10, scaleFrom = 0.94f, slideDp = 22f)
        }

    /**
     * 分类页列数裁决：列表卡恒 1 列、横卡手机恒 ≤2 列（卡形定义
     * 优先）；手机竖屏用户指定 2/3/4 真生效（跟随主题走主题列数）；
     * 宽屏取主题宽屏列数与用户指定较大者，不被手机档位砍小。
     * 精选首页不走这里（主题列数原样），只分类/文件夹页生效。
     */
    fun columnsInCategory(
        spec: HomeLayoutSpec,
        prefs: CategoryDisplayPrefs,
        viewportWidthDp: Float,
    ): Int {
        if (spec.cardStyle == "list") return 1
        val themeColumns = spec.columnsForViewport(viewportWidthDp)
        val wanted = prefs.normalized().columnsPerRow
        if (wanted == 0) return themeColumns
        val wide = viewportWidthDp.isFinite() && viewportWidthDp >= 600f
        val resolved = if (wide) maxOf(themeColumns, wanted) else wanted
        return if (spec.cardStyle == "landscape" && !wide) {
            resolved.coerceIn(1, 2)
        } else {
            resolved.coerceIn(1, 8)
        }
    }

    /** 二级筛选位置：belowRail=分类轨下（默认）/ aboveRail=分类轨上 / button=筛选按键折叠。 */
    fun filterPlacement(spec: HomeLayoutSpec): String =
        spec.detail.s("filterPlacement")
            .takeIf { it in setOf("belowRail", "aboveRail", "button") }
            ?: "belowRail"

    /**
     * 二级筛选布局：detail.filterLayout 显式设置优先；未设置时
     * 兼容旧主题顶层 filterStyle（compact=行式 / expanded=展开
     * 平铺 / chips=等宽网格），旧主题不改骨架也有真效果——
     * 此前 filterStyle 被渲染层忽略，选了等于没选。
     */
    fun filterLayout(spec: HomeLayoutSpec): String {
        // 2026-12-25 哥哥定稿：二级筛选恒为小胶囊横滑（rows）。
        // 旧主题 wrap 平铺/grid 等宽网格/chips 映射网格会变成大字
        // 网格平铺+大黑块（真机截图），全部归一到 rows；主题仍可
        // 调配色/字号（钳紧凑档）/间距/位置，不再决定骨架。
        return "rows"
    }

    /** 网格布局每行选项数（主题 filterColumns，钳 2–5）。 */
    fun filterColumns(spec: HomeLayoutSpec): Int =
        spec.detail.n("filterColumns").toInt().coerceIn(2, 5)

    /** 分类小显示是否渲染：用户开关 × 主题样式 × 形态（沉浸形态已有全部分类图块不重复）。 */
    fun miniCategoriesShown(
        spec: HomeLayoutSpec,
        prefs: CategoryDisplayPrefs,
        immersiveHome: Boolean,
        hasClasses: Boolean,
    ): Boolean = prefs.showMiniCategories && hasClasses && !immersiveHome &&
        spec.detail.s("tagMiniStyle") != "none"

    /** 整页沉浸背景样式：用户总闸关或主题 none 即无；ambient=当前片目氛围图，glow=主题色光晕。 */
    fun backdropStyle(spec: HomeLayoutSpec, prefs: CategoryDisplayPrefs): String {
        if (!prefs.immersiveBackdrop) return "none"
        return spec.detail.s("backdropStyle")
            .takeIf { it in setOf("ambient", "glow", "none") } ?: "ambient"
    }

    // 进入批次窗口：同一 enterKey 只在切换后短窗口内播入场，
    // 从详情返回/深滑复用不重播（时间注入可单测）。
    private var lastEnterKey: String = ""
    private var lastEnterAtMs: Long = 0L
    const val ENTER_WINDOW_MS: Long = 1_400L

    @Synchronized
    fun shouldAnimateEnter(enterKey: String, nowMs: Long): Boolean {
        if (enterKey != lastEnterKey) {
            lastEnterKey = enterKey
            lastEnterAtMs = nowMs
            return true
        }
        return nowMs - lastEnterAtMs in 0..ENTER_WINDOW_MS
    }

    /** 已选筛选计数（筛选按键徽章/分类头摘要）：空值（全部）不算已选。 */
    fun activeFilterCount(selected: Map<String, String>): Int =
        selected.values.count { it.isNotBlank() }

    /**
     * 进分类时二级筛选是否展开（2026-12-25 按键审计接线）：只认用户
     * 「二级筛选默认展开」开关——此前开关只落盘、进分类恒展开，
     * 关了等于没关。手动点功能行筛选键仍可随时展开/收起。
     */
    fun filtersVisibleOnEnterCategory(prefs: CategoryDisplayPrefs): Boolean =
        prefs.filterDefaultExpanded

    /** 筛选按键（filterPlacement=button）摘要：维度名串，已选时报已选数。 */
    fun filterButtonSummary(
        dimensionNames: List<String>,
        selected: Map<String, String>,
    ): String {
        val active = activeFilterCount(selected)
        if (active > 0) return "已选 $active 项筛选"
        val names = dimensionNames.map { it.trim() }.filter { it.isNotBlank() }
            .distinct().take(4)
        return if (names.isEmpty()) "地区 · 年代 · 类型等二级分类"
        else names.joinToString(" · ")
    }
}

/** 进程内单例真源：设置页/功能区写、首页读，改完即时生效不重载内容。 */
class CategoryDisplayStore private constructor(context: Context) {
    private val preferences =
        context.getSharedPreferences("category_display", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(
        CategoryDisplayPrefs.parse(preferences.getStringSafe(KEY, null)))
    val state: StateFlow<CategoryDisplayPrefs> = mutable.asStateFlow()

    @Synchronized
    fun update(transform: (CategoryDisplayPrefs) -> CategoryDisplayPrefs) {
        val next = transform(mutable.value).normalized()
        if (next == mutable.value) return
        preferences.edit().putString(KEY, next.toJson()).apply()
        mutable.value = next
    }

    companion object {
        private const val KEY = "prefs_v1"
        @Volatile private var instance: CategoryDisplayStore? = null
        fun get(context: Context): CategoryDisplayStore = instance ?: synchronized(this) {
            instance ?: CategoryDisplayStore(context.applicationContext).also { instance = it }
        }
    }
}
