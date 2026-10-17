package com.wuliao.tvboxpeek.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings

/**
 * PeekApp：PeekPro 式主框架
 * 底部导航栏 + 主题系统
 * 作者: 无聊
 */

// PeekPro 式深色主题（吸收自 theme_immersive_palette）
private val PeekDarkColors = darkColorScheme(
    primary = Color(0xFFFF4E4E),      // 主题红
    background = Color(0xFF0A0A0A),   // 近黑背景
    surface = Color(0xFF151515),      // 卡片面
    onPrimary = Color.White,
    onBackground = Color(0xFFEDEDED),
    onSurface = Color(0xFFEDEDED),
)

// 底部导航 5 项（吸收 PeekPro 导航结构）
private data class NavItem(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val navItems = listOf(
    NavItem("首页", Icons.Filled.Home),
    NavItem("分类", Icons.Filled.Search),
    NavItem("收藏", Icons.Filled.Favorite),
    NavItem("历史", Icons.Filled.History),
    NavItem("我的", Icons.Filled.Settings),
)

@Composable
fun PeekApp() {
    MaterialTheme(colorScheme = PeekDarkColors) {
        var currentTab by remember { mutableStateOf(0) }

        Scaffold(
            containerColor = Color(0xFF0A0A0A),
            bottomBar = {
                NavigationBar(containerColor = Color(0xFF111111)) {
                    navItems.forEachIndexed { index, item ->
                        NavigationBarItem(
                            selected = currentTab == index,
                            onClick = { currentTab = index },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label) },
                        )
                    }
                }
            }
        ) { padding ->
            when (currentTab) {
                0 -> HomeScreen(Modifier.padding(padding))
                1 -> CategoryScreen(Modifier.padding(padding))
                2 -> FavoriteScreen(Modifier.padding(padding))
                3 -> HistoryScreen(Modifier.padding(padding))
                4 -> ProfileScreen(Modifier.padding(padding))
            }
        }
    }
}
