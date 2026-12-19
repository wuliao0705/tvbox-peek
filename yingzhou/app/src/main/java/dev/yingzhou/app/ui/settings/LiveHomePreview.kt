package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.themes.LibraryTheme
import dev.yingzhou.app.ui.GlassBottomBar
import dev.yingzhou.app.ui.LocalBottomBarClearance
import dev.yingzhou.app.ui.NavLift
import dev.yingzhou.app.ui.navigationHeight
import dev.yingzhou.app.ui.appearance.PageAppearanceSurface
import dev.yingzhou.app.ui.home.*

/** Real home data, no source changes or paging. Scroll and carousel state are preview-local. */
@Composable
internal fun LiveHomePreview(entry: LibraryTheme?, homeVm: HomeViewModel, dark: Boolean?, layout: HomeLayoutSpec?,
    focus: String? = null, compact: Boolean = false) {
    HomePresentation(entry, dark, allowPersonal = layout != null) {
        Box(Modifier.fillMaxSize().previewInert()) {
            PageAppearanceSurface(Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalBottomBarClearance provides
                    (if (compact) 0.dp else (navigationHeight(LocalDensity.current.fontScale) + NavLift).dp)) {
                    HomeScreen(onOpenDetail = {}, onOpenSettings = {}, vm = homeVm,
                        previewLayout = layout ?: entry?.manifest?.home ?: HomeLayoutSpec(), previewFocus = focus)
                }
                if (!compact) GlassBottomBar(0, {}, Modifier.align(Alignment.BottomCenter),
                    dev.yingzhou.app.ui.LocalThemeNavigation.current, rootFive = true)
            }
        }
    }
}

/**
 * 主题预览只看不动：吞掉点击/长按（Initial pass 消费 down/up，子级 tap 检测
 * requireUnconsumed 拿不到按下，不会触发卡片/按钮/输入框），并清掉整棵语义树
 * （读屏不播报、不激活预览里的假控件）；移动事件不消费，纵向列表与横向
 * 轮播的滚动照常放行。
 */
private fun Modifier.previewInert(): Modifier = this
    .clearAndSetSemantics { }
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { change ->
                    if (change.changedToDown() || change.changedToUp()) change.consume()
                }
            }
        }
    }
