package com.wuliao.tvboxpeek.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

@Composable
fun CategoryScreen(modifier: Modifier = Modifier) = Placeholder("分类", modifier)
@Composable
fun FavoriteScreen(modifier: Modifier = Modifier) = Placeholder("收藏", modifier)
@Composable
fun HistoryScreen(modifier: Modifier = Modifier) = Placeholder("历史", modifier)
@Composable
fun ProfileScreen(modifier: Modifier = Modifier) = Placeholder("我的", modifier)

@Composable
private fun Placeholder(name: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Color(0xFF0A0A0A)), contentAlignment = Alignment.Center) {
        Text(name, color = Color(0xFFEDEDED))
    }
}
