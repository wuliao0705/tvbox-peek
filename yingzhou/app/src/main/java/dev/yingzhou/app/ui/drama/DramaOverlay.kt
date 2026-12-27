package dev.yingzhou.app.ui.drama

import dev.yingzhou.app.ui.yzPressable

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.*

/** 「映舟·夜航」短剧舞台形制：共享 YzShape 船头令牌，信息舱/选集舱/右轨键同母题。 */
// 一种主题：对称圆角12–14（信息舱/选集舱/右轨键同令牌）。
private val dramaBowCard = RoundedCornerShape(ImportZoneUpgrade.CARD_RADIUS_DP.dp)
private val dramaBowChip = RoundedCornerShape(ImportZoneUpgrade.CHIP_RADIUS_DP.dp)
private val dramaBowDisc = androidx.compose.foundation.shape.CircleShape

@Composable
internal fun BoxScope.DramaOverlay(
    continuous: Boolean, card: Vod?, item: PlaybackItem?, session: DramaSession,
    state: PlaybackService.PlaybackState, service: PlaybackService, clean: Boolean,
    comments: Boolean, speed: Float, back: () -> Unit, sites: () -> Unit,
    search: () -> Unit, onClean: (Boolean) -> Unit, onComments: () -> Unit,
    onSpeed: (Float) -> Unit, picker: () -> Unit, series: () -> Unit,
    onDanmakuSettings: () -> Unit, refresh: () -> Unit = {},
    siteName: String = "", controlsVisible: Boolean = true,
    related: List<Vod> = emptyList(), onOpenRelated: (Vod) -> Unit = {},
) {
    val line = session.series?.groups?.getOrNull(session.line)
    val detail = session.series?.vod?.takeIf { it.vodId == card?.vodId } ?: card
    val failure = session.error.ifEmpty { if (item != null && state.error != null) "本集播放失败" else "" }
    if (failure.isNotEmpty()) {
        Column(Modifier.align(Alignment.Center).padding(horizontal = 32.dp)
            .shadow(dev.yingzhou.app.ui.YzElevation.raised, dramaBowCard,
                clip = false, ambientColor = Spark.copy(alpha = .30f),
                spotColor = Color.Black.copy(alpha = .50f))
            .clip(dramaBowCard)
            .background(Color.Black.copy(.62f))
            .dramaGradientBorder(dramaBowCard)
            .padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(failure, color = Color.White, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Button({ session.retry(service) }, shape = dramaBowChip) {
                    Text("重新加载") }
                if (DramaRules.routeOrder(session.series?.groups.orEmpty(), session.line).size > 1)
                    TextButton({ session.chooseNextRoute(service) }) { Text("换线路") }
            }
        }
    } else if (session.loading || state.resolvingNext || session.galleryBusy) {
        // 加载给阶段文案+慢提示+换线入口，不无限黑屏转圈（08）。
        var slow by remember(session.loading, session.galleryBusy) { mutableStateOf(false) }
        LaunchedEffect(session.loading, session.galleryBusy) {
            slow = false; kotlinx.coroutines.delay(8000); slow = true
        }
        Column(Modifier.align(Alignment.Center).clip(dramaBowCard)
            .background(Color.Black.copy(.45f))
            .dramaGradientBorder(dramaBowCard)
            .padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(Modifier.size(34.dp), strokeWidth = 2.dp, color = Color.White)
            Text(when {
                session.galleryBusy -> "正在打开图集"
                state.resolvingNext -> "正在加载下一集"
                session.loadingStage.isNotBlank() -> session.loadingStage
                else -> "正在加载"
            }, color = Color.White, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 10.dp))
            if (slow) {
                Text("源响应较慢，可继续等或换线路", color = Color.White.copy(alpha = .75f),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Button({ session.retry(service) }, shape = dramaBowChip) {
                        Text("重试") }
                    if (DramaRules.routeOrder(session.series?.groups.orEmpty(), session.line).size > 1)
                        TextButton({ session.chooseNextRoute(service) }) { Text("换线路") }
                }
            }
        }
    } else if (item != null && !state.playing) {
        Box(Modifier.align(Alignment.Center).size(84.dp)
            .clip(dramaBowCard)
            .background(Brush.linearGradient(listOf(
                Color.Black.copy(alpha = .30f), Color.Black.copy(alpha = .48f))))
            .dramaGradientBorder(dramaBowCard),
            contentAlignment = Alignment.Center) {
            Icon(dev.yingzhou.app.ui.appGlyph("play"), "已暂停", Modifier.size(40.dp),
                tint = Color.White.copy(.92f))
        }
    }

    if (clean) {
        // 清屏恢复键落右下拇指区（旧版右上，单手够不着）。
        IconButton({ onClean(false) },
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding()
                .padding(16.dp).size(52.dp).clip(dramaBowDisc)
                .background(Color.Black.copy(alpha = .34f))
                .dramaGradientBorder(dramaBowDisc)) {
            Icon(dev.yingzhou.app.ui.appGlyph("fullscreen-exit"), "恢复控件", tint = Color.White.copy(.9f))
        }
        return
    }

    val shade = Color.Black.copy(.79f)
    if (controlsVisible) {
        if (continuous) {
            DramaRecommendationTopBar(siteName = siteName.ifBlank { session.site.record.name },
                onRefresh = refresh, onSites = sites, onSearch = search, onClean = onClean,
                singleTitle = "连续看", onBack = back)
        } else {
            DramaRecommendationTopBar(siteName = siteName.ifBlank { session.site.record.name },
                onRefresh = refresh, onSites = sites, onSearch = search, onClean = onClean)
        }
    }
    BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
        val compact = maxHeight < 480.dp
        val railInset = if (continuous) 0.dp else dev.yingzhou.app.ui.bottomBarClearance()
        Column(Modifier.fillMaxWidth().padding(bottom = railInset)
            .background(Brush.verticalGradient(listOf(
                Color.Transparent, Color.Black.copy(.30f), shade, Color.Black.copy(.93f))))
            // 水痕沉在信息层右下（不占布局高），舞台与浏览页同识别点。
            .drawBehind {
                val w = size.width; val h = size.height
                listOf(.72f to .97f, .80f to .99f).forEachIndexed { i, (a, b) ->
                    drawLine(Spark.copy(alpha = .20f - i * .07f),
                        Offset(w * a, h), Offset(w * b, h * .55f),
                        strokeWidth = 3f - i * .8f, cap = StrokeCap.Round)
                }
            }
            .then(if (continuous) Modifier.navigationBarsPadding() else Modifier)
            .padding(start = 16.dp, end = 10.dp, top = if (compact) 10.dp else 76.dp,
                bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f).padding(end = 10.dp, bottom = 6.dp)) {
                    if (!compact && !detail?.vodRemarks.isNullOrBlank() &&
                        detail!!.vodRemarks != detail!!.vodName) Text(detail!!.vodRemarks,
                        Modifier.clip(dramaBowChip)
                            .background(Spark.copy(alpha = .18f))
                            .border(1.dp, Spark.copy(alpha = .35f), dramaBowChip)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        color = Color(0xffffe3b3), style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (line != null) Text(
                        "EP " + String.format(java.util.Locale.ROOT, "%02d", session.episode + 1) +
                            " / " + line.episodes.size,
                        fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                        letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold, color = Spark,
                        modifier = Modifier.padding(top = 6.dp))
                    Text(detail?.vodName.orEmpty(), Modifier.padding(vertical = 5.dp), fontWeight = FontWeight.Bold,
                        fontSize = if (compact) DRAMA_PAGE_TITLE_SP.sp else DRAMA_STAGE_TITLE_SP.sp,
                        lineHeight = if (compact) 22.sp else 26.sp,
                        letterSpacing = (-.3).sp,
                        maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                    val intro = DramaGalleryRules.introAfterTitle(
                        detail?.vodName.orEmpty(), detail?.vodContent.orEmpty())
                    if (!compact && intro.isNotBlank()) Text(intro,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .92f))
                    if (state.nextError != null && item != null) TextButton(service::retryNext) { Text("下集加载失败，重试") }
                    if (related.isNotEmpty()) {
                        Text("其他季", color = Pearl, style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.padding(bottom = 6.dp)) {
                            items(related, key = { it.vodId }) { season ->
                                Surface(onClick = { onOpenRelated(season) }, color = Color.White.copy(.14f),
                                    modifier = Modifier.minimumInteractiveComponentSize(),
                                    contentColor = Color.White, shape = dramaBowChip,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .18f))) {
                                    // 22轮16：长季名限宽省略，不把 chip 撑出屏。
                                    Text(DramaRules.seasonLabel(season),
                                        Modifier.widthIn(max = 180.dp)
                                            .heightIn(min = DRAMA_INNER_MIN_TOUCH_DP.dp).padding(horizontal = 13.dp, vertical = 10.dp),
                                        style = MaterialTheme.typography.labelLarge, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    // 多路线（如红果自动优选/高清1080/省流480）直接露在舞台上切换，不藏进选集面板。
                    val routes = session.series?.groups.orEmpty()
                    if (routes.size > 1) LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.padding(bottom = 7.dp)) {
                        item { Text("路线", color = Pearl, style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(top = 9.dp)) }
                        // 优化56 路C：路线 chip 补稳定 key/contentType，
                        // 切线/进度刷新时不整排重组（审计 P2 残项）。
                        items(routes.size, key = { "drama-route:$it" },
                            contentType = { "drama-route" }) { idx ->
                            val galleryRoute = DramaGalleryRules.isGalleryGroup(routes[idx])
                            val selectedRoute = idx == session.line && !galleryRoute
                            Surface(onClick = {
                                if (galleryRoute) session.openGallery(idx)
                                else if (!selectedRoute) session.choose(service, idx,
                                    session.episode.coerceIn(0, (routes[idx].episodes.size - 1).coerceAtLeast(0)))
                            }, // 内页重设53：选中路线实心 Spark + ✓ + 深字。
                                color = if (selectedRoute) Spark else Color.White.copy(.14f),
                                contentColor = if (selectedRoute)
                                    Color(0xff2a1c05) else Color.White,
                                shape = dramaBowChip,
                                border = androidx.compose.foundation.BorderStroke(1.dp,
                                    if (selectedRoute) Spark else Color.White.copy(alpha = .18f)),
                                modifier = Modifier.minimumInteractiveComponentSize()
                                    .semantics { selected = selectedRoute }) {
                                Row(Modifier.heightIn(min = DRAMA_INNER_MIN_TOUCH_DP.dp)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    if (selectedRoute) Text("✓ ",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold)
                                    Text(routes[idx].name,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selectedRoute) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 180.dp))
                                    if (galleryRoute) Text("图集",
                                        color = if (selectedRoute)
                                            Color(0xff2a1c05) else Spark,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(start = 6.dp)
                                            .clip(dramaBowChip)
                                            .background(Spark.copy(alpha = .20f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp))
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        // 选集是信息层最高频键：左下宽舱、高 54，拇指横扫即达。
                        if (line != null) Surface(onClick = picker, color = Color.White.copy(.16f),
                            contentColor = Color.White, shape = dramaBowCard,
                            border = androidx.compose.foundation.BorderStroke(1.dp, Spark.copy(alpha = .55f)),
                            modifier = Modifier.weight(1f, false)
                                .shadow(dev.yingzhou.app.ui.YzElevation.raised,
                                    dramaBowCard, clip = false,
                                    ambientColor = Spark.copy(alpha = .35f),
                                    spotColor = Color.Black.copy(alpha = .40f))) {
                            Row(Modifier.heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(dev.yingzhou.app.ui.appGlyph("list"), null, Modifier.size(18.dp), tint = Spark)
                                Text(" ${line.episodes.getOrNull(session.episode)?.name ?: "选集"}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                // 总集数已在上方 EP 编号行，选集舱只留当前集名。
                            }
                        }
                        if (!continuous && line != null) TextButton(series,
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("连续看", color = Spark, fontWeight = FontWeight.Bold)
                            Icon(dev.yingzhou.app.ui.appGlyph("chevron"), null,
                                Modifier.size(16.dp), tint = Spark)
                        }
                    }
                }
                // 右轨按频率自上而下递增、最高频沉到右下拇指热区：
                // 弹幕样式（低频）→ 倍速 → 弹幕开关 → 追剧（最高频、最大）。
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    DramaButton(dev.yingzhou.app.ui.appGlyph("equalizer"), "弹幕样式", false, onDanmakuSettings)
                    Box {
                        var expanded by remember { mutableStateOf(false) }
                        DramaButton(dev.yingzhou.app.ui.appGlyph("speed"), "${speed}×", speed != 1f, action = { expanded = true })
                        DropdownMenu(expanded, { expanded = false }) {
                            for (value in listOf(.75f, 1f, 1.25f, 1.5f, 2f)) DropdownMenuItem(
                                text = { Text("$value ×", color = if (value == speed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                                onClick = { expanded = false; onSpeed(value) })
                        }
                    }
                    DramaButton(dev.yingzhou.app.ui.appGlyph(if (comments) "danmaku" else "danmaku-off"),
                        if (comments) "弹幕开" else "弹幕关", comments, onComments)
                    DramaButton(dev.yingzhou.app.ui.appGlyph("bookmark"), if (session.favorite) "已追" else "追剧",
                        session.favorite, session::toggleFollow, emphasized = true)
                }
            }
            if (item != null && state.durationMs > 0L) key(item.identity) {
                var scrub by remember { mutableStateOf<Float?>(null) }
                val position = scrub ?: state.positionMs.toFloat() / state.durationMs
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(clock((position * state.durationMs).toLong()), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                    Slider(position.coerceIn(0f, 1f), { scrub = it }, Modifier.weight(1f).padding(horizontal = 10.dp),
                        onValueChangeFinished = {
                            if (item === service.activeItem()) scrub?.let { service.kernel.seekTo((it * state.durationMs).toLong()) }
                            scrub = null
                        }, colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Spark,
                            inactiveTrackColor = Color.White.copy(.3f)))
                    Text(clock(state.durationMs), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private fun clock(ms: Long): String = "${ms.coerceAtLeast(0) / 60000}:${(ms.coerceAtLeast(0) / 1000 % 60).toString().padStart(2, '0')}"

@Composable
private fun DramaButton(icon: ImageVector, label: String, selected: Boolean, action: () -> Unit,
    emphasized: Boolean = false) {
    Column(Modifier.widthIn(min = 56.dp).heightIn(min = 56.dp)
        .clip(dramaBowDisc)
        .semantics { this.selected = selected }
        .yzPressable(onClick = action, pressedScale = .94f)
        .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(if (emphasized) 56.dp else 48.dp)
            .then(if (emphasized) Modifier.shadow(
                dev.yingzhou.app.ui.YzElevation.raised, dramaBowDisc, clip = false,
                ambientColor = Spark.copy(alpha = .45f),
                spotColor = Color.Black.copy(alpha = .40f)) else Modifier)
            .clip(dramaBowDisc)
            .background(if (selected || emphasized) Brush.linearGradient(listOf(
                    Spark.copy(alpha = if (selected) .34f else .22f),
                    Spark.copy(alpha = if (selected) .18f else .10f)))
                else Brush.linearGradient(listOf(
                    Color.Black.copy(alpha = .28f),
                    Color.Black.copy(alpha = .42f))))
            .dramaGradientBorder(dramaBowDisc,
                if (selected || emphasized) Spark else Color.White),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(if (emphasized) 27.dp else 24.dp),
                tint = if (selected) Spark else Color.White)
        }
        Text(label, style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Spark else Color.White)
    }
}
