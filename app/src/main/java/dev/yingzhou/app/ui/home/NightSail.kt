package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.ui.SvgIcon

/**
 * 「映舟·夜航」视觉原语（首页/推荐/搜索共用）：统一对称圆角
 * （主视觉 14 / 卡片与控件 12，与 YzShape 同值）、水痕斜线、
 * 编号索引、紧凑字阶。旧对角大圆角/收尖形真机判怪异，已退役。
 * 只管形状与排版，不碰数据与回调。
 */

/** 主视觉形：对称 14。 */
internal val NightSailHeroShape = RoundedCornerShape(14.dp)

/** 卡片/海报船头形：同对角逻辑收一档。 */
internal val NightSailCardShape = RoundedCornerShape(12.dp)

/** 面板船头形：搜索面板/状态卡用。 */
internal val NightSailPanelShape = RoundedCornerShape(12.dp)

/** 按键船头形：胶囊一端收尖，指向拇指侧。 */
internal val NightSailKeyShape = RoundedCornerShape(12.dp)

/** 主题圆角派生的船头形：尊重用户主题 radius，只改对角比例。 */
internal fun nightSailShape(radius: Dp): RoundedCornerShape =
    RoundedCornerShape(radius.coerceIn(8.dp, 12.dp))

/** 编号文案：01 / 02 … 99 以上原样。 */
internal fun nightIndexText(index: Int): String =
    (index + 1).toString().padStart(2, '0')

/**
 * 水痕斜线：三条平行斜线，越往下越短越淡，像船尾拖出的水痕。
 * 纯装饰，清除语义不进无障碍树。
 */
@Composable
internal fun NightWake(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    lines: Int = 3,
) {
    Canvas(modifier.clearAndSetSemantics { }) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val stroke = (h / (lines * 2.4f)).coerceAtLeast(1.2f)
        repeat(lines) { i ->
            val t = if (lines == 1) 0f else i / (lines - 1f)
            val y = h * (0.18f + 0.64f * t)
            val len = w * (1f - 0.34f * t)
            val rise = h * 0.22f
            drawLine(
                color = color.copy(alpha = 0.85f - 0.45f * t),
                start = Offset(0f, y + rise),
                end = Offset(len, y),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** 编号索引牌：压在海报左上角的「01」，黑底白字小牌。 */
@Composable
internal fun NightIndexBadge(index: Int, modifier: Modifier = Modifier) {
    Text(
        nightIndexText(index),
        modifier = modifier.clearAndSetSemantics { }
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = .58f))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        color = Color.White,
        fontSize = 11.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 1.sp,
        maxLines = 1,
    )
}

/**
 * 夜航货架头：幽灵大编号 + 大字标题错落 + 水痕线收尾，
 * 「全部/更多」动作键固定右端拇指区（带文字胶囊，不用小图标猜）。
 */
@Composable
internal fun NightShelfHeader(
    index: Int,
    title: String,
    modifier: Modifier = Modifier,
    meta: String = "",
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
    /** 紧凑节头（参考首页分区感）：标题+右侧箭头，不摆幽灵编号/水痕线。 */
    compact: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    if (compact) {
        Row(
            modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title.ifBlank { "精选" },
                fontSize = 16.sp, lineHeight = 20.sp,
                fontWeight = FontWeight.Bold, color = c.onBackground,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotBlank()) Text(
                meta, style = MaterialTheme.typography.labelSmall,
                color = c.onSurfaceVariant, maxLines = 1,
                modifier = Modifier.padding(start = 7.dp),
            )
            Spacer(Modifier.weight(1f))
            if (onAction != null) Row(
                Modifier.heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onAction)
                    .semantics { contentDescription = "$title，全部" }
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (actionLabel.isNotBlank()) Text(
                    actionLabel, fontSize = 12.sp, color = c.onSurfaceVariant,
                    maxLines = 1,
                )
                SvgIcon("chevron", null, Modifier.size(16.dp),
                    tint = c.onSurfaceVariant)
            }
        }
        return
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                nightIndexText(index),
                Modifier.clearAndSetSemantics { },
                fontSize = 18.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-1).sp,
                color = c.primary.copy(alpha = .38f),
                maxLines = 1,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    title.ifBlank { "精选" },
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = .4.sp,
                    color = c.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (meta.isNotBlank()) Text(
                    meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (actionLabel.isNotBlank() && onAction != null) {
                Row(
                    Modifier.heightIn(min = 48.dp)
                        .clip(NightSailKeyShape)
                        .background(c.surfaceContainerHigh.copy(alpha = .72f))
                        .clickable(role = Role.Button, onClick = onAction)
                        .semantics { contentDescription = "$title，$actionLabel" }
                        .padding(start = 14.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        actionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = c.onSurface,
                        maxLines = 1,
                    )
                    SvgIcon("chevron", null, Modifier.size(16.dp), tint = c.onSurfaceVariant)
                }
            }
        }
        NightWake(
            Modifier.fillMaxWidth(.42f).height(10.dp).padding(start = 2.dp),
            color = c.primary,
        )
    }
}

/** 页眉大字排版：小字 kicker + 大标题错落，水痕线托底。 */
@Composable
internal fun NightMasthead(
    kicker: String,
    title: String,
    modifier: Modifier = Modifier,
    titleSize: Int = 32,
) {
    val c = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        if (kicker.isNotBlank()) Text(
            kicker,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 3.sp,
            color = c.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            title,
            fontSize = titleSize.sp,
            lineHeight = (titleSize * 1.12f).sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.sp,
            color = c.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        NightWake(Modifier.width(54.dp).height(7.dp), color = c.primary)
    }
}
