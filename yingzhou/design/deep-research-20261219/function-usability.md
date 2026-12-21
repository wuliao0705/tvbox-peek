# 映舟功能可用性全审计（2026-12-19）

方法：静态审计（入口可达/点击有动作/状态正确/错误人话/空状态）。全仓 grep 空 onClick、写死 enabled=false、敬请期待/TODO、原始 e.message 直出、不可达 Screen（定义引用计数）；逐区块核路由与空状态文案。不打包、不推送、未真机验。

## 总体结论
- 空 onClick / clickable{}：0。写死 enabled=false：0。敬请期待/开发中/暂未开放：0。
- 空状态普遍齐全且带下一步动作（首页/直播/短剧/音乐/设置/插件/TG/推送/详情/播放/收藏历史均有 EmptyBlock/InlineEmptyState 或等价文案）。
- 主要问题类：原始异常 message 直出界面（类名/英文/URL 可能上屏），已有 HumanError.sanitize 却只用了 8 处。本轮把高可见处统一走 sanitize（中文人话保留、非人话替换为兜底句）。

## 逐区块
| 区块 | 入口 | 结论 |
|---|---|---|
| 首页 | 底栏 home；搜索/推送/历史/收藏/站源/接口入口齐 | 分页失败保留列表+重试；pagingError 原始异常已修 |
| 搜索 | 首页→Search→SearchResults，榜单墙 Discover 为搜索内页 | 历史/货架/空结果齐；无死键 |
| 详情播放 | 卡片→Detail→选集→Player；文件夹递归 | 暂无可播集/线路无地址有空状态；分享失败原静默吞掉已修；详情失败标题原含异常类名已修 |
| 直播 | 底栏 live，频道/收藏/最近/源管理四签 | 无源/无匹配/无节目单空状态齐；加载/导入/测源原始异常已修 |
| 短剧(导入源) | 底栏 drama，一键导入 PY | 无源/无收藏/无记录/分类空齐；图集保存失败原始异常已修 |
| 音乐 | 底栏 music，发现/榜单/曲库/我的，悬浮小圆框 | 暂无播放/歌词/榜单/歌单/音源齐；发现/搜索/加载更多原始异常已修 |
| 阅读 | 底栏 reading→Archive MainActivity | 原 startActivity 无兜底（失败静默崩/无反应）已修为错误弹窗；旧 ReadingWorkspace/Hub/SyncDialog 不可达（已知保留，AppNavigation 有注释），未动 |
| 设置 | 底栏 settings，Catalog 11 条全有处理（5 路由+6 inline） | 搜索无结果空状态齐；TG/网盘不在设置露出、经外观页打开（设置页脚有指引文案） |
| 导入 | 接口管理/快捷导入/分享 VIEW·SEND intent→PythonImportOverlay | 取消/失败/恢复文案齐；快捷导入音源/书源原始异常已修 |
| 推送 | 首页推送弹层五模式 | onOpenPlayer={} 死回调已删（播放由 PushPlayback.play 在 VM 内完成，opened 只收弹层） |
| 网盘 | 外观页→CloudPan 路由 | 登录/测试/退出/一键测试齐，未登录空状态齐 |
| TG | 外观页→Telegram 路由 | 添加/删除/加载错误走 tgErrorText；保存凭据原始异常已修 |
| 插件 | 设置→Plugins | 安装/启停/更新/试运行/卸载确认齐；原始异常已修；粘贴安装失败原会清掉输入已修（成功才清） |

## 本轮修复（11 文件，两树同步 diff0）
- ui/AppNavigation.kt：阅读启动兜底；记录恢复/回阅读原始异常→sanitize；删死回调传参。
- ui/push/PushPlaySheet.kt：删 onOpenPlayer 死参数。
- ui/detail/DetailScreen.kt：分享无应用时 Toast 反馈。
- ui/detail/DetailViewModel.kt、ui/home/HomeViewModel.kt：失败标题去类名、detail/pagingError→sanitize。
- ui/live/LiveScreen.kt、ui/music/MusicZoneScreen.kt、ui/telegram/TelegramScreen.kt、ui/drama/DramaGallery.kt：原始异常→sanitize。
- ui/settings/PluginManagerScreen.kt：原始异常→sanitize；install 返回成功与否，粘贴文本仅成功才清。
- ui/settings/QuickImportSection.kt：音源/书源导入原始异常→sanitize（去 javaClass.simpleName 上屏）。

## 未修/未验
- 不可达死代码：PlaybackKernelDialog（当前只有一个 exo 内核，解码与缓冲对话框可达；接上只会是假选择，未接）、LegacyHomeScreen、旧阅读三页。建议后续单独清理或标注，不在本轮删。
- 仍有原始 message 直出在低可见/不可达处：旧阅读页（ReadingSourcesScreen 等）、MusicSourceSection/LxPresetPicker、SubscriptionRepository 的 JAR 下载文案、PushPlayViewModel 种子导入。下一轮可同法 sanitize。
- 未编译、未打包、未真机验；仅静态括号平衡+精确替换断言。两树整体 diff 仍有并行线新文件 YzPageTransition.kt/YzPageMotionRulesTest.kt（非本线，未动）；本线 11 文件两树 cmp 一致。
