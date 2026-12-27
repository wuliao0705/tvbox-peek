package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.yzLiquidGlassPanel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

// 作者：无聊
// 优化41 播放页重做·功能区：播放设置弹窗统一外壳。
// 旧版病灶：8dp 小圆角与全 App 船头形脱节、竖屏居中悬空小窗、
// 无论内容多少都撑满 96% 高（倍速窗大片空白）、按钮行可横滚会藏钮。
// 新外壳与功能面板同语言：竖屏贴底 sheet（内容多高占多高，上限
// 68% 紧凑）、横屏贴右面板；标题带水痕锚点、按钮区 hairline 分隔、
// 面板外点按关闭。回调与内容契约不变，八个调用方零改动。

/**
 * 播放各功能面板统一面色（哥哥 2026-12-26：默认颜色难看）：
 * 跟随主题深蓝面（surfaceContainerLow→background 纵向渐变）+
 * 暖金主色发丝描边，不再一块默认灰蓝 surface 糊到底；
 * 日夜/换肤都从 colorScheme 取，不写死颜色。
 */
@Composable
internal fun Modifier.playerPanelSurface(
    colors: ColorScheme, shape: Shape,
): Modifier = this.yzLiquidGlassPanel(colors, shape)

@Composable
internal fun PlayerSettingsDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val landscape = maxWidth > maxHeight
            // 优化53：遮罩压暗下层画面，弹层表面不透明，防透底重影。
            Box(Modifier.fillMaxSize()
                .background(Color.Black.copy(
                    alpha = PlayerFunctionLayoutRules.SCRIM_ALPHA))
                .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null, onClick = onDismissRequest))
            Surface(
                Modifier
                    .align(if (landscape) Alignment.CenterEnd else Alignment.BottomCenter)
                    // 优化53：横屏宽与功能面板/选集抽屉同一规则
                    // （min(400, 屏宽46%) 下限300），小横屏不遮满画面；
                    // 竖屏底部抽屉宽上限/高上限走同一规格常量。
                    .then(if (landscape) Modifier.width(
                              PlayerFunctionLayoutRules
                                  .landscapeInnerPanelWidthDp(maxWidth.value).dp)
                              .fillMaxHeight(PlayerFunctionLayoutRules
                                  .LANDSCAPE_PANEL_HEIGHT_FRACTION)
                          else Modifier.fillMaxWidth().widthIn(max =
                              PlayerFunctionLayoutRules.PORTRAIT_PANEL_MAX_WIDTH_DP.dp)
                              .heightIn(max = maxHeight *
                                  PlayerFunctionLayoutRules
                                      .PORTRAIT_PANEL_HEIGHT_FRACTION))
                    .clickable(interactionSource = remember { MutableInteractionSource() },
                        indication = null, onClick = {})
                    .playerPanelSurface(colors,
                        if (landscape) RoundedCornerShape(18.dp)
                        else dev.yingzhou.app.ui.YzShape.prowSheet),
                shape = if (landscape) RoundedCornerShape(18.dp)
                        else dev.yingzhou.app.ui.YzShape.prowSheet,
                color = Color.Transparent, contentColor = colors.onSurface,
                tonalElevation = 2.dp, shadowElevation = 12.dp) {
                Column(Modifier.then(if (landscape) Modifier.fillMaxHeight() else Modifier)
                    .safeDrawingPadding().imePadding()) {
                    if (!landscape) Box(Modifier.fillMaxWidth().padding(top = 7.dp),
                        contentAlignment = Alignment.Center) {
                        Spacer(Modifier.size(40.dp, 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(colors.outlineVariant))
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        YzWakeMark(height = 20.dp)
                        CompositionLocalProvider(LocalTextStyle provides
                            MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold)) { title() }
                    }
                    // 竖屏内容自适应高度（短内容不撑空窗），横屏占满右面板；
                    // 内容自带 verticalScroll 时由上限高度封顶滚动。
                    Box(Modifier.fillMaxWidth()
                        .weight(1f, fill = landscape)
                        .padding(horizontal = 12.dp, vertical = 8.dp)) {
                        CompositionLocalProvider(LocalTextStyle provides
                            MaterialTheme.typography.bodyMedium) { text() }
                    }
                    HorizontalDivider(thickness = 1.dp,
                        color = colors.outlineVariant.copy(alpha = .35f))
                    Row(Modifier.fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .heightIn(min = 48.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically) {
                        dismissButton()
                        confirmButton()
                    }
                }
            }
        }
    }
}
