# 映舟 Yingzhou

## 当前版本 0.11.0（2026-12-13）

在「设置 → 外观个性化 → 首页布局」调整轮播、网格、片目、分类和局部配色。支持 8 种轮播选项（含关闭）、6 种片目视图、54 项可选细调。主题库可预览日夜效果，通过「导出当前配置」分享修改后的布局。阅读发现切换书源、关键词、分类和筛选时分别记录滚动位置。短剧补充重连界面，返回前台时优先保留系统媒体控件操作。

交付与运行范围见 [0.11.0 发布说明](RELEASE_0.11.0.md)。项目使用 JDK 17、Gradle 8.13 和 Android SDK 36。迁移构建环境时请调整 `gradle.properties` 中的 JDK、AAPT2 路径及 `app/build.gradle.kts` 中的 Python 3.13 路径。开发签名密钥由本机构建环境保管。

## 0.10.0 历史发布记录（2026-12-13）

主导航为首页、短剧、阅读、设置。短剧专区从已导入的红果短剧 PY 读取内容，推荐页上下滑换剧，连续看上下滑换集。剧场支持选源、筛选和搜索，追剧页使用当前来源的观看记录及收藏。专区只适配红果短剧，其他导入的 PY 可保存在自定义源中，但不会作为通用短剧源运行。

本版也调整了二级筛选的宽度分配、壁纸上的文字对比、设置与搜索布局。阅读发现采用独立菜单刷新，可恢复同源分类与过滤值。主题使用 `yingzhou.theme` v1，首页布局 v2。完整验收范围与已知限制见 [0.10.0 交付说明](RELEASE_0.10.0.md)。

## 0.9.0 历史发布记录（2026-12-13）

更新重点：全页面和主题界面综合升级，影视筛选采用行内选项与完整选择面板，壁纸更通透、配色跟随主题；全局搜索可切双列／列表，播放内搜索结果保留在视频下方。阅读区接入Archive式发现、按书源定义的筛选和登录、来源提供的评论／讨论入口；正文按纸色切换日夜并默认跟随应用壁纸。视频、聚合源小说、漫画、图集采用统一长目录，可按卷册、范围、搜索和排序选取且保持原索引。新增主动WebDAV备份与合并恢复，Cookie／登录凭据按源加密隔离。

288个书源完成结构与类型分析，并新增受限LEGADO JavaScript运行时；结构分析不是288源全部实用通过。0.9.0/code15，包名`dev.yingzhou.app.debug`，ARM64，Exo/Media3单内核，保留现有签名与数据。构建、专项验收与边界见[0.9.0交付说明](../yingzhou-build/release-0.9.0/RELEASE_0.9.0.md)。真实登录、播放、阅读互动、WebDAV与视觉体验由用户真机验收。

## 0.8.0 历史发布记录（2026-12-13）

0.8.0发布说明见[历史交付文件](../yingzhou-build/release-0.8.0/RELEASE_0.8.0.md)。

## 0.7.0 历史发布记录（2026-12-12）

阅读入口升级为书架／发现／书源管理专属三栏，书架持久分组、章节续读和独立书源设置；小说／漫画／图集先到详情目录，点章或完整图集后进入阅读器。修复视频选集解析成功未交给播放器的问题，增加横屏工具栏、定时暂停、播放顺序、跳过片头片尾、镜像／听视频、真实轨道／字幕样式、播放信息。站源弹窗默认紧凑列表，设置页新增实际缓存大小与确认清理。

版本号0.7.0／code13，原签名与数据目录，Exo单内核；功能与实际验证见 [0.7.0交付说明](RELEASE_0.7.0.md) 及本版ACCEPTANCE／MANIFEST。阅读Archive参考版本为3.26.09242230；本次未接入Legado JSON运行器。用户自行安装与真机验收。

## 0.6.3 历史发布记录（2026-12-12）

外部.py分享／打开改由主界面接收，确认框叠在正常页面上；完成与取消后继续留在映舟。复用主任务，保留当前源，补未关闭会话持久恢复和连续分享取消隔离。versionCode12，原签名与数据目录，仍为Exo单内核。

实际构建、回归和成包结果见 [0.6.3交付说明](RELEASE_0.6.3.md) 及本版ACCEPTANCE／MANIFEST；Android分享、任务栈和实际页面由用户自行验收。

## 0.6.2 历史发布记录（2026-12-12）

基于交接工作源码构建，纳入系统“导入到映舟”分享／打开.py文件功能，支持多附件、私有暂存、确认、取消和恢复防重复。沿用0.6.1签名与数据目录，versionCode11，Exo单内核。页面沿用当前生产Compose布局，新外观设计稿继续暂存。

实际编译、单测、签名与成包核验详见 [0.6.2交付说明](RELEASE_0.6.2.md) 和本版ACCEPTANCE／MANIFEST；真实分享器、生命周期、音画与手势由用户自行验收。

## 0.6.1 历史发布记录（2026-12-12）

轻薄底栏与连续壁纸、站源弹窗原地排序删除、独立搜索结果、图集回看缓存、自主主题文件库和四套内置主题；播放器增加首帧／缓冲／音频反馈、明确重试和末次选集优先。

- 版本号0.6.1／code10，Exo单内核，首页／阅读／设置三项底栏。
- 全部离线开发与验收；用户自行安装及实测，保留站源、历史、收藏和阅读进度。
- 使用说明、功能与分层测试见 [0.6.1交付说明](RELEASE_0.6.1.md)。最终APK及源码摘要以该版MANIFEST.json为准。
- 自主主题入口：设置 → 首页主题 → 映舟主题文件；支持导入／预览／应用／导出／恢复，配套AI生成技能。

## 0.6.0 历史发布记录

蓝白主题与三项底栏（首页／阅读／设置），新增首页主题、小说独立翻页阅读器和漫画／图集浏览器；修复页面叠层、字体滑块逐帧重排、封面预览、日志清空，加入自定义源拖动排序与限定范围的选集解析优化。

- 已完成最终Gradle构建、25项JUnit、APK验签／CRC／ZIP对齐，成品68,208,271字节，versionCode9。
- 0.6.0已覆盖安装；用户后续自行实地测试，停止主动启动／切换／触摸／截图及安装。新版UI实地验收仍待用户。
- 魅色图片增加有界瞬态恢复，真实字节与解码有成功证据，原前台超时未确定性复现，保持用户复验状态；既有鉴权HTTP403仍未解决。
- 完整功能、使用说明、分层测试与边界见 [0.6.0交付说明](RELEASE_0.6.0.md)。

## 0.5.0 历史发布记录

本轮统一紧凑视觉和个性化主题／壁纸／悬浮底栏，内容点击直达视频或阅读页；按最新要求只保留 Exo，退出播放页即停止。新增多源选择搜索和历史、真实推荐分页、弹幕样式、屏显设置、小说／漫画／图集阅读，以及脱敏日志。设置移除旧运行与源参数入口。

- 成品 `yingzhou-0.5.0-debug.apk`，versionCode=8，ARM64，68,086,293 字节（64.9 MiB）。
- 构建、25项JUnit、验签／CRC／ZIP对齐通过；独立生命周期85项、连接76项、Exo重建53项及阅读／搜索／外观分层回归通过。
- 鉴权接口通过系统安全HTTP/3到达服务器后仍返回HTTP403，没有取得sites，保持为未解决；App实际视觉、音画、手势与相册provider待真机验收。
- 当前功能、步骤、精确证据和限制见 [0.5.0 交付说明](RELEASE_0.5.0.md)。历史版本记录仅供对照，以本段和0.5.0说明为准。

## 0.4.0 历史发布记录

本轮完成固定视频区与下方简介/推荐/收藏、全部选集、横屏全屏、前后集、0.25～8 倍速和自定义长按加速、四块地址信息，以及 Exo/MPV/IJK 真实内核接入。同步修复接口导入诊断与失败草稿，首页改循环轮播和紧凑筛选，设置移除重复自定义源入口。

- 成品 `yingzhou-0.4.0-debug.apk`，versionCode=7，ARM64，113,639,597 字节；构建、验签、CRC 和 ZIP 对齐通过。
- JUnit 28/28；播放器快照/推荐/收藏 65 项、服务切换 79 项、接口基础 13 项、配置兼容 20 项、导入 VM 12 项通过。
- IJK/MPV 设备离屏视频帧输出、定位与倍速通过；App 内声音、系统控制和最终交互仍待用户真机反馈。
- 功能清单、使用说明与精确验收边界见 [0.4.0 交付说明](RELEASE_0.4.0.md)。

## 0.3.0 历史发布记录

本轮：首页/设置两项底栏；命名接口与内部站点严格分层；导入脚本和单 HTTP 源集中在可命名的自定义接口；轮播常驻、二级筛选、横滑 SVG 工具栏、独立搜索和推送播放。详情与真实验收边界以 [0.3.0 交付说明](RELEASE_0.3.0.md) 为准。

- 成品 `yingzhou-0.3.0-debug.apk`，versionCode=6，ARM64；最终构建成功，JUnit 19/19。
- 生产首页状态 11/11、命名接口 13/13、自定义源 9 组、推送核心 21 项通过；设备独立进程 JNI 启停及回环 64 piece 传输通过。
- 实包验签/CRC/ZIP 对齐通过；App 0.3.0 界面、SAF 与实际媒体播放待用户真机反馈。后续播放器与完整主题切换需求单独保留。

## 0.2.0 历史发布记录

以下为 0.2.0 历史状态，当前交付以顶部 0.3.0 为准。

- 首页统一选择订阅站点、本地 Python 和 CMS；导航与首页操作使用本地 SVG。
- 新增 TVBox 订阅、CatVod JAR、T4、直播列表适配和媒体后台服务；包含分类展开、长选集搜索与范围跳转。
- 当前成品 `yingzhou-0.2.0-debug.apk`，`dev.yingzhou.app.debug`，versionCode=5，ARM64；JUnit 19/19，独立网关/身份 36/36、JAR 播放租约 8/8。
- 已完成代码与本地运行层验收；0.2.0 真机后台、锁屏及线上 JAR 播放待验。详细接口缺口以交付说明为准。

## 0.1.1 历史发布记录

以下保留旧版结果，当前状态以顶部 0.2.0 说明为准。

- 成品：`yingzhou-final-debug.apk`，`dev.yingzhou.app.debug`，versionCode=2，单 ARM64。
- 已实现 CMS/Python、分类筛选分页、收藏历史、原始选集 token、续播、倍速、下一集、动态二进制代理与原生弹幕。
- 最终构建和 JUnit 11/11、Python Runtime 162/162（CPython3.12/3.13）、旧桥70、高风险5、重定向13、原生网关22、弹幕解析7均通过。
- 安装、Android JNI 和 Media3/Canvas 真机表现待验；lxml 的3个依赖保持4KB ELF对齐，严格16KB环境另验。

**下方保留最初 0.1.0 设计和早期执行记录，含“未构建/无代理/无分页”等历史状态；这些状态已由 0.1.1 取代。**

---

## 0.1.0 历史设计记录

Android 手机影视 App 的首版**纵向切片**（包名 `dev.yingzhou.app`）。Kotlin + Jetpack Compose +
Media3 ExoPlayer + Chaquopy 内嵌 CPython，目标是先让「导入源 → 首页/搜索 → 详情 → 选集 → 播放」
这一条真实链路跑通，而不是堆功能。

---

## 1. 已实现 / 待实现

### 已实现（代码完整，逻辑闭环）

| 能力 | 说明 |
|---|---|
| 手工导入 CMS API URL | 设置页填写 MacCMS v10 风格 `provide/vod` 接口，SharedPreferences 持久化，校验 http(s) 前缀 |
| 首页列表 + 封面 | 分类 chips + 自适应网格，Coil 异步加载封面，空图用占位块 |
| 分类浏览 | 点分类 chip 进入列表（首版取第 1 页，接口已支持翻页参数） |
| 关键词搜索 | 顶栏搜索框 → 搜索列表；空词回首页，无结果显示空态 |
| 详情解析 | 解析 `vod_play_from` / `vod_play_url` 的 `$$$`（线路）/ `#`（剧集）/ `$`（集名+地址） |
| 选集 + 播放 | 线路切换 chip + 三列选集网格，点击进播放页 |
| Media3 ExoPlayer 播放 | `media3-exoplayer` + `PlayerView`，HLS/MP4 直链，OkHttpDataSource 透传 header |
| 错误与加载状态 | 统一 `LoadState`（Idle/Loading/Success/Failure）+ `LoadingBlock` / `ErrorBlock` / `EmptyBlock`，错误带「重试」与可展开的 detail |
| Chaquopy 集成 | 插件 17.2.0，Python 3.13，`arm64-v8a` + `x86_64`，minSdk 24 |
| SAF 导入 .py | `OpenDocument` 选择文件 → 复制进 `filesDir/sources` → 设为当前源（不依赖 Python 是否启动成功） |
| Python bridge | `yingzhou.bridge.dispatch(method, argsJson)` 单入口，JSON 信封，永不向 Kotlin 抛异常 |
| `base.spider` 兼容类 | `fetch` / `post` / `getCache` / `setCache` + `isVideoFormat` / `getName` / `init` 等无副作用方法 |
| 6 个契约方法 | `init` / `homeContent` / `homeVideoContent` / `categoryContent` / `detailContent` / `searchContent` / `playerContent`，含参数个数兼容与返回归一化 |
| 后台线程 | 所有 Python 调用切 `Dispatchers.IO`；解释器懒启动（不在 `Application.onCreate` 同步启动） |
| 播放内核接口预留 | `VideoKernel` 接口只有 `ExoKernel` 一个实现，**UI 上没有内核切换按钮** |
| 中文 README + 离线测试样本 | `samples/sources/demo_local.py`（无网络）、`demo_cms.py`（需 CMS 地址） |

### 明确未实现（不是「以后再说」，是首版边界）

| 未实现项 | 当前行为（不伪装） |
|---|---|
| `getProxyUrl` / `localProxy` / 代理图片 | Python 侧抛 `NotImplementedError`，bridge 转成 `unsupported` 错误码，UI 显示「映舟首版未实现 localProxy/代理图片」。**不做静默降级**。 |
| 需要嗅探解析的线路（`parse != 0`） | `PlayerViewModel` 直接报错「该线路需要解析（parse=N）」，并展示原始地址 |
| MPV / IJK 内核 | 只有接口与注释，没有依赖、没有按钮、没有假开关 |
| 弹幕、投屏、下载、倍速记忆、播放进度续播 | 无 |
| 分类翻页 / 无限滚动 | 接口带 `pg` 参数，UI 首版只取第 1 页 |
| 防盗链封面 | 封面走 Coil 直连，不带 Referer/代理，可能加载失败（显示占位块） |
| 源在线更新、签名校验、沙箱隔离 | 无。内嵌解释器**不是**安全沙箱，只应导入可信源 |
| 数据源自动回退 | 无。设置了 Python 源就只用 Python 源，只用 CMS 就用 CMS，规则写在 `ContentRepository` 里 |

---

## 2. 版本矩阵（全部核对官方仓库元数据，2026-12）

| 组件 | 版本 | 依据 |
|---|---|---|
| Android Gradle Plugin | **8.13.2** | Google Maven `com/android/tools/build/gradle` 稳定版；官方 8.13 release notes 写明最低 Gradle **8.13**、最高支持 API 36.1 |
| Gradle | **8.13**（wrapper 固定） | 同上；`gradle-wrapper.jar` / `gradlew` / `gradlew.bat` 取自 `gradle/gradle` 的 **v8.13.0** tag |
| Kotlin | **2.2.20** | Maven Central `kotlin-gradle-plugin`；`org.jetbrains.kotlin.plugin.compose` 2.2.20 插件标记存在（HTTP 200） |
| Chaquopy | **17.2.0** | 官方 *Version summary*：支持 Python **3.10–3.15**、AGP **7.3–9.5**、最低 API **24**；`com.chaquo.python.gradle.plugin` 17.2.0 在 Maven Central |
| Python | **3.13** | Chaquopy 17.2 支持的 3.10–3.15 区间内；`com.chaquo.python:target` 存在 `3.13.16-0` |
| minSdk / targetSdk / compileSdk | 24 / 36 / 36 | Chaquopy 要求 minSdk ≥ 24；AGP 8.13 支持到 API 36.1 |
| ABI | `arm64-v8a`, `x86_64` | Chaquopy 文档：Python 3.12+ 只提供 64 位解释器（`armeabi-v7a`/`x86` 仅 3.11 及更早） |
| Media3 | **1.8.1** | Google Maven `media3-exoplayer` / `media3-ui` / `media3-datasource-okhttp` |
| Compose BOM | **2025.06.01** | Google Maven `androidx.compose:compose-bom` |
| activity-compose | 1.11.0 | Google Maven |
| lifecycle-* | 2.9.4 | Google Maven |
| core-ktx | 1.17.0 | Google Maven |
| documentfile | 1.0.1 | Google Maven（首版未使用，保留给后续 SAF 目录树） |
| OkHttp | 4.12.0 | Maven Central |
| kotlinx-coroutines | 1.10.2 | Maven Central |
| Coil | 2.7.0（compose + svg） | Maven Central |
| JUnit | 4.13.2 | Maven Central |

JDK：17（`compileOptions` / `jvmTarget` 均为 17）。

---

## 3. 构建步骤

### 3.1 前置

- JDK 17（`java -version` 显示 17.x）
- Android SDK：`platforms;android-36`、`build-tools;35.0.0`（AGP 8.13 默认 Build Tools 35.0.0）
- 环境变量 `ANDROID_HOME` 或 `local.properties` 里写 `sdk.dir=/path/to/Android/sdk`
- 首次构建需要联网（Gradle 发行包、Google Maven、Maven Central、Chaquopy 的 Python 解释器包）

### 3.2 命令行构建

```bash
cd /var/minis/shared/yingzhou

# 调试包
./gradlew :app:assembleDebug

# 单元测试（PlayUrlParserTest；需要 JDK + Android SDK）
./gradlew :app:testDebugUnitTest

# 安装到已连接设备
./gradlew :app:installDebug
```

Windows 用 `gradlew.bat`。如果 wrapper 不可用（例如仓库里 `gradle-wrapper.jar` 被剥离），
用本机同版本 Gradle 直接构建：**`gradle 8.13 :app:assembleDebug`** —— 版本必须是 8.13
（AGP 8.13 的最低要求），8.11/8.12 会直接报错。

APK 产物：`app/build/outputs/apk/debug/app-debug.apk`（debug 变体 applicationId 为
`dev.yingzhou.app.debug`，可与正式包共存）。

### 3.3 已知构建期注意事项

- **不要**在 `chaquopy { }` 里加 `pip { install(...) }`：首版桥接只用标准库，加第三方包会触发
  下载 Android wheel，需要额外的 `buildPython` 配置。
- Chaquopy 的 Python 解释器是预编译 native 库，**不需要安装 NDK**。
- 打包体积：两个 ABI 的 CPython 约几十 MB，属正常。

---

## 4. 使用流程

1. 装好后打开「映舟」→ 右上角齿轮进设置。
2. 二选一配置数据源：
   - **CMS**：填 `https://站点/api.php/provide/vod` → 保存。
   - **Python 源**：点「导入 .py 文件」选 `samples/sources/demo_local.py` → 自动复制到私有目录并设为当前源；
     需要 `extend` 参数的源，在「源参数 extend」里填并保存。
3. 回首页 → 应看到分类 chips 和封面网格。
4. 点卡片 → 详情页（简介、线路 chips、选集网格）。
5. 点「播放」→ 播放页，ExoPlayer 播放直链；顶部可「复制地址」用于排查。

数据源优先级（`ContentRepository.activeKind`）：**有 Python 源 → 用 Python 源；否则有 CMS → 用 CMS；
都没有 → 首页直接提示去配置**。不做隐式回退。

---

## 5. 架构

```
app/src/main/java/dev/yingzhou/app/
├── YingzhouApp.kt            Application（只初始化 AppGraph，不同步启动 Python）
├── AppGraph.kt               极简服务定位器（不引 Hilt）
├── MainActivity.kt           单 Activity + 手写 sealed Route 导航
├── data/
│   ├── Models.kt             Vod / HomeData / PageData / PlayerData / PlayGroup / LoadState
│   ├── PlayUrlParser.kt      $$$ / # / $ 解析
│   ├── CmsRepository.kt      MacCMS v10 直连（OkHttp + org.json）
│   ├── ContentRepository.kt  统一门面：按配置选 CMS 或 Python
│   └── SettingsStore.kt      SharedPreferences
├── python/
│   ├── PythonBridge.kt       Chaquopy 调用 + JSON 信封解析 + 错误码翻译
│   └── PythonSourceRepository.kt  契约参数组装 + JSON→领域模型
├── player/
│   ├── VideoKernel.kt        内核接口（为 MPV/IJK 预留，无假实现）
│   └── ExoKernel.kt          Media3 ExoPlayer 唯一实现
└── ui/
    ├── CommonUi.kt           Loading/Error/Empty/PosterPlaceholder
    ├── Theme.kt
    ├── home/                 首页 + 分类 + 搜索
    ├── detail/               详情 + 线路 + 选集
    ├── player/               播放页
    └── settings/             CMS 地址 / .py 导入 / 源管理 / 能力边界说明
```

Python 侧（`app/src/main/python/`）：

```
base/spider.py            TVBox/CatVod 兼容基类（fetch/post/getCache/setCache，proxy 明确报错）
yingzhou/bridge.py        dispatch(method, args) 单入口，方法表 + 归一化
yingzhou/loader.py        源加载（类式/模块式）、mtime 缓存、复制导入、语法错误定位
yingzhou/contract.py      JSON 信封与参数校验
```

Kotlin ⇄ Python 契约：

```
Kotlin:  bridge.call("detailContent", {"path": ..., "extend": ..., "ids": ["1"]})
Python:  dispatch("detailContent", '{"path":...,"ids":["1"]}')
返回:    {"ok":true,"data":{...}}   或   {"ok":false,"error":{"code","message","detail"}}
code:    bad_request | unsupported | network | spider_error | internal
```

所有 Python 调用都在 `Dispatchers.IO`，解释器首次使用时懒启动；启动失败信息会保留并原样
展示在设置页的「Python 状态」，不会假装可用。

---

## 6. 测试样本

`samples/sources/demo_local.py`（**离线可跑**，不需要网络也能验证桥接与 UI 流程）：

- 类式源，继承 `base.spider.Spider`
- 4 条测试数据，覆盖：多线路 + 多集、单线路单集、无名称线路、**空播放地址**
- 媒体地址是公开测试片：
  `commondatastorage.googleapis.com/gtv-videos-bucket/sample/*.mp4`（Blender 开源短片）
  和 `devstreaming-cdn.apple.com/.../master.m3u8`（Apple 官方 HLS 测试流）
- 封面用 `picsum.photos` 占位（**会联网**；离线时显示占位块，不影响列表）
- 内容全部为公开测试视频，无成人内容

`samples/sources/demo_cms.py`（**需要网络 + 你自己的 CMS 地址**）：

- 在 extend 里填 CMS API 根地址，演示真实 HTTP + JSON 解析
- 不做任何反爬、不内置任何站点私有接口

**网络依赖说明**：App 本体除「加载封面/播放视频/请求 CMS」外不需要网络；Python 桥接、
解析、导入流程都可以完全离线验证（`demo_local.py` + 下面第 7 节的测试）。

---

## 7. 实际执行的测试

环境限制：交付环境**没有 JDK、没有 Android SDK、没有设备**（`which java gradle` 均为空），
因此 `./gradlew assembleDebug`、`./gradlew test`、真机安装与播放**均未执行**。

实际执行并通过的：

### 7.1 Python 桥接离线测试 —— 70 项通过 / 0 失败

```bash
PYTHONPATH=app/src/main/python python3 tools/test_bridge.py
# ==== 汇总 ====
# PASS 70 / FAIL 0
```

覆盖：`ping`、未知方法、非法 JSON、源不存在、`source.info` 方法与 style 识别、
`homeContent`（class/list 归一化）、`homeVideoContent`、`categoryContent`（含 4 参签名兼容、
page/pagecount 回填）、`detailContent`（list / 单 id 字符串 / 未命中 / 缺参）、`searchContent`
（命中/空词/无命中/缺参）、`playerContent`（第 2 集、空地址不报错、缺 id）、`getCache`/`setCache`
（含过期）、`getProxyUrl` 抛 `NotImplementedError` 且信息含「代理/localProxy」、`isVideoFormat`、
模块式源、缺方法返回 `unsupported`、语法错误返回 `spider_error` 且带行号、
`source.importCopy` + `source.list` + 复制后可调用、CMS 源未配置 extend 时报错提示。

### 7.2 解析规则离线校验 —— 8 例通过 / 0 失败

```bash
python3 tools/parse_rules_check.py
# ==== 8 例，失败 0 ====
```

用 Python 复刻 `PlayUrlParser.kt` 的规则，校验 `app/src/test/.../PlayUrlParserTest.kt` 里
写的期望值本身符合设计（`$` 只切第一个、空段丢弃、缺名补「线路N」「第N集」、线路数不匹配）。
**这验证的是规则，不是 Kotlin 代码可运行。**

### 7.3 真实网络 fetch 测试 —— 通过

```bash
PYTHONPATH=app/src/main/python python3 tools/test_live_fetch.py
# PASS  响应是合法 JSON，顶层键 ['slideshow']     (https://httpbin.org/json)
# PASS  404 抛 IOError：HTTP 404: .../status/404
# PASS  setCache 返回 True / getCache 读回一致 / 缓存文件已生成
# PASS  getProxyUrl 抛 NotImplementedError
# ==== 失败 0 ====
```

### 7.4 Kotlin 源码静态自检 —— 0 error / 0 warn

```bash
python3 tools/static_check.py
# 扫描 Kotlin 文件 22 个 / Python 文件 6 个 / XML 资源 5 个
# ERROR 0 / WARN 0
```

检查项：花括号/圆括号/方括号平衡（跳过字符串与注释）、未使用 import、XML 可解析、
Manifest 关键节点、`app/build.gradle.kts` 的 applicationId/namespace/minSdk/Chaquopy 版本/
ABI/依赖坐标、根 build 脚本的三个插件版本、wrapper 固定为 `gradle-8.13-bin.zip` 且
`gradlew`/`gradlew.bat`/`gradle-wrapper.jar` 齐全、Python 源可 `compile()`、
`bridge.py` 六个方法已注册、`base/spider.py` 五个方法存在、
**扫描非注释的 MPV/IJK 引用**（确认没有假内核入口）。

### 7.5 未执行的测试（诚实清单）

- `./gradlew assembleDebug` / `testDebugUnitTest` / `installDebug`：**未执行**（无 JDK/SDK/设备）
- Kotlin 编译期类型检查：**未执行**（静态脚本不做类型检查，只查括号/import/资源）
- Chaquopy 运行时（`Python.start` + `getModule("yingzhou.bridge")`）：**未执行**
- 真机播放、HLS 播放、header 透传、封面加载：**未执行**
- SAF 导入真实流程（`OpenDocument` → `copyTo`）：**未执行**
- 真实 CMS 站点联调：**未执行**（没有可公开使用的 CMS 测试服务器）

---

## 8. 真实功能边界（重要）

1. **只支持直链播放**。`playerContent` 返回 `parse=0` 时直接播；`parse≠0`（需要嗅探/解析的线路）
   明确报错。这意味着大量「网页解析型」源在首版不可用——这是设计选择，不是 bug。
2. **没有 localProxy**。`getProxyUrl`/`localProxy` 一律 `NotImplementedError` → UI 显示 `unsupported`。
   依赖代理取图、代理取 m3u8、代理过 CF 盾的源，首版**不可用**。
3. **图片直连**。封面/海报由 Coil 直接请求，不带 Referer，不经过 Python。防盗链站点封面会失败
   （显示占位块，不崩溃）。
4. **Python 源不是沙箱**。任意 .py 在 App 进程内执行，拥有 App 的全部权限。只导入可信源。
5. **没有翻页 UI**。`categoryContent` 的 `pg` 参数已支持，但首页/分类只取第 1 页。
6. **内核只有一个**。`VideoKernel` 是给后续 MPV/IJK 预留的接口，当前只有 `ExoKernel`，
   UI 上没有切换入口（`tools/static_check.py` 会扫描并阻止出现假入口）。
7. **CMS 与 Python 源不合并**。二者互斥，按设置优先级选一个，避免「以为是 A 其实在用 B」。

---

## 9. 目录与文件

```
/var/minis/shared/yingzhou/
├── README.md                       本文件
├── build.gradle.kts                根构建（4 个插件版本固定）
├── settings.gradle.kts             仓库配置 + :app
├── gradle.properties
├── gradlew / gradlew.bat           Gradle v8.13.0 tag 原始脚本
├── gradle/wrapper/
│   ├── gradle-wrapper.jar          同上 tag 原始 jar
│   └── gradle-wrapper.properties   distributionUrl = gradle-8.13-bin.zip
├── app/
│   ├── build.gradle.kts            AGP/Chaquopy/Compose/Media3 配置
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/dev/yingzhou/app/…   （22 个 .kt）
│       │   ├── python/base/spider.py
│       │   ├── python/yingzhou/{__init__,bridge,contract,loader}.py
│       │   └── res/{values,mipmap-anydpi-v26,drawable}/…
│       └── test/java/dev/yingzhou/app/data/PlayUrlParserTest.kt
├── samples/sources/
│   ├── demo_local.py               离线测试源（公开测试视频）
│   └── demo_cms.py                 需 CMS 地址的测试源
└── tools/
    ├── test_bridge.py              70 项桥接测试（已跑通）
    ├── test_live_fetch.py          真实网络 fetch 测试（已跑通）
    ├── parse_rules_check.py        解析规则校验（已跑通）
    └── static_check.py             Kotlin/资源/Gradle 静态自检（已跑通）
```

---

## 10. 许可与合规

- 仓库自身代码为本次交付新写；Chaquopy 为 MIT（见上游 `LICENSE.txt`），CPython 与各第三方库
  各有自己的许可证，分发前需逐项审计。
- 示例源的媒体地址均为公开测试资源（Blender 基金会开源影片 / Apple HLS 示例流）。
- 本 App 不内置、不推荐任何具体影视站点。用户自行配置的数据源及其内容的合法性由使用者负责。
