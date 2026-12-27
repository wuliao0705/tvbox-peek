package dev.yingzhou.app.ui.selection

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.ui.medialist.CardArtworkImage
import dev.yingzhou.app.ui.YzMarqueeText
import dev.yingzhou.app.ui.rememberYzTapHaptic

// 作者：无聊
/**
 * 优化58 路3：选集剧照卡唯一组件（详情横滑 / 播放下半区 / 选集弹层共用）。
 *
 * 旧版三套长相：详情 TMDB 集卡与站源集卡各一份骨架（站源每集共用
 * 同一张 backdrop 冒充单集剧照）、播放下半区与弹层只有数字格/文字行。
 * 现收敛为一张卡 + 一套纯规则，三处只传数据不各画一份。
 *
 * 无剧照四级降级（真实数据红线：不冒充）：
 * 1. STILL  真单集剧照（TMDB still 等单集图）；
 * 2. FRAME  已有真实视频帧（本集帧，天然单集图）——排在海报前，
 *    因为帧是本集真图、海报不是（AI 设计原序海报在帧前，此处按
 *    「真图优先于氛围图」裁决，见优化58-路3报告）；
 * 3. POSTER 海报/backdrop 裁切作氛围底——仅当它不是多集共享图时
 *    （单集/电影或调用方确证单集图）；多集共享同一张海报时跳过
 *    本级，绝不几十张卡复制同一张图冒充剧照；
 * 4. NUMBER 暗色氛围底 + 大号集序：色相族由片名稳定哈希选
 *    （同片恒定、不随机、不生成假海报），集与集靠大集号区分。
 * 续播进度只认真实比例（0<比例<1），无时长/已看完/非法值不画假条。
 */
internal object EpisodeCardRules {

    enum class ArtLevel { STILL, FRAME, POSTER, NUMBER }

    data class Art(val level: ArtLevel, val url: String)

    /**
     * 四级降级判定。[posterShared]=true 表示海报是多集共用图
     * （站源 backdrop/海报），此时海报级跳过直落集号氛围卡。
     */
    fun resolveArt(
        stillUrl: String,
        frameUrl: String,
        posterUrl: String,
        posterShared: Boolean,
    ): Art = when {
        stillUrl.isNotBlank() -> Art(ArtLevel.STILL, stillUrl.trim())
        frameUrl.isNotBlank() -> Art(ArtLevel.FRAME, frameUrl.trim())
        posterUrl.isNotBlank() && !posterShared ->
            Art(ArtLevel.POSTER, posterUrl.trim())
        else -> Art(ArtLevel.NUMBER, "")
    }

    /**
     * 氛围色相族：片名规范化后稳定哈希映射到 4 个受控低饱和色族
     * （0 青蓝 / 1 蓝灰 / 2 灰紫 / 3 暖铜）；无片名返回 -1 中性暗底，
     * 不随机换色。哈希只选色族，不直接转 RGB 防荧光色。
     */
    fun ambientFamily(title: String): Int {
        val normalized = title.trim().lowercase()
        if (normalized.isEmpty()) return -1
        var hash = 0
        for (ch in normalized) hash = hash * 31 + ch.code
        return ((hash % 4) + 4) % 4
    }

    /** 集卡宽（dp）：对齐参考 App 宽 16:9 剧照卡——竖屏同屏
     *  两张完整 + 第三张露边示意可滑（旧 96 小卡剧照只剩一半），
     *  宽屏逐档放大。 */
    fun cardWidthDp(screenWidthDp: Int): Int = when {
        screenWidthDp >= 960 -> 240
        screenWidthDp >= 600 -> 208
        else -> ((screenWidthDp - 44) * 10 / 21).coerceIn(148, 184)
    }

    /** 弹层卡片网格列数：宽剧照卡最小约 164dp，竖屏 2 列。 */
    fun gridColumns(availableWidthDp: Float): Int {
        if (availableWidthDp <= 0f) return 2
        return ((availableWidthDp + 12f) / 176f).toInt().coerceIn(2, 4)
    }

    /** 续播进度条比例：只认真实 0<比例<1，非法/看完返回 null 不画。 */
    fun progressOrNull(fraction: Float?): Float? =
        fraction?.takeIf { it.isFinite() && it > 0f && it < 1f }

    /** 集序徽标文案：E01…E99、E100 起原样，不截断集号。 */
    fun episodeCode(episodeNumber: Int): String =
        if (episodeNumber in 1..99) {
            "E" + episodeNumber.toString().padStart(2, '0')
        } else {
            "E$episodeNumber"
        }
}

private val episodeCardShape = dev.yingzhou.app.ui.YzShape.prowCard
private val episodeArtShape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs)
private val episodeChipShape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.badge)

/** 氛围渐变（暗、低饱和）：family 见 [EpisodeCardRules.ambientFamily]。
 * internal：全部选集列表行图区共用同一氛围底，不另调一份色。 */
internal fun ambientBrush(family: Int): Brush {
    val (top, bottom) = when (family) {
        0 -> Color(0xFF16323A) to Color(0xFF0B161B)
        1 -> Color(0xFF1D2A3D) to Color(0xFF0D1219)
        2 -> Color(0xFF2A2438) to Color(0xFF141118)
        3 -> Color(0xFF33241A) to Color(0xFF171009)
        else -> Color(0xFF1C2129) to Color(0xFF0E1116)
    }
    return Brush.verticalGradient(listOf(top, bottom))
}

/**
 * 选集剧照卡：16:9 图区 + 集名（≤2 行）+ 可选元信息一行。
 * [episodeNumber] 为展示集号（TMDB 集号或站源序号+1）；
 * [tag] 为状态标记（播放中/续播/不可播等，调用方判定，本卡不另算）；
 * [runtimeLabel]/[metaLine] 只传真实数据（时长/播出日期），空则不占位。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EpisodeStillCard(
    episodeNumber: Int,
    name: String,
    titleForAmbient: String,
    stillUrl: String = "",
    frameUrl: String = "",
    posterUrl: String = "",
    posterShared: Boolean = true,
    highlighted: Boolean = false,
    tag: String? = null,
    runtimeLabel: String = "",
    metaLine: String = "",
    overview: String = "",
    onLongClick: (() -> Unit)? = null,
    progressFraction: Float? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val primary = colors.primary
    val art = EpisodeCardRules.resolveArt(stillUrl, frameUrl, posterUrl, posterShared)
    val code = EpisodeCardRules.episodeCode(episodeNumber)
    val progress = EpisodeCardRules.progressOrNull(progressFraction)
    val tapHaptic = rememberYzTapHaptic()
    val displayName = name.trim().ifBlank { "第 $episodeNumber 集" }
    Column(
        modifier
            .clipToBounds()
            .clip(episodeCardShape)
            // 底衬近不透明：集名/简介不压背景人脸（旧 .78/.22 在亮
            // 海报上文字发虚）；高亮靠主色容器+描边，不靠透底。
            .background(
                if (highlighted) colors.primaryContainer.copy(alpha = .94f)
                else colors.surfaceContainerHigh.copy(alpha = .94f))
            .border(
                if (highlighted) 1.5.dp else 1.dp,
                if (highlighted) primary
                else colors.outlineVariant.copy(alpha = .5f),
                episodeCardShape)
            .semantics {
                this.selected = highlighted
                contentDescription = displayName +
                    (tag?.let { "，$it" }.orEmpty())
            }
            .combinedClickable(
                // 不可播只禁点播：长按看简介仍可用，不整卡变死键。
                enabled = enabled || onLongClick != null,
                role = Role.Button,
                onClickLabel = if (enabled) "播放$displayName"
                    else "$displayName 不可播",
                onLongClickLabel = if (onLongClick != null) "查看${displayName}简介" else null,
                onLongClick = onLongClick?.let { { tapHaptic(); it() } },
            ) { if (enabled) { tapHaptic(); onClick() } }
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .clip(episodeArtShape)
                .background(ambientBrush(
                    EpisodeCardRules.ambientFamily(titleForAmbient))),
            contentAlignment = Alignment.Center,
        ) {
            // 集号氛围层恒在图下：无图时它就是卡面，图加载失败时
            // 露出它而不是灰块/破图（不闪白）。
            Text(
                code,
                fontFamily = FontFamily.Monospace, fontSize = SelectionPresentation.EPISODE_CODE_SP.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White.copy(alpha = if (enabled) .82f else .4f),
            )
            if (art.url.isNotBlank()) {
                // 全图完整显示：剧照/海报不裁主体，空边模糊氛围底。
                CardArtworkImage(
                    model = art.url,
                    contentDescription = when (art.level) {
                        EpisodeCardRules.ArtLevel.STILL,
                        EpisodeCardRules.ArtLevel.FRAME -> "${displayName}剧照"
                        else -> null
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        // 集号/状态/时长/进度全在图外下方一行，不压剧照、不遮集名。
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                code,
                fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                fontWeight = FontWeight.Bold, color = colors.onSurfaceVariant,
                maxLines = 1,
            )
            if (!tag.isNullOrBlank()) Text(
                tag, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                color = if (enabled) primary else colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.weight(1f))
            if (runtimeLabel.isNotBlank()) Text(
                runtimeLabel, fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurfaceVariant, maxLines = 1,
            )
        }
        if (progress != null) Box(
            Modifier.fillMaxWidth().height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(colors.onSurface.copy(alpha = .18f)),
        ) {
            Box(
                Modifier.fillMaxWidth(progress).height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(primary))
        }
        // 集名跑马灯滑动看完整（参考 App），不再省略号截断。
        YzMarqueeText(
            displayName,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.SemiBold,
            color = if (enabled) colors.onSurface
                else colors.onSurfaceVariant.copy(alpha = .6f),
            modifier = Modifier.fillMaxWidth().heightIn(min = 20.dp),
        )
        // 单集简介过长左右滚动显示完整（哥哥定版），单行跑马灯，
        // 不再两行省略号吃掉后半段；长按集卡仍可看全文弹窗。
        if (overview.isNotBlank()) YzMarqueeText(
            overview.trim(),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().heightIn(min = 18.dp),
        )
        if (metaLine.isNotBlank()) YzMarqueeText(
            metaLine,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 横滑行里的定宽集卡（详情/播放下半区）：宽走统一规则。 */
@Composable
internal fun EpisodeStillCardFixed(
    episodeNumber: Int,
    name: String,
    titleForAmbient: String,
    stillUrl: String = "",
    frameUrl: String = "",
    posterUrl: String = "",
    posterShared: Boolean = true,
    highlighted: Boolean = false,
    tag: String? = null,
    runtimeLabel: String = "",
    metaLine: String = "",
    overview: String = "",
    onLongClick: (() -> Unit)? = null,
    progressFraction: Float? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    EpisodeStillCard(
        episodeNumber = episodeNumber, name = name,
        titleForAmbient = titleForAmbient,
        stillUrl = stillUrl, frameUrl = frameUrl,
        posterUrl = posterUrl, posterShared = posterShared,
        highlighted = highlighted, tag = tag,
        runtimeLabel = runtimeLabel, metaLine = metaLine,
        overview = overview, onLongClick = onLongClick,
        progressFraction = progressFraction, enabled = enabled,
        onClick = onClick,
        // requiredWidth 锁死:两张同屏+第三露边,长集名/简介跑马灯
        // 不得把卡撑成整行长卡(2026-12-26 真机预览反馈)。
        modifier = Modifier.requiredWidth(EpisodeCardRules.cardWidthDp(
            LocalConfiguration.current.screenWidthDp).dp),
    )
}
