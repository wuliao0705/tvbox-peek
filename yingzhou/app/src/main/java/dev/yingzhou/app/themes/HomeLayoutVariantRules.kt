package dev.yingzhou.app.themes

// 作者：无聊
// 优化55：吸收 Koreplay 首页 DIY 机制（只学机制，不照抄代码/UI）。
// 学的是「声明式配置 + 条件变体 + 优先级/回落」：用户/主题只声明
// 「什么条件下用哪套首页布局」，选择逻辑收在纯函数里，不写死在页面。
// 本文件纯逻辑、无 Android/Compose 依赖可单测；未接首页/设置/主题导入，
// 变体只引用已有布局 id（HomeLayoutSpec 预设或 custom），不复制布局字段、
// 不引入分类数据/筛选值/数据源（与 HomeLayoutSpec 的 presentation-only 口径一致）。

/** 变体适用的横竖屏；[ANY] 表示横竖都适用。查询侧只应传 PORTRAIT/LANDSCAPE。 */
enum class HomeOrientation { PORTRAIT, LANDSCAPE, ANY }

/** 变体适用的深浅色；[ANY] 表示深浅都适用。 */
enum class HomeColorMode { LIGHT, DARK, ANY }

/** 命中层级：具体程度从高到低，DEFAULT/BUILTIN 为无命中时的回落。 */
enum class HomeLayoutMatchTier {
    EXACT,              // 分类 + 横竖屏 + 深浅色全中
    CATEGORY_ORIENTATION,
    CATEGORY_COLOR,
    CATEGORY,
    ORIENTATION_COLOR,
    ORIENTATION,
    COLOR,
    GENERIC,            // 三个维度全 ANY 的通用变体
    DEFAULT,            // 无命中，回落声明的默认变体
    BUILTIN,            // 无命中且无可用默认，回落内置布局
}

/**
 * 一条首页布局变体声明。
 * [categoryId] 为 null（或声明里的 "*"/"any"）表示不限分类；
 * [layoutId] 引用已有布局（layered-default/cinema-banner/clean-library/custom），
 * 本规则不校验它是否存在于当前主题，只校验形状，存在性归接线方回落处理。
 * [priority] 只在具体程度相同时分胜负，不能越级压过更具体的变体。
 */
data class HomeLayoutVariant(
    val id: String,
    val layoutId: String,
    val categoryId: String? = null,
    val orientation: HomeOrientation = HomeOrientation.ANY,
    val colorMode: HomeColorMode = HomeColorMode.ANY,
    val priority: Int = 0,
    val enabled: Boolean = true,
) {
    /** 归一化：去空白、分类通配写法收敛为 null。 */
    fun normalized(): HomeLayoutVariant = copy(
        id = id.trim(),
        layoutId = layoutId.trim(),
        categoryId = HomeLayoutVariantRules.normalizeCategory(categoryId),
    )
}

/** 一份声明式变体配置（数据契约本体）。 */
data class HomeLayoutVariantSet(
    val contractVersion: Int = HomeLayoutVariantRules.CONTRACT_VERSION,
    val variants: List<HomeLayoutVariant> = emptyList(),
    val defaultVariantId: String? = null,
)

/** 一次选择查询：当前分类（首页根为 null）、横竖屏、是否深色。 */
data class HomeLayoutQuery(
    val categoryId: String? = null,
    val orientation: HomeOrientation = HomeOrientation.PORTRAIT,
    val dark: Boolean = false,
)

/** 选择结果：选中的变体 + 命中层级 + 人话原因（供设置页预览/日志解释）。 */
data class HomeLayoutResolution(
    val variant: HomeLayoutVariant,
    val tier: HomeLayoutMatchTier,
    val specificity: Int,
    val reason: String,
) {
    val layoutId: String get() = variant.layoutId
    val isFallback: Boolean
        get() = tier == HomeLayoutMatchTier.DEFAULT || tier == HomeLayoutMatchTier.BUILTIN
}

object HomeLayoutVariantRules {

    /** 当前声明式契约版本；升版时同步放宽支持区间并补迁移/拒绝口径。 */
    const val CONTRACT_VERSION = 1
    const val MIN_SUPPORTED_VERSION = 1
    const val MAX_SUPPORTED_VERSION = 1

    /** 变体条数上限：声明文件是小配置，不接受无界列表拖慢每次选择。 */
    const val MAX_VARIANTS = 64
    const val MIN_PRIORITY = -100
    const val MAX_PRIORITY = 100
    const val MAX_CATEGORY_LENGTH = 64

    /** 内置回落：与 HomeLayoutSpec 出厂默认预设一致，任何配置坏掉都有首页可用。 */
    val BUILTIN_VARIANT = HomeLayoutVariant(id = "builtin-default", layoutId = "layered-default")

    private val ID_PATTERN = Regex("[a-z][a-z0-9._-]{1,63}")
    private val LAYOUT_ID_PATTERN = Regex("[a-z][a-z0-9._-]{1,63}")

    // 具体程度权重：分类 > 横竖屏 > 深浅色，且高一维恒压低维任意组合
    // （4 > 2+1、2 > 1），保证回落顺序可预期：先保分类，再保横竖，最后保深浅。
    private const val WEIGHT_CATEGORY = 4
    private const val WEIGHT_ORIENTATION = 2
    private const val WEIGHT_COLOR = 1

    /** 视口宽高判横竖：正方形/非法尺寸按竖屏（手机默认形态）。 */
    fun orientationFor(widthDp: Int, heightDp: Int): HomeOrientation =
        if (widthDp > heightDp && heightDp > 0) HomeOrientation.LANDSCAPE
        else HomeOrientation.PORTRAIT

    /** 分类归一化：空白/"*"/"any" 都是不限分类（null），其余去空白原样保留（大小写敏感）。 */
    fun normalizeCategory(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        return trimmed.takeIf { it.isNotEmpty() && it != "*" && !it.equals("any", ignoreCase = true) }
    }

    /**
     * 契约校验（导入/保存前的硬闸）：返回全部问题，空列表即合法。
     * 与 ThemeManifest 同口径：形状不对就明确报错，不静默修好。
     */
    fun validate(set: HomeLayoutVariantSet): List<String> {
        val errors = mutableListOf<String>()
        if (set.contractVersion !in MIN_SUPPORTED_VERSION..MAX_SUPPORTED_VERSION) {
            errors += "首页布局变体契约版本 ${set.contractVersion} 不受支持" +
                "（支持 $MIN_SUPPORTED_VERSION–$MAX_SUPPORTED_VERSION），请升级映舟或换用受支持版本的配置"
        }
        if (set.variants.size > MAX_VARIANTS) {
            errors += "首页布局变体太多（${set.variants.size}/$MAX_VARIANTS 条）"
        }
        val normalized = set.variants.map { it.normalized() }
        normalized.groupBy { it.id }.filterValues { it.size > 1 }.keys.forEach { id ->
            errors += "首页布局变体 ID 重复：$id"
        }
        set.variants.forEachIndexed { index, raw ->
            val v = normalized[index]
            val label = if (v.id.isNotEmpty()) "变体「${v.id}」" else "第 ${index + 1} 条变体"
            if (!ID_PATTERN.matches(v.id)) {
                errors += "$label ID「${raw.id}」无效：需 2–64 位、小写字母开头，只含小写字母/数字/._-"
            }
            if (!LAYOUT_ID_PATTERN.matches(v.layoutId)) {
                errors += "$label 布局 ID「${raw.layoutId}」无效：需 2–64 位、小写字母开头，只含小写字母/数字/._-"
            }
            val rawCategory = raw.categoryId
            if (rawCategory != null && rawCategory.isBlank()) {
                errors += "$label 分类为空：不限分类请省略 categoryId 或写 \"*\""
            } else if (v.categoryId != null &&
                (v.categoryId.length > MAX_CATEGORY_LENGTH ||
                    v.categoryId.any { it.code < 32 || it.code == 127 })
            ) {
                errors += "$label 分类「${v.categoryId}」无效：需不超过 $MAX_CATEGORY_LENGTH 字且无控制字符"
            }
            if (v.priority !in MIN_PRIORITY..MAX_PRIORITY) {
                errors += "$label 优先级 ${v.priority} 超出 $MIN_PRIORITY–$MAX_PRIORITY"
            }
        }
        // 同条件同优先级的启用变体胜负只能靠声明顺序，属声明歧义，导入时拒绝；
        // 同条件不同优先级是合法的显式覆盖（高优先级胜、低优先级被遮蔽）。
        normalized.filter { it.enabled }
            .groupBy { listOf(it.categoryId, it.orientation, it.colorMode, it.priority) }
            .values.filter { it.size > 1 }
            .forEach { group ->
                errors += "变体 ${group.joinToString("、") { "「${it.id}」" }} 条件与优先级完全相同，无法确定用哪条，" +
                    "请改优先级或删掉多余的"
            }
        val defaultId = set.defaultVariantId?.trim()
        if (set.defaultVariantId != null && defaultId.isNullOrEmpty()) {
            errors += "默认变体 ID 为空：不用默认请省略 defaultVariantId"
        } else if (defaultId != null) {
            val target = normalized.firstOrNull { it.id == defaultId }
            when {
                target == null -> errors += "默认变体「$defaultId」不存在"
                !target.enabled -> errors += "默认变体「$defaultId」已被禁用，不能作回落"
            }
        }
        return errors
    }

    fun isValid(set: HomeLayoutVariantSet): Boolean = validate(set).isEmpty()

    /**
     * 选择变体（运行时防御式，永不抛错）：
     * 1. 契约版本不受支持 → 直接内置回落，不猜新版字段语义；
     * 2. 启用且形状合法、条件命中的变体里，先比具体程度（分类>横竖>深浅），
     *    再比 priority 高者，再比声明靠前者；
     * 3. 无命中 → 声明的默认变体（其条件不再复核，它就是回落本身）；
     * 4. 仍无 → 内置 layered-default。
     * 形状非法的变体（坏 ID/坏布局 ID/优先级越界）在选择时跳过，
     * 但导入前应先过 [validate] 把问题报给声明方。
     */
    fun resolve(set: HomeLayoutVariantSet, query: HomeLayoutQuery): HomeLayoutResolution {
        if (set.contractVersion !in MIN_SUPPORTED_VERSION..MAX_SUPPORTED_VERSION) {
            return builtin("契约版本 ${set.contractVersion} 不受支持，回落内置布局")
        }
        val category = normalizeCategory(query.categoryId)
        val candidates = set.variants.mapIndexed { index, raw -> index to raw.normalized() }
            .filter { (_, v) -> v.enabled && shapeOk(v) && matches(v, category, query) }
        val best = candidates.sortedWith(
            compareByDescending<Pair<Int, HomeLayoutVariant>> { specificity(it.second) }
                .thenByDescending { it.second.priority }
                .thenBy { it.first },
        ).firstOrNull()
        if (best != null) {
            val v = best.second
            val score = specificity(v)
            return HomeLayoutResolution(v, tierOf(score), score, reasonOf(v, category, query))
        }
        val defaultId = set.defaultVariantId?.trim()
        val fallback = defaultId?.let { id ->
            set.variants.map { it.normalized() }
                .firstOrNull { it.id == id && it.enabled && shapeOk(it) }
        }
        if (fallback != null) {
            return HomeLayoutResolution(
                fallback, HomeLayoutMatchTier.DEFAULT, 0,
                "无变体命中当前条件，回落默认变体「${fallback.id}」",
            )
        }
        return builtin("无变体命中且无可用默认变体，回落内置布局")
    }

    private fun builtin(reason: String) = HomeLayoutResolution(
        BUILTIN_VARIANT, HomeLayoutMatchTier.BUILTIN, 0, reason,
    )

    private fun shapeOk(v: HomeLayoutVariant): Boolean =
        ID_PATTERN.matches(v.id) && LAYOUT_ID_PATTERN.matches(v.layoutId) &&
            v.priority in MIN_PRIORITY..MAX_PRIORITY

    private fun matches(v: HomeLayoutVariant, category: String?, query: HomeLayoutQuery): Boolean {
        // 分类专属变体只在该分类下命中；首页根（category=null）不吃分类变体。
        if (v.categoryId != null && v.categoryId != category) return false
        if (v.orientation != HomeOrientation.ANY && v.orientation != query.orientation) return false
        return when (v.colorMode) {
            HomeColorMode.ANY -> true
            HomeColorMode.DARK -> query.dark
            HomeColorMode.LIGHT -> !query.dark
        }
    }

    private fun specificity(v: HomeLayoutVariant): Int =
        (if (v.categoryId != null) WEIGHT_CATEGORY else 0) +
            (if (v.orientation != HomeOrientation.ANY) WEIGHT_ORIENTATION else 0) +
            (if (v.colorMode != HomeColorMode.ANY) WEIGHT_COLOR else 0)

    private fun tierOf(score: Int): HomeLayoutMatchTier = when (score) {
        WEIGHT_CATEGORY + WEIGHT_ORIENTATION + WEIGHT_COLOR -> HomeLayoutMatchTier.EXACT
        WEIGHT_CATEGORY + WEIGHT_ORIENTATION -> HomeLayoutMatchTier.CATEGORY_ORIENTATION
        WEIGHT_CATEGORY + WEIGHT_COLOR -> HomeLayoutMatchTier.CATEGORY_COLOR
        WEIGHT_CATEGORY -> HomeLayoutMatchTier.CATEGORY
        WEIGHT_ORIENTATION + WEIGHT_COLOR -> HomeLayoutMatchTier.ORIENTATION_COLOR
        WEIGHT_ORIENTATION -> HomeLayoutMatchTier.ORIENTATION
        WEIGHT_COLOR -> HomeLayoutMatchTier.COLOR
        else -> HomeLayoutMatchTier.GENERIC
    }

    private fun reasonOf(v: HomeLayoutVariant, category: String?, query: HomeLayoutQuery): String {
        val parts = mutableListOf<String>()
        if (v.categoryId != null) parts += "分类「$category」"
        if (v.orientation != HomeOrientation.ANY) {
            parts += if (query.orientation == HomeOrientation.LANDSCAPE) "横屏" else "竖屏"
        }
        if (v.colorMode != HomeColorMode.ANY) parts += if (query.dark) "深色" else "浅色"
        return if (parts.isEmpty()) "通用变体「${v.id}」命中"
        else "${parts.joinToString(" + ")}命中变体「${v.id}」"
    }

    /** 声明式解析结果：成功给归一化后的配置，失败给全部问题。 */
    sealed interface ParseResult {
        data class Success(val set: HomeLayoutVariantSet) : ParseResult
        data class Failure(val errors: List<String>) : ParseResult
    }

    private val TOP_FIELDS = setOf("contractVersion", "variants", "defaultVariantId")
    private val VARIANT_FIELDS =
        setOf("id", "layoutId", "categoryId", "orientation", "colorMode", "priority", "enabled")

    /**
     * 解析声明式数据（JSON 解码后的 Map 形态，与具体 JSON 库解耦）：
     * 未知字段拒绝（防新版字段被旧版静默吞掉）、类型严格、枚举只认
     * portrait/landscape/any 与 light/dark/any；解析后再过 [validate] 全量校验。
     */
    fun parse(raw: Map<String, Any?>): ParseResult {
        val errors = mutableListOf<String>()
        (raw.keys - TOP_FIELDS).forEach { errors += "首页布局变体配置含未支持的字段：$it" }

        val version = integral(raw["contractVersion"])
        if (!raw.containsKey("contractVersion")) {
            errors += "首页布局变体配置缺少 contractVersion"
        } else if (version == null) {
            errors += "contractVersion 需为整数（当前 ${raw["contractVersion"]}）"
        }

        val defaultId: String? = when (val d = raw["defaultVariantId"]) {
            null -> null
            is String -> d
            else -> { errors += "defaultVariantId 需为文本（当前 $d）"; null }
        }

        val variants = mutableListOf<HomeLayoutVariant>()
        when (val list = raw["variants"]) {
            null -> errors += "首页布局变体配置缺少 variants"
            !is List<*> -> errors += "variants 需为列表（当前 $list）"
            else -> list.forEachIndexed { index, item ->
                parseVariant(index, item, errors)?.let { variants += it }
            }
        }
        if (errors.isNotEmpty()) return ParseResult.Failure(errors)

        // 先拿未归一化形态过校验（空白分类等声明错误不能被归一化吞掉），
        // 通过后再归一化交付。
        val set = HomeLayoutVariantSet(
            contractVersion = version!!,
            variants = variants,
            defaultVariantId = defaultId?.trim(),
        )
        val problems = validate(set)
        return if (problems.isEmpty()) {
            ParseResult.Success(set.copy(variants = set.variants.map { it.normalized() }))
        } else ParseResult.Failure(problems)
    }

    private fun parseVariant(index: Int, item: Any?, errors: MutableList<String>): HomeLayoutVariant? {
        val label = "第 ${index + 1} 条变体"
        if (item !is Map<*, *>) {
            errors += "$label 需为对象（当前 $item）"; return null
        }
        val fields = mutableMapOf<String, Any?>()
        item.forEach { (k, v) ->
            if (k is String) fields[k] = v else errors += "$label 字段名需为文本（当前 $k）"
        }
        (fields.keys - VARIANT_FIELDS).forEach { errors += "$label 含未支持的字段：$it" }

        fun text(key: String, required: Boolean): String? = when (val v = fields[key]) {
            null -> { if (required) errors += "$label 缺少 $key"; null }
            is String -> v
            else -> { errors += "$label 的 $key 需为文本（当前 $v）"; null }
        }

        val id = text("id", required = true)
        val layoutId = text("layoutId", required = true)
        val categoryId = text("categoryId", required = false)
        val orientation = when (val o = text("orientation", required = false)?.trim()?.lowercase()) {
            null -> HomeOrientation.ANY
            "portrait" -> HomeOrientation.PORTRAIT
            "landscape" -> HomeOrientation.LANDSCAPE
            "any" -> HomeOrientation.ANY
            else -> { errors += "$label 的 orientation「$o」无效，可选 portrait/landscape/any"; HomeOrientation.ANY }
        }
        val colorMode = when (val c = text("colorMode", required = false)?.trim()?.lowercase()) {
            null -> HomeColorMode.ANY
            "light" -> HomeColorMode.LIGHT
            "dark" -> HomeColorMode.DARK
            "any" -> HomeColorMode.ANY
            else -> { errors += "$label 的 colorMode「$c」无效，可选 light/dark/any"; HomeColorMode.ANY }
        }
        val priority: Int = if (!fields.containsKey("priority") || fields["priority"] == null) {
            0
        } else {
            integral(fields["priority"]) ?: run {
                errors += "$label 的 priority 需为整数（当前 ${fields["priority"]}）"; 0
            }
        }
        val enabled: Boolean = when (val e = fields["enabled"]) {
            null -> true
            is Boolean -> e
            else -> { errors += "$label 的 enabled 需为 true/false（当前 $e）"; true }
        }
        if (id == null || layoutId == null) return null
        return HomeLayoutVariant(id, layoutId, categoryId, orientation, colorMode, priority, enabled)
    }

    /** 只认整数数值（Int/Long/整数值 Double），文本数字与小数一律拒绝。 */
    private fun integral(value: Any?): Int? {
        val number = value as? Number ?: return null
        val d = number.toDouble()
        if (!d.isFinite() || d % 1.0 != 0.0 || d < Int.MIN_VALUE || d > Int.MAX_VALUE) return null
        return d.toInt()
    }

    /** 导出为声明式数据（与 [parse] 往返一致），供主题/插件文件嵌入。 */
    fun toDeclarative(set: HomeLayoutVariantSet): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>(
            "contractVersion" to set.contractVersion,
            "variants" to set.variants.map { raw ->
                val v = raw.normalized()
                linkedMapOf<String, Any?>(
                    "id" to v.id,
                    "layoutId" to v.layoutId,
                ).apply {
                    v.categoryId?.let { put("categoryId", it) }
                    put("orientation", v.orientation.name.lowercase())
                    put("colorMode", v.colorMode.name.lowercase())
                    put("priority", v.priority)
                    put("enabled", v.enabled)
                }
            },
        )
        set.defaultVariantId?.trim()?.takeIf { it.isNotEmpty() }?.let { out["defaultVariantId"] = it }
        return out
    }
}
