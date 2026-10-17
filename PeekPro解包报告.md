# PeekPro 完整解包报告 · 功能清单与三端支持

> 作者：无聊 | 2026-10-18 | 解包对象 PeekPro 1.5.7 (104MB)

## 一、技术栈全景（lib/arm64-v8a 实测）

### 播放内核（4 个）
| so | 大小 | 作用 |
|---|---|---|
| libmpv.so | 11.8M | MPV 播放器（主内核） |
| libmdk.so | 1.9M | MDK 播放中间层 |
| libffmpeg.so + libavcodec/libavutil/libswscale/libswresample/libass | ~15M | FFmpeg 全家桶 |
| libgdx.so | - | GDX 图形 |
| media3ext | - | ExoPlayer media3 扩展 |

### 源引擎（3 个）
| so | 大小 | 作用 |
|---|---|---|
| libnode.so | 47M | Node.js（跑 drpyS 服务端） |
| libpython3.11.so | - | Python 3.11（Chaquopy，跑 .py 源） |
| libchaquopy_java.so | - | Chaquopy Java 桥 |
| QuickJS | - | 轻量 JS |

### 其他功能模块（可砍）
| so | 大小 | 作用 | 是否要 |
|---|---|---|---|
| libdartcv.so | 10M | OpenCV（人脸/图像识别） | ❌ 不要 |
| Maxima | 几十M | 数学符号计算引擎 | ❌ 不要 |
| lx-music 落雪 | - | 音乐源（听歌） | ❓ |
| WebHome 引擎 | - | 自定义首页 | ❓ |

## 二、三端支持机制（关键）

PeekPro 的"视频/小说/漫画"三端，不是三个独立 App，而是**统一通过 CSP 站点类型区分**：

- **视频**：标准 TVBox Spider，`vod_play_url` 出播放地址
- **小说**：Spider 里 `novel://` 协议，读全文字内容
- **漫画**：Spider 里图片流，按图集加载

底层都是 **csp_Spider 基类**（webhtv 的 `chaquo/.../base/spider.py` 完全同款），靠**站点的 type 声明 + 内容字段**区分三端。所以只要源引擎支持，三端天然支持。

## 三、底部导航栏（PeekPro 框架层，非主题层）

从 libapp.so 挖到的线索 + 主题 DSL 印证，PeekPro 底部导航约 4-5 个 Tab（框架固定，主题改不了）：
1. **首页**（Home，PeekStickyGrid 布局）
2. **分类/发现**
3. **搜索**
4. **我的/设置**（含实验室、主题、源管理）

（确切 Tab 数需真机确认，但从 Flutter Scaffold 结构推断为 4-5 个）

## 四、好用功能清单（从解包提取）

1. **PeekThemeInspector** — 主题检查器，运行时解析 .rfwtxt 并渲染（实验室核心）
2. **7 种显示布局** — grid/largeGrid/banner/list/textList/card 等
3. **16+ 内置主题** — 黑红影院/雪玻璃/极光棱镜/像素街机/VHS/终端...
4. **Hero 自动轮播** — 大图 + 渐变遮罩 + 大标题
5. **分类药丸栏** — 横向滚动 + 吸顶 + 选中态主题色
6. **二级分类筛选面板** — 点筛选展开，横向选项组
7. **多源聚合** — `__cs_sources_` 站源管理
8. **本地代理 localProxy** — 防盗链图片/流
9. **历史/收藏** — addFavorite 等
10. **音乐源** — lx-music（落雪）听歌

## 五、砍掉清单（你的"不需要"）

- ❌ 人脸识别（libdartcv 10M + mediapipe）
- ❌ 数学引擎 Maxima（几十M）
- ❓ 音乐源 lx-music
- ❓ 直播
- ❓ 弹幕

署名：无聊
