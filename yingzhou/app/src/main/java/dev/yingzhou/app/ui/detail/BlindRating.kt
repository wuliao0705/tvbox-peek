package dev.yingzhou.app.ui.detail

import dev.yingzhou.app.ui.yzPressable

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.appearance.AppearanceStore

/**
 * 评分盲开 / 防剧透（夜航自研，思路借 xiugou「先盲开、想看再揭示」，
 * 不照搬其实现）：默认关，外观页开关；开启后详情页评分舱与简介各蒙一层
 * 雾面毛玻璃，点按才揭示，揭示后可重新遮住。评分与简介分开揭示——
 * 看了分不等于被简介剧透。揭示只记在当前详情实例（rememberSaveable，
 * 旋转不丢、换片按 revealKey 重置），不写回全局开关。
 */
internal enum class BlindSection(val label: String, val hint: String) {
    RATING("评分", "先凭海报与片名盲开，想看分再点"),
    OVERVIEW("简介", "简介可能剧透，想看再点"),
}

/** 是否应蒙罩：开关开且尚未揭示。纯逻辑，单测覆盖。 */
internal fun blindShouldVeil(enabled: Boolean, revealed: Boolean): Boolean =
    enabled && !revealed

/** 揭示记忆键：分区 + 内容身份，换片/换简介自动重新盲开。 */
internal fun blindRevealKey(section: BlindSection, identity: String): String =
    section.name + "|" + identity.trim().take(120)

/** 蒙罩文案：只说分区与动作，绝不带分数/简介片段。 */
internal fun blindVeilTitle(section: BlindSection): String = "${section.label}已盲开"

@Composable
internal fun rememberBlindRatingEnabled(): Boolean {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { AppearanceStore.get(context) }
    val state by store.state.collectAsState()
    return state.blindRatingEnabled
}

/**
 * 雾面遮罩容器。minSdk 24 上 Modifier.blur 为 no-op，故遮罩本身用
 * 高不透明渐变雾面兜底真遮住（API 31+ 叠加真模糊更像毛玻璃），
 * 且 clearAndSetSemantics 让无障碍也读不到罩下分数/简介。
 */
@Composable
internal fun BlindVeil(
    section: BlindSection,
    identity: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val enabled = rememberBlindRatingEnabled()
    var revealed by rememberSaveable(blindRevealKey(section, identity)) {
        mutableStateOf(false)
    }
    if (!blindShouldVeil(enabled, revealed)) {
        Column(modifier) {
            content()
            // 已揭示且盲开开启时给「重新遮住」，误点/旁人凑近能立刻盖回。
            if (enabled && revealed) Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 2.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                Row(
                    Modifier.clip(RoundedCornerShape(50))
                        .yzPressable(onClick = { revealed = false }, pressedScale = .95f,
                            onClickLabel = "重新遮住${section.label}")
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(appGlyph("eye-off"), contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Text("重新遮住${section.label}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        return
    }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(topStart = 26.dp, topEnd = 8.dp,
        bottomEnd = 26.dp, bottomStart = 8.dp)
    Box(modifier) {
        // 罩下内容保留真实高度（揭示时版式不跳），但语义清空、视觉雾化。
        Box(Modifier.blur(22.dp).clearAndSetSemantics { }) { content() }
        Box(
            Modifier.matchParentSize()
                .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page)
                .clip(shape)
                .background(Brush.linearGradient(listOf(
                    colors.surfaceContainerHigh.copy(alpha = .94f),
                    colors.surface.copy(alpha = .90f),
                    colors.primaryContainer.copy(alpha = .82f),
                )))
                .border(1.dp, Brush.linearGradient(listOf(
                    colors.primary.copy(alpha = .55f),
                    colors.primary.copy(alpha = .12f),
                )), shape)
                .yzPressable(onClick = { revealed = true }, pressedScale = .985f,
                    onClickLabel = "揭示${section.label}")
                .clearAndSetSemantics {
                    contentDescription = "${blindVeilTitle(section)}，点按揭示"
                }
                .heightIn(min = 72.dp)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(42.dp).clip(RoundedCornerShape(50))
                        .background(colors.primary.copy(alpha = .16f))
                        .border(1.dp, colors.primary.copy(alpha = .45f),
                            RoundedCornerShape(50)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(appGlyph("eye-off"), contentDescription = null,
                        modifier = Modifier.size(20.dp), tint = colors.primary)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(blindVeilTitle(section),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold, color = colors.onSurface)
                    Text(section.hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
                Icon(appGlyph("eye"), contentDescription = null,
                    modifier = Modifier.size(18.dp), tint = colors.primary)
            }
        }
    }
}
