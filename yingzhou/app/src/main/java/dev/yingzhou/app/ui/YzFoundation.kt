package dev.yingzhou.app.ui

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.appearance.inkContrast
import kotlin.math.abs

/**
 * 设计系统地基纯规则层（优化55 路A）。
 *
 * 对照口径（见 ~/workspace/yingzhou/大改造55-路A地基.md）：M3 Expressive
 * 「令牌不用裸值」、Netflix/Infuse「每屏一 hero、控件克制」、Spotify/微信读书
 * 「字阶分层、数字稳定」、WCAG 对比下限。此前这些数值散在 Theme/YzDesign/
 * YzPress/YzSkeleton 的调用处手写（字阶 15 档、对比阈值 7/5.4/5/4.6、
 * 按压缩放八种、禁用 alpha 四种、骨架条高五种），改一处要全仓搜。
 * 现收敛为唯一令牌源：本文件只定数值与纯判定，不画任何东西；
 * 组件只消费，单测锁定。所有数值与收敛前逐一相等，零视觉变化——
 * 本路是把地基钉牢，不是换一身皮；熟悉的按键位置与版式一律不动
 * （YouTube 改版被批不可预测的教训：位置稳定本身是可用性）。
 */

/**
 * 8pt 网格骨架阶梯：结构性间距（区块/卡片内边距/触控）走 4 的倍数，
 * 与 M3/主流内容 App 同节奏。密度例外明文登记：page=18、cardGap=14、
 * itemGap=10、sectionGap=28 是内容型货架的密度档（B站/爱奇艺同为
 * 12~16 密排），已真机定稿，不为凑 8pt 强改伤版式；新间距先查本阶梯，
 * 阶梯外数值必须在调用处写明理由。
 */
object YzGrid {
    /** 骨架阶梯（dp）：4 半步 + 8/12/16/24/32/40/48。 */
    val stepsDp: List<Float> = listOf(4f, 8f, 12f, 16f, 24f, 32f, 40f, 48f)

    /** 触控目标下限（M3 48dp）：视觉高可小于它，触控面不可。 */
    const val touchMinDp = 48f

    /** 任意间距吸附到最近骨架档（等距取大档，宁松勿挤）；负值按 0。 */
    fun snapDp(valueDp: Float): Float {
        val v = valueDp.coerceAtLeast(0f)
        return stepsDp.minWithOrNull(
            compareBy<Float> { abs(it - v) }.thenByDescending { it },
        ) ?: stepsDp.first()
    }

    fun isOnGrid(valueDp: Float): Boolean = valueDp in stepsDp
}

/** 一档字阶：字号/行高/字距（sp）。字重由 Theme 按档位语义给，不进令牌。 */
data class YzTypeStep(
    val sizeSp: Float,
    val lineHeightSp: Float,
    val letterSpacingSp: Float,
) {
    /** 行高比：标题档紧（约 1.14~1.25）、正文档松（约 1.44~1.48）。 */
    val lineHeightRatio: Float get() = lineHeightSp / sizeSp
}

/**
 * 字阶令牌源（15 档，与 Theme.yingzhouTypography 收敛前逐档相等）：
 * display 36/32/27 超大负字距是夜航签名；标题 25/22/20/19/16/14.5
 * 逐档收紧字距；正文 15/13.5/12.5 半号档是中文密排密度（微信读书式
 * 大行高保留：行高比 ≥1.44；字距为收敛前 M3 基线值 0.5/0.25/0.4 原样登记）；标签 13/11.5/11 反向拉开字距作眉题/编号。
 * 改字阶只改这里，Theme 与单测同步跟随。
 */
object YzTypeScale {
    val displayLarge = YzTypeStep(36f, 41f, -0.9f)
    val displayMedium = YzTypeStep(32f, 37f, -0.8f)
    val displaySmall = YzTypeStep(27f, 32f, -0.6f)
    val headlineLarge = YzTypeStep(25f, 31f, -0.5f)
    val headlineMedium = YzTypeStep(22f, 28f, -0.4f)
    val headlineSmall = YzTypeStep(20f, 26f, -0.3f)
    val titleLarge = YzTypeStep(19f, 25f, -0.25f)
    val titleMedium = YzTypeStep(16f, 21f, -0.15f)
    val titleSmall = YzTypeStep(14.5f, 20f, -0.1f)
    val bodyLarge = YzTypeStep(15f, 22f, 0.5f)
    val bodyMedium = YzTypeStep(13.5f, 20f, 0.25f)
    val bodySmall = YzTypeStep(12.5f, 18f, 0.4f)
    val labelLarge = YzTypeStep(13f, 18f, 0.2f)
    val labelMedium = YzTypeStep(11.5f, 16f, 0.5f)
    val labelSmall = YzTypeStep(11f, 15f, 0.4f)

    /** 标题组（display→title）字号严格递减，层级不靠颜色靠字阶。 */
    val titleSteps: List<YzTypeStep> = listOf(
        displayLarge, displayMedium, displaySmall,
        headlineLarge, headlineMedium, headlineSmall,
        titleLarge, titleMedium, titleSmall,
    )
    val bodySteps: List<YzTypeStep> = listOf(bodyLarge, bodyMedium, bodySmall)
    val labelSteps: List<YzTypeStep> = listOf(labelLarge, labelMedium, labelSmall)
}

/**
 * 等宽数字：评分/集数/时长/计数用它，数字变化不横跳（Spotify/Netflix
 * 数字稳定口径）。只开 tnum，不动字重字号；字体不支持时自动回退比例数字。
 */
fun TextStyle.yzTabularNumbers(): TextStyle =
    copy(fontFeatureSettings = "tnum")

/** 文字角色：对比下限按角色分档，不再各调用处手写 7/5.4/4.6。 */
enum class YzTextRole { Body, Secondary, Accent, Large }

/**
 * 色彩对比规则（WCAG 相对亮度比）：正文 7.0（AAA 级，主题任意换色都
 * 守得住）、次级文字日 5.0/夜 5.4（超 AA 4.5 又不拉平层级，夜间底深
 * 多守一档）、强调色/主色字 4.6（AA 之上留量化余量）、大字 3.0
 * （WCAG large text 下限）。判定复用 appearance.inkContrast 同一公式，
 * 不另写一套亮度计算造成两处口径漂移。
 */
object YzContrastRules {
    const val bodyMinimum = 7.0
    const val secondaryMinimumLight = 5.0
    const val secondaryMinimumDark = 5.4
    const val accentMinimum = 4.6
    const val largeMinimum = 3.0

    fun secondaryMinimum(dark: Boolean): Double =
        if (dark) secondaryMinimumDark else secondaryMinimumLight

    fun minimumFor(role: YzTextRole, dark: Boolean): Double = when (role) {
        YzTextRole.Body -> bodyMinimum
        YzTextRole.Secondary -> secondaryMinimum(dark)
        YzTextRole.Accent -> accentMinimum
        YzTextRole.Large -> largeMinimum
    }

    /** WCAG 大字判定：≥18sp，或 ≥14sp 且粗体。 */
    fun isLargeText(sizeSp: Float, bold: Boolean): Boolean =
        sizeSp >= 18f || (bold && sizeSp >= 14f)

    /** ARGB 前景/背景是否达到下限（alpha 通道不参与，与 legibleInk 同口径）。 */
    fun meets(inkArgb: Long, onArgb: Long, minimum: Double): Boolean =
        inkContrast(inkArgb, onArgb) >= minimum

    fun meetsRole(inkArgb: Long, onArgb: Long, role: YzTextRole, dark: Boolean): Boolean =
        meets(inkArgb, onArgb, minimumFor(role, dark))
}

/**
 * 按压分级（数值与收敛前各组件裸值逐一相等）：体量越大形变越克制。
 * 整行/整卡 .985 只给一口气、选项行 .98、主次/危险按钮 .97、
 * 分段/页签 .96、ghost/快捷键/区块动作 .95、chip .94、图标小键 .92
 * （小键形变放大才看得见）。新组件按体量选档，不许再手写新数值。
 */
object YzPressTier {
    const val row = .985f
    const val option = .98f
    const val primary = .97f
    const val segment = .96f
    /** 通用默认档（yzPressable 未指定体量时）。 */
    const val default = .965f
    const val action = .95f
    /** ghost 与 action 同档（弱行动/快捷键/区块动作）。 */
    const val ghost = action
    const val chip = .94f
    const val icon = .92f

    /** 焦点浮起档（遥控/键盘）：只浮一口气，网格里不挤邻居。 */
    const val focus = 1.03f
}

/**
 * 按压透明度联动纯公式：缩得越多越透（系数 1.4），焦点放大不透
 * （浮起要更实）。YzPress 只消费，单测锁定曲线单调。
 */
fun yzPressAlpha(scale: Float): Float =
    if (scale < 1f) (1f - (1f - scale) * 1.4f).coerceIn(0f, 1f) else 1f

/**
 * 视觉层级四级（每屏一 hero，Netflix/Infuse 口径）：Hero 是本屏唯一
 * 主角（大背景图/主视觉卡），Section 是区块标题，Content 是正文/卡片，
 * Meta 是元信息小字。映射只给字阶档与上间距，业务页排版时查表，
 * 不再每页自定「标题多大、离上面多远」；货架不堆噪音同理——
 * 同级元素同字阶同间距，层级靠阶梯不靠加装饰。
 */
enum class YzHierarchyLevel { Hero, Section, Content, Meta }

object YzHierarchy {
    fun typeStep(level: YzHierarchyLevel): YzTypeStep = when (level) {
        YzHierarchyLevel.Hero -> YzTypeScale.displaySmall
        YzHierarchyLevel.Section -> YzTypeScale.titleMedium
        YzHierarchyLevel.Content -> YzTypeScale.bodyLarge
        YzHierarchyLevel.Meta -> YzTypeScale.labelMedium
    }

    /** 上间距（dp）：hero 呼吸距 / 区块间隔 / 内容行距 / 元信息紧贴。 */
    fun topGapDp(level: YzHierarchyLevel): Float = when (level) {
        YzHierarchyLevel.Hero -> YzSpace.heroGap.value
        YzHierarchyLevel.Section -> YzSpace.sectionGap.value
        YzHierarchyLevel.Content -> YzSpace.rowGap.value
        YzHierarchyLevel.Meta -> YzSpace.tight.value
    }
}

/**
 * 骨架规格（与真卡同构不跳版）：海报 2:3、标题条 12、元信息条 10、
 * 列表形态标题 14/元信息 11、列表缩略宽 64、行间 6、末行收窄到 70%
 * （真段落末行不满行，骨架同理才不假）。YzSkeleton 只消费。
 */
object YzSkeletonSpec {
    const val posterAspect = 2f / 3f
    val titleBarHeight = 12.dp
    val metaBarHeight = 10.dp
    val listTitleBarHeight = 14.dp
    val listMetaBarHeight = 11.dp
    val listThumbWidth = 64.dp
    val lineGap = 6.dp
    const val lastLineFraction = .7f
    /** 文本行骨架默认行数上限：再多就是整页占位，应换状态卡。 */
    const val maxTextLines = 6
}
