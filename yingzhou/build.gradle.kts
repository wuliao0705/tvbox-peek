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

// CI 二进制解码残留清理（构建101 archive res/*.b64 失败根治）：
// 远端 workflow 解码 .github-binaries.txt 后不删 .b64，res/ 下残留
// *.png.b64 等非法资源文件名。旧修法挂 merge*Resources 的 doFirst，
// 但 library 的 parse/compile*LibraryResources 会更早直读 res/ 报错，
// 故改在根脚本配置期（任何任务执行前）统一删 app/archive/modules
// res/assets 下已解码的 .b64（assets 此前漏清：demo.mp4/阅读背景图/
// 主题包的 .b64 副本与解码产物双份进包，0.16.23 实测多占约 1.7MB）。
// 仅 CI 且解码产物存在时删，本地不动 .b64，
// 解码漏项时保留 .b64 让构建以缺资源形式暴露而非毁掉唯一副本。
if (System.getenv("CI") != null) {
    listOf("app", "archive", "modules/book", "modules/rhino").forEach { module ->
        fileTree("$module/src") { include("**/res/**/*.b64", "**/assets/**/*.b64") }.forEach { b64 ->
            val decoded = File(b64.path.removeSuffix(".b64"))
            if (decoded.isFile) b64.delete()
        }
    }
}
