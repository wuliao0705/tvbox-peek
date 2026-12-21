# 39 深研第一批：影视 + 播放器 + 设计系统（2026-12-19 晚）

> 诚实账：三批共 130 个来源（影视50/播放器40/设计40），本批**实际联网核查 15 个清单内来源 + 2 个清单外 Jellyfin 客户端**，其余仍待核，不冒充全批完成。核查方式：官方文档/GitHub 仓库页/可信报道的搜索实证（链接见各条），未装机体验的商业 App 只学公开口径、不编造细节。

## 一、影视批（核查 4/50）

| 来源 | 实证要点 | 可学 | 不学/不适用 | 落点 |
|---|---|---|---|---|
| Netflix (#1) | 继续观看行：未看完进、看完离开、可手动移除且不删观看历史 | 看完离开续播语义；移除与删历史分离（映舟已有移除历史） | 行位置算法化漂移（用户抱怨找不到） | ✅ ContinueWatchingRules.isFinished/canResume |
| Jellyfin (#26) | Continue Watching（看一半）与 Next Up（下一集）是两个列表；第三方客户端 Fjora/PHOENIXA 均做双行+续播+自动下一集 | 「继续这一集」与「下一集」语义分开；剩余时长标注（26 mins left 式） | 服务器账号体系（映舟本地历史） | ✅ remainingLabel「还剩 X」；看完收续播药丸、点卡进详情选下一集 |
| Plex (#24) | Up Next 倒计时可调（移动默认10s/TV 15s）、Rewind on Resume（续播回退1-30s）、Skip Intro | 续播回退几秒找回上下文（候选，未落地：须与现有续播口径对账后拍板）；自动下一集倒计时可关 | Plex Pass 付费墙功能 | 登记候选 |
| Infuse (#27) | Resume Playback 三档 On/Off/Ask；可从 Continue Watching 移除条目 | 续播行为可设置（候选）；海报/backdrop 大图排版（映舟已有） | 订阅制 | 登记候选 |

证据：Netflix 继续观看移除 https://www.howtogeek.com/netflix-remove-from-continue-watching/ ；Plex 官方设置 https://support.plex.tv/articles/settings-plex-for-apple-tv/ ；Infuse/Jellyfin 双列表 https://community.firecore.com/t/next-up-recently-added-in-top-shelf-apple-tv-app/57831 ；清单外 Fjora https://github.com/chrisox1/Fjora 、PHOENIXA https://github.com/hansonds/PHOENIXA （Compose+Media3+Coil+OkHttp，与映舟同栈，证明路线不孤单）。

## 二、播放器批（核查 7/40）

| 来源 | 实证要点 | 可学 | 不学 | 落点 |
|---|---|---|---|---|
| Media3 ExoPlayer (#51) | DefaultLoadControl 默认 min/max 50s、起播/恢复门槛、backBuffer 默认 0；DefaultPreloadManager 按距离分级预载（n+1 载3s、n-1 载1s、远处只选轨/只准备） | 回退缓冲对齐快退增量；预载分级（映舟 PreloadPolicy 已有配额版，官方分级可作下批对账） | — | ✅ ExoKernel.setBackBuffer(10_000, true) |
| Just Player (#65) | Media3+FFmpeg 音频扩展、双击/横滑 seek、左右竖滑亮度音量、PiP、帧率匹配、无广告小体积 | 手势口径（映舟已有同类）；FFmpeg 音频软解登记项（19 S6）再确认价值 | 无媒体库极简定位 | 已有/登记 |
| mpvKt (#66) | libmpv+Compose、ASS 字幕强、Lua 自定义键、Room 播放状态 | 字幕渲染上限参考；第二内核观察（依赖评估已登记） | 文本配置式 UX、体积/许可证 | 观察不落地 |
| Animeko (#67) | KMP+Compose、Android Media3、弹幕多源聚合+正则过滤、Bangumi 进度同步、数据源模块化 | 弹幕过滤/聚合分层（映舟已有 DanmakuFilterRules/Aggregate）；模块边界 | AGPL 代码不可抄、KMP 全量迁移 | 已有对照 |
| Kazumi (#69) | Flutter、XPath 自定义源规则可导入分享、弹幕、Anime4K | 规则可分享口径（映舟接口分发已走 token 订阅） | Flutter 栈 | 已有对照 |
| GSYVideoPlayer (#59) | 多内核封装+Compose 模块 | — | 映舟控件已自研，候选移除（依赖评估） | 登记 |
| DanmakuFlameMaster (#60) | 弹幕解析绘制引擎 | 现用引擎，帧率上限中期自研评估 | — | 观察 |

证据：Media3 官方 https://developer.android.com/reference/androidx/media3/exoplayer/DefaultLoadControl 、预载 https://developer.android.com/media/media3/exoplayer/preloading-media/preloadmanager/create 、setBackBuffer 签名 https://developer.android.com/reference/kotlin/androidx/media3/exoplayer/DefaultLoadControl.Builder ；Just Player https://raw.githubusercontent.com/CrackerCat/Player/master/README.md ；mpvKt https://deepwiki.com/abdallahmehiz/mpvKt ；Animeko https://deepwiki.com/open-ani/animeko/1-overview 。

## 三、设计系统批（核查 4/40）

| 来源 | 实证要点 | 可学 | 落点 |
|---|---|---|---|
| Material Design 3 (#196) | motion duration tokens short50/100/150/200、medium250-400、long450-600；easing emphasized/standard 套件（入场 decelerate、退场 accelerate） | 动效令牌唯一源，杜绝各页手写时长 | ✅ 新增 YzMotion.kt 全阶梯+三缓动+enter/exit/inPlace 规格 |
| Apple HIG (#197) | 触摸目标 44pt（映舟 48dp 已超）；Reduce Motion 时减缩放/位移/模糊、改淡入；动效须传达状态非装饰 | 系统关动画时停装饰动效 | ✅ YzPress 读 ANIMATOR_DURATION_SCALE=0 停按压形变（图片淡入此前已同口径） |
| Compose 官方/Now in Android (#216/#217) | Lazy 列表稳定 key+contentType、release+Baseline Profile 量测、状态晚读 | 审计结论：映舟主要列表已普遍带 key/contentType（抽查 detail/home/search/recommend/library），无需乱改 | 审计通过登记 |
| Android Predictive Back（清单外） | 全屏面返回预览缩放至90%、35% 进度淡入切换；Navigation Compose 2.8+ 自动支持 | 架构壳阶段（蓝图第2步）与导航库评估一起做，本批不动导航 | 登记蓝图步2 |

证据：M3 官方 https://m3.material.io/styles/motion/easing-and-duration/tokens-specs/ ；Predictive back 官方 https://developer.android.com/develop/ui/compose/system/predictive-back-setup 。

## 四、本批落地（低风险高收益，两树同步，未打包未推送）

1. **设计令牌**：新增 `ui/YzMotion.kt`（M3 时长/缓动阶梯+按压档+减动效判定）；`YzPress` 改走令牌并尊重系统关动画；`StudioCard` 按压 85ms 漂移值收敛到令牌 70ms（与全 App 按压手感统一）。
2. **影视交互**：新增 `data/ContinueWatchingRules.kt`（剩余文案/看完判定/可续播）；`LibraryScreen` 历史行+网格显示「还剩 X · 已看/总时长」、看完标「已看完」并收起续播药丸（不删历史、点卡仍进详情）；时长未知不编剩余。
3. **播放器性能**：`ExoKernel` 加回退缓冲 10 秒（=快退增量）+关键帧保留，快退命中内存缓冲免重新取片。
4. **单测**：新增 `ContinueWatchingRulesTest`（5 例）、`YzDesignTokensTest` 增动效阶梯例。纯规则逻辑已用 Python 镜像验期望值；**Kotlin 未编译**（本机无 Java/Kotlin 工具链）、未打包、未真机验。

## 五、未验与下一步

- 未验：编译、真机（历史卡文案/药丸、关动画按压、快退手感与内存）、单测实跑。
- 候选待拍板：Plex 式续播回退秒数、Infuse 式续播三档设置、Media3 DefaultPreloadManager 分级与现有 PreloadPolicy 对账。
- 三批剩余 115 个来源待核；阅读/音乐/直播短剧/接口/通用五批未开。
