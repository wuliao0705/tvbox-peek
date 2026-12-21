# 启动/首帧性能（2026-12-20，10000 矩阵下一批 B）

审计范围：冷启动同步初始化（YingzhouApp → Archive App.onCreate →
MainActivity → ThemeStartupGate → UpdateGateHost → RefinedNavHost 首帧组合）、
主线程 IO、图片加载配置（Coil + Glide 双栈）。能安全改的已改；
未编译、未打包、未真机验，不报冷启动毫秒数（无实测不编）。

## 审计结论（改前实查）

已有的好基础（前几轮已施工，本批未动）：Python 懒加载、Archive 开库/
数据修复延后 2s、默认书源延后 3s、主题恢复 IO 线程、网关后台预热、
导入恢复 IO、Coil 并发/超时/防盗链头、CoverHiRes 按布局尺寸选档、
onTrimMemory 真回收、启动面日夜色、Baseline Profile 最小集。

本批查到的真问题：

1. **根导航首帧构造音乐全套**：RefinedNavHost 组合即建 MusicRepository
   + MusicPlayer，后者构造里同步建 ExoPlayer + OkHttpClient，仓库里
   同步建 MusicJsEngine（含 OkHttpClient）。不进音乐专区也付费。
2. **搜索 VM 冷启动白抓目录**：GlobalSearchViewModel 活在根导航层，
   init 即 refreshSources（awaitReady + 目录捕获与首页抢 IO）；
   进搜索页 beginSession 又重抓，冷启动那遍纯浪费。详情页搜片名
   路径还连调两次 beginSession，目录连抓两遍。
3. **Archive 后台块与首帧抢 IO**：Coroutine.async（IO）一启动就顺序跑
   Cronet 预下载（联网落盘）、默认数据升级、五路缓存清理、简繁词典
   预载、书源排序、进度云同步、定时任务恢复，全挤在首屏数据窗口。
4. **首帧主线程读文件**：UpdateGateHost 首帧组合里 cachedConfig()
   同步读文件+解析 JSON；十余个 SharedPreferences 文件（外观/首页
   布局/设置/历史收藏/主题库/日志/播放/音乐/搜索历史/更新门）
   首次 get 各自在主线程等磁盘加载。
5. **图片缓存双栈叠加**：Coil 内存 0.20 堆 + 磁盘 256MB，Glide
   磁盘另 256MB，合计磁盘上限 512MB；短剧下一条预载 enqueue 无
   size 按原图全尺寸解码；海报预热一次 24 张与可见图抢并发；
   CoverUrl 请求级 crossfade(true) 覆盖全局关动画设置。

## 改动（12 文件，双树 diff 0；未编译未打包）

1. **MusicPlayer 懒建**：ExoPlayer 与 OkHttpClient 改首播才建
   （取链成功后在 Main 建，与原播放时序一致）；暂停/继续/上一首/
   seek/停止/释放/ticker 只碰已建实例，不为暂停反向建播放器；
   release 后可重建（旧实现 release 后再播必坏，一并修）。
2. **MusicRepository JS 引擎懒建**：首次调音源脚本才建；
   destroy 未建不建。
3. **搜索目录延后**：去掉 GlobalSearchViewModel init 抓目录，
   进搜索页 beginSession 抓（身份以进页时刻为准）；详情搜片名
   去掉重复 beginSession。
4. **Archive 非急尾巴延后 4s**：Cronet 预下载、DefaultData 升级、
   过期缓存清理、简繁预载、排序调整、云同步、定时任务恢复移到
   delay(4s) 后；RestoreJournal/日志/通知渠道/LiveEventBus/URL
   工厂/Rhino/封面/监控保持原位（阅读首用路径不冒竞态）。
5. **启动预热线程**：YingzhouApp 主进程在 Archive 初始化前起后台
   线程预触发 12 个首帧 prefs 文件加载 + UpdateGate 缓存预载，
   与 Archive 初始化/Activity 创建并行；只读不写，失败主线程
   按原路径再等。
6. **UpdateGate 预载快照**：cachedConfig 命中预载时只做 mtime+
   长度 stat 校验；refresh 写盘后 mtime 变自动重读，不吃旧配置，
   拉闸语义不变（首帧仍同步判定，只是读内存）。
7. **图片缓存尺寸收紧**：Coil 内存 0.20→0.15 堆（低内存
   0.12→0.10）、磁盘 256→192MB（低内存 128→96MB）；Glide 磁盘
   同口径 192/96MB。双栈磁盘合计 512→384MB，LRU 淘汰只影响
   回源重下。海报已降采样，整屏约 10MB 量级，0.15 仍多轮命中。
8. **预载限尺寸/限量**：短剧下一条海报预载 size(540,960)+关
   crossfade，不再原图全尺寸解码挤内存缓存；海报预热 24→12 张。
9. **crossfade 尊重关动画**：CoverUrl 请求级 crossfade 读系统
   ANIMATOR_DURATION_SCALE（进程内缓存一次），与全局口径一致。
10. **Baseline Profile 补类级规则**：AppGraph/ThemeLibrary/
    AppearanceStore/UpdateGate/SettingsStore/LibraryStore/AppLog/
    ThemeStartupGateKt（签名不符只不命中；待 Macrobenchmark 全量替换）。

## 审计未改（有理由，不硬改）

- SessionDiagnostics.start 主线程同步读两小文件+fsync 写：
  崩溃证据持久化语义，延后会在首帧前崩溃时丢记录；文件 ≤32KB。
- ThemeStartupGate 挡首帧等主题恢复：半恢复主题不可见是既有
  安全口径；恢复已在 IO 且 Application 阶段提前启动。
- AppGraph.init 主线程装配（prefs 构造+mkdirs+仓库构造）：
  首帧组合依赖 lateinit 同步就绪；重活（订阅/本地源加载）已在
  IO，prefs 加载本批已后台预热。
- Coil 并发 48/每主机 12、超时、respectCacheHeaders=false：
  前轮已调，无新证据不动。Glide 内存池/缓存用 MemorySizeCalculator
  默认（阅读漫画大图需要），只收磁盘。
- ReadingHubViewModel/SearchViewModel 根层构造：构造本身轻
  （StateFlow），重活已延后到进页。

## 矩阵触及口径（代码触及，未真机验，不标已覆盖）

性能类 #01 冷启动/#02 热启动/#03 首屏/#05 图片解码/#06 主线程长任务/
#11 JSON 子线程/#13 启动非必要 IO/#14 预加载节流/#16 WebView 懒加载/
#19 低内存释放 = 10 × 25 子系统 = 250；
缓存类 #01 图片缓存容量/#07 LRU/#14 预取不挤占 = 3 × 25 = 75。
合计触及 325 条。

## 风险/待验

- 未编译：下次云端构建先看 MusicPlayer/MusicRepository lazy、
  UpdateGate 预载、Archive App delay 相关编译错误。
- 真机验：冷启动首帧观感、进音乐首播、搜索进页目录加载、
  详情搜片名、拉闸缓存判定、关动画时海报无淡入、低内存机封面墙。
- 延后项副作用观察：进阅读极快时 Cronet/简繁/排序晚 4s 就绪
  （首用懒加载兜底）；云进度同步晚 4s（原为异步竞态）。
