// 映舟 Yingzhou — 根构建脚本
// 版本固定策略见 README「版本矩阵」。所有版本均取自官方仓库元数据（2026-12 核对）。
// 2026-12-17 阅读 Archive 整套嵌入：Kotlin 升至 Archive 的 2.3.10，
// 新增 library/parcelize/ksp/room 插件声明（版本与 gradle/libs.versions.toml
// 对齐，:archive/:modules:* 经 version catalog alias 引用）。
plugins {
    id("com.android.application") version "8.13.2" apply false
    id("com.android.library") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.3.10" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.10" apply false
    id("org.jetbrains.kotlin.plugin.parcelize") version "2.3.10" apply false
    id("com.google.devtools.ksp") version "2.3.7" apply false
    id("androidx.room") version "2.7.1" apply false
    // Chaquopy 17.2.0：官方文档声明支持 AGP 7.3–9.5、minSdk >= 24、Python 3.10–3.15
    id("com.chaquo.python") version "17.2.0" apply false
}
