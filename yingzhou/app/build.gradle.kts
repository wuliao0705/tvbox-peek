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
        versionCode = 45
        versionName = "0.16.11"
        // 界面文案只有中文；库资源只保留 en/zh，避免几十种语言的
        // appcompat/material/media3 字符串与布局进包。
        resourceConfigurations += setOf("en", "zh")

        // Chaquopy：首版只打包真机主流 ABI，减少体积并避开已停供的 32 位解释器
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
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
