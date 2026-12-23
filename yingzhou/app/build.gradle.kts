import java.io.File
import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.chaquo.python")
    // Baseline Profile 消费端：把 src/main/baselineProfiles/*.txt 编译进
    // release APK 的 assets/dexopt/baseline.prof(m)，profileinstaller
    // 安装时 AOT 冷启动热路径。生成端配置见下方 baselineProfile {}。
    id("androidx.baselineprofile")
}

// assembleDebug 硬闸（2026-12-23 卡顿审计 P0-1）：debug 包 debuggable、
// 无 R8、dex 膨胀、无 baseline profile，绝不能再当正式包发到真机。
// 编译自查请用 :app:compileDebugKotlin / :app:testDebugUnitTest（不受
// 此闸影响）；确需 debug APK 本地调试时显式 YINGZHOU_ALLOW_DEBUG_APK=1，
// 且该包不得发布/不得作为真机验收包。
gradle.taskGraph.whenReady {
    val debugApkTasks = listOf(
        ":app:assembleDebug", ":app:packageDebug",
        ":app:installDebug", ":app:bundleDebug",
    ).filter { hasTask(it) }
    if (debugApkTasks.isNotEmpty() &&
        System.getenv("YINGZHOU_ALLOW_DEBUG_APK") != "1") {
        throw GradleException(
            "拒绝构建 debug APK（$debugApkTasks）：debug 包是 0.16.37 " +
                "全场景卡顿头号根源（debuggable/无 R8/无 baseline profile）。" +
                "正式包用 :app:assembleRelease；编译自查用 " +
                ":app:compileDebugKotlin；本地调试确需 debug 包时设 " +
                "YINGZHOU_ALLOW_DEBUG_APK=1（该包不得发布）。")
    }
}

// Baseline Profile 生成配置：
// - automaticGenerationDuringBuild=false：常规 assembleRelease 不触发
//   生成（生成需真机/模拟器跑 Macrobenchmark，CI/魔搭无设备），只消费
//   src/main/baselineProfiles/ 里已有的规则编译进包；
// - saveInSrc + mergeIntoMain：将来真机生成时规则回写 src/main 并合并
//   进主源集，替换手写最小集后随仓走；
// - 生成前置（未做，见审计 P1-5）：需新增 :benchmark 模块
//   （androidx.benchmark + BaselineProfileRule）并以
//   baselineProfile(project(":benchmark")) 挂到本模块，
//   再跑 :app:generateReleaseBaselineProfile。未挂之前 generate 任务
//   不可用属预期，不要因此关掉本插件或删规则文件。
baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
    mergeIntoMain = true
}

// 验包门入口：assembleRelease 后跑 scripts/verify_fixed_apk.py
// （固定签名 + 版本 + debuggable=false + dex 上限 + baseline profile
// 存在，任一不过即失败）。不挂进 assembleRelease 本身：无 SDK 工具
// 的纯编译环境不应被验包拖死；出包发布前必须显式跑本任务或脚本。
tasks.register<Exec>("verifyReleaseApk") {
    group = "verification"
    description = "assembleRelease 后验固定签名/debuggable/dex/baseline profile"
    dependsOn("assembleRelease")
    workingDir = rootProject.projectDir
    commandLine("python3", "scripts/verify_fixed_apk.py")
}

// CI 里图标等二进制以 .b64 形式进仓、workflow 解码出 .png 后残留 .png.b64，
// res/ 下的 .b64 会让 mergeDebugResources 报错（文件名须 .xml/.png）。
// 合并资源前删掉 res 下已解码的 .b64；仅 CI 执行，本地构建不动 .b64。
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Resources") }.configureEach {
    doFirst {
        // CI/Codespace 解码后 .png 已存在，.b64 残留会让资源合并报错；
        // 仅当解码产物同名存在时才删 .b64，本地未解码时保留源文件。
        fileTree("src/main/res") { include("**/*.b64") }.forEach { b64 ->
            val decoded = File(b64.path.removeSuffix(".b64"))
            if (decoded.isFile) b64.delete()
        }
    }
}

android {
    namespace = "dev.yingzhou.app"
    // libmpv 1.5.1 要求 compileSdk 37（Codespace 实测），targetSdk 仍 36 不变。
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "dev.yingzhou.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 73
        versionName = "0.16.39"
        // 界面文案只有简体中文；库资源只保留 en/zh-rCN，避免几十种
        // 语言的 appcompat/material/media3 字符串与布局进包。
        // 2026-12-23 路4 由 "zh" 收窄为 "zh-rCN"："zh" 会连带保留
        // Archive 的 values-zh-rTW / values-zh-rHK（繁体字符串源
        // 合计约 153KB），简中界面用不到；繁中设备回退简中/默认
        // 中文，与此前界面口径一致。回退：改回 "zh" 一行。出包后
        // 须用 aapt dump resources 核对 arsc 内语言集只剩
        // en/zh/zh-rCN/默认（本地无构建工具，未验）。
        androidResources {
            localeFilters += setOf("en", "zh-rCN")
        }

        // Chaquopy：首版只打包真机主流 ABI，减少体积并避开已停供的 32 位解释器
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    // 固定签名（覆盖装）：CI 每次 runner 新生成 debug 密钥会导致签名每版都变、
    // 必须卸载重装。固定 keystore 随私有仓 signing/*.b64 进仓（CI 解码），或由 workflow 从 GitHub secret
    // YINGZHOU_KEYSTORE_B64 解码到 RUNNER_TEMP 并设 YINGZHOU_KEYSTORE_PATH /
    // YINGZHOU_KEYSTORE_PASSWORD（key 口令与 store 口令同值、alias 固定 yingzhou）；
    // 本地从工程外的 fixed-signing/ 读（cloud-repo 的 ../、push-staging/yingzhou 的 ../../）。
    // 两处都没有时 CI 直接失败、本地须显式 opt-in 才回退随机 debug 签名，
    // 不会静默产出随机签名包。keystore 本体与口令文件永不提交（.gitignore 已拦）。
    // 私有仓方案（Secrets 填不了时用户拍板）：固定材料以 .b64 随私有仓进仓，
    // 登记 .github-binaries.txt 由 CI 解码到 signing/；gradle 亦可自行解码兜底。
    val repoSigningDir = rootProject.file("signing")
    listOf("yingzhou-fixed.keystore", "keystore.pass").forEach { name ->
        val target = repoSigningDir.resolve(name)
        val encoded = repoSigningDir.resolve("$name.b64")
        if (!target.isFile && encoded.isFile) {
            target.writeBytes(Base64.getMimeDecoder()
                .decode(encoded.readText().trim()))
        }
    }
    val localFixedDir = listOf("signing", "../fixed-signing", "../../fixed-signing")
        .map { rootProject.file(it) }
        .firstOrNull { it.resolve("yingzhou-fixed.keystore").isFile }
    fun localFixedPass(key: String): String? = localFixedDir?.resolve("keystore.pass")
        ?.takeIf { it.isFile }?.readLines()
        ?.firstOrNull { it.startsWith("$key=") }?.substringAfter("=")?.trim()
    val fixedStoreFile = System.getenv("YINGZHOU_KEYSTORE_PATH")
        ?.takeIf { it.isNotBlank() }?.let { file(it) }
        ?: localFixedDir?.resolve("yingzhou-fixed.keystore")
    // trim：用户粘贴 secret 时带上首尾换行/空格不应导致签名口令对不上。
    val fixedStorePassword = System.getenv("YINGZHOU_KEYSTORE_PASSWORD")
        ?.trim()?.takeIf { it.isNotBlank() } ?: localFixedPass("KEYSTORE_PASSWORD")
    val fixedKeyAlias = System.getenv("YINGZHOU_KEY_ALIAS")
        ?.trim()?.takeIf { it.isNotBlank() } ?: localFixedPass("KEY_ALIAS") ?: "yingzhou"
    val fixedKeyPassword = System.getenv("YINGZHOU_KEY_PASSWORD")
        ?.trim()?.takeIf { it.isNotBlank() } ?: localFixedPass("KEY_PASSWORD") ?: fixedStorePassword
    val hasFixedSigning = fixedStoreFile?.isFile == true && !fixedStorePassword.isNullOrBlank()
    // 2026-12-17 真机教训：0.16.22 因 CI 缺 secret 回退随机 debug 签名出包，
    // 与 0.16.18 签名不一致，用户被迫卸载前版。现硬闸：CI（GITHUB_ACTIONS）
    // 没有固定签名材料直接停，绝不产随机签名包；先在仓 Settings→Secrets→
    // Actions 填 YINGZHOU_KEYSTORE_B64 / YINGZHOU_KEYSTORE_PASSWORD，
    // 并确保 workflow 含 Restore/Verify fixed signing 步骤，再触发构建。
    // 本地无材料时仅允许显式 YINGZHOU_ALLOW_RANDOM_DEBUG=1 的调试构建回退。
    val inCi = System.getenv("GITHUB_ACTIONS")?.equals("true", ignoreCase = true) == true
    val allowRandomDebug = System.getenv("YINGZHOU_ALLOW_RANDOM_DEBUG") == "1"
    if (!hasFixedSigning && (inCi || !allowRandomDebug)) {
        throw GradleException(
            "固定签名材料缺失，拒绝随机 debug 签名出包（会无法覆盖更新）。" +
                "CI 请确认 signing/*.b64 已登记 .github-binaries.txt 并解码；" +
                "本地请备齐工程外 fixed-signing/，或显式设 YINGZHOU_ALLOW_RANDOM_DEBUG=1 仅作调试。")
    }
    if (System.getenv("YINGZHOU_KEYSTORE_PATH")?.isNotBlank() == true &&
        fixedStoreFile?.isFile != true) {
        throw GradleException("YINGZHOU_KEYSTORE_PATH 指向的文件不存在，固定签名无法还原。")
    }
    // 残缺材料不静默回退随机 debug 签名：有 keystore 没口令、或有口令文件没
    // keystore，都当场报错；随机签名回退仅限显式 opt-in 的本地调试（见上硬闸）。
    if (!hasFixedSigning && (localFixedDir != null ||
            System.getenv("YINGZHOU_KEYSTORE_PATH")?.isNotBlank() == true ||
            System.getenv("YINGZHOU_KEYSTORE_PASSWORD")?.isNotBlank() == true)) {
        throw GradleException(
            "固定签名材料残缺（keystore 与口令须成对提供），拒绝回退随机签名。")
    }
    if (listOf("../fixed-signing", "../../fixed-signing").map { rootProject.file(it) }
            .any { it.resolve("keystore.pass").isFile &&
                !it.resolve("yingzhou-fixed.keystore").isFile }) {
        throw GradleException("fixed-signing 有口令文件但缺 keystore，材料残缺。")
    }

    signingConfigs {
        if (hasFixedSigning) {
            create("fixed") {
                storeFile = fixedStoreFile
                storePassword = fixedStorePassword
                keyAlias = fixedKeyAlias
                keyPassword = fixedKeyPassword
                storeType = "PKCS12"
            }
        }
    }

    buildTypes {
        release {
            if (hasFixedSigning) signingConfig = signingConfigs.getByName("fixed")
            // 2026-12-18 卡顿+包体积施工：此前 CI 出 assembleDebug 包
            // （debuggable、无 R8、39 个 dex 共 49.7MB、ui-tooling 进包），
            // 是卡顿与 104MB 体积的头号根源。release 渠道保留 .debug
            // 后缀与固定签名，包名/签名与旧版一致可覆盖装、数据不丢；
            // 只是构建类型换 release（debuggable 关、R8 收缩+资源收缩）。
            applicationIdSuffix = ".debug"
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            // 与 release 同一固定签名，CI 的 assembleDebug 包可直接覆盖装旧版。
            if (hasFixedSigning) signingConfig = signingConfigs.getByName("fixed")
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        // :archive (Archive) enables core library desugaring; AGP requires
        // the consuming app module to enable it too (build 102 failure).
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // 侧载分发（无 Play 分包）：.so 压缩进 APK、安装时解压。
            // 0.16.23 实测 lib/ 30.9MB stored，deflate 后约 11.9MB，
            // 下载体积直降约 19MB；代价是安装多解压一步、磁盘多占
            // 一份解压后的 .so，运行时加载路径不变。若真机反馈安装
            // 异常或启动变慢，改回 false 即恢复 stored+mmap。
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // 纯构建元数据，运行时不读；DebugProbes 只在调试协程时用。
            excludes += "/META-INF/*.version"
            excludes += "/META-INF/INDEX.LIST"
            excludes += "DebugProbesKt.bin"
            // 26-A 包体积：依赖 jar 里的非运行时文件（0.16.23 包实测
            // 合计压缩约 94KB）。protobuf 的 .proto 定义、sora/tm4e
            // 带的 Eclipse 注解 .java 源码、Rhino 的法语消息、以及
            // LICENSE/CHANGES/README 类文本运行时都不读。注意
            // META-INF/services、nanohttpd 的 mimetypes.properties、
            // kotlin/*.kotlin_builtins 是运行时要读的，不在此列。
            excludes += "google/protobuf/*.proto"
            excludes += "src/**/*.java"
            excludes += "org/mozilla/javascript/resources/Messages_fr.properties"
            excludes += "/META-INF/CHANGES*"
            excludes += "/META-INF/README*"
            excludes += "/META-INF/**/LICENSE*"
            excludes += "/META-INF/native-image/**"
            // 2026-12-23 路4：Maven 坐标元数据与 multi-release jar 的
            // 版本化类（META-INF/versions/*）在 Android/ART 上从不被
            // 加载（ART 不认 MR jar），纯占包。注意不排除
            // META-INF/services（ServiceLoader 运行时要读）。
            // 回退：删下面两行。
            excludes += "/META-INF/maven/**"
            excludes += "/META-INF/versions/**"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

chaquopy {
    defaultConfig {
        // Android Python 3.13；只打包本机 arm64-v8a。
        version = "3.13"
        // Portable build interpreter; scripts/build.py supplies the selected host path.
        buildPython(providers.gradleProperty("museBuildPython")
            .orElse(providers.environmentVariable("YINGZHOU_BUILD_PYTHON"))
            .getOrElse("python3.13"))
        pip {
            // Keep the release's Android cp313/ARM64 dependencies available fully offline.
            // wheelhouse 仅本地离线构建有；CI/Codespace 无此目录时走在线 pip，
            // 不再靠构建脚本 sed 删行。
            val wheelhouse = rootProject.file("../dependencies/wheelhouse")
            if (wheelhouse.isDirectory) {
                options("--no-index", "--find-links", wheelhouse.absolutePath)
            }
            install("requests==2.32.5")
            install("beautifulsoup4==4.14.3")
            install("lxml==5.3.0")
            install("pycryptodome==3.21.0")
            install("pyquery==2.0.1")
        }
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar)
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    // 不声明 documentfile：映舟侧零引用，Archive 自带 1.1.0（libs.versions.toml），
    // 此前 app 另声明旧版 1.0.1 属重复声明（Gradle 本就取新版），删之无行为变化。

    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    // 不引 material-icons-extended：图标走自绘 YingzhouGlyphs，
    // extended 两千余图标类在未开 minify 时全量进包。

    implementation("androidx.media3:media3-exoplayer:1.8.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.8.1")
    implementation("androidx.media3:media3-ui:1.8.1")
    implementation("androidx.media3:media3-session:1.8.1")
    implementation("androidx.media3:media3-datasource:1.8.1")
    implementation("androidx.media3:media3-database:1.8.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.8.1")
    // 三内核：Exo 默认；IJK（arm64 .so 约 4.4MB）/ MPV（arm64 .so 约 26.9MB，
    // 压缩进 APK 约 +13.7MB）设置可选、失败回退 Exo。abiFilters 只留 arm64，
    // MPV 的其他 ABI .so 不进包。
    implementation("tv.danmaku.ijk.media:ijkplayer-java:0.8.8")
    implementation("tv.danmaku.ijk.media:ijkplayer-arm64:0.8.8")
    implementation("io.github.midasvo:libmpv:1.5.1")

    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("org.libtorrent4j:libtorrent4j:2.1.0-39")
    implementation(files("libs/libtorrent4j-arm64.aar"))
    // 阅读 Archive 嵌入后版本对齐：jsoup/rhino 改 Maven（与 :archive 同版，
    // 删本地 jar）；映舟旧阅读/插件代码仍直接 import 两者，故显式声明。
    implementation("org.jsoup:jsoup:1.16.2")
    implementation("org.mozilla:rhino:1.8.1")
    // 阅读 Archive 整套（GPL-3.0，见 archive/LICENSE）：阅读入口启动其
    // io.legado.app.ui.main.MainActivity，旧阅读代码暂保留不删。
    // archive 的 gsyvideoplayer 传递依赖 io.github.carguo:gsyijkjava 与
    // ijkplayer-java 同含 tv.danmaku.ijk.media.player.*，assemble 报
    // duplicate class；映舟 IJK 走 ijkplayer-java，排除 gsyijkjava。
    implementation(project(":archive")) {
        exclude(group = "io.github.carguo", module = "gsyijkjava")
    }
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // 不引 coil-svg：SvgDecoder 从未注册进 ImageLoader（components 只加
    // CoverHiResInterceptor），SVG 海报现状本就走失败占位，删依赖行为不变；
    // 将来要支持 SVG 海报时连同注册一起加回。
    // Baseline Profile 安装器：配合 src/main/baselineProfiles/ 的启动
    // 热路径规则，安装时 AOT 编译冷启动方法（release 包才生成 .prof）。
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-tooling-preview")

    testImplementation("junit:junit:4.13.2")
    // Unit tests run against the mockable android.jar, whose org.json methods
    // return defaults (empty results); use the real implementation in tests.
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
