package dev.yingzhou.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Icon
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 全 App 设计令牌「映舟·夜航」：签名形状是船头不对称圆角（左上大圆角、
 * 右下小切角，见 [YzShape]），签名纹理是斜向水痕/航迹（见 Immersive 背景
 * 与 [YzWakeMark]），签名排版是超大负字距标题 + 大写宽字距英文眉题 + 编号。
 * 按键位置按拇指热区重排：高频动作靠右下/居中放大，低频靠边收窄，
 * 页头动作下沉到标题基线行（见 SectionChrome），底栏格宽按频率加权
 * （见 GlassBottomBar）。页面只用这里的令牌，避免各写一套造成土味参差。
 */
object YzSpace {
    /** 页面左右边距：页头、区块标题、内容列表三者必须同值，左缘才对齐。 */
    val page = 18.dp
    val sectionGap = 28.dp
    val cardGap = 14.dp
    val itemGap = 10.dp
    val tight = 4.dp
    /** 页头/主视觉与首个区块之间的呼吸距。 */
    val heroGap = 20.dp
    /** 卡片内边距（玻璃卡/分组卡统一）。 */
    val cardPadding = 16.dp
    /** 空/错/载状态卡内边距。 */
    val statePadding = 24.dp
    /** chip 行、按钮行横向间距。 */
    val chipGap = 8.dp
    /** 列表行纵向间距。 */
    val rowGap = 12.dp
    /** 主/次行动并排时的间距（拇指防误触下限）。 */
    val actionGap = 12.dp
    /** 页头动作与标题的间距：动作贴右缘，标题让位不挤压。 */
    val headerActionGap = 12.dp
}

/**
 * 内页统一规格（优化53 路F 地基）：所有功能内页（设置/外观/播放偏好/插件/
 * 接口/日志等二级页）共用这一套尺寸与断点，页面只传真实数据与回调，
 * 不再各页手写行高、芯片高、横屏最大宽。颜色一律取 MaterialTheme
 * colorScheme（日夜/换主题/强调色自动跟随），本规格只定尺寸与规则，
 * 不写死任何颜色。纯规则在 [YzInnerRules]，单测锁定，改规格先改规则。
 */
object YzInnerSpec {
    /** 设置/选项行最小高：单行标题 56，带副题 64（见 YzInnerRules.rowMinHeightDp）。 */
    val rowMinHeight = 56.dp
    val rowMinHeightWithSubtitle = 64.dp
    /** 行横向内边距：行放在分组玻璃卡内时与卡内边距同值，文字列与分组标题对齐。 */
    val rowPaddingH = YzSpace.cardPadding
    val rowPaddingV = 10.dp
    /** 行首图标座边长（可选图标列，全行同列对齐）。 */
    val rowIconSeat = 40.dp
    /** 选择芯片触控目标下限（视觉高 chipVisualHeight，触控靠 minimumInteractive 补到 48）。 */
    val chipTouch = 48.dp
    val chipVisualHeight = 40.dp
    /** 分段控件段最小高（触控即视觉高）。 */
    val segmentedMinHeight = 48.dp
    /** 内页内容最大宽：横屏/平板居中收束，不拉满整屏（与设置主页 840 同口径）。 */
    val contentMaxWidth = 840.dp
    /** 双列断点：可用宽 ≥720 才双列（每列扣除页边距/列距后仍 ≥320）。 */
    val twoColumnBreakpoint = 720.dp
    val columnGap = 14.dp
    /** 底部弹层最大宽（横屏不拉满）；面色恒不透明 surface，见 YzBottomSheet。 */
    val sheetMaxWidth = 640.dp
    val sheetHandleHeight = 20.dp
    val sheetHandleWidth = 40.dp
    /** 弹窗/状态卡最大宽（横屏居中，竖屏留页边距）。 */
    val dialogMaxWidth = 420.dp
    /** 选中徽标文案（✓ 由 check 字形绘制，不靠字体 ✓ 字形漂移）。 */
    const val selectedBadgeLabel = "使用中"
}

/** 内页纯规则（无 Compose 依赖的数值判定，单测直接锁定；组件只消费结果）。 */
object YzInnerRules {
    /** 可用宽 → 列数：≥720 双列，否则单列。负宽按 0 处理（未测量态不误判双列）。 */
    fun columnsForWidth(widthDp: Float): Int =
        if (widthDp >= YzInnerSpec.twoColumnBreakpoint.value) 2 else 1

    fun isTwoColumn(widthDp: Float): Boolean = columnsForWidth(widthDp) == 2

    /** 内页内容实际宽：不超过 840，窄屏用满可用宽。 */
    fun contentMaxWidthDp(widthDp: Float): Float =
        widthDp.coerceAtLeast(0f).coerceAtMost(YzInnerSpec.contentMaxWidth.value)

    /** 底部弹层实际宽：不超过 640。 */
    fun sheetMaxWidthDp(widthDp: Float): Float =
        widthDp.coerceAtLeast(0f).coerceAtMost(YzInnerSpec.sheetMaxWidth.value)

    /** 弹窗实际宽：不超过 420，且两侧至少留页边距（18×2）。 */
    fun dialogMaxWidthDp(widthDp: Float): Float =
        (widthDp - YzSpace.page.value * 2f).coerceAtLeast(0f)
            .coerceAtMost(YzInnerSpec.dialogMaxWidth.value)

    /** 行最小高：带副题 64、单行 56，永不低于 56 触控下限。 */
    fun rowMinHeightDp(hasSubtitle: Boolean): Float =
        if (hasSubtitle) YzInnerSpec.rowMinHeightWithSubtitle.value
        else YzInnerSpec.rowMinHeight.value

    /** 双列时单列可用宽（扣两侧页边距与列距后均分），供页面判断卡片是否够宽。 */
    fun columnWidthDp(widthDp: Float): Float {
        val content = contentMaxWidthDp(widthDp)
        val cols = columnsForWidth(widthDp)
        val gaps = YzSpace.page.value * 2f + YzInnerSpec.columnGap.value * (cols - 1)
        return ((content - gaps) / cols).coerceAtLeast(0f)
    }
}

/** 设置行右端主信号判定（纯规则）：自定义槽 > 选中徽标 > 右值+箭头 > 右值 > 箭头 > 无。 */
enum class YzRowTrailing { Custom, Badge, ValueChevron, Value, Chevron, None }

fun yzRowTrailing(
    selected: Boolean,
    hasValue: Boolean,
    hasCustomTrailing: Boolean,
    showChevron: Boolean,
): YzRowTrailing = when {
    hasCustomTrailing -> YzRowTrailing.Custom
    selected -> YzRowTrailing.Badge
    hasValue && showChevron -> YzRowTrailing.ValueChevron
    hasValue -> YzRowTrailing.Value
    showChevron -> YzRowTrailing.Chevron
    else -> YzRowTrailing.None
}

/**
 * 内页内容收束盒：横屏/平板把内容居中限宽 840，竖屏用满。
 * 页头（SectionChrome）与本盒同宽，标题左缘与内容左缘恒对齐；
 * 页面把 LazyColumn/Column 放进来即可，不再各写 widthIn(max=…)。
 * 本盒不加横向内边距（页边距由内容自己按 YzSpace.page 给，避免双重垫）。
 */
@Composable
fun YzInnerContentBox(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier.widthIn(max = YzInnerSpec.contentMaxWidth).fillMaxWidth(),
        ) { content() }
    }
}

/** Modifier 版限宽：已在居中父容器内的内容直接挂，不必再套一层盒。 */
fun Modifier.yzInnerMaxWidth(): Modifier =
    this.widthIn(max = YzInnerSpec.contentMaxWidth).fillMaxWidth()

/**
 * 选中徽标「✓ 使用中」：实心主色船头小舱 + onPrimary 字，全 App 唯一选中徽标。
 * 设置行/选项行/主题卡等选中处共用，不再各页手绘「使用中/当前/✓」小块；
 * ✓ 用 check 字形绘制（字体 ✓ 字形随字体漂移、大小不一，见 YzRating 同口径）。
 */
@Composable
fun YzSelectedBadge(
    modifier: Modifier = Modifier,
    label: String = YzInnerSpec.selectedBadgeLabel,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.clip(YzShape.prowBadge).background(c.primary)
            .clearAndSetSemantics { contentDescription = "✓ $label" }
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SvgIcon("check", null, Modifier.size(12.dp), tint = c.onPrimary)
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = c.onPrimary,
            maxLines = 1,
        )
    }
}

/**
 * 圆角阶梯（全 App 唯一口径）：8 / 12 / 14 / 18 / 24 / 28 / 胶囊。
 * 页面出现 6/9/10/16/20/22dp 等阶梯外数值即视为自绘漂移，迁移时取最近档：
 * 小角标→xs、搜索框/小卡→small、控件/海报→control/poster、卡片→card、
 * 主视觉→hero、浮层/dock→sheet/dock、chip/按钮→chip。
 * MaterialTheme.shapes 由 Theme.kt 按同一阶梯派生，原生 M3 组件自动跟随。
 */
object YzRadius {
    /** 海报角标等微型标签。 */
    val badge = 4.dp
    /** 小缩略图、密集网格单元。 */
    val xs = 8.dp
    /** 搜索框、小卡、图标座（紧凑档）。 */
    val small = 12.dp
    val card = 18.dp
    val poster = 14.dp
    val chip = 999.dp
    val sheet = 28.dp
    /** 输入框/分段控件/快捷入口图标座等中型控件。 */
    val control = 14.dp
    /** 主视觉大卡/轮播/详情头图。 */
    val hero = 24.dp
    /** 悬浮玻璃 dock 与浮层。 */
    val dock = 28.dp
}

/**
 * 签名形状「船头 prow」：左上大圆角（船头迎水面）、右上中圆角、
 * 右下小切角（船尾收口）、左下中大圆角。对角不对称是全 App 的识别点：
 * 卡片/海报/按钮/选中态/dock 同源，静默态保留对称胶囊作对照，
 * 选中/主行动一切到 prow 形，用户不用读字就知道「这是当前/主行动」。
 * 方向恒向右（前进方向），不做镜像版，避免识别点被稀释。
 */
object YzShape {
    /** 主视觉/大卡：左上 28 大圆角、右下 6 小切角。 */
    val prow = RoundedCornerShape(
        topStart = 28.dp, topEnd = 10.dp, bottomEnd = 6.dp, bottomStart = 18.dp)
    /** 玻璃卡/分组卡。 */
    val prowCard = RoundedCornerShape(
        topStart = 24.dp, topEnd = 10.dp, bottomEnd = 6.dp, bottomStart = 16.dp)
    /** 海报/封面占位：竖幅上左上圆角收一档，不吃掉画面。 */
    val prowPoster = RoundedCornerShape(
        topStart = 18.dp, topEnd = 7.dp, bottomEnd = 5.dp, bottomStart = 12.dp)
    /** 主/次按钮（高 52）：左缘近胶囊、右缘切角收口。 */
    val prowButton = RoundedCornerShape(
        topStart = 20.dp, topEnd = 9.dp, bottomEnd = 6.dp, bottomStart = 16.dp)
    /** chip 选中/分段选中/图标座/快捷键座等中型控件。 */
    val prowControl = RoundedCornerShape(
        topStart = 16.dp, topEnd = 7.dp, bottomEnd = 5.dp, bottomStart = 12.dp)
    /** 状态图标座（72dp 大座）。 */
    val prowSeat = RoundedCornerShape(
        topStart = 26.dp, topEnd = 10.dp, bottomEnd = 6.dp, bottomStart = 18.dp)
    /** 编号徽标/角标等微型标签。 */
    val prowBadge = RoundedCornerShape(
        topStart = 8.dp, topEnd = 3.dp, bottomEnd = 2.dp, bottomStart = 6.dp)
    /** 浮层/sheet。 */
    val prowSheet = RoundedCornerShape(
        topStart = 32.dp, topEnd = 14.dp, bottomEnd = 8.dp, bottomStart = 22.dp)

    /**
     * dock 船头形：以底栏样式基准圆角派生，liquid 最张扬、minimal 最收敛，
     * 三种样式同识别点不同强度，不出现两套 dock 语言。
     */
    fun prowDock(radiusDp: Int): RoundedCornerShape {
        val r = radiusDp.coerceIn(10, 28)
        return RoundedCornerShape(
            topStart = (r + 8).dp, topEnd = (r * .55f).dp,
            bottomEnd = 7.dp, bottomStart = (r * .78f).dp)
    }
}

/** 水痕斜切标记：页头/区块/分组标题的统一锚点，斜向平行四边形感靠旋转实现。 */
@Composable
fun YzWakeMark(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    height: Dp = 18.dp,
) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.width(5.dp).height(height).rotate(18f)
            .shadow(4.dp, YzShape.prowBadge, clip = false,
                ambientColor = color.copy(alpha = YzAlpha.glow),
                spotColor = color.copy(alpha = YzAlpha.glow))
            .clip(YzShape.prowBadge)
            .background(yzAccentBrush(color, c.tertiary)),
    )
}

/** 编号徽标：区块/页头索引感（01、02…），与底栏顺序同源编号时一眼对位。 */
@Composable
fun YzIndexBadge(index: Int, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.shadow(3.dp, YzShape.prowBadge, clip = false,
                ambientColor = c.primary.copy(alpha = .22f),
                spotColor = c.primary.copy(alpha = .18f))
            .clip(YzShape.prowBadge)
            .background(Brush.linearGradient(listOf(
                c.primaryContainer.copy(alpha = .92f),
                c.primaryContainer.copy(alpha = .55f))))
            .border(1.dp, yzSelectedEdgeBrush(c.primary), YzShape.prowBadge)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            index.toString().padStart(2, '0'),
            style = MaterialTheme.typography.labelMedium.yzTabularNumbers()
                .copy(letterSpacing = 1.sp),
            fontWeight = FontWeight.Bold,
            color = c.onPrimaryContainer,
            maxLines = 1,
        )
    }
}

/** 英文眉题：大写 + 宽字距，夜航排版的签名小字；中文眉题同样适用（只加字距）。 */
@Composable
fun YzEyebrow(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    Text(
        text.uppercase(),
        modifier = modifier,
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.2.sp),
        fontWeight = FontWeight.Bold,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * 透明度令牌：玻璃、描边、发丝线、禁用态全 App 同值。
 * 日夜差异只在玻璃透度（夜间背景深、需更实才可读），其余共用。
 */
object YzAlpha {
    val glassLight = .78f
    val glassDark = .80f
    val frostedLight = .86f
    val frostedDark = .88f
    /** 玻璃卡/chip 描边（12 条：原 0f 等于没画边框，全 App 卡片无框根因）。 */
    val border = .55f
    /** 分隔发丝线。 */
    val hairline = .40f
    /** 禁用态文字/图标。 */
    val disabled = .38f
    /** 禁用态整件分级（优化55 路A，数值与原裸值相等）：行/chip 最退、
     *  图标座次之、按钮/卡面居中、主按钮保留存在感（主行动禁用也要一眼可见）。 */
    val disabledRow = .55f
    val disabledIcon = .60f
    val disabledSurface = .62f
    val disabledPrimary = .70f
    /** 海报上叠字/角标的压暗底。 */
    val scrim = .58f
    /** 背景水痕线：日间极淡、夜间略显，克制不抢字。 */
    val wakeLight = .055f
    val wakeDark = .09f
    /** 航迹光带（宽而淡的斜向光）。 */
    val wakeBandLight = .045f
    val wakeBandDark = .075f
    /** 玻璃斜向光泽（左上受光面）：日间强、夜间弱，压在卡面之上内容之下。 */
    val sheenLight = .16f
    val sheenDark = .08f
    /** 玻璃描边顶缘高光（渐变描边的起笔端）。 */
    val edgeLight = .85f
    val edgeDark = .34f
    /** 选中面外发光阴影（chip/分段/主按钮/底栏共用强度）。 */
    val glow = .38f
}

/** 阴影阶梯：卡片轻浮、浮层/dock 高浮；颜色由调用方取主色低透明。 */
object YzElevation {
    val card = 3.dp
    val raised = 8.dp
    /** 浮层/dock 深影：与主色低透明阴影叠用，浮感来自色影而非黑影。 */
    val floating = 16.dp
    /** 选中小件（chip/分段段/图标座）微浮。 */
    val selected = 6.dp
}

/**
 * 玻璃渐变描边：顶缘受光（白）→ 侧缘发丝 → 底缘主色微光。
 * 单色描边是平面感主因；全 App 玻璃件统一走这支笔，日夜只换强度。
 */
fun yzEdgeBrush(dark: Boolean, primary: Color, outline: Color): Brush =
    Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (dark) YzAlpha.edgeDark else YzAlpha.edgeLight),
            outline.copy(alpha = YzAlpha.border),
            primary.copy(alpha = if (dark) .30f else .22f),
        ),
    )

/** 玻璃斜向光泽层：左上亮面斜切到中段消失，模拟玻璃反光而非平涂。 */
fun yzSheenBrush(dark: Boolean): Brush = Brush.linearGradient(
    listOf(
        Color.White.copy(alpha = if (dark) YzAlpha.sheenDark else YzAlpha.sheenLight),
        Color.White.copy(alpha = 0f),
    ),
)

/** 选中面渐变描边：白起笔→主色收尾，与选中渐变面同方向。 */
fun yzSelectedEdgeBrush(primary: Color): Brush = Brush.linearGradient(
    listOf(Color.White.copy(alpha = .45f), primary.copy(alpha = .55f)),
)

// 按压缩放走共享件 YzPress.yzPressScale（分级口径见该文件），本文件只接线。
/** 焦点环判定（遥控器/键盘）：聚焦时描边升主色 2dp，与按压收缩叠加不冲突。 */
@Composable
fun MutableInteractionSource.yzFocused(): Boolean {
    val focused by collectIsFocusedAsState()
    return focused
}

/**
 * 区块标题「夜航索引」：编号徽标/水痕斜切锚点 + 标题（副题下沉到标题下，
 * 不再与标题同行抢宽截断）+ 右置动作。动作是区块内最高频按键（查看全部类），
 * 固定贴右缘、prow 形、48 触摸高，拇指顺滚动方向自然落点；
 * 标题与动作之间留水痕发丝线把视线引向动作。index/eyebrow 可选，
 * 传编号时与页头/底栏同源编号，滚动中一眼知道自己在第几区块。
 */
@Composable
fun YzSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
    index: Int? = null,
    eyebrow: String = "",
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().padding(start = YzSpace.page, end = YzSpace.rowGap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YzSpace.itemGap),
    ) {
        if (index != null) YzIndexBadge(index) else YzWakeMark(height = 20.dp)
        // 标题占自由宽 3/4、水痕引线 1/4：长标题不被引线挤到截断。
        Column(Modifier.weight(3f, fill = false)) {
            if (eyebrow.isNotBlank()) YzEyebrow(eyebrow)
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(
                    letterSpacing = (-0.15).sp),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // 水痕引线：标题到动作之间的渐隐发丝线，弱化时不抢字。
        Box(
            Modifier.weight(1f).height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            colors.primary.copy(alpha = 0f),
                            colors.outlineVariant.copy(alpha = YzAlpha.hairline),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
        if (actionLabel.isNotBlank() && onAction != null) {
            val actionSource = remember { MutableInteractionSource() }
            Row(
                Modifier.heightIn(min = YzIcon.touch).yzPressScale(actionSource, YzPressTier.action)
                    .shadow(YzElevation.card, YzShape.prowControl, clip = false,
                        ambientColor = colors.primary.copy(alpha = .16f),
                        spotColor = colors.primary.copy(alpha = .12f))
                    .clip(YzShape.prowControl)
                    .background(yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
                    .border(1.dp, yzEdgeBrush(LocalThemeDark.current,
                        colors.primary, colors.outlineVariant), YzShape.prowControl)
                    .clickable(interactionSource = actionSource,
                        indication = null, role = Role.Button, onClick = onAction)
                    .padding(start = 14.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                    maxLines = 1,
                )
                SvgIcon("chevron", null, Modifier.size(16.dp), tint = colors.primary)
            }
        }
    }
}

/**
 * 选择芯片（内页统一口径，优化53）：选中实心主色渐变 + ✓ 字形 + 船头形，
 * 未选静默玻璃面 + 发丝描边 + 胶囊形；触控目标恒 ≥48
 * （minimumInteractive 补足，视觉高 YzInnerSpec.chipVisualHeight）。
 * onClick=null 的纯展示标签不带 ✓（不是选择态，不冒充已选）。
 * 调用方传 icon 时以图标为准、不叠 ✓，避免双图标挤宽。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YzChip(label: String, selected: Boolean, modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null, enabled: Boolean = true, icon: String? = null) {
    val c = MaterialTheme.colorScheme
    // 优化23：选中切换字/图标色交叉淡入（与底栏选中同节奏），形状切换
    // 保持瞬时——船头形本身就是选中信号，形状动画反而糊掉信号。
    val ink by animateColorAsState(
        if (selected) c.onPrimary else c.onSurfaceVariant,
        YzMotion.selection(rememberYzReducedMotion()), label = "yzChipInk")
    // 夜航签名：选中切船头形、未选中留胶囊，形状本身就是选中信号；
    // 左缘大圆角侧多留内边距，右缘切角侧收紧，文字视觉居中。
    val shape = if (selected) YzShape.prowControl else RoundedCornerShape(YzRadius.chip)
    val source = remember { MutableInteractionSource() }
    val focused = source.yzFocused()
    Box(
        modifier
            .then(if (onClick != null) Modifier.minimumInteractiveComponentSize() else Modifier)
            .then(if (onClick != null && enabled) Modifier.yzPressScale(source, YzPressTier.chip) else Modifier)
            .alpha(if (enabled) 1f else YzAlpha.disabledRow)
            .then(if (selected) Modifier.shadow(YzElevation.selected, shape, clip = false,
                ambientColor = c.primary.copy(alpha = YzAlpha.glow),
                spotColor = c.primary.copy(alpha = YzAlpha.glow)) else Modifier)
            .clip(shape)
            .background(
                if (selected) yzSelectedBrush(c.primary)
                else yzQuietBrush(c.surfaceContainerHigh, c.surfaceContainer))
            .border(if (focused && enabled) 2.dp else 1.dp,
                if (focused && enabled) Brush.linearGradient(
                    listOf(c.primary, c.primary))
                else if (selected) yzSelectedEdgeBrush(c.primary)
                else yzEdgeBrush(LocalThemeDark.current, c.primary, c.outlineVariant),
                shape)
            .then(if (onClick != null) Modifier.clickable(
                interactionSource = source, indication = null, enabled = enabled,
                role = Role.Button, onClick = onClick) else Modifier)
            .then(if (onClick != null) Modifier.semantics { this.selected = selected } else Modifier)
            .heightIn(min = YzInnerSpec.chipVisualHeight)
            .padding(start = if (selected) 16.dp else 14.dp,
                end = if (selected) 12.dp else 14.dp, top = 8.dp, bottom = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // 选中 ✓：与设置行「✓ 使用中」徽标同信号，扫读不用只靠颜色判选中。
            if (selected && onClick != null && icon == null) {
                SvgIcon("check", null, Modifier.size(14.dp),
                    tint = if (enabled) ink else ink.copy(alpha = YzAlpha.disabled))
            } else if (icon != null) SvgIcon(icon, null, Modifier.size(16.dp),
                tint = if (enabled) ink else ink.copy(alpha = YzAlpha.disabled))
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (enabled) ink else ink.copy(alpha = YzAlpha.disabled),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 图标尺寸三档：行内 18 / 标准 22 / 页头与空态 26。触摸目标永远 ≥48，不随图标缩小。 */
object YzIcon {
    val inline = 18.dp
    val standard = 22.dp
    val header = 26.dp
    val touch = 48.dp
}

/**
 * 带标签快捷键（豆瓣/Archive 式宫格入口）：图标上、文字下，一眼知道去哪。
 * 取代无标签小图标横滑条——找不到入口、靠猜图标是土味与难用的主因。
 */
@Composable
fun YzQuickAction(
    icon: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    description: String = label,
    compact: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    Column(
        modifier.yzPressScale(source, YzPressTier.action).clip(YzShape.prowCard)
            .yzFocusRing(source, YzShape.prowCard)
            .then(if (selected) Modifier.background(
                c.primaryContainer.copy(alpha = .50f)) else Modifier)
            .clickable(interactionSource = source, indication = null,
                role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description; this.selected = selected }
            .heightIn(min = if (compact) 56.dp else 68.dp)
            .padding(vertical = if (compact) 6.dp else 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp),
    ) {
        // 图标座恒船头形（宫格入口是主界面高频键，座放大一档拇指好落）；
        // 选中再上渐变面 + 标签下航迹线，未选中静默玻璃作对照。
        val seat = YzShape.prowControl
        Box(
            Modifier.size(if (compact) 38.dp else 46.dp)
                .then(if (selected) Modifier.shadow(YzElevation.selected, seat, clip = false,
                    ambientColor = c.primary.copy(alpha = YzAlpha.glow),
                    spotColor = c.primary.copy(alpha = YzAlpha.glow)) else Modifier)
                .clip(seat)
                .background(
                    if (selected) yzSelectedBrush(c.primary)
                    else yzQuietBrush(c.surfaceContainerHigh, c.surfaceContainer))
                .border(1.dp,
                    if (selected) yzSelectedEdgeBrush(c.primary)
                    else yzEdgeBrush(LocalThemeDark.current, c.primary, c.outlineVariant), seat),
            contentAlignment = Alignment.Center,
        ) {
            SvgIcon(icon, null, Modifier.size(if (compact) 19.dp else YzIcon.standard),
                tint = if (selected) c.onPrimary else c.onSurface)
        }
        Text(
            label,
            style = if (compact) MaterialTheme.typography.labelSmall
                else MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) c.onSurface else c.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // 航迹线预留高：选中/未选中同高，切换不跳动。
        Box(
            Modifier.width(20.dp).height(3.dp).clip(YzShape.prowBadge)
                .then(if (selected) Modifier.background(
                    Brush.horizontalGradient(listOf(c.primary, c.tertiary.copy(alpha = .25f))))
                    else Modifier),
        )
    }
}

/**
 * 文字页签（下划线式）：一级视图切换用它，不用一排 FilterChip。
 * chip 只留给筛选条件；页签与筛选混排同形是层级混乱的来源。
 */
@Composable
fun YzTextTabs(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    // 调用方已给页边距时传 0.dp，避免双重内边距使页签与内容左缘对不齐。
    horizontalPadding: Dp = YzSpace.page,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState())
            .padding(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            val tabSource = remember(index) { MutableInteractionSource() }
            // 优化23：下划线左锚生长/收缩 + 字色交叉，切换页签有方向感，
            // 不再旧线消失、新线凭空出现。
            val reducedMotion = rememberYzReducedMotion()
            val ink by animateColorAsState(
                if (active) c.onSurface else c.onSurfaceVariant,
                YzMotion.selection(reducedMotion), label = "yzTabInk")
            val wake by animateFloatAsState(
                if (active) 1f else 0f,
                YzMotion.selection(reducedMotion), label = "yzTabWake")
            Box(
                Modifier.heightIn(min = YzIcon.touch).yzPressScale(tabSource, YzPressTier.segment)
                    .clip(YzShape.prowControl)
                    .yzFocusRing(tabSource, YzShape.prowControl)
                    .selectable(active, interactionSource = tabSource,
                        indication = null, role = Role.Tab,
                        onClick = { onSelect(index) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    Modifier.padding(vertical = 12.dp),
                    maxLines = 1,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = ink,
                )
                // 航迹下划线：左锚起笔、向右渐隐拖尾（船行水痕），不再居中对称小胶囊。
                if (wake > 0f) Box(
                    Modifier.align(Alignment.BottomStart)
                        .width((34f * wake).dp).height(4.dp).alpha(wake)
                        .shadow(5.dp, YzShape.prowBadge, clip = false,
                            ambientColor = c.primary.copy(alpha = YzAlpha.glow),
                            spotColor = c.primary.copy(alpha = YzAlpha.glow))
                        .clip(YzShape.prowBadge)
                        .background(
                            Brush.horizontalGradient(
                                listOf(c.primary, c.tertiary.copy(alpha = .30f)))),
                )
            }
        }
    }
}

/** 评分：SVG 星 + 数字，替代各页手写的「★」字符（字形随字体漂移、大小不一）。 */
@Composable
fun YzRating(score: String, modifier: Modifier = Modifier, tint: Color? = null) {
    val color = tint ?: MaterialTheme.colorScheme.primary
    Row(
        modifier.semantics { contentDescription = "评分 $score" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SvgIcon("favorite-filled", null, Modifier.size(14.dp), tint = color)
        Text(
            score,
            // 等宽数字：评分变化不横跳（优化55 路A）。
            style = MaterialTheme.typography.labelMedium.yzTabularNumbers(),
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
        )
    }
}

/** 统一图标钮：48 触摸目标 + 22 图标 + 船头玻璃座 + 无障碍描述必填，杜绝小钮误触。 */
@Composable
fun YzIconButton(
    icon: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    tint: Color? = null,
) {
    val c = MaterialTheme.colorScheme
    val ink = tint ?: if (selected) c.primary else c.onSurfaceVariant
    YzIconSeat(description, onClick, modifier, enabled, selected) {
        SvgIcon(icon, null, Modifier.size(YzIcon.standard),
            tint = if (enabled) ink else ink.copy(alpha = YzAlpha.disabled))
    }
}

/** 图标座共享壳：glyph/ImageVector 两版共用一面玻璃，不再各绘一套。 */
@Composable
private fun YzIconSeat(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    selected: Boolean,
    content: @Composable () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val dark = LocalThemeDark.current
    val source = remember { MutableInteractionSource() }
    val focused = source.yzFocused()
    Box(
        modifier.size(YzIcon.touch)
            .then(if (enabled) Modifier.yzPressScale(source, YzPressTier.icon) else Modifier)
            .alpha(if (enabled) 1f else YzAlpha.disabledIcon)
            .then(if (selected) Modifier.shadow(YzElevation.selected,
                YzShape.prowControl, clip = false,
                ambientColor = c.primary.copy(alpha = YzAlpha.glow),
                spotColor = c.primary.copy(alpha = YzAlpha.glow)) else Modifier)
            .clip(YzShape.prowControl)
            // 船头玻璃座：选中主色容器面、静默斜向玻璃面，在氛围背景与海报上都立得住。
            .background(
                if (selected) Brush.linearGradient(listOf(
                    c.primaryContainer.copy(alpha = .92f),
                    c.primaryContainer.copy(alpha = .62f)))
                else yzQuietBrush(c.surfaceContainerHigh, c.surfaceContainer))
            .border(if (focused && enabled) 2.dp else 1.dp,
                if (focused && enabled) Brush.linearGradient(
                    listOf(c.primary, c.primary))
                else if (selected) yzSelectedEdgeBrush(c.primary)
                else yzEdgeBrush(dark, c.primary, c.outlineVariant),
                YzShape.prowControl)
            .clickable(interactionSource = source, indication = null,
                enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().background(yzSheenBrush(dark)))
        content()
    }
}

/**
 * 分组标题（内页统一口径，优化53）：水痕锚点 + 标题 + 可选真实计数徽标 +
 * 尾随水痕引线；subtitle 是真实状态说明（如「共 3 个源 · 1 个启用」），
 * 调用方只传真数据、不编造。actionLabel/onAction 给分组级动作
 * （如「添加」），触控 ≥48。旧签名 (text, modifier) 保持兼容。
 */
@Composable
fun YzGroupLabel(
    text: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    count: Int? = null,
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth()
            .padding(start = YzSpace.page, end = YzSpace.page, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        YzWakeMark(height = 14.dp)
        Column(Modifier.weight(1f, fill = false)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text.uppercase(),
                    style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 1.6.sp),
                    fontWeight = FontWeight.Bold,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                if (count != null) Box(
                    Modifier.clip(YzShape.prowBadge)
                        .background(c.surfaceContainerHigh.copy(alpha = .55f))
                        .border(1.dp, c.outlineVariant.copy(alpha = .45f), YzShape.prowBadge)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        count.toString(),
                        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = .6.sp),
                        fontWeight = FontWeight.Bold,
                        color = c.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            if (subtitle.isNotBlank()) Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 尾随水痕引线：分组标题与内容卡左缘同锚、右向渐隐收尾。
        Box(
            Modifier.weight(1f).height(1.dp).background(
                Brush.horizontalGradient(listOf(
                    c.primary.copy(alpha = .30f),
                    c.outlineVariant.copy(alpha = YzAlpha.hairline),
                    Color.Transparent))),
        )
        if (actionLabel.isNotBlank() && onAction != null) {
            val actionSource = remember { MutableInteractionSource() }
            Box(
                Modifier.heightIn(min = YzIcon.touch)
                    .yzPressScale(actionSource, YzPressTier.action)
                    .clip(YzShape.prowControl)
                    .clickable(interactionSource = actionSource, indication = null,
                        role = Role.Button, onClick = onAction)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = c.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 玻璃卡：全 App 内容卡的唯一面（分组/状态/列表卡共用）。
 * 船头形 + 斜向玻璃面 + 顶缘水痕光 + 主色微阴影，浮在氛围背景上；
 * onClick 非空时整卡可点。页面不再自绘 clip+background+border 三件套。
 */
@Composable
fun YzGlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    contentPadding: Dp = YzSpace.cardPadding,
    // 强调卡（主视觉/状态卡）：深影 + 主色描边收尾，层级高于普通分组卡。
    elevated: Boolean = false,
    content: @Composable () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val dark = LocalThemeDark.current
    val shape = YzShape.prowCard
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .then(if (onClick != null && enabled)
                Modifier.yzPressScale(source, YzPressTier.row) else Modifier)
            .alpha(if (enabled) 1f else YzAlpha.disabledSurface)
            // 单层色影（2026-12-23 卡顿审计 P0-2：旧双 shadow 每卡付两次
            // 阴影渲染，列表滚动是过绘制大头）。ambient 走主色晕、spot 走
            // 黑影定形，一次 shadow 同时保留两种影感；深影只给 elevated。
            .shadow(if (elevated) YzElevation.floating else YzElevation.raised,
                shape, clip = false,
                ambientColor = c.primary.copy(alpha = if (dark) .30f else .20f),
                spotColor = Color.Black.copy(alpha = if (dark) .34f else .14f))
            .clip(shape)
            // 卡面+斜向光泽+底缘回落合并为一个 drawBehind（旧版 background
            // + 两个 matchParentSize Box 共三层绘制节点）；绘制顺序与旧版一致。
            .drawBehind {
                drawRect(yzCardBrush(c.surfaceContainerHigh, c.surfaceContainer))
                drawRect(yzSheenBrush(dark))
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            c.primary.copy(alpha = if (dark) .10f else .05f),
                        ),
                        startY = size.height - 28.dp.toPx(),
                        endY = size.height,
                    ),
                )
            }
            .border(1.dp, yzEdgeBrush(dark,
                if (elevated) c.primary else c.primary.copy(alpha = .7f),
                c.outlineVariant), shape)
            .then(if (onClick != null) Modifier.clickable(
                interactionSource = source, indication = null, enabled = enabled,
                role = Role.Button, onClick = onClick) else Modifier),
    ) {
        // 顶缘水痕光：船头大圆角侧起笔向右渐隐，每张卡同识别点；
        // 内边距太小时不画，避免压住内容。
        if (contentPadding >= 12.dp) Box(
            Modifier.align(Alignment.TopStart)
                .padding(start = 22.dp).width(46.dp).height(3.dp)
                .clip(YzShape.prowBadge)
                .background(
                    Brush.horizontalGradient(
                        listOf(c.primary.copy(alpha = .55f), Color.Transparent))),
        )
        Box(Modifier.padding(contentPadding)) { content() }
    }
}

/**
 * 分段控件：船头玻璃轨道 + 船头选中段（与 chip 同选中渐变），段高 48。
 * 二至四选一的互斥切换用它；多选筛选仍用 YzChip，页签仍用 YzTextTabs。
 */
@Composable
fun YzSegmented(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    icons: List<String?> = emptyList(),
    // 工具栏内嵌时传 false：按内容宽，不等分拉满整行。
    fillWidth: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    // 轨道船头形、选中段船头形，未选中段无面：形状层级与 chip 同语言。
    val track = YzShape.prowButton
    Row(
        modifier.shadow(YzElevation.card, track, clip = false,
                ambientColor = c.primary.copy(alpha = .14f),
                spotColor = c.primary.copy(alpha = .10f))
            .clip(track)
            .background(yzQuietBrush(c.surfaceContainerHigh, c.surfaceContainer))
            .border(1.dp, yzEdgeBrush(LocalThemeDark.current, c.primary,
                c.outlineVariant), track)
            .selectableGroup()
            .padding(YzSpace.tight),
        horizontalArrangement = Arrangement.spacedBy(YzSpace.tight),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            val segSource = remember(index) { MutableInteractionSource() }
            // 优化23：选中面交叉淡入淡出 + 字色交叉 + 阴影生长，段间切换
            // 不再硬跳（此前只有底栏选中透镜有动画，分段/chip/页签全瞬时）。
            val reducedMotion = rememberYzReducedMotion()
            val face by animateFloatAsState(
                if (active) 1f else 0f,
                YzMotion.selection(reducedMotion), label = "yzSegFace")
            val ink by animateColorAsState(
                if (active) c.onPrimary else c.onSurfaceVariant,
                YzMotion.selection(reducedMotion), label = "yzSegInk")
            val glow by animateDpAsState(
                if (active) YzElevation.selected else 0.dp,
                YzMotion.selection(reducedMotion), label = "yzSegGlow")
            Box(
                Modifier.then(if (fillWidth) Modifier.weight(1f) else Modifier)
                    .yzPressScale(segSource, YzPressTier.segment)
                    .heightIn(min = YzInnerSpec.segmentedMinHeight)
                    .shadow(glow, YzShape.prowControl, clip = false,
                        ambientColor = c.primary.copy(alpha = YzAlpha.glow),
                        spotColor = c.primary.copy(alpha = YzAlpha.glow))
                    .clip(YzShape.prowControl)
                    .yzFocusRing(segSource, YzShape.prowControl)
                    .selectable(active, interactionSource = segSource,
                        indication = null, role = Role.RadioButton,
                        onClick = { onSelect(index) })
                    .padding(start = 14.dp, end = 12.dp, top = YzSpace.itemGap, bottom = YzSpace.itemGap),
                contentAlignment = Alignment.Center,
            ) {
                if (face > 0f) Box(
                    Modifier.matchParentSize().alpha(face)
                        .background(yzSelectedBrush(c.primary))
                        .border(1.dp, yzSelectedEdgeBrush(c.primary),
                            YzShape.prowControl),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    icons.getOrNull(index)?.let { glyph ->
                        SvgIcon(glyph, null, Modifier.size(16.dp), tint = ink)
                    }
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * 主按钮：船头形选中渐变 + 52 高（比次按钮同高、靠形状与渐变分级）。
 * 图标进半透船头小座锚在左侧，标签居中偏左、尾随图标贴右缘，
 * 形成「座—字—向」的方向感，不再是居中一坨的通用胶囊。
 */
@Composable
fun YzPrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: String? = null,
    trailingIcon: String? = null,
) {
    val c = MaterialTheme.colorScheme
    val shape = YzShape.prowButton
    val source = remember { MutableInteractionSource() }
    val focused = source.yzFocused()
    Box(
        modifier.heightIn(min = 52.dp)
            .then(if (enabled) Modifier.yzPressScale(source, YzPressTier.primary) else Modifier)
            .alpha(if (enabled) 1f else YzAlpha.disabledPrimary)
            .then(if (enabled) Modifier.shadow(YzElevation.raised, shape, clip = false,
                ambientColor = c.primary.copy(alpha = YzAlpha.glow),
                spotColor = c.primary.copy(alpha = YzAlpha.glow)) else Modifier)
            .clip(shape)
            .background(if (enabled) yzSelectedBrush(c.primary)
                else Brush.horizontalGradient(listOf(
                    c.surfaceContainerHigh.copy(alpha = .6f),
                    c.surfaceContainer.copy(alpha = .6f))))
            .border(if (focused && enabled) 2.dp else 1.dp,
                if (focused && enabled) Brush.linearGradient(
                    listOf(Color.White, Color.White))
                else if (enabled) yzSelectedEdgeBrush(c.primary)
                else yzEdgeBrush(LocalThemeDark.current, c.primary, c.outlineVariant),
                shape)
            .clickable(interactionSource = source, indication = null,
                enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(start = 14.dp, end = 16.dp, top = YzSpace.rowGap, bottom = YzSpace.rowGap),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) Box(
                Modifier.size(30.dp).clip(YzShape.prowBadge)
                    .background(Color.White.copy(alpha = if (enabled) .18f else .06f)),
                contentAlignment = Alignment.Center,
            ) {
                SvgIcon(icon, null, Modifier.size(YzIcon.inline),
                    tint = if (enabled) c.onPrimary
                        else c.onSurfaceVariant.copy(alpha = YzAlpha.disabled))
            }
            Text(label, style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (enabled) c.onPrimary
                    else c.onSurfaceVariant.copy(alpha = YzAlpha.disabled),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (trailingIcon != null) SvgIcon(trailingIcon, null,
                Modifier.size(16.dp),
                tint = if (enabled) c.onPrimary.copy(alpha = .85f)
                    else c.onSurfaceVariant.copy(alpha = YzAlpha.disabled))
        }
    }
}

/** 次按钮（tonal）：静默玻璃船头形 + 主色字，与主按钮同高同形、靠面色分级。 */
@Composable
fun YzTonalButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: String? = null,
) {
    val c = MaterialTheme.colorScheme
    val shape = YzShape.prowButton
    val source = remember { MutableInteractionSource() }
    val focused = source.yzFocused()
    Box(
        modifier.heightIn(min = 52.dp)
            .then(if (enabled) Modifier.yzPressScale(source, YzPressTier.primary) else Modifier)
            .alpha(if (enabled) 1f else YzAlpha.disabledSurface)
            .then(if (enabled) Modifier.shadow(YzElevation.card, shape, clip = false,
                ambientColor = c.primary.copy(alpha = .14f),
                spotColor = c.primary.copy(alpha = .10f)) else Modifier)
            .clip(shape)
            .background(yzQuietBrush(c.surfaceContainerHigh, c.surfaceContainer))
            .border(if (focused && enabled) 2.dp else 1.dp,
                if (focused && enabled) Brush.linearGradient(
                    listOf(c.primary, c.primary))
                else yzEdgeBrush(LocalThemeDark.current, c.primary,
                    c.outlineVariant), shape)
            .clickable(interactionSource = source, indication = null,
                enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(start = 18.dp, end = 16.dp, top = YzSpace.rowGap, bottom = YzSpace.rowGap),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (icon != null) SvgIcon(icon, null, Modifier.size(YzIcon.inline),
                tint = if (enabled) c.primary
                    else c.onSurfaceVariant.copy(alpha = YzAlpha.disabled))
            Text(label, style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) c.primary
                    else c.onSurfaceVariant.copy(alpha = YzAlpha.disabled),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 文字按钮：无面主色字，弱行动（查看全部/取消类）用，不与主次按钮抢层级。 */
@Composable
fun YzGhostButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    Box(
        modifier.heightIn(min = YzIcon.touch)
            .then(if (enabled) Modifier.yzPressScale(source, YzPressTier.action) else Modifier)
            .alpha(if (enabled) 1f else YzAlpha.disabledSurface)
            .clip(YzShape.prowControl)
            .yzFocusRing(source, YzShape.prowControl, enabled)
            .clickable(interactionSource = source, indication = null,
                enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(start = 16.dp, end = 12.dp, top = YzSpace.rowGap, bottom = YzSpace.rowGap),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) c.primary else c.onSurfaceVariant.copy(alpha = YzAlpha.disabled),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 拇指行动条：页面底部主/次行动的统一落位——主行动恒在右侧且更宽
 * （右手拇指热区 + 频率最高），次行动左侧收窄，间距防误触。
 * 无次行动时主行动整宽（最大触摸面）。调用方只给文案与回调，
 * 不再各页自排「取消/确定」左右顺序与宽度比。
 */
@Composable
fun YzThumbActionBar(
    primaryLabel: String,
    onPrimary: () -> Unit,
    modifier: Modifier = Modifier,
    secondaryLabel: String = "",
    onSecondary: (() -> Unit)? = null,
    primaryIcon: String? = null,
    primaryEnabled: Boolean = true,
) {
    Row(
        modifier.fillMaxWidth()
            .padding(horizontal = YzSpace.page, vertical = YzSpace.rowGap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YzSpace.actionGap),
    ) {
        if (secondaryLabel.isNotBlank() && onSecondary != null) {
            YzTonalButton(secondaryLabel, onSecondary, Modifier.weight(1f))
            YzPrimaryButton(primaryLabel, onPrimary, Modifier.weight(1.4f),
                enabled = primaryEnabled, icon = primaryIcon)
        } else {
            YzPrimaryButton(primaryLabel, onPrimary, Modifier.weight(1f),
                enabled = primaryEnabled, icon = primaryIcon)
        }
    }
}

/**
 * 水痕分隔线：左端主色起笔、向右渐隐拖尾，与页头收尾线同源。
 * 取代各页 HorizontalDivider 自配 alpha/粗细（0.5/1dp、.35/.4/.45 混用）。
 */
@Composable
fun YzHairline(modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    // 真画线（旧版只是 2dp 空 Spacer，全 App 分隔线实际不存在）：
    // 左端船头强调段起笔 + 向右渐隐拖尾，总高仍 2dp 不改调用方布局。
    Row(modifier.fillMaxWidth().height(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.width(26.dp).height(2.dp).clip(YzShape.prowBadge)
                .background(yzAccentBrush(c.primary, c.tertiary)),
        )
        Box(
            Modifier.weight(1f).height(1.dp).background(
                Brush.horizontalGradient(listOf(
                    c.outlineVariant.copy(alpha = YzAlpha.hairline + .14f),
                    Color.Transparent))),
        )
    }
}

/** 图标钮 ImageVector 版：与 glyph 版同船头玻璃座，供已持有 ImageVector 的调用方。 */
@Composable
fun YzIconButton(
    image: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    tint: Color? = null,
) {
    val c = MaterialTheme.colorScheme
    val ink = tint ?: if (selected) c.primary else c.onSurfaceVariant
    YzIconSeat(description, onClick, modifier, enabled, selected) {
        Icon(image, null, Modifier.size(YzIcon.standard),
            tint = if (enabled) ink else ink.copy(alpha = YzAlpha.disabled))
    }
}
