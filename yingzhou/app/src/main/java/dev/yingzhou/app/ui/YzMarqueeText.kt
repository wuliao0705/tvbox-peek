package dev.yingzhou.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// 作者：无聊
/**
 * 过长文字左右滚动（跑马灯）唯一入口：集名、单集简介、剧名、
 * 原名、副信息等单行长文共用，不再各页手写 basicMarquee 参数。
 *
 * 口径（2026-12-26 哥哥定版「简介过长左右滚动显示完整」）：
 * - 只在文字真的超出可用宽时才滚（basicMarquee 本体保证），
 *   不超宽恒静态，不无故晃动抢注意力；
 * - 速度慢速可读（30dp/s），起滚前停 1.2s 先看清开头，
 *   单向循环：滚完从头再来，绝不倒退往返（basicMarquee 本体单向）；
 * - 系统减少动画时不滚、单行省略号静态显示，完整文本仍进
 *   无障碍描述，信息不靠动效承载；
 * - 多行长简介（详情简介段）不走这里：折叠态由调用方换成
 *   本组件单行滚动预览，展开态仍全文多行静态阅读。
 */
object YzMarqueeRules {
    /** 滚动速度（dp/s）：慢到能逐字读完集名/简介。 */
    const val velocityDpPerSecond = 30
    /** 起滚前停顿（ms）：先看清开头再动。 */
    const val initialDelayMs = 1200
    /** 一轮滚完到下一轮的停顿（ms）。 */
    const val repeatDelayMs = 1200

    /** 剧名多长才单行跑马灯：短名大字居中/换行不变，
     *  超过此长度单行滚动看完整，不再多行撑高头图。 */
    const val titleMarqueeMinChars = 15

    fun titleShouldMarquee(title: String): Boolean =
        title.trim().length >= titleMarqueeMinChars
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun YzMarqueeText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
) {
    val reducedMotion = rememberYzReducedMotion()
    val clean = text.replace('\n', ' ').trim()
    Text(
        clean,
        style = style,
        fontWeight = fontWeight,
        color = color,
        textAlign = textAlign,
        maxLines = 1,
        softWrap = false,
        overflow = if (reducedMotion) TextOverflow.Ellipsis
            else TextOverflow.Clip,
        modifier = modifier
            .semantics { contentDescription = clean }
            .then(
                if (reducedMotion) Modifier
                else Modifier.basicMarquee(
                    iterations = Int.MAX_VALUE,
                    initialDelayMillis = YzMarqueeRules.initialDelayMs,
                    repeatDelayMillis = YzMarqueeRules.repeatDelayMs,
                    velocity = YzMarqueeRules.velocityDpPerSecond.dp,
                ),
            ),
    )
}
