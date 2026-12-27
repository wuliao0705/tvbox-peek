package dev.yingzhou.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.recommendation.DiscoverConfig
import dev.yingzhou.app.recommendation.DiscoverPreferences
import dev.yingzhou.app.recommendation.TmdbEndpoints
import dev.yingzhou.app.recommendation.TmdbProbe
import dev.yingzhou.app.recommendation.TmdbProxy
import dev.yingzhou.app.recommendation.RatingSource
import dev.yingzhou.app.recommendation.TmdbEnhanceRules
import dev.yingzhou.app.recommendation.TmdbLanguage
import dev.yingzhou.app.recommendation.TmdbStyle
import dev.yingzhou.app.ui.YzGlassIconTile
import dev.yingzhou.app.ui.YzSwitch
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.yzLiquidGlass
import kotlinx.coroutines.launch

/**
 * 设置页 TMDB 区（推荐页底部弹层复用同一组件，避免两套表单漂移）：
 * 集成开关 / 内联播放 / 样式一·二 / Access Token（加密存、不回显）/
 * 推荐找源不自动搜索（打开详情只载资料，点「找源播放」才找），故无「站源匹配」开关。
 * 获取教程与官网申请入口 / 代理（官方·Proxy1·Proxy2·自定义）/ 保存·清除·探活。
 * [onSaved] 在保存或清除后回调最新配置，供推荐页立即换仓生效。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TmdbSettingsSection(onSaved: (DiscoverConfig) -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember(context) { DiscoverPreferences(context) }
    var config by remember { mutableStateOf(prefs.read()) }
    var hasSavedToken by remember { mutableStateOf(config.token.isNotBlank()) }
    // 状态舱只报已落盘的代理：代理选择是表单草稿（连同地址一起保存），
    // 未保存前状态舱不得跟着草稿变，免得看似已生效其实没存。
    var savedProxy by remember { mutableStateOf(config.proxy) }
    // Token 输入框永远从空开始：已保存的只显示「已保存」，不回显明文。
    var tokenInput by remember { mutableStateOf("") }
    var proxy2Api by remember { mutableStateOf(config.proxy2ApiBase) }
    var proxy2Image by remember { mutableStateOf(config.proxy2ImageBase) }
    var customApi by remember { mutableStateOf(config.customApiBase) }
    var customImage by remember { mutableStateOf(config.customImageBase) }
    var showGuide by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var probing by remember { mutableStateOf(false) }
    var confirmingClearToken by remember { mutableStateOf(false) }
    // Key 脱敏显示：默认只露末 4 位，点眼睛才临时显示，离开页面自动隐藏。
    var revealKey by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    /**
     * 开关/样式/详情形式即时落盘：单字段写（复用 writeDetailStyle 同款通道），
     * 成功才更新 UI 并回调 onSaved 立即生效；失败不改 UI 并报原因，
     * 不再出现「状态舱显示已开、实际没保存、退出即丢」。
     * Token/代理/地址/地区仍是表单草稿，点「保存设置」才落盘。
     */
    fun persistInstant(updated: DiscoverConfig, write: () -> Unit) {
        runCatching(write)
            .onSuccess {
                config = updated
                onSaved(prefs.read())
            }
            .onFailure {
                message = false to dev.yingzhou.app.diagnostics.HumanError.describe(it, "保存失败")
            }
    }

    fun openUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            message = false to "无法打开浏览器，请手动访问 $url"
        }
    }

    /** 用当前表单拼配置；地址不合法返回错误文案（第二项非空即失败）。 */
    fun buildConfig(): Pair<DiscoverConfig, String?> {
        val built = config.copy(
            token = tokenInput.trim().ifBlank { config.token },
            proxy2ApiBase = proxy2Api.trim(), proxy2ImageBase = proxy2Image.trim(),
            customApiBase = customApi.trim(), customImageBase = customImage.trim(),
        )
        val error = when (built.proxy) {
            TmdbProxy.PROXY2 -> when {
                proxy2Api.isBlank() -> "选了 Proxy 2 就要填它的 API 地址（自己的反代地址），或改选官方/Proxy 1"
                TmdbEndpoints.normalizeBase(proxy2Api) == null ->
                    "Proxy 2 API 地址不合法：只接受 https 地址，不能带账号/查询串"
                proxy2Image.isNotBlank() && TmdbEndpoints.normalizeImageBase(proxy2Image) == null ->
                    "Proxy 2 海报地址不合法：只接受 https 地址"
                else -> null
            }
            TmdbProxy.CUSTOM -> when {
                customApi.isBlank() -> "选了自定义代理就要填 API 地址，或改选官方/Proxy 1"
                TmdbEndpoints.normalizeBase(customApi) == null ->
                    "自定义 API 地址不合法：只接受 https 地址，不能带账号/查询串"
                customImage.isNotBlank() && TmdbEndpoints.normalizeImageBase(customImage) == null ->
                    "自定义海报地址不合法：只接受 https 地址"
                else -> null
            }
            else -> null
        }
        return built to error
    }

    SettingsSection(
        "TMDB 增强",
description = "影视资料与榜单补齐；公开榜单无需密钥。",
    ) {
        // 状态舱：一眼看清集成/令牌/代理/样式，不用逐项翻。
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(14.dp), selected = true)
            .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(
                "集成" to if (config.tmdbEnabled) "已开启" else "已关闭",
                "令牌" to if (hasSavedToken) "已保存" else "未填写",
                "代理" to when (savedProxy) {
                    TmdbProxy.OFFICIAL -> "官方"; TmdbProxy.PROXY1 -> "Proxy 1"
                    TmdbProxy.PROXY2 -> "Proxy 2"; TmdbProxy.CUSTOM -> "自定义" },
                "详情" to config.detailStyle.label,
            ).forEach { (k, v) ->
                Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                    // 状态舱是选中玻璃面：文字走 onPrimary，不用正文色压主色底。
                    Text(v, style = MaterialTheme.typography.labelLarge,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary, maxLines = 1)
                    Text(k, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = .78f),
                        maxLines = 1)
                }
            }
        }
        TmdbGroupTitle("集成", modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        Text("开关与样式点选即生效；Token/代理填完点底部保存。",
            Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        TmdbSwitchRow(
            "TMDB 集成",
            if (config.tmdbEnabled) "已开启 · 榜单与详情补齐"
            else "已关闭 · 不调用 TMDB",
            checked = config.tmdbEnabled,
            onCheckedChange = { v -> persistInstant(config.copy(tmdbEnabled = v)) { prefs.writeTmdbEnabled(v) } },
            icon = "globe",
        )
        SettingsDivider()
        TmdbSwitchRow(
            "详情页内联播放",
            if (config.detailInlinePlay) "点播在详情页顶部展开播放" else "点播进入独立播放页",
            checked = config.detailInlinePlay,
            onCheckedChange = { v -> persistInstant(config.copy(detailInlinePlay = v)) { prefs.writeDetailInlinePlay(v) } },
            icon = "play",
        )
        SettingsDivider()
        TmdbSwitchRow(
            "预告片内联播放",
            if (config.inlinePlayer) "预告片在详情页内播放" else "预告片交给外部应用打开",
            checked = config.inlinePlayer,
            onCheckedChange = { v -> persistInstant(config.copy(inlinePlayer = v)) { prefs.writeInlinePlayer(v) } },
            icon = "play-circle",
        )
        SettingsDivider()
        TmdbSwitchRow(
            "影视推荐",
            if (config.enabled) "推荐页公开榜单已开启" else "推荐页已停用",
            checked = config.enabled,
            onCheckedChange = { v -> persistInstant(config.copy(enabled = v)) { prefs.writeEnabled(v) } },
            icon = "compass",
        )
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // 优化03：两种样式分开说清——推荐货架样式 vs TMDB 详情形式，
            // 旧文案把货架样式叫「详情样式」易混，现拆两行。
            // 评分来源：双评分并列/豆瓣优先/TMDB优先/仅站点，只显真实评分。
            TmdbGroupTitle("评分来源")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RatingSource.entries.forEach { source ->
                    TmdbChip(source.title,
                        selected = config.ratingSource == source,
                        onClick = { persistInstant(config.copy(ratingSource = source)) {
                            prefs.writeRatingSource(source) } })
                }
            }
            Text("无匹配资料时不摆空区块、不编评分。",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            // 资料语言：标题/简介/演员名，TMDB 请求 language 参数。
            TmdbGroupTitle("资料语言")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TmdbLanguage.entries.forEach { language ->
                    TmdbChip(language.title,
                        selected = config.language == language,
                        onClick = { persistInstant(config.copy(language = language)) {
                            prefs.writeLanguage(language) } })
                }
            }

            // 详情页增强：关掉整段隐藏，不留空位。
        }
        // 增强开关行自带页边距，移出表单列避免双重缩进与其它开关错位。
        TmdbGroupTitle("详情页增强", "关掉整段隐藏",
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "海报" to config.enhance.poster,
                "背景图" to config.enhance.backdrop,
                "剧照" to config.enhance.stills,
                "视频预告" to config.enhance.trailer,
                "演员" to config.enhance.cast,
            ).forEachIndexed { index, (title, checked) ->
                TmdbChip(title, selected = checked, onClick = {
                    val value = !checked
                    val next = when (index) {
                        0 -> config.enhance.copy(poster = value)
                        1 -> config.enhance.copy(backdrop = value)
                        2 -> config.enhance.copy(stills = value)
                        3 -> config.enhance.copy(trailer = value)
                        else -> config.enhance.copy(cast = value)
                    }
                    persistInstant(config.copy(enhance = next)) {
                        prefs.writeEnhance(next) }
                })
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TmdbGroupTitle("推荐样式")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TmdbChip("样式一 · 海报卡", selected = config.style == TmdbStyle.STYLE1, onClick = { persistInstant(config.copy(style = TmdbStyle.STYLE1)) { prefs.writeStyle(TmdbStyle.STYLE1) } })
                TmdbChip("样式二 · 横版大图", selected = config.style == TmdbStyle.STYLE2, onClick = { persistInstant(config.copy(style = TmdbStyle.STYLE2)) { prefs.writeStyle(TmdbStyle.STYLE2) } })
            }

            TmdbGroupTitle("Access Token")
            TmdbField(
                label = "TMDB API Read Access Token",
                value = tokenInput,
                onValueChange = { tokenInput = it.take(600) },
                placeholder = if (hasSavedToken) "已保存（不回显；填新值可替换）" else "粘贴 eyJ 开头的长串 Token",
                password = true,
                supporting = if (tokenInput.isNotBlank() &&
                    TmdbEndpoints.tokenKind(tokenInput) ==
                    TmdbEndpoints.TokenKind.API_KEY_LIKE)
                    "注意：这像短 API Key，不是 Read Access Token，探活大概率 401" else null,
            )
            if (hasSavedToken) Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (revealKey) config.token
                    else "已保存并脱敏显示 " + TmdbEnhanceRules.maskedKey(config.token),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f))
                TmdbChip(
                    if (revealKey) "隐藏" else "显示",
                    selected = revealKey, onClick = { revealKey = !revealKey })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TmdbChip(
                    if (showGuide) "收起获取教程" else "如何获取 Token",
                    selected = showGuide, onClick = { showGuide = !showGuide })
                TmdbChip("打开 TMDB 官网申请页", selected = false,
                    onClick = { openUrl(TmdbEndpoints.APPLY_URL) })
            }
            if (showGuide) {
                Text(
                    "1. 打开 TMDB 官网注册账号并登录（没账号先点下方注册入口）。\n" +
                        "2. 进入「设置 → API」，申请 Developer API，同意条款提交。\n" +
                        "3. 申请通过后在同一页复制「API Read Access Token」——是 eyJ 开头的长串，\n" +
                        "   不要复制短的 API Key。\n" +
                        "4. 回到这里粘贴，选好代理，点「探活测试」确认有效，再「保存设置」。",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TmdbButton("没有账号？打开 TMDB 注册页",
                    onClick = { openUrl(TmdbEndpoints.SIGNUP_URL) })
            }

            TmdbGroupTitle("代理与地区", "地区影响观看渠道与高分榜")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TmdbChip("官方", selected = config.proxy == TmdbProxy.OFFICIAL, onClick = { config = config.copy(proxy = TmdbProxy.OFFICIAL) })
                TmdbChip("Proxy 1", selected = config.proxy == TmdbProxy.PROXY1, onClick = { config = config.copy(proxy = TmdbProxy.PROXY1) })
                TmdbChip("Proxy 2", selected = config.proxy == TmdbProxy.PROXY2, onClick = { config = config.copy(proxy = TmdbProxy.PROXY2) })
                TmdbChip("自定义", selected = config.proxy == TmdbProxy.CUSTOM, onClick = { config = config.copy(proxy = TmdbProxy.CUSTOM) })
            }
            Text(
                when (config.proxy) {
                    TmdbProxy.OFFICIAL -> "官方地址 api.themoviedb.org，海报 image.tmdb.org。"
                    TmdbProxy.PROXY1 ->
                        "Proxy 1 = api.tmdb.org，TMDB 官方备用域名；官方域名被拦截时换它，海报仍走官方图片域名。"
                    TmdbProxy.PROXY2 ->
                        "Proxy 2 是预留槽位：填你自己的 TMDB 反向代理地址，保存后记住，下次直接选。"
                    TmdbProxy.CUSTOM -> "自定义反向代理地址；海报地址可留空（走官方图片域名）。"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (config.proxy == TmdbProxy.PROXY2 || config.proxy == TmdbProxy.CUSTOM) {
                val isProxy2 = config.proxy == TmdbProxy.PROXY2
                TmdbField(
                    label = if (isProxy2) "Proxy 2 API 地址" else "自定义 API 地址",
                    value = if (isProxy2) proxy2Api else customApi,
                    onValueChange = { if (isProxy2) proxy2Api = it.take(300) else customApi = it.take(300) },
                    placeholder = "https://你的反代域名",
                )
                TmdbField(
                    label = "海报地址（选填）",
                    value = if (isProxy2) proxy2Image else customImage,
                    onValueChange = { if (isProxy2) proxy2Image = it.take(300) else customImage = it.take(300) },
                    placeholder = "https://你的反代域名/t/p",
                )
                Text(
                    "提醒：Access Token 会发给所选代理，只填可信（最好自建）的反代，不要填来历不明的公共代理。",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TmdbField(
                    label = "地区代码",
                    value = config.region,
                    onValueChange = { config = config.copy(region = it.take(2).uppercase()) },
                    placeholder = "CN",
                    modifier = Modifier.width(104.dp),
                )
                Text("影响观看渠道与高分榜地区排序，如 CN / US",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f))
            }

            message?.let { (ok, text) ->
                Text(
                    text,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (ok) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth()
                        .yzLiquidGlass(MaterialTheme.colorScheme,
                            RoundedCornerShape(12.dp), selected = ok)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TmdbButton(
                    "清除 Token", kind = TmdbButtonKind.DANGER,
                    onClick = { if (hasSavedToken) confirmingClearToken = true
                        else message = true to "还没有保存 Token，无需清除" },
                    modifier = Modifier.weight(1f),
                )
                TmdbButton(
                    "保存设置", kind = TmdbButtonKind.PRIMARY,
                    onClick = {
                        val (built, error) = buildConfig()
                        if (error != null) {
                            message = false to error
                        } else {
                            runCatching { prefs.write(built) }
                                .onSuccess {
                                    config = prefs.read()
                                    savedProxy = config.proxy
                                    hasSavedToken = config.token.isNotBlank()
                                    tokenInput = ""
                                    proxy2Api = config.proxy2ApiBase
                                    proxy2Image = config.proxy2ImageBase
                                    customApi = config.customApiBase
                                    customImage = config.customImageBase
                                    message = true to when {
                                        !config.tmdbEnabled -> "已保存；TMDB 集成已关闭，不会调用 TMDB"
                                        config.token.isBlank() -> "已保存；还没填 Token，TMDB 榜单不会出现"
                                        else -> "已保存，TMDB 设置立即生效"
                                    }
                                    onSaved(config)
                                }
                                .onFailure {
                                    message = false to dev.yingzhou.app.diagnostics.HumanError.describe(it, "保存失败")
                                }
                        }
                    },
                    modifier = Modifier.weight(1.4f),
                )
            }
            if (confirmingClearToken) dev.yingzhou.app.ui.YzConfirmDialog(
                title = "清除 TMDB Token？",
                body = "将删除本机加密保存的 Read Access Token，其余 TMDB 设置保留；之后榜单与详情资料不再调用 TMDB，直到重新填写。",
                confirmLabel = "确认清除", destructive = true,
                onConfirm = {
                    confirmingClearToken = false
                    prefs.clearToken()
                    tokenInput = ""
                    hasSavedToken = false
                    config = config.copy(token = "")
                    message = true to "已清除 Token，其余 TMDB 设置保留"
                    onSaved(prefs.read())
                },
                onDismiss = { confirmingClearToken = false })
            TmdbButton(
                if (probing) "探活中…" else "探活测试（用当前填写/已保存配置）",
                onClick = {
                    val (built, error) = buildConfig()
                    if (error != null) {
                        message = false to error
                    } else {
                        probing = true
                        message = null
                        scope.launch {
                            val result = TmdbProbe.probe(built)
                            probing = false
                            message = result.ok to buildString {
                                append(result.message)
                                if (result.host.isNotBlank()) append("（${result.host}")
                                if (result.latencyMs >= 0) append(" · ${result.latencyMs}ms")
                                if (result.host.isNotBlank()) append("）")
                                if (!built.tmdbEnabled) append("；集成开关当前关闭，开启后才会正式调用")
                            }
                        }
                    }
                },
                enabled = !probing,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}


/** TMDB 子组标题：水痕锚点+小标题，与弹幕/播放内核同口径，不再编号等宽字。 */
@Composable
private fun TmdbGroupTitle(
    title: String, trailing: String = "", modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        YzWakeMark(height = 10.dp)
        Text(title, style = MaterialTheme.typography.labelMedium,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            modifier = Modifier.weight(1f))
        if (trailing.isNotBlank()) Text(trailing,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** TMDB 页紧凑液态玻璃控件（2026-12-26 哥哥判整页太大了）：
 *  只收本页尺寸，不动全 App 通用芯片/按钮/开关行规格。 */
@Composable
private fun TmdbChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.heightIn(min = 40.dp)
            .yzLiquidGlass(c, RoundedCornerShape(999.dp), selected = selected)
            .clip(RoundedCornerShape(999.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (selected) "✓ $label" else label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Bold
                else androidx.compose.ui.text.font.FontWeight.Medium,
            color = if (selected) c.onPrimary else c.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

private enum class TmdbButtonKind { TONAL, PRIMARY, DANGER }

@Composable
private fun TmdbButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    kind: TmdbButtonKind = TmdbButtonKind.TONAL,
) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.height(44.dp)
            .yzLiquidGlass(c, RoundedCornerShape(12.dp),
                selected = kind == TmdbButtonKind.PRIMARY && enabled)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            color = when {
                !enabled -> c.onSurfaceVariant.copy(alpha = .45f)
                kind == TmdbButtonKind.PRIMARY -> c.onPrimary
                kind == TmdbButtonKind.DANGER -> c.error
                else -> c.primary
            },
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TmdbSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: String? = null,
) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp)
            .then(if (checked) Modifier.yzLiquidGlass(c, RoundedCornerShape(12.dp))
                else Modifier)
            .clip(RoundedCornerShape(12.dp))
            .toggleable(value = checked, role = Role.Switch,
                onValueChange = onCheckedChange)
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) YzGlassIconTile(
            glyph = icon, seed = title, size = 28.dp, active = checked)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = MaterialTheme.typography.bodySmall,
                fontWeight = if (checked) androidx.compose.ui.text.font.FontWeight.Bold
                    else androidx.compose.ui.text.font.FontWeight.Medium,
                color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = c.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        YzSwitch(checked = checked, onCheckedChange = null)
    }
}

/** 紧凑输入框：小标签在上、42dp 液态玻璃框在下，不再用 M3 大字段+常驻说明撑高。 */
@Composable
private fun TmdbField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    supporting: String? = null,
) {
    val c = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall.copy(color = c.onSurface),
            cursorBrush = SolidColor(c.primary),
            visualTransformation = if (password) PasswordVisualTransformation()
                else androidx.compose.ui.text.input.VisualTransformation.None,
            modifier = Modifier.fillMaxWidth().height(42.dp)
                .yzLiquidGlass(c, RoundedCornerShape(11.dp))
                .clip(RoundedCornerShape(11.dp))
                .padding(horizontal = 10.dp),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant.copy(alpha = .65f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            },
        )
        if (supporting != null) Text(supporting,
            style = MaterialTheme.typography.labelSmall, color = c.error)
    }
}
