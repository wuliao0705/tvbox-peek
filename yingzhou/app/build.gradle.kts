plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.chaquo.python")
}

// CI 里图标等二进制以 .b64 形式进仓、workflow 解码出 .png 后残留 .png.b64，
// res/ 下的 .b64 会让 mergeDebugResources 报错（文件名须 .xml/.png）。
// 合并资源前删掉 res 下已解码的 .b64；仅 CI 执行，本地构建不动 .b64。
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Resources") }.configureEach {
    doFirst {
        if (System.getenv("CI") != null) {
            fileTree("src/main/res") { include("**/*.b64") }.forEach { it.delete() }
        }
    }
}

android {
    namespace = "dev.yingzhou.app"
    compileSdk = 36
    // 使用已安装且已校验的官方Build Tools，避免AGP默认尝试下载35.0.0。
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "dev.yingzhou.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 56
        versionName = "0.16.22"
        // 界面文案只有中文；库资源只保留 en/zh，避免几十种语言的
        // appcompat/material/media3 字符串与布局进包。
        resourceConfigurations += setOf("en", "zh")

        // Chaquopy：首版只打包真机主流 ABI，减少体积并避开已停供的 32 位解释器
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    // 固定签名（覆盖装）：CI 每次 runner 新生成 debug 密钥会导致签名每版都变、
    // 必须卸载重装。固定 keystore 不进仓：CI 由 workflow 从 GitHub secret
    // YINGZHOU_KEYSTORE_B64 解码到 RUNNER_TEMP 并设 YINGZHOU_KEYSTORE_PATH /
    // YINGZHOU_KEYSTORE_PASSWORD（key 口令与 store 口令同值、alias 固定 yingzhou）；
    // 本地从工程外的 fixed-signing/ 读（cloud-repo 的 ../、push-staging/yingzhou 的 ../../）。
    // 两处都没有时回退默认 debug 签名仅供本地调试；CI workflow 缺 secret 会直接失败，
    // 不会静默产出随机签名包。keystore 本体与口令文件永不提交（.gitignore 已拦）。
    val localFixedDir = listOf("../fixed-signing", "../../fixed-signing")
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
    // CI 绝不静默回退随机 debug 签名（那正是每版要卸载重装的根因）：
    // workflow 已先查 secret，这里再兜一层，secret 填错/解码出空文件也当场失败。
    if (System.getenv("CI") != null && !hasFixedSigning) {
        throw GradleException(
            "固定签名缺失：CI 必须提供 secret YINGZHOU_KEYSTORE_B64 与 " +
            "YINGZHOU_KEYSTORE_PASSWORD，拒绝产出随机签名包（会迫使用户卸载重装）。")
    }
    if (System.getenv("YINGZHOU_KEYSTORE_PATH")?.isNotBlank() == true &&
        fixedStoreFile?.isFile != true) {
        throw GradleException("YINGZHOU_KEYSTORE_PATH 指向的文件不存在，固定签名无法还原。")
    }
    // 残缺材料不静默回退随机 debug 签名：有 keystore 没口令、或有口令文件没
    // keystore，都当场报错；只有完全没有材料时本地 debug 才回退默认签名。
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
            isMinifyEnabled = false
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
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // 纯构建元数据，运行时不读；DebugProbes 只在调试协程时用。
            excludes += "/META-INF/*.version"
            excludes += "/META-INF/INDEX.LIST"
            excludes += "DebugProbesKt.bin"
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
            options("--no-index", "--find-links", rootProject.file("../dependencies/wheelhouse").absolutePath)
            install("requests==2.32.5")
            install("beautifulsoup4==4.14.3")
            install("lxml==5.3.0")
            install("pycryptodome==3.21.0")
            install("pyquery==2.0.1")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.documentfile:documentfile:1.0.1")

    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    // 不引 material-icons-extended：图标走自绘 YingzhouGlyphs，
    // extended 两千余图标类在未开 minify 时全量进包。

    implementation("androidx.media3:media3-exoplayer:1.8.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.8.1")
    implementation("androidx.media3:media3-ui:1.8.1")
    implementation("androidx.media3:media3-session:1.8.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.8.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.libtorrent4j:libtorrent4j:2.1.0-39")
    implementation(files("libs/libtorrent4j-arm64.aar"))
    implementation(files("libs/rhino-1.8.0.jar"))
    implementation(files("libs/jsoup-1.15.3.jar"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-tooling-preview")

    testImplementation("junit:junit:4.13.2")
    // Unit tests run against the mockable android.jar, whose org.json methods
    // return defaults (empty results); use the real implementation in tests.
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
