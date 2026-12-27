package io.legado.app.ui.main.explore

import io.legado.app.ui.main.YingzhouReaderType
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyColumnItems
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import io.legado.app.R
import io.legado.app.data.entities.SearchBook
import io.legado.app.help.config.AppConfig
import io.legado.app.ui.main.bookshelf.compose.BookListCardSurface
import io.legado.app.ui.main.bookshelf.compose.BookshelfListItemStyle
import io.legado.app.ui.main.bookshelf.compose.BookshelfListRenderConfig
import io.legado.app.ui.main.bookshelf.compose.rememberBookshelfListRenderConfig
import io.legado.app.ui.widget.compose.BookCoverImage
import io.legado.app.ui.widget.compose.ComposeLazyListFastScroller
import io.legado.app.ui.widget.compose.SearchBookListItem
import io.legado.app.ui.widget.compose.SearchBookPreviewOverlay
import io.legado.app.ui.widget.compose.SearchBookPreviewState
import io.legado.app.ui.widget.image.CoverImageView

@Composable
fun ExploreModernListScreen(
    books: List<SearchBook>,
    layoutMode: Int,
    listItemStyle: Int,
    topPaddingPx: Int,
    scrollToTopSignal: Int,
    isLoading: Boolean,
    hasMore: Boolean,
    isInBookshelf: (SearchBook) -> Boolean,
    onBookClick: (SearchBook) -> Unit,
    onLoadMore: () -> Unit,
    onCanScrollBackwardChanged: (Boolean) -> Unit,
    fragment: Fragment,
    lifecycle: Lifecycle,
    modifier: Modifier = Modifier,
    onLayoutModeChange: (Int) -> Unit = {}
) {
    val mode = YingzhouDiscoverLayout.normalizeMode(layoutMode)
    if (mode != YingzhouDiscoverLayout.MODE_LIST) {
        ExploreModernGridScreen(
            books = books,
            layoutMode = mode,
            onLayoutModeChange = onLayoutModeChange,
            topPaddingPx = topPaddingPx,
            scrollToTopSignal = scrollToTopSignal,
            isLoading = isLoading,
            hasMore = hasMore,
            isInBookshelf = isInBookshelf,
            onBookClick = onBookClick,
            onLoadMore = onLoadMore,
            onCanScrollBackwardChanged = onCanScrollBackwardChanged,
            fragment = fragment,
            lifecycle = lifecycle,
            modifier = modifier
        )
        return
    }
    val listState = rememberLazyListState()
    val topPadding = with(LocalDensity.current) { topPaddingPx.toDp() }
    val shouldLoadMore by remember(books, hasMore, isLoading) {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            books.isNotEmpty() && hasMore && !isLoading && lastVisible >= books.lastIndex - 1
        }
    }
    val canScrollBackward by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 ||
                    listState.firstVisibleItemScrollOffset > 0
        }
    }
    val renderConfig = rememberBookshelfListRenderConfig()
    var previewState by remember { mutableStateOf<SearchBookPreviewState?>(null) }
    val discoverPartition = remember(books) { YingzhouDiscoverLayout.partition(books) }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onLoadMore()
    }
    LaunchedEffect(canScrollBackward) {
        onCanScrollBackwardChanged(canScrollBackward)
    }
    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal > 0) {
            if (AppConfig.isEInkMode) {
                listState.scrollToItem(0)
            } else {
                listState.animateScrollToItem(0)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(top = topPadding)
            .clipToBounds()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp,
                top = 8.dp,
                end = 12.dp,
                bottom = 86.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "yz_discover_layout_switch", contentType = "yz_discover_layout_switch") {
                DiscoverLayoutSwitcher(mode = mode, renderConfig = renderConfig, onChange = onLayoutModeChange)
            }
            discoverPartition.hero?.let { hero ->
                item(key = "yz_discover_hero", contentType = "yz_discover_hero") {
                    YingzhouDiscoverHeroCard(
                        book = hero,
                        inBookshelf = isInBookshelf(hero),
                        renderConfig = renderConfig,
                        fragment = fragment,
                        lifecycle = lifecycle,
                        onClick = onBookClick,
                        onPreview = { bounds ->
                            previewState = SearchBookPreviewState(hero, bounds)
                        }
                    )
                }
            }
            if (io.legado.app.ui.main.ReaderHomeRules.discoverSectionHeaderVisible(
                    discoverPartition.total
                )
            ) {
                item(key = "yz_discover_header", contentType = "yz_discover_header") {
                    YingzhouDiscoverSectionHeader(total = discoverPartition.total)
                }
            }
            lazyColumnItems(
                items = discoverPartition.rest,
                key = { book -> "${book.origin}|${book.bookUrl}" },
                contentType = { "discover_book_$listItemStyle" }
            ) { book ->
                ExploreBookListItem(
                    book = book,
                    inBookshelf = isInBookshelf(book),
                    listItemStyle = listItemStyle,
                    renderConfig = renderConfig,
                    fragment = fragment,
                    lifecycle = lifecycle,
                    onClick = onBookClick,
                    onPreview = { bounds ->
                        previewState = SearchBookPreviewState(book, bounds)
                    }
                )
            }
            if (isLoading && books.isNotEmpty()) {
                item(key = "discover_loading_footer", contentType = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp,
                            color = renderConfig.palette.accent
                        )
                    }
                }
            }
        }
        ComposeLazyListFastScroller(
            state = listState,
            modifier = Modifier.align(Alignment.CenterEnd)
        )
        SearchBookPreviewOverlay(
            state = previewState,
            renderConfig = renderConfig,
            fragment = fragment,
            lifecycle = lifecycle,
            onDismissed = { previewState = null },
            onOpen = { book ->
                previewState = null
                onBookClick(book)
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun ExploreModernGridScreen(
    books: List<SearchBook>,
    layoutMode: Int,
    onLayoutModeChange: (Int) -> Unit,
    topPaddingPx: Int,
    scrollToTopSignal: Int,
    isLoading: Boolean,
    hasMore: Boolean,
    isInBookshelf: (SearchBook) -> Boolean,
    onBookClick: (SearchBook) -> Unit,
    onLoadMore: () -> Unit,
    onCanScrollBackwardChanged: (Boolean) -> Unit,
    fragment: Fragment,
    lifecycle: Lifecycle,
    modifier: Modifier = Modifier
) {
    val gridState = rememberLazyGridState()
    val topPadding = with(LocalDensity.current) { topPaddingPx.toDp() }
    val shouldLoadMore by remember(books, hasMore, isLoading) {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            books.isNotEmpty() && hasMore && !isLoading && lastVisible >= books.lastIndex - 4
        }
    }
    val canScrollBackward by remember {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 0 ||
                    gridState.firstVisibleItemScrollOffset > 0
        }
    }
    val renderConfig = rememberBookshelfListRenderConfig()
    var previewState by remember { mutableStateOf<SearchBookPreviewState?>(null) }
    val discoverPartition = remember(books) { YingzhouDiscoverLayout.partition(books) }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onLoadMore()
    }
    LaunchedEffect(canScrollBackward) {
        onCanScrollBackwardChanged(canScrollBackward)
    }
    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal > 0) {
            if (AppConfig.isEInkMode) {
                gridState.scrollToItem(0)
            } else {
                gridState.animateScrollToItem(0)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(top = topPadding)
            .clipToBounds()
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(YingzhouDiscoverLayout.columnsForMode(layoutMode)),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 8.dp,
                top = 8.dp,
                end = 8.dp,
                bottom = 86.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(
                key = "yz_discover_layout_switch",
                contentType = "yz_discover_layout_switch",
                span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
            ) {
                DiscoverLayoutSwitcher(mode = layoutMode, renderConfig = renderConfig, onChange = onLayoutModeChange)
            }
            discoverPartition.hero?.let { hero ->
                item(
                    key = "yz_discover_hero",
                    contentType = "yz_discover_hero",
                    span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
                ) {
                    YingzhouDiscoverHeroCard(
                        book = hero,
                        inBookshelf = isInBookshelf(hero),
                        renderConfig = renderConfig,
                        fragment = fragment,
                        lifecycle = lifecycle,
                        onClick = onBookClick,
                        onPreview = { bounds ->
                            previewState = SearchBookPreviewState(hero, bounds)
                        }
                    )
                }
            }
            if (io.legado.app.ui.main.ReaderHomeRules.discoverSectionHeaderVisible(
                    discoverPartition.total
                )
            ) {
                item(
                    key = "yz_discover_header",
                    contentType = "yz_discover_header",
                    span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
                ) {
                    YingzhouDiscoverSectionHeader(total = discoverPartition.total)
                }
            }
            items(
                items = discoverPartition.rest,
                key = { book -> "${book.origin}|${book.bookUrl}" },
                contentType = { "discover_grid_book" }
            ) { book ->
                ExploreGridBookItem(
                    book = book,
                    showIntro = YingzhouDiscoverLayout.showIntroInGrid(layoutMode),
                    renderConfig = renderConfig,
                    fragment = fragment,
                    lifecycle = lifecycle,
                    onClick = onBookClick,
                    onPreview = { bounds ->
                        previewState = SearchBookPreviewState(book, bounds)
                    }
                )
            }
            if (isLoading && books.isNotEmpty()) {
                item(key = "discover_grid_loading_footer", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp,
                            color = renderConfig.palette.accent
                        )
                    }
                }
            }
        }
        SearchBookPreviewOverlay(
            state = previewState,
            renderConfig = renderConfig,
            fragment = fragment,
            lifecycle = lifecycle,
            onDismissed = { previewState = null },
            onOpen = { book ->
                previewState = null
                onBookClick(book)
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExploreGridBookItem(
    book: SearchBook,
    showIntro: Boolean,
    renderConfig: BookshelfListRenderConfig,
    fragment: Fragment,
    lifecycle: Lifecycle,
    onClick: (SearchBook) -> Unit,
    onPreview: (Rect?) -> Unit
) {
    val palette = renderConfig.palette
    var coverBounds by remember(book.bookUrl, book.origin, book.coverUrl) { mutableStateOf<Rect?>(null) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(palette.rowColor))
            .border(1.dp, palette.borderColor?.let { Color(it) } ?: palette.accent.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = { onClick(book) },
                onLongClick = { onPreview(coverBounds) }
        )
    ) {
        Box {
            BookCoverImage(
                book = book,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.75f),
                style = CoverImageView.CoverStyle.GRID,
                loadOnlyWifi = AppConfig.loadCoverOnlyWifi,
                fragment = fragment,
                lifecycle = lifecycle,
                preferThumb = true,
                fillBounds = true,
                onBoundsChanged = { coverBounds = it }
            )
        }
        Text(
            text = book.name,
            color = palette.primaryText,
            fontSize = YingzhouReaderType.GRID_TITLE_SP.sp,
            lineHeight = YingzhouReaderType.GRID_TITLE_LINE_SP.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = palette.titleFontFamily,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp)
        )
        // 微信读书网格层级：封面下书名 + 作者一行，作者缺失不占位。
        book.author.takeIf { it.isNotBlank() }?.let { author ->
            Text(
                text = author,
                color = palette.secondaryText,
                fontSize = YingzhouReaderType.META_SP.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 2.dp)
            )
        }
        if (showIntro) {
            book.intro?.takeIf { it.isNotBlank() }?.let { intro ->
                Text(
                    text = YingzhouReaderType.cleanIntro(intro),
                    color = palette.primaryText,
                    fontSize = YingzhouReaderType.INTRO_SP.sp,
                    lineHeight = YingzhouReaderType.INTRO_LINE_SP.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp)
                )
            } ?: Spacer(modifier = Modifier.height(8.dp))
        } else {
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ExploreBookListItem(
    book: SearchBook,
    inBookshelf: Boolean,
    listItemStyle: Int,
    renderConfig: BookshelfListRenderConfig,
    fragment: Fragment,
    lifecycle: Lifecycle,
    onClick: (SearchBook) -> Unit,
    onPreview: (Rect?) -> Unit
) {
    val rounded = listItemStyle == BookshelfListItemStyle.RoundedCard
    SearchBookListItem(
        book = book,
        inBookshelf = inBookshelf,
        rounded = rounded,
        renderConfig = renderConfig,
        fragment = fragment,
        lifecycle = lifecycle,
        onClick = { onClick(book) },
        onPreview = onPreview
    )
}

// 映舟发现骨架：今日货架大卡 + 分节头（船头形与书架/主界面同语言）
private val DiscoverHeroShape = RoundedCornerShape(
    topStart = 22.dp, topEnd = 8.dp, bottomEnd = 22.dp, bottomStart = 8.dp
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun YingzhouDiscoverHeroCard(
    book: SearchBook,
    inBookshelf: Boolean,
    renderConfig: BookshelfListRenderConfig,
    fragment: Fragment,
    lifecycle: Lifecycle,
    onClick: (SearchBook) -> Unit,
    onPreview: (Rect?) -> Unit
) {
    val palette = renderConfig.palette
    var coverBounds by remember(book.bookUrl, book.origin, book.coverUrl) {
        mutableStateOf<Rect?>(null)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DiscoverHeroShape)
            .background(Color(palette.rowColor))
            .border(
                1.dp,
                palette.borderColor?.let { Color(it) } ?: palette.accent.copy(alpha = 0.35f),
                DiscoverHeroShape
            )
            .combinedClickable(
                onClick = { onClick(book) },
                onLongClick = { onPreview(coverBounds) }
            )
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BookCoverImage(
            book = book,
            modifier = Modifier
                .width(72.dp)
                .height(96.dp)
                .clip(RoundedCornerShape(8.dp)),
            style = CoverImageView.CoverStyle.GRID,
            loadOnlyWifi = AppConfig.loadCoverOnlyWifi,
            fragment = fragment,
            lifecycle = lifecycle,
            preferThumb = true,
            fillBounds = true,
            onBoundsChanged = { coverBounds = it }
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "今日货架",
                color = palette.accent,
                fontSize = YingzhouReaderType.CAPTION_SP.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Text(
                text = book.name,
                color = palette.primaryText,
                fontSize = YingzhouReaderType.HERO_TITLE_SP.sp,
                lineHeight = YingzhouReaderType.HERO_TITLE_LINE_SP.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = palette.titleFontFamily,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp)
            )
            Text(
                text = listOfNotNull(
                    book.author.takeIf { it.isNotBlank() },
                    book.originName.takeIf { it.isNotBlank() },
                    if (inBookshelf) "已在书架" else null
                ).joinToString(" · "),
                color = palette.secondaryText,
                fontSize = YingzhouReaderType.META_SP.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp)
            )
            book.intro?.takeIf { it.isNotBlank() }?.let { intro ->
                Text(
                    text = YingzhouReaderType.cleanIntro(intro),
                    color = palette.primaryText,
                    fontSize = YingzhouReaderType.INTRO_SP.sp,
                    lineHeight = YingzhouReaderType.INTRO_LINE_SP.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun YingzhouDiscoverSectionHeader(total: Int) {
    val renderConfig = rememberBookshelfListRenderConfig()
    val palette = renderConfig.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(palette.accent)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "为你发现",
            color = palette.primaryText,
            fontSize = YingzhouReaderType.SECTION_SP.sp,
            lineHeight = YingzhouReaderType.SECTION_LINE_SP.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = palette.titleFontFamily,
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "$total 本",
            color = palette.secondaryText,
            fontSize = YingzhouReaderType.META_SP.sp,
            maxLines = 1
        )
    }
}


/** 页内布局切换：列表 / 两卡一行 / 三卡一行，选中玻璃金（哥哥 2026-12-26）。 */
@Composable
private fun DiscoverLayoutSwitcher(
    mode: Int,
    renderConfig: BookshelfListRenderConfig,
    onChange: (Int) -> Unit
) {
    val palette = renderConfig.palette
    val options = listOf(
        YingzhouDiscoverLayout.MODE_LIST to "列表",
        YingzhouDiscoverLayout.MODE_TWO_CARDS to "两卡一行",
        YingzhouDiscoverLayout.MODE_THREE_CARDS to "三卡一行"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(999.dp))
            .background(Color(palette.rowColor))
            .border(
                1.dp,
                palette.borderColor?.let { Color(it) } ?: palette.accent.copy(alpha = 0.35f),
                RoundedCornerShape(999.dp)
            )
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        options.forEach { (value, label) ->
            val selected = value == mode
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (selected) palette.accent else Color.Transparent)
                    .clickable { if (!selected) onChange(value) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (selected) {
                        if (palette.accent.luminance() > 0.6f) Color.Black else Color.White
                    } else palette.primaryText,
                    fontSize = 12.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}
