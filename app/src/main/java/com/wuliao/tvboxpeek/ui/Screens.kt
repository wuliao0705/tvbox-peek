package com.wuliao.tvboxpeek.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Info

/**
 * 实验室 + 设置页
 * 作者: 无聊
 */

// 实验室：主题、实验功能（复刻 PeekPro 实验室概念）
@Composable
fun LabScreen(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().background(Color(0xFF0A0A0A)).padding(16.dp)) {
        SectionTitle("实验室")
        Spacer(Modifier.height(8.dp))
        Text("尝鲜功能与主题实验", color = Color(0xFF666666), fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))

        // 主题色选择
        SectionTitle("主题色")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(
                Color(0xFFFF4E4E), // 红
                Color(0xFF4E8CFF), // 蓝
                Color(0xFF4EFF8C), // 绿
                Color(0xFFFFD24E), // 黄
                Color(0xFFB14EFF), // 紫
            ).forEach { c ->
                Box(
                    Modifier
                        .size(36.dp)
                        .background(c, RoundedCornerShape(18.dp))
                )
            }
        }
        Spacer(Modifier.height(24.dp))

        // 实验功能开关
        LabSwitch("性能模式", "优先流畅度，降低特效", Icons.Filled.Speed)
        LabSwitch("图片懒加载", "滚动时按需加载封面", Icons.Filled.GridView)
        LabSwitch("本地缓存", "缓存已加载的封面与列表", Icons.Filled.Cloud)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun LabSwitch(title: String, desc: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    var on by remember { mutableStateOf(false) }
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF151515)),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = Color(0xFFFF4E4E), modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Color(0xFFEDEDED), fontSize = 15.sp)
                Text(desc, color = Color(0xFF666666), fontSize = 12.sp)
            }
            Switch(
                checked = on,
                onCheckedChange = { on = it },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = Color(0xFFFF4E4E),
                    checkedThumbColor = Color.White,
                ),
            )
        }
    }
}

// 设置页
@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().background(Color(0xFF0A0A0A)).padding(16.dp)) {
        SectionTitle("设置")
        Spacer(Modifier.height(16.dp))

        SettingRow("数据源管理", "配置影视源接口", Icons.Filled.Dns)
        SettingRow("缓存清理", "释放本地缓存空间", Icons.Filled.Cloud)
        SettingRow("关于 Peek", "版本信息与开源协议", Icons.Filled.Info)
    }
}

@Composable
private fun SettingRow(title: String, desc: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF151515)),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = Color(0xFF4E8CFF), modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Color(0xFFEDEDED), fontSize = 15.sp)
                Text(desc, color = Color(0xFF666666), fontSize = 12.sp)
            }
            Text("›", color = Color(0xFF666666), fontSize = 20.sp)
        }
    }
}