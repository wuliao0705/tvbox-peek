import java.io.File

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

// 二进制 .b64 解码+残留清理（archive res/*.b64 致 packageDebugResources
// 失败根治）：仓库以 .b64 存二进制，res/ 下 *.png.b64 是非法资源文件名
// （须 .xml/.png），library 的 parse/compile*LibraryResources 会在
// merge*Resources 之前直读 res/ 报错，故必须在根脚本配置期（任何任务
// 执行前）处理。旧修法仅在 CI 环境变量存在时删已解码的 .b64，
// Codespace 构建无 CI 标记、且构建脚本的 python 解码块被删后无人解码，
// 残留 .b64 直接让资源打包失败。现改为无条件：res/assets 下每个 .b64
// 若解码产物不存在先用 Base64 解码生成，再删 .b64 残留（assets 同理，
// 避免 .b64 副本与产物双份进包）。仓库里的 .b64 源文件不动，
// 构建树内的删除可由 git reset 恢复；解码失败则抛错暴露，不静默跳过。
listOf("app", "archive", "modules/book", "modules/rhino").forEach { module ->
    fileTree("$module/src") { include("**/res/**/*.b64", "**/assets/**/*.b64") }.forEach { b64 ->
        val decoded = File(b64.path.removeSuffix(".b64"))
        if (!decoded.isFile) {
            decoded.parentFile?.mkdirs()
            decoded.writeBytes(java.util.Base64.getMimeDecoder().decode(b64.readText()))
        }
        b64.delete()
    }
}
