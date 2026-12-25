package dev.yingzhou.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.yzLiquidGlass
import dev.yingzhou.app.ui.yzOutlinedTextFieldColors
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
        Row(Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp)
            .yzLiquidGlass(MaterialTheme.colorScheme, RoundedCornerShape(14.dp), selected = true)
            .padding(horizontal = 12.dp, vertical = 8.dp),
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
                    Text(v, style = MaterialTheme.typography.bodyMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    Text(k, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        TmdbGroupTitle("集成", Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 4.dp))
        Text("开关与样式点选即生效；Token/代理填完点底部保存。",
            Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 2.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        SettingsSwitchRow(
            "TMDB 集成",
            if (config.tmdbEnabled) "已开启 · 榜单/详情补齐调用 TMDB"
            else "已关闭 · 完全不调用 TMDB，豆瓣等公开榜单不受影响",
            checked = config.tmdbEnabled,
            onCheckedChange = { v -> persistInstant(config.copy(tmdbEnabled = v)) { prefs.writeTmdbEnabled(v) } },
            icon = "globe",
        )
        SettingsDivider()
        SettingsSwitchRow(
            "详情页内联播放",
            if (config.detailInlinePlay) "点播在详情页顶部展开播放" else "点播进入独立播放页",
            checked = config.detailInlinePlay,
            onCheckedChange = { v -> persistInstant(config.copy(detailInlinePlay = v)) { prefs.writeDetailInlinePlay(v) } },
            icon = "play",
        )
        SettingsDivider()
        SettingsSwitchRow(
            "预告片内联播放",
            if (config.inlinePlayer) "预告片在详情页内播放" else "预告片交给外部应用打开",
            checked = config.inlinePlayer,
            onCheckedChange = { v -> persistInstant(config.copy(inlinePlayer = v)) { prefs.writeInlinePlayer(v) } },
            icon = "play-circle",
        )
        SettingsDivider()
        SettingsSwitchRow(
            "影视推荐",
            if (config.enabled) "推荐页公开榜单已开启" else "推荐页已停用",
            checked = config.enabled,
            onCheckedChange = { v -> persistInstant(config.copy(enabled = v)) { prefs.writeEnabled(v) } },
            icon = "compass",
        )
        Column(
            Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.INNER_GAP_DP.dp),
        ) {
            // 优化03：两种样式分开说清——推荐货架样式 vs TMDB 详情形式，
            // 旧文案把货架样式叫「详情样式」易混，现拆两行。
            // 评分来源：双评分并列/豆瓣优先/TMDB优先/仅站点，只显真实评分。
            TmdbGroupTitle("评分来源")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp),
                verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp)) {
                RatingSource.entries.forEach { source ->
                    dev.yingzhou.app.ui.YzChip(source.title,
                        selected = config.ratingSource == source,
                        onClick = { persistInstant(config.copy(ratingSource = source)) {
                            prefs.writeRatingSource(source) } })
                }
            }
            Text("无匹配资料时不摆空区块、不编评分。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            // 资料语言：标题/简介/演员名，TMDB 请求 language 参数。
            TmdbGroupTitle("资料语言")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp),
                verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp)) {
                TmdbLanguage.entries.forEach { language ->
                    dev.yingzhou.app.ui.YzChip(language.title,
                        selected = config.language == language,
                        onClick = { persistInstant(config.copy(language = language)) {
                            prefs.writeLanguage(language) } })
                }
            }

            // 详情页增强：关掉整段隐藏，不留空位。
        }
        // 增强开关行自带页边距，移出表单列避免双重缩进与其它开关错位。
        TmdbGroupTitle("详情页增强", modifier = Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 2.dp))
        run {
            listOf(
                Triple("海报", "优先 TMDB 竖版海报，无图回落源封面", config.enhance.poster),
                Triple("背景图", "详情顶部宽幅背景与氛围溶接", config.enhance.backdrop),
                Triple("剧照", "选集下方横滑剧照，点开大图", config.enhance.stills),
                Triple("视频预告", "有预告才显示入口，没有不摆空位", config.enhance.trailer),
                Triple("演员", "演职表与头像，点演员看作品", config.enhance.cast),
            ).forEachIndexed { index, (title, detail, checked) ->
                SettingsSwitchRow(title, detail, checked = checked,
                    onCheckedChange = { value ->
                        val next = when (index) {
                            0 -> config.enhance.copy(poster = value)
                            1 -> config.enhance.copy(backdrop = value)
                            2 -> config.enhance.copy(stills = value)
                            3 -> config.enhance.copy(trailer = value)
                            else -> config.enhance.copy(cast = value)
                        }
                        persistInstant(config.copy(enhance = next)) {
                            prefs.writeEnhance(next) }
                    }, icon = "info")
                if (index < 4) SettingsDivider()
            }

        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.INNER_GAP_DP.dp),
        ) {
            TmdbGroupTitle("推荐样式")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.yingzhou.app.ui.YzChip("样式一 · 海报卡", selected = config.style == TmdbStyle.STYLE1, onClick = { persistInstant(config.copy(style = TmdbStyle.STYLE1)) { prefs.writeStyle(TmdbStyle.STYLE1) } })
                dev.yingzhou.app.ui.YzChip("样式二 · 横版大图", selected = config.style == TmdbStyle.STYLE2, onClick = { persistInstant(config.copy(style = TmdbStyle.STYLE2)) { prefs.writeStyle(TmdbStyle.STYLE2) } })
            }

            TmdbGroupTitle("Access Token")
            OutlinedTextField(
                value = tokenInput,
                onValueChange = { tokenInput = it.take(600) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true, colors = yzOutlinedTextFieldColors(),
                shape = RoundedCornerShape(12.dp),
                visualTransformation = PasswordVisualTransformation(),
                label = { Text("TMDB API Read Access Token") },
                placeholder = {
                    Text(if (hasSavedToken) "已保存（加密存储，不回显；填新值可替换）" else "粘贴 eyJ 开头的长串 Token")
                },
                supportingText = {
                    Text(
                        when {
                            tokenInput.isNotBlank() &&
                                TmdbEndpoints.tokenKind(tokenInput) ==
                                TmdbEndpoints.TokenKind.API_KEY_LIKE ->
                                "注意：这像短 API Key，不是 Read Access Token，探活大概率 401"
                            hasSavedToken && tokenInput.isBlank() ->
                                "已保存 Token（加密存储）；留空保存不会清除它"
                            else -> "免费申请，见下方教程；Token 只存本机加密区"
                        },
                    )
                },
            )
            if (hasSavedToken) Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (revealKey) config.token
                    else "已保存并脱敏显示 " + TmdbEnhanceRules.maskedKey(config.token),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f))
                dev.yingzhou.app.ui.YzChip(
                    if (revealKey) "隐藏" else "显示",
                    selected = revealKey, onClick = { revealKey = !revealKey })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp),
                verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp)) {
                dev.yingzhou.app.ui.YzChip(
                    if (showGuide) "收起获取教程" else "如何获取 Token",
                    selected = showGuide, onClick = { showGuide = !showGuide })
                dev.yingzhou.app.ui.YzChip("打开 TMDB 官网申请页", selected = false,
                    onClick = { openUrl(TmdbEndpoints.APPLY_URL) })
            }
            if (showGuide) {
                Text(
                    "1. 打开 TMDB 官网注册账号并登录（没账号先点下方注册入口）。\n" +
                        "2. 进入「设置 → API」，申请 Developer API，同意条款提交。\n" +
                        "3. 申请通过后在同一页复制「API Read Access Token」——是 eyJ 开头的长串，\n" +
                        "   不要复制短的 API Key。\n" +
                        "4. 回到这里粘贴，选好代理，点「探活测试」确认有效，再「保存设置」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                dev.yingzhou.app.ui.YzGhostButton("没有账号？打开 TMDB 注册页",
                    onClick = { openUrl(TmdbEndpoints.SIGNUP_URL) })
            }

            TmdbGroupTitle("代理与地区", "地区影响观看渠道与高分榜")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp),
                verticalArrangement = Arrangement.spacedBy(SettingsVisualRules.CHIP_GAP_DP.dp)) {
                dev.yingzhou.app.ui.YzChip("官方", selected = config.proxy == TmdbProxy.OFFICIAL, onClick = { config = config.copy(proxy = TmdbProxy.OFFICIAL) })
                dev.yingzhou.app.ui.YzChip("Proxy 1", selected = config.proxy == TmdbProxy.PROXY1, onClick = { config = config.copy(proxy = TmdbProxy.PROXY1) })
                dev.yingzhou.app.ui.YzChip("Proxy 2", selected = config.proxy == TmdbProxy.PROXY2, onClick = { config = config.copy(proxy = TmdbProxy.PROXY2) })
                dev.yingzhou.app.ui.YzChip("自定义", selected = config.proxy == TmdbProxy.CUSTOM, onClick = { config = config.copy(proxy = TmdbProxy.CUSTOM) })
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
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (config.proxy == TmdbProxy.PROXY2 || config.proxy == TmdbProxy.CUSTOM) {
                val isProxy2 = config.proxy == TmdbProxy.PROXY2
                OutlinedTextField(
                    value = if (isProxy2) proxy2Api else customApi,
                    onValueChange = { if (isProxy2) proxy2Api = it.take(300) else customApi = it.take(300) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp),
                    label = { Text(if (isProxy2) "Proxy 2 API 地址" else "自定义 API 地址") },
                    placeholder = { Text("https://你的反代域名") },
                    supportingText = { Text("可填到域名或路径前缀，误填 /3 结尾会自动修正") },
                )
                OutlinedTextField(
                    value = if (isProxy2) proxy2Image else customImage,
                    onValueChange = { if (isProxy2) proxy2Image = it.take(300) else customImage = it.take(300) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp),
                    label = { Text("海报地址（选填）") },
                    placeholder = { Text("https://你的反代域名/t/p") },
                )
                Text(
                    "提醒：Access Token 会发给所选代理，只填可信（最好自建）的反代，不要填来历不明的公共代理。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            OutlinedTextField(
                value = config.region,
                onValueChange = { config = config.copy(region = it.take(2).uppercase()) },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                    colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp),
                label = { Text("地区代码") },
                supportingText = { Text("影响高分榜等地区排序，如 CN") },
            )

            message?.let { (ok, text) ->
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (ok) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth()
                        .yzLiquidGlass(MaterialTheme.colorScheme,
                            RoundedCornerShape(12.dp), selected = ok)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(SettingsVisualRules.INNER_GAP_DP.dp)) {
                dev.yingzhou.app.ui.YzDangerButton(
                    "清除 Token",
                    onClick = { if (hasSavedToken) confirmingClearToken = true
                        else message = true to "还没有保存 Token，无需清除" },
                    modifier = Modifier.weight(1f),
                )
                dev.yingzhou.app.ui.YzPrimaryButton(
                    "保存设置",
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
            dev.yingzhou.app.ui.YzTonalButton(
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
    Row(modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        YzWakeMark(height = 12.dp)
        Text(title, style = MaterialTheme.typography.labelLarge,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            modifier = Modifier.weight(1f))
        if (trailing.isNotBlank()) Text(trailing,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
