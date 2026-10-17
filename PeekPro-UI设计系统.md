# PeekPro UI 设计系统 · 解包提取（权威蓝本）

> 来源：解包 PeekPro 1.5.7 APK → `assets/flutter_assets/assets/peek_home/*.rfwtxt`（16 个官方主题）
> 这份是**真实渲染代码**，比截图精确。阶段 2 重写 webhtv UI 时照此实现。

---

## 一、PeekPro 的页面结构（从 theme 提取的通用布局）

### 根容器 `PeekStickyGrid`（核心布局引擎）
```
Container(底色)
 └─ PeekStickyGrid(
      heroHeight      → 推荐轮播高度（有推荐=370，无=0 不占位）
      pinnedHeader    → 吸顶 Header（分类栏 + 筛选面板）
      sectionHeight   → 55
      crossAxisCount  → 网格列数（按 displayStyle 变化）
      childAspectRatio→ 卡片宽高比
      hero            → PeekCarousel 轮播（autoPlay 6000ms）
      pinnedHeader    → Header()
      sectionHeader   → SectionBar()
      empty           → 空状态（"NO SIGNAL"/"暂无内容"）
      children        → Item 列表
   )
```

### 三大区块
1. **Hero 轮播区**（`PeekCarousel`）—— 大图主视觉，自动轮播，viewportFraction 0.98，指示点
2. **吸顶 Header**（`Header`）—— 顶部 54 高：横向分类 Tab 栏 +（可选）筛选面板
3. **内容网格区** —— 按 `displayStyle` 切换布局

---

## 二、displayStyle 七种布局（PeekPro 核心特色）

| style | 列数 | 宽高比 | 卡片形态 |
|---|---|---|---|
| `grid` | gridColumns | 0.62 | Poster 海报卡 |
| `largeGrid` | largeGridColumns | 0.62 | 大图海报 |
| `banner` | bannerColumns | 1.15 | 横版 banner |
| `list` | 1 | wideListRatio | RowCard 左图右文 |
| `list2` | 1 | wideListRatio | RowCard |
| `textList` | 1 | textListRatio | TextOnly 纯文字行（带排名） |
| `card` | 1 | wideListRatio | RowCard |

→ 用户可切换（`showDisplayStylePicker` 事件），这是 PeekPro 区别于"OK影视"的关键。

---

## 三、卡片组件库（通用设计语言）

### Poster（海报卡）
- 圆角 borderRadius 5~14
- 底部渐变遮罩（`linear` 0x00000000→0xEE000000）
- 叠文字：名称（白，w800，14px）+ remarks（主题色，10px）
- 阴影 boxShadow

### RowCard（列表卡）
- 左图 118~130 宽 + 右文字（名称 w900 17px + remarks 10px）
- 圆角 + 细边框

### TextOnly（纯文字行，排行榜用）
- 排名数字（大号主题色 w900 20px）+ 名称 + remarks

### Chip / Tab（分类药丸）
- 圆角药丸（radius 12~17）
- 选中态：主题色填充 + 白字；未选中：半透明底 + 灰字
- `switch args.item.selected { true: ..., false: ... }`

### FilterOption（筛选选项）
- 圆角药丸，选中/未选中两态
- 横向滚动 `ListView(scrollDirection: horizontal)`
- 分组：`data.home.filters` → 每组一行 `FilterRow`

---

## 四、配色系统（从 16 主题提取）

| 主题 | 主色 | 底色 | 风格 |
|---|---|---|---|
| crimson_cinema 赤焰影院 | 0xFFE02020 红 | 0xFF080808 黑 | 黑红影院 |
| snow_glass 雪玻璃 | 0xFF75BDE8 蓝 | 0xFFF1F8FC 白 | 明亮毛玻璃 |
| aurora_prism 极光棱镜 | 渐变多色 | 深色 | 极光渐变 |
| midnight_rank 午夜排行 | 深蓝 | 深色 | 排行 |
| pixel_arcade 像素街机 | 霓虹 | 深色 | 像素 |
| vhs | 复古 | 深色 | 录像带 |
| terminal | 绿 | 黑 | 终端 |
| ink_minimal 水墨极简 | 黑白 | 白 | 极简 |

**通用规律**：深色底 + 单一高饱和主题色 + 半透明卡片 + 渐变遮罩。

---

## 五、事件系统（主题可触发的壳子功能）

```
openRecommend { index }        → 打开推荐位
selectType { typeId }          → 切换分类
selectFilter { key, value }    → 选择筛选值（二级分类核心）
showFilterPicker { key }       → 弹出筛选选择器
toggleFilters                  → 显示/隐藏筛选面板
showSourcePicker               → 切换站源
showApiConfigPicker            → 接口配置（导入 .py 源入口）
showDisplayStylePicker         → 切换布局
showCategoryPicker             → 分类选择器
openSearch                     → 搜索
openPush                       → 推送
openHistory                    → 历史
openFavorite                   → 收藏
refresh                        → 刷新
longPressItem { index }        → 长按条目
```

---

## 六、数据模型 `data.home`

```
data.home.source.name          → 当前站源名
data.home.totalLabel           → 总条数标签
data.home.hasRecommend         → 有无推荐
data.home.home.recommend[]     → 推荐位数据
data.home.classes[]            → 分类（typeId + typeName + selected）
data.home.hasFilters           → 有无筛选
data.home.filters[]            → 筛选分组（group.options[] 每个有 filterKey/value/name/selected）
data.home.items[]              → 内容条目（index/name/pic/remarks/rankLabel）
data.home.displayStyle         → 当前布局
data.home.gridColumns          → 网格列数
data.home.icons.*              → 图标（filter/api/search/push/history/favorite/layout/source/refresh/expand）
data.home.isLandscape          → 横竖屏
```

---

## 七、PeekPro 功能清单（解包 asset 目录反推）

| 功能 | 证据 |
|---|---|
| 视频播放 | media_kit + libmpv + libffmpeg |
| 小说/漫画/视频三端 | CSP 站点数据模型 |
| 导入 .py 源 | Chaquopy + drpy_patches + nodejs |
| 直播 | assets/images/live/ |
| 弹幕 | assets/images/danmaku/ + danmakuAdapter |
| 付费金币 | assets/images/paycoins/ |
| LV 等级 | assets/images/lv/ |
| WebHome 首页 | peek_home + SDK/lx_bridge.js |
| 主题实验室 | peek_home/theme_*.rfwtxt（16个） |
| 毛玻璃效果 | liquid_glass_widgets + shaders |
| 人脸/图像识别 | mediapipe + libdartcv（要砍掉的部分） |

---

## 八、技术栈（解包确认）

```
Flutter (Dart AOT)
├─ media_kit (libmpv)          → 播放
├─ liquid_glass_widgets        → 毛玻璃 UI
├─ Chaquopy (Python 3.11)      → .py 源引擎
├─ Node.js (nodejs-mobile)     → drpyS 服务端
├─ flutter_js + flutter_inappwebview → WebHome 首页
├─ mediapipe + libdartcv       → 图像识别（砍）
└─ 主题 DSL (rfwtxt)           → Remote Flutter Widgets 渲染器
```
