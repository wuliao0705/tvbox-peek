package io.nekohasekai.sagernet.ui

import io.nekohasekai.sagernet.chengliu.ui.ChengliuActivity

/**
 * 旧入口兼容别名（2026-12-22 重做）：真实主界面是自研 ChengliuActivity，
 * NekoBox 的 MainActivity 实现已整体删除。保留层（SagerNet/ktx）引用此名。
 */
typealias MainActivity = ChengliuActivity
