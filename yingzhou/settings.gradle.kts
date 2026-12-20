pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // 阅读 Archive（:archive）有 com.github.* 依赖（Glide/LiveEventBus/
        // zxing-lite 等），与上游 settings 一致只放行 com.github.* 到 jitpack。
        maven {
            url = uri("https://jitpack.io")
            content {
                includeGroupByRegex("com\\.github.*")
            }
        }
        // IJKPlayer 官方包只在已停的 jcenter，Maven Central 无；阿里云镜像
        // 留存 0.8.8，只放行该 group，其余依赖不走此仓。
        maven {
            url = uri("https://maven.aliyun.com/repository/public")
            content {
                includeGroup("tv.danmaku.ijk.media")
            }
        }
    }
}

rootProject.name = "Yingzhou"
include(":app")
// 阅读 Archive 整套嵌入（GPL-3.0，见 archive/LICENSE）：原 app 模块改
// library 为 :archive，连同其 :modules:book / :modules:rhino 原样进包，
// 包名保持 io.legado.app，映舟阅读入口启动其 MainActivity。
include(":archive")
include(":modules:book")
include(":modules:rhino")
