package com.wuliao.tvboxpeek.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 首页：PeekPro 式完整布局
 * 顶部功能 tab（推荐/搜索/收藏/历史）+ 工具按钮栏（布局切换/筛选/刷新）
 * 推荐页支持 3 种显示布局（grid 海报 / list 图文 / textList 榜单）
 * 作者: 无聊
 */

// 首页顶部功能区（推荐 / 搜索 / 收藏 / 历史）
private enum class HomeSection(val label: String, val icon: ImageVector) {
    FEED("推荐", Icons.Filled.GridView),
    SEARCH("搜索", Icons.Filled.Search),
    FAVORITE("收藏", Icons.Filled.Favorite),
    HISTORY("历史", Icons.Filled.History),
}

// 显示布局（复刻 PeekPro displayStyle，简化 3 种落地）
private enum class DisplayStyle(val label: String, val icon: ImageVector) {
    GRID("网格", Icons.Filled.GridView),
    LIST("列表", Icons.Filled.ViewList),
    TEXT("榜单", Icons.Filled.FilterList),
}

@Composable
fun HomeScreen(modifier: Modifier = Modifier) {
    var section by remember { mutableStateOf(HomeSection.FEED) }

    Column(modifier.fillMaxSize().background(Color(0xFF0A0A0A))) {
        // 顶部标题栏
        TopBar()
        // 功能切换栏（推荐/搜索/收藏/历史）
        SectionTabs(selected = section, onSelect = { section = it })

        when (section) {
            HomeSection.FEED -> FeedContent()
            HomeSection.SEARCH -> SearchContent()
            HomeSection.FAVORITE -> PlaceholderContent("收藏", "还没有收藏，去发现喜欢的吧")
            HomeSection.HISTORY -> PlaceholderContent("历史", "还没有观看记录")
        }
    }
}

// 顶部标题栏：App 名 + 搜索入口
@Composable
private fun TopBar() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Peek",
            color = Color.White,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.weight(1f))
        TextButton(onClick = {}) {
            Icon(
                Icons.Filled.Search,
                contentDescription = "搜索",
                tint = Color(0xFFEDEDED),
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text("搜索", color = Color(0xFFAAAAAA), fontSize = 14.sp)
        }
    }
}

// 功能切换 tab（横向滚动，胶囊选中态，图标+文字）
@Composable
private fun SectionTabs(selected: HomeSection, onSelect: (HomeSection) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HomeSection.entries.forEach { s ->
            val active = selected == s
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (active) Color(0xFFFF4E4E) else Color(0xFF1E1E1E))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        s.icon,
                        contentDescription = s.label,
                        tint = if (active) Color.White else Color(0xFFAAAAAA),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        s.label,
                        color = if (active) Color.White else Color(0xFFAAAAAA),
                        fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

// 推荐内容区：分类药丸 + 工具按钮栏 + Hero 轮播 + 内容区
@Composable
private fun FeedContent() {
    var style by remember { mutableStateOf(DisplayStyle.GRID) }

    Column(Modifier.fillMaxSize()) {
        CategoryPills()
        ToolBar(style = style, onStyleChange = { style = it })
        HeroBanner()
        when (style) {
            DisplayStyle.GRID -> GridContent()
            DisplayStyle.LIST -> ListContent()
            DisplayStyle.TEXT -> TextListContent()
        }
    }
}

// 工具按钮栏（布局切换 + 筛选 + 刷新，复刻 PeekPro SectionActions）
@Composable
private fun ToolBar(style: DisplayStyle, onStyleChange: (DisplayStyle) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左侧：当前布局名
        Text(
            style.label,
            color = Color(0xFF666666),
            fontSize = 12.sp,
        )
        Spacer(Modifier.weight(1f))
        // 右侧工具按钮
        DisplayStyle.entries.forEach { s ->
            ToolIconButton(
                icon = s.icon,
                active = style == s,
                contentDescription = s.label,
                onClick = { onStyleChange(s) },
            )
        }
        Spacer(Modifier.width(4.dp))
        ToolIconButton(
            icon = Icons.Filled.Refresh,
            active = false,
            contentDescription = "刷新",
            onClick = {},
        )
    }
}

@Composable
private fun ToolIconButton(
    icon: ImageVector,
    active: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .padding(horizontal = 3.dp)
            .size(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (active) Color(0x33FF4E4E) else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = if (active) Color(0xFFFF4E4E) else Color(0xFF8A8A8A),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun CategoryPills() {
    val categories = listOf("全部", "电影", "电视剧", "动漫", "综艺", "纪录片", "短剧", "小说", "漫画")
    var selected by remember { mutableStateOf(0) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        categories.forEachIndexed { index, name ->
            val active = selected == index
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (active) Color(0xFF2A2A2A) else Color.Transparent)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    name,
                    color = if (active) Color.White else Color(0xFFAAAAAA),
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun HeroBanner() {
    val posters = listOf(
        "https://picsum.photos/800/450",
        "https://picsum.photos/800/451",
        "https://picsum.photos/800/452",
    )
    LazyRow(
        modifier = Modifier.fillMaxWidth().height(200.dp).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(posters) { url ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .clip(RoundedCornerShape(16.dp))
            ) {
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xCC000000))
                            )
                        )
                )
                Text(
                    "热播推荐",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp)
                )
            }
        }
    }
}

// 网格布局（grid，竖版海报卡）
@Composable
private fun GridContent() {
    val posterUrls = (1..20).map { "https://picsum.photos/300/450?random=$it" }
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize().padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        gridItems(posterUrls) { url ->
            PosterCard(url)
        }
    }
}

// 列表布局（list，左图右文）
@Composable
private fun ListContent() {
    val items = (1..20).map { "https://picsum.photos/300/450?random=$it" }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items) { url ->
            RowCard(url)
        }
    }
}

// 榜单布局（textList，纯文字带排名）
@Composable
private fun TextListContent() {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items((1..20).toList()) { rank ->
            TextRankRow(rank)
        }
    }
}

@Composable
private fun PosterCard(url: String) {
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF151515)),
    ) {
        Column {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(150.dp),
            )
            Text(
                "示例标题",
                color = Color(0xFFEDEDED),
                fontSize = 12.sp,
                maxLines = 2,
                modifier = Modifier.padding(6.dp),
            )
        }
    }
}

@Composable
private fun RowCard(url: String) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF151515)),
    ) {
        Row(Modifier.fillMaxWidth().height(110.dp)) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(78.dp).fillMaxSize(),
            )
            Column(
                Modifier.padding(12.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    "示例标题",
                    color = Color(0xFFF3F7FF),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "示例备注 · 2024",
                    color = Color(0xFF39F5FF),
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
private fun TextRankRow(rank: Int) {
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF151515)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                rank.toString().padStart(2, '0'),
                color = if (rank <= 3) Color(0xFFFF4E4E) else Color(0xFF39F5FF),
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.width(36.dp),
            )
            Text(
                "示例榜单条目",
                color = Color(0xFFF3F7FF),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Text(
                "热度 9.${rank}",
                color = Color(0xFF69778F),
                fontSize = 11.sp,
            )
        }
    }
}

// 搜索区
@Composable
private fun SearchContent() {
    Box(Modifier.fillMaxSize().background(Color(0xFF0A0A0A)), contentAlignment = Alignment.Center) {
        Text("搜索功能开发中", color = Color(0xFFAAAAAA), fontSize = 14.sp)
    }
}

// 空态占位（收藏/历史）
@Composable
private fun PlaceholderContent(title: String, hint: String) {
    Box(Modifier.fillMaxSize().background(Color(0xFF0A0A0A)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = Color(0xFFEDEDED), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(hint, color = Color(0xFF666666), fontSize = 13.sp)
        }
    }
}
