package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.ui.yzLiquidGlassBackdrop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.YzShape

/**
 * 内页重设53·路E：设置/导入源/插件/外观全部子页的统一层。
 * 设置主页已定列表流（单卡八行、行高62、右值/箭头），子页在此对齐：
 * 同一页头（眉题「设置」+标题+真值副题，插件中心保留自有眉题）、
 * 同一内容限宽、横屏双列、同一选中徽标、危险操作同一确认层级。
 * 纯规则与 Compose 分开，规则可单测（本机无 Java，单测写好未运行）。
 */
internal object SettingsInnerPageRules {
    /** 与设置主页一致的大屏限宽；外观旧值 720 在此统一。 */
    const val MAX_WIDTH_DP = 840
    /** 达到此宽（横屏/平板）分组改双列，单列不再横贯拉长。 */
    const val TWO_COLUMN_MIN_DP = 720
    /** 列表流主行高：导航/开关/单选三行同高。2026-12-25 紧凑化
     * 70→62（规格下限 60、触摸下限 48，标题+一行副题+34 图标座
     * 在 62 内不挤；副题两行时行高随字生长）。 */
    val ROW_MIN_DP: Int = dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring
        .settingsRowMinDp(62)
    /** 次级行（区块开关/主题行）下限，不低于触摸目标。 */
    const val SECONDARY_ROW_MIN_DP = 56
    const val SELECTED_BADGE = "✓ 使用中"

    fun columnsForWidth(widthDp: Int): Int =
        if (widthDp >= TWO_COLUMN_MIN_DP) 2 else 1

    /** 双列时按阅读序左右交替分列，单列原序；空输入空输出。 */
    fun <T> splitColumns(items: List<T>, columns: Int): List<List<T>> {
        if (items.isEmpty()) return emptyList()
        if (columns <= 1) return listOf(items)
        return (0 until columns).map { col ->
            items.filterIndexed { index, _ -> index % columns == col }
        }.filter { it.isNotEmpty() }
    }

    enum class DangerTier { NONE, CONFIRM, CONFIRM_DESTRUCTIVE }

    /**
     * 危险操作确认层级：删/卸载/清空/退出登录/清凭据=破坏性确认；
     * 恢复默认/回滚/恢复备份=普通确认（可反悔或合并）；其余不弹。
     */
    fun dangerTier(action: String): DangerTier = when {
        listOf("删除", "卸载", "清空", "退出登录", "清除", "停用当前源")
            .any { action.contains(it) } -> DangerTier.CONFIRM_DESTRUCTIVE
        listOf("恢复", "回滚", "重置").any { action.contains(it) } ->
            DangerTier.CONFIRM
        else -> DangerTier.NONE
    }

    /**
     * 导入内容预览脱敏：只报长度与域名（域名本身不带 token），
     * 绝不回显 payload 原文（接口/备份/口令都可能含 token 地址）。
     */
    fun maskedPreview(payload: String): String {
        val trimmed = payload.trim()
        if (trimmed.isEmpty()) return "空内容"
        val host = Regex("""https?://([^/\s?#]+)""").find(trimmed)
            ?.groupValues?.get(1)?.substringAfter('@')
        return if (host.isNullOrBlank()) "共 ${trimmed.length} 字（内容已隐藏）"
        else "$host · 共 ${trimmed.length} 字（完整地址已隐藏）"
    }

    /** 弹幕摘要只报是否已设服务，不露服务地址。 */
    fun danmakuSummary(enabled: Boolean, hasService: Boolean): String =
        (if (enabled) "已启用" else "已关闭") + " · " +
            if (hasService) "服务已设置" else "未设置服务地址"
}

/** 子页统一页头：眉题默认「设置」，插件中心传自有眉题保留独立区块身份。 */
@Composable
internal fun SettingsSubPageHeader(
    title: String,
    subtitle: String,
    onBack: (() -> Unit)?,
    eyebrow: String = "设置",
    actions: @Composable () -> Unit = {},
) {
    dev.yingzhou.app.ui.appearance.ZoneSubHeader(
        title = title, subtitle = subtitle, eyebrow = eyebrow,
        onBack = onBack, actions = actions)
}

/** 内容限宽居中框：横屏/平板不再横贯，手机宽度不受影响。 */
@Composable
internal fun SettingsInnerPageFrame(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // 整页液态玻璃氛围底（哥哥 2026-12-26 整体升级）：此前只有配置管理
    // 等少数页挂了，诊断/其余设置子页是平底。统一挂在子页框架上，
    // 光晕半透明不遮壁纸，滚动时静止、玻璃卡滑过光面。
    Box(modifier.fillMaxSize()
        .yzLiquidGlassBackdrop(MaterialTheme.colorScheme),
        contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = SettingsInnerPageRules.MAX_WIDTH_DP.dp)
            .fillMaxSize()) { content() }
    }
}

/**
 * 分组双列：宽屏左右两列（阅读序交替），窄屏单列原序。
 * 只搬布局不搬状态，回调由各分组原样持有。
 */
@Composable
internal fun SettingsTwoColumnSections(
    sections: List<@Composable () -> Unit>,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = SettingsInnerPageRules.columnsForWidth(maxWidth.value.toInt())
        if (columns == 1) {
            Column(verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.SECTION_GAP_DP.dp)) {
                sections.forEach { it() }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.SECTION_GAP_DP.dp),
                verticalAlignment = Alignment.Top) {
                SettingsInnerPageRules.splitColumns(sections, columns)
                    .forEach { column ->
                        Column(Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.SECTION_GAP_DP.dp)) {
                            column.forEach { it() }
                        }
                    }
            }
        }
    }
}

/** 统一选中徽标：与播放器设置「✓ 使用中」同一枚，单选/主题/内核共用。 */
@Composable
internal fun SettingsSelectedBadge(label: String = SettingsInnerPageRules.SELECTED_BADGE) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.clip(YzShape.prowBadge).background(c.primary)
        .padding(horizontal = 8.dp, vertical = 2.dp)
        .semantics { stateDescription = "已选中" }) {
        Text(label, style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold, color = c.onPrimary, maxLines = 1)
    }
}

/**
 * 危险操作行：三级入口（不与日常开关同级），整行可点、error 色、
 * 行高与主行一致；点按只打开确认层，真正执行在确认后。
 */
@Composable
internal fun SettingsDangerRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth()
        .clip(YzShape.prowControl)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics(mergeDescendants = true) {
            contentDescription = "$title。$subtitle。点按后需确认"
        }
        .heightIn(min = SettingsInnerPageRules.ROW_MIN_DP.dp)
        .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page,
            vertical = SettingsVisualRules.ROW_PAD_V_DP.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) c.error else c.onSurfaceVariant)
            if (subtitle.isNotBlank()) Text(subtitle,
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                maxLines = SettingsVisualRules.SUBTITLE_MAX_LINES,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Text("›", style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) c.error else c.onSurfaceVariant)
    }
}
