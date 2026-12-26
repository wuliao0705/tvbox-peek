package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.yingzhou.app.ui.medialist.CardArtworkImage
import dev.yingzhou.app.data.VodClass
import dev.yingzhou.app.ui.YzMotion
import dev.yingzhou.app.ui.yzPressable
import kotlinx.coroutines.delay

/**
 * 主界面分类区（分类小显示 + 整页沉浸 + 点分类动态进入 + 筛选按键）：
 * - 小显示：精选首页大图下方的分类小图块/小胶囊横滑条，带真实
 *   分类图与货架计数，点按动态进入该分类；吸顶分类轨保留深滑
 *   切换，两者同走 openCategory，不丢入口。
 * - 沉浸背景：氛围图/光晕铺满整个主界面（货架、分类、网格之下），
 *   随当前片目/分类交叉淡入，不只轮播大图一处沉浸。
 * - 进入动效：分类/筛选切换后卡片错峰升起（档位见设置，系统
 *   减少动画恒停）；只动画首屏批次，滚动复用不重播由调用方
 *   以 enterKey 变化为界。
 * 全部文案只用真实字段：无图走主题渐变、无计数不编数。
 */

/**
 * 分类小显示条。样式/高度/字号走主题 detail（tagMini*），
 * 底色/字色复用一级标签配色（tagFill/tagInk/activeFill），
 * 主题改一处两处同变。tiles=图块（图+名+计数），chips=小胶囊。
 */
@Composable
fun HomeMiniCategories(
    classes: List<VodClass>,
    artByTypeId: Map<String, String>,
    countByTypeId: Map<String, Int>,
    activeTypeId: String,
    onPick: (VodClass) -> Unit,
) {
    if (classes.isEmpty()) return
    val spec = LocalHomeLayout.current
    val d = spec.detail
    val c = MaterialTheme.colorScheme
    val style = d.s("tagMiniStyle")
    if (style == "none") return
    val height = d.n("tagMiniHeightDp").coerceIn(44f, 54f).dp
    val fontSp = d.n("tagMiniSp").coerceIn(11f, 13f)
    val shape = RoundedCornerShape(dev.yingzhou.app.ui.medialist.PageDesignRules.radiusDp(d.n("tagRadiusDp")).dp)
    Column {
        Row(
            Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("分类", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.onSurface)
            Text("点分类动态进入", fontSize = 11.sp, color = c.onSurfaceVariant,
                modifier = Modifier.padding(start = 7.dp))
            Spacer(Modifier.weight(1f))
            Text("共 ${classes.size} 类", fontSize = 11.sp, color = c.onSurfaceVariant)
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.medialist.PageDesignRules.cardGapDp(d.n("tagGapDp")).dp),
            contentPadding = PaddingValues(vertical = 2.dp),
        ) {
            items(classes, key = { "mini:" + it.typeId }) { category ->
                val selected = category.typeId == activeTypeId && activeTypeId.isNotBlank()
                val art = artByTypeId[category.typeId].orEmpty()
                val name = category.typeName.ifBlank { "分类" }
                if (style == "chips") {
                    // 半透主题底先合成到页面底再上屏：legibleOn 按
                    // 合成后颜色算，压氛围图/壁纸也不透字。
                    val fill = (if (selected) d.tint("activeFill", c.primary)
                        else d.tint("tagFill", c.surfaceVariant.copy(alpha = .55f)))
                        .compositeOver(c.surface)
                    val ink = (if (selected) d.tint("activeInk", c.onPrimary)
                        else d.tint("tagInk", c.onSurfaceVariant))
                        .legibleOn(fill)
                    Box(
                        Modifier.heightIn(min = 48.dp)
                            .clip(shape).background(fill)
                            .border(1.dp, d.tint("tagStroke", c.outlineVariant.copy(alpha = .55f)), shape)
                            .semantics {
                                this.selected = selected
                                contentDescription = "分类：$name"
                            }
                            .yzPressable(onClick = { onPick(category) }, pressedScale = .94f)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(name, fontSize = fontSp.sp, color = ink,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    val tileWidth = (height * 1.72f).coerceIn(84.dp, 112.dp)
                    // 图块重做：上方图区全图 Fit 完整显示，下方独立
                    // 文字条放分类名+部数，不压图、不铺底部渐变。
                    Column(
                        Modifier.width(tileWidth)
                            .clip(shape)
                            .background(c.surfaceContainerHigh.copy(alpha = .88f))
                            .border(
                                if (selected) 2.dp else 1.dp,
                                if (selected) c.primary
                                else d.tint("tagStroke", c.outlineVariant.copy(alpha = .5f)),
                                shape)
                            .semantics {
                                this.selected = selected
                                contentDescription = "分类：$name"
                            }
                            .yzPressable(onClick = { onPick(category) }, pressedScale = .95f),
                    ) {
                        Box(
                            Modifier.fillMaxWidth()
                                .height((height - 22.dp).coerceAtLeast(28.dp))
                                .background(Brush.linearGradient(
                                    listOf(c.primaryContainer, c.surfaceVariant))),
                        ) {
                            if (art.isNotBlank()) {
                                val context = LocalContext.current
                                CardArtworkImage(
                                    model = remember(context, art) {
                                        dev.yingzhou.app.ui.imaging.CoverUrl.request(
                                            context, art, targetPx = 320,
                                        )
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            if (selected) Box(
                                Modifier.align(Alignment.TopEnd).padding(6.dp)
                                    .size(18.dp).clip(CircleShape).background(c.primary),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("✓", fontSize = 11.sp, color = c.onPrimary,
                                    fontWeight = FontWeight.Bold)
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                name, fontSize = fontSp.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = c.onSurface,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            val count = countByTypeId[category.typeId]
                            if (count != null && count > 0) Text(
                                "$count 部", fontSize = 10.sp, maxLines = 1,
                                color = c.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 整页沉浸背景层：铺在主界面网格之下。ambient 用当前片目氛围图
 * （小图解码+低不透明+上下渐隐入页面底色，滚动时静止不重绘大图）；
 * glow 用主题主色/三级色光晕。切分类/换片目交叉淡入（动效档位
 * 关闭或系统减少动画时直接切换）。强度走主题 backdropOpacity。
 */
@Composable
fun HomeAmbientBackdrop(
    style: String,
    artUrl: String,
    opacity: Float,
    motionEnabled: Boolean,
    modifier: Modifier = Modifier,
    // 随首页下滑渐显进度（图层阶段读）；默认满格=旧静态全显，
    // 关动效时调用方恒传满格。顶部淡、下滑逐步露出原强度。
    revealProgress: () -> Float = { 1f },
    revealTier: CategoryMotionTier = CategoryMotionTier.OFF,
) {
    if (style == "none") return
    val c = MaterialTheme.colorScheme
    val strength = opacity.coerceIn(0f, .6f)
    if (strength <= 0f) return
    // 主界面颜色受轮播图影响（哥哥定）：当前轮播片取主色，整页
    // 氛围底随换片染色溶接；取不到退主题主色，不编色。
    val artAmbient = rememberHomeArtAmbient(artUrl, c.primary, motionEnabled)
    val dark = c.background.luminance() < .5f
    Box(modifier.fillMaxSize().homeBackdropReveal(revealProgress, revealTier)) {
        if (style == "glow") {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to artAmbient.copy(alpha = strength * .55f),
                .38f to artAmbient.copy(alpha = strength * .28f),
                .72f to Color.Transparent,
            )))
        } else if (artUrl.isNotBlank()) {
            val context = LocalContext.current
            Crossfade(
                targetState = artUrl,
                animationSpec = if (motionEnabled) tween(700) // 背景氛围溶接：比内容淡入慢一档，换片不硬切
                    else tween(0),
                label = "homeAmbientBackdrop",
            ) { art ->
                AsyncImage(
                    model = remember(context, art) {
                        dev.yingzhou.app.ui.imaging.CoverUrl.request(
                            context, art, targetPx = 360,
                        )
                    },
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize()
                        .graphicsLayer { alpha = strength },
                    contentScale = ContentScale.Crop,
                )
            }
            // 渐隐入页面底色：上托站源/分类轨，下托货架与网格文字可读。
            // 渐隐加深一档：货架/卡片标题元信息直接压在这层上，
            // 旧 .18/.42 上半太透，亮海报氛围下次级字发灰。
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to c.background.copy(alpha = .30f),
                .30f to c.background.copy(alpha = .58f),
                .62f to c.background.copy(alpha = .86f),
                1f to c.background.copy(alpha = .96f),
            )))
            // 轮播取色染色：上部最浓向下溶进页面底色，左右边缘同色
            // 光晕；换片时取色 700ms 交叉淡化与氛围图同步。日间
            // 染色减半，浅底不发脏、文字对比不靠取色运气。
            val wash = if (dark) strength * .85f else strength * .42f
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to artAmbient.copy(alpha = wash),
                .42f to artAmbient.copy(alpha = wash * .45f),
                .78f to Color.Transparent,
            )))
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(
                artAmbient.copy(alpha = wash * .55f),
                Color.Transparent,
                artAmbient.copy(alpha = wash * .4f),
            ))))
        }
    }
}

/**
 * 轮播图取色：当前片氛围图 64px 小图（CoverUrl 请求口径带源站头）
 * 像素喂 MusicCoverColor.dominant，钳制为暗场氛围色（同详情沉浸
 * 口径 ImmersiveHeaderRules.ambientArgb）；异步不阻塞首帧，换片
 * 700ms 交叉淡化（关动效直接切换），失败/无图退主题主色。
 */
@Composable
private fun rememberHomeArtAmbient(
    artUrl: String,
    fallback: Color,
    motionEnabled: Boolean,
): Color {
    val context = LocalContext.current.applicationContext
    var ambient by remember(artUrl) { mutableStateOf(fallback) }
    LaunchedEffect(artUrl) {
        if (artUrl.isBlank()) { ambient = fallback; return@LaunchedEffect }
        val argb = runCatching {
            val result = coil.Coil.imageLoader(context).execute(
                dev.yingzhou.app.ui.imaging.CoverUrl
                    .request(context, artUrl, targetPx = 64)
                    .newBuilder().allowHardware(false).build())
            val bitmap = (result.drawable as?
                android.graphics.drawable.BitmapDrawable)?.bitmap
                ?: return@runCatching null
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width,
                    0, 0, bitmap.width, bitmap.height)
                dev.yingzhou.app.music.MusicCoverColor.dominant(pixels)
                    ?.let { dev.yingzhou.app.ui.detail.ImmersiveHeaderRules.ambientArgb(it) }
            }
        }.getOrNull()
        ambient = argb?.let { Color(it) } ?: fallback
    }
    val animated by animateColorAsState(
        ambient,
        animationSpec = tween(if (motionEnabled) 700 else 0),
        label = "homeArtAmbient",
    )
    return animated
}

/**
 * 分类进入动效：enterKey（模式+分类+筛选签名）变化后，首屏卡片
 * 按 index 错峰淡入升起+微缩放；plan 关闭时零修饰。动画只在
 * graphicsLayer 层，不触发布局；已播完的卡滚动回来不重播
 * （Animatable 随组合保留，enterKey 不变不重启）。
 */
@Composable
fun Modifier.categoryEnter(
    enterKey: String,
    index: Int,
    plan: CategoryMotionPlan,
): Modifier {
    // 只播首屏批次：深滑新卡直接落位，不逐张淡入拖慢滚动；
    // 同批次窗口外（详情返回等）不重播。
    if (!plan.enabled || index > plan.maxStaggerItems + 8) return this
    val animateBatch = remember(enterKey) {
        CategoryDisplayRules.shouldAnimateEnter(
            enterKey, System.currentTimeMillis())
    }
    if (!animateBatch) return this
    val progress = remember(enterKey, index) { Animatable(0f) }
    LaunchedEffect(enterKey, index, plan) {
        if (progress.value >= 1f) return@LaunchedEffect
        val wait = plan.delayMs(index)
        if (wait > 0) delay(wait.toLong())
        progress.animateTo(
            1f,
            animationSpec = tween(plan.enterMs, easing = YzMotion.enterEasing),
        )
    }
    val density = LocalDensity.current
    val slidePx = with(density) { plan.slideDp.dp.toPx() }
    return this.graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * slidePx
        val scale = plan.scaleFrom + (1f - plan.scaleFrom) * p
        scaleX = scale
        scaleY = scale
    }
}

/**
 * 二级筛选按键（filterPlacement=button）：一颗按键收起全部二级
 * 维度，带已选数徽章与已选摘要，点按展开/收起下方面板。按键
 * 配色/字号/圆角走主题二级字段，与展开面板同语言。
 */
@Composable
fun HomeFilterButton(
    activeCount: Int,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val d = LocalHomeLayout.current.detail
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(dev.yingzhou.app.ui.medialist.PageDesignRules.radiusDp(d.n("filterRadiusDp")).dp)
    val fill = if (activeCount > 0) d.tint("filterActiveFill", c.onSurface)
        else d.tint("filterFill", c.surfaceVariant.copy(alpha = .55f))
    val ink = (if (activeCount > 0) d.tint("filterActiveInk", c.surface)
        else d.tint("filterInk", c.onSurface)).legibleOn(fill)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clip(shape).background(fill)
            .border(1.dp, d.tint("filterStroke", c.outlineVariant.copy(alpha = .55f)), shape)
            .semantics {
                contentDescription = "二级筛选" +
                    if (activeCount > 0) "，已选 $activeCount 项" else "，未选择"
            }
            .clickable(role = Role.Button) { onToggle() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        dev.yingzhou.app.ui.SvgIcon("filter", null, tint = ink, size = 18.dp)
        Text(
            "筛选", fontSize = d.n("filterSp").coerceIn(12f, 13.5f).sp, fontWeight = FontWeight.SemiBold,
            color = ink, maxLines = 1,
        )
        if (activeCount > 0) Box(
            Modifier.clip(CircleShape).background(c.primary)
                .padding(horizontal = 7.dp, vertical = 1.dp),
        ) {
            Text("$activeCount", fontSize = 11.sp, color = c.onPrimary,
                fontWeight = FontWeight.Bold, maxLines = 1)
        }
        Text(
            summary.ifBlank { "地区 · 年代 · 类型等二级分类" },
            fontSize = d.n("filterLabelSp").sp, color = ink.copy(alpha = .78f),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (expanded) "收起 ⌃" else "展开 ⌄",
            fontSize = d.n("filterLabelSp").sp, color = ink, maxLines = 1,
        )
    }
}
