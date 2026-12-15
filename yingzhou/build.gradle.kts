// 映舟 Yingzhou — 根构建脚本
// 版本固定策略见 README「版本矩阵」。所有版本均取自官方仓库元数据（2026-12 核对）。
plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.2.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20" apply false
    // Chaquopy 17.2.0：官方文档声明支持 AGP 7.3–9.5、minSdk >= 24、Python 3.10–3.15
    id("com.chaquo.python") version "17.2.0" apply false
}
