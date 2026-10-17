package com.wuliao.tvboxpeek.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Settings

/**
 * PeekApp：PeekPro 式主框架
 * 底部导航 3 项（首页 / 实验室 / 设置），其他功能收进首页顶部
 * 图标用 Material Icons 矢量（同 PeekPro 的 MaterialIcons 字体，非 emoji）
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

// 底部导航 3 项（复刻 PeekPro：首页 / 实验室 / 设置）
// 选中用 Filled 矢量，未选中用 Outlined 矢量（Material 3 标准，同 PeekPro 字体图标）
private data class NavItem(
    val label: String,
    val icon: ImageVector,
    val iconSelected: ImageVector,
)

private val navItems = listOf(
    NavItem("首页", Icons.Outlined.Home, Icons.Filled.Home),
    NavItem("实验室", Icons.Outlined.Science, Icons.Filled.Science),
    NavItem("设置", Icons.Outlined.Settings, Icons.Filled.Settings),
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
                        val selected = currentTab == index
                        NavigationBarItem(
                            selected = selected,
                            onClick = { currentTab = index },
                            icon = {
                                Icon(
                                    imageVector = if (selected) item.iconSelected else item.icon,
                                    contentDescription = item.label,
                                )
                            },
                            label = { Text(item.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Color(0xFFFF4E4E),
                                selectedTextColor = Color(0xFFFF4E4E),
                                unselectedIconColor = Color(0xFF8A8A8A),
                                unselectedTextColor = Color(0xFF8A8A8A),
                                indicatorColor = Color(0x22FF4E4E),
                            ),
                        )
                    }
                }
            }
        ) { padding ->
            when (currentTab) {
                0 -> HomeScreen(Modifier.padding(padding))
                1 -> LabScreen(Modifier.padding(padding))
                2 -> SettingsScreen(Modifier.padding(padding))
            }
        }
    }
}
