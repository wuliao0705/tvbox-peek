# 映舟 12 条全 App 设计审计（2026-12-19）

用户原话：「然后是 app 各个页面的再升级，刚刚聊过的许多细节优化可以运用在其他界面上，很多界面的设计还是没有边框，边距等等」+ 补充「这只是一小部分其他的也有」——截图（设置·更多区块·音乐音源）只是例子，全 App 逐页扫。

## 系统性根因（代码实查）

1. **边框令牌透明**：`ui/YzDesign.kt` 的 `YzAlpha.border = 0f`、`hairline = 0f`。全 App 玻璃卡（YzGlassCard / yzGlassCard / SettingsSection）都写了 1dp 描边但 alpha=0，等于没画——这就是「很多界面没有边框」的主因，一处令牌影响全部页面。
2. **散落的 alpha=0 描边**：23 处 `outlineVariant.copy(alpha = 0f)` 写死在各页（ZoneChrome 页头胶囊/空态圆、HomeControls 标签、HomeThemeCards、SearchScreen、HomeCinema、LibraryScreen、ReadingSourcesScreen、ReadingSourceEditorScreen、RecommendScreen、SettingsHubScreen、LiveScreen、MusicZoneScreen、GlassBottomBar 日间、TitleDetailSection、SettingsComponents 图标托）。
3. **证据页无卡分隔**：`settings/BlocksHubScreen.kt` 音乐音源每行是裸 Column 挤在整块 SettingsSection 大底上，无独立卡片边框；操作行 TextButton 高 32dp（触控不足 48dp）；元信息斜杠/圆点拼接。
4. **分隔线是假的**：`SettingsDivider()` 只是一个 2dp Spacer，不画线，分组内行与行无界。
5. **选中态无框**：弹幕预置未选中 `border = Color.Transparent`（03 同病）；阅读书架未选中 `border = null`。
6. **圆角漂移**：6/8/10dp 散落在设置/推荐/阅读/日志等页（令牌阶梯外）。
7. 对话框/弹层：73 处 AlertDialog、23 处 ModalBottomSheet，形状已由 Theme yzShapes 船头化派生（查过，成立），但描边同样受根因 1 影响。

## 统一令牌（施工口径，与 03/04/07 一致）

- 卡片：surfaceVariant/surfaceContainer 低透明底 + 1dp outlineVariant 描边（alpha .55）+ 14–18dp 圆角（YzRadius.poster/card）。
- 页边距 YzSpace.page(18)、卡间距 12–14、行内边距一致；触控 ≥48dp。
- 选中：1.5dp primary 描边 + 底色加深 + 徽标/对勾；未选中也有框。
- 元信息胶囊化，不斜杠拼接；弹层标题栏/关闭键/圆角统一；夜航不对称圆弧点缀。
- 颜色全走 MaterialTheme，日夜成立。

## 覆盖表（全部页面/弹层/对话框）

状态：改=本条施工改动；查=查过无问题或已被 01–09 覆盖只查漏；未=未覆盖及原因。

### 共享层（改一处全 App 受益）
| 对象 | 状态 | 说明 |
|---|---|---|
| YzDesign YzAlpha.border/hairline | 改 | 0→.55/.40，玻璃卡/分组卡/分隔线全 App 显边 |
| ZoneChrome yzGlassCard/ZoneHeaderPill/ZoneEmptyState | 改 | alpha=0 描边→.55 |
| SettingsComponents SettingsSection/Divider/行 | 改 | Divider 真画发丝线、图标托描边显形 |
| Theme yzShapes（Dialog/Card 形状） | 查 | 船头化已派生，描边靠令牌修复 |
| GlassBottomBar | 改 | 日间描边 alpha=0→.55（导航语义不动，避 11） |
| CommonUi/SectionChrome/Immersive | 查 | 令牌修复自动受益 |

### 首页/搜索/推荐（01/04/05 已改，查漏）
| 页面 | 状态 | 说明 |
|---|---|---|
| RefinedHomeScreen/HomeScreen/LegacyHomeScreen | 查 | 04 功能键已改；HomeThemeCards/HomeCinema/SearchScreen 描边 alpha 修复 |
| HomeControls/VideoFilterPanel | 改 | 标签描边 alpha 修复（01 横滑逻辑不动） |
| SearchScreen/SearchResultsScreen/SearchForm | 改 | 搜索框描边修复；05 分栏不动 |
| SitePicker/LayeredSourcePickers/HomeSourcePicker | 查 | 03/04 已卡片化 |
| RecommendScreen/RecommendSourcePicker | 改 | 描边 alpha 修复；6dp 圆角属角标档保留 |
| FolderScreen（02） | 查 | 新页已用卡片语言，令牌受益 |

### 详情/播放（06/07 已改，查漏）
| 页面/弹层 | 状态 | 说明 |
|---|---|---|
| DetailScreen/TitleDetailSection/PersonDetailOverlay | 改 | 描边 alpha 修复；06 单页不动 |
| DetailMatchSheet 两弹层 | 查 | 06 新建，令牌受益 |
| TmdbDetailScreen 残留段 | 查 | 06 已删整页，死代码未清（06 已注明） |
| PlayerScreen/VideoPlayerPage/PlayerEpisodePanel | 查 | 06/07 已瘦身 |
| 播放对话框群（Exo/Track/Option/Settings/Advanced/Information/Poster/DanmakuColor/FunctionPanel/LoadingOverlay） | 查 | 形状主题派生+令牌描边；逐个手改风险大于收益 |
| PushPlaySheet（04 补充） | 查 | 固定高吸顶吸底已统一 |

### 短剧/直播/收藏历史
| 页面 | 状态 | 说明 |
|---|---|---|
| DramaWorkspace/Feed/Stage/Overlay/Browse | 查 | 08 已改加载/图集；令牌受益 |
| LiveScreen + AddLiveSourceDialog | 改 | 描边 alpha 修复（两处渐变描边） |
| LibraryScreen（04 补充） | 改 | 卡描边 alpha 修复 |
| MediaLayoutPicker/MediaListUi | 查 | 令牌受益 |
| SelectionPanel/SelectionSourceRow/JumpDialog | 查 | 令牌受益 |

### 阅读（09 已瘦身；Archive 内部正文不动）
| 页面/弹层 | 状态 | 说明 |
|---|---|---|
| ReadingBookshelfScreen | 改 | 未选中封面补描边（原 border=null） |
| ReadingDiscoveryScreen | 改 | 卡/标签圆角 8/6→令牌档、补描边 |
| ReadingSourcesScreen/ReadingSourceEditorScreen | 改 | alpha=0 描边修复 |
| ReadingBookDetailScreen/ReadingHubScreen/ReaderEntryScreen | 查 | 令牌受益 |
| 阅读弹层群（ChangeSource/DiscoverMenu/Import/Login/Sync/Debug/Inspector/Picker/Preview/SearchScope/Interaction/ToolsPanels/Controls/Speech/ActionHost/Workspace/SourceReader） | 查 | 形状主题派生+令牌描边 |
| Archive 模块内部页（书架/发现/正文） | 未 | 09 口径正文不动、入口已瘦身；Archive 内部 UI 不在本条硬改范围，避免弄坏阅读链 |

### 音乐（10 并行，避冲突）
| 页面 | 状态 | 说明 |
|---|---|---|
| BlocksHubScreen 更多区块·音乐音源（证据页） | 改 | 每音源独立卡片边框+边距收紧+操作行 48dp+元信息胶囊（本条必改） |
| DanmakuSection/DanmakuPresetPicker | 改 | 未选中补描边、圆角 10→14 |
| MusicZoneScreen/MusicSourceSection/LxPresetPicker/SongDetail/Lyric/Queue/Charts/Sheets/SongList/Quality | 查 | 10 正在改（健康胶囊已落地），本条只修 MusicZoneScreen 一处 alpha=0 描边，不重复改页 |

### 设置各页
| 页面 | 状态 | 说明 |
|---|---|---|
| SettingsHubScreen/SettingsScreen | 改 | 描边 alpha 修复；10dp 圆角→14 |
| BlocksHubScreen | 改 | 见音乐行 |
| CustomSourcesScreen/CustomSourceEditor/InterfaceManagementScreen | 查 | 令牌+Divider 受益；对话框形状派生 |
| CloudPanScreen/CloudPanWebLoginDialog/QuickImportSection | 查 | 同上 |
| PluginManagerScreen/PlaybackPreferencesScreen/AppCacheSection/AboutSection/TmdbSettingsSection | 查 | SettingsSection 分组卡描边显形即修复 |
| HomeThemeScreen/ThemeLibraryScreen/ThemeMakerScreen/ThemePreviewDialog/StudioCenter/Controls/Gallery/LayoutEditor/HomeFineTune/LiveHomePreview | 查 | 主题预览类圆角为预览内容本身，不强改；令牌受益 |
| LogScreen | 改 | 等级标签圆角 6→8 令牌档 |
| AppearanceScreen | 查 | 令牌受益 |

### 其他
| 页面 | 状态 | 说明 |
|---|---|---|
| TelegramScreen + 两对话框 | 查 | 令牌受益 |
| UpdateGateHost/KilledScreen | 查 | 令牌受益 |
| FloatingAudioOrb/OrbPanel | 查 | 令牌受益 |
| htmlzone（HTML 界面） | 未 | 11 正在删除，不改 |
| AppNavigation/NavTabs | 未 | 11 导航改动并行，只修 GlassBottomBar 描边不碰语义 |

## 施工清单（本条实际改动）

1. YzAlpha.border 0→.55、hairline 0→.40。
2. 全仓 outlineVariant alpha=0 描边→.55（23 处，渐变透明端点除外）。
3. SettingsDivider 真画发丝线（内缩对齐文字列）。
4. BlocksHub 音乐音源每源独立卡片（描边+14 圆角+内边距 12+卡间距 10）、元信息胶囊、操作行触控 48dp；弹幕预置未选中补描边圆角 14。
5. 阅读书架未选中补描边；阅读发现卡圆角令牌化+描边。
6. SettingsScreen 10dp→14dp；LogScreen 标签 6→8dp。

## 评审落实（Ai868 gpt-6.3-astra，status 200，结论须改）
- P1 全落实：音源元信息 Row→FlowRow；操作行拆两行按钮等权 48dp；阅读发现标签 FlowRow+Ellipsis；双列 DiscoveryBookCard 补真描边+内边距。
- P2 落实：直播渐变背景误改恢复 alpha=0（非描边）；HomeCinema 竖线改 hairline .40；弹幕预置选中补 ✓ 徽标；卡间距外层 BlockCard spacedBy(10) 已有；SettingsDivider 内缩 54=图标托42+间距12 核对无误；HomeThemeCards borderWidthDp 是主题可调项（默认主题 .5、clean-library 0 为该主题设计），尊重用户配置不强改。
- 数量对账：全仓 alpha=0 共 23 处，描边类 18+竖线1 已修，直播渐变2 恢复透明，余 2 处为渐变透明端点（HomeControls background、YzDesign primary 渐变）非描边保留。
- 落实后未复审；本机无 JDK/SDK 编译单测未跑。
