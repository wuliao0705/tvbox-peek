# PeekPro 功能键小功能全解 · 学透版（作者：无聊）

> 从 PeekPro 解包产物彻底挖出的「每个功能键背后的具体行为」+「多源引擎契约」。
> 这是 tvbox-peek 工程实现功能细节的权威蓝本，不是按钮名的罗列，而是**点下去之后会发生什么**。

---

## 一、首页顶部功能键 = 完整交互清单（DSL 事件 → 壳子行为）

PeekPro 首页顶部有一排 `TinyToolButton`（24×28 小按钮），每个对应一个 `event`。这是"功能键里的小功能"的核心——**按钮不是摆设，每个都打开一个具体面板/动作**。

| 事件名 | 按钮 | 竖屏显示 | 横屏显示 | 点击后的具体行为 |
|--------|------|:---:|:---:|------------------|
| `navigateBack` | 返回 | 视情况 | 视情况 | 返回上一级（只在 `canNavigateBack` 时出现） |
| `showCategoryPicker` | 分类展开 | ❌ | ✅ | 弹**全部分类选择器**（当分类很多 `hasManyClasses` 时） |
| `toggleFilters` | 筛选 | ✅ | ✅ | 展开/收起**筛选面板**（FilterPanel，横向多组 FilterRow） |
| `showDisplayStylePicker` | 布局 | ✅ | ✅ | 弹**7 种布局选择器**：grid/largeGrid/banner/list/list2/textList/card |
| `showSourcePicker` | 站源 | ❌ | ✅ | 弹**站源选择器**（切换当前影视源） |
| `showApiConfigPicker` | API配置 | ✅ | ✅ | 弹**接口配置面板**（换 API 地址/接口源） |
| `openSearch` | 搜索 | ✅ | ✅ | 打开**搜索页**（输入关键词 → 聚合搜索） |
| `openPush` | 推送 | ✅ | ✅ | 打开**推送管理**（web_push 订阅/推送记录） |
| `openHistory` | 历史 | ✅ | ✅ | 打开**观看历史**页 |
| `openFavorite` | 收藏 | ✅ | ✅ | 打开**收藏夹**页 |
| `refresh` | 刷新 | ✅ | ✅ | 重新加载当前源列表 |

### 关键设计规律
1. **竖屏精简、横屏全量**：竖屏 `SectionActionsCompact` 只放 7 个（筛选/布局/API/搜索/推送/历史/收藏/刷新中选核心），横屏 `SectionActionsWide` 多出「分类展开」和「站源」两个。
2. **按钮宽度自适应**：竖屏容器宽 214px，横屏 312px，横屏能塞更多按钮。
3. **左侧是"站源名 + 总数"**：点站源名也能切源（`SectionTitleSource` → `showSourcePicker`），副标题显示 `"N 部内容 · 点击站源名切换站源"`。

### 内容卡片的交互事件
| 事件 | 触发 | 行为 |
|------|------|------|
| `openRecommend` | 点 Hero 轮播 | 打开推荐详情 |
| `openItem` | 点卡片 | 打开详情页 |
| `longPressItem` | 长按卡片 | 弹出快捷菜单（收藏/分享等） |
| `selectType` | 点分类药丸 | 切换到该分类 |
| `selectFilter` | 点筛选选项 | 按筛选条件重新加载列表 |

---

## 二、筛选面板（FilterPanel）细节

- 每个筛选组是一个 `FilterRow`（横向滚动 ListView），组名 = `filterKey`。
- 每组有 `canExpand`：可展开时，右侧多一个「展开」按钮 → `showFilterPicker` 弹全屏筛选选择器。
- 筛选选项选中态：**下划线式**（`selected` 时加边框 + 高亮色 + w700 字重）。
- 数据结构：`data.home.filters = [{ key, name, options: [{filterKey, value, name, selected}] }]`
- 面板高度 `filterPanelHeight` 动态计算，超出可滚动。

---

## 三、7 种显示布局（displayStyle）精确参数

| 布局 | crossAxisCount | childAspectRatio | 说明 |
|------|:---:|:---:|------|
| `grid` | `gridColumns`(默认3) | 0.58 | 竖版海报网格（默认） |
| `largeGrid` | `largeGridColumns` | 0.58 | 大图网格（列数更少） |
| `banner` | `bannerColumns` | 1.25 | 横版横幅卡 |
| `list` | 1 | `wideListRatio` | 图文列表（左图右文） |
| `list2` | 1 | `wideListRatio` | 图文列表变体 |
| `textList` | 1 | `textListRatio` | 纯文字榜单（带 rankLabel 排名） |
| `card` | 1 | `wideListRatio` | 宽卡片 |

- 每种布局对应一个卡片 widget：`grid→NeonPoster`、`list/list2→NeonListRow`、`textList→NeonTextRow`、`banner/card→NeonWideCard`。
- **这是 PeekPro 最大的差异化卖点**：用户一个按钮切换 7 种视图，TVBox 壳子基本没有。

---

## 四、Hero 轮播（PeekCarousel）细节

- `autoPlay: true`，`interval: 4200ms`（4.2秒轮播）。
- `viewportFraction: 0.94`（露出下一张 6% 边缘，引导滑动）。
- 指示器：`activeColor` 高亮 + `inactiveColor` 半透明。
- 内容：图片 + 渐变遮罩（透明→深色）+ 标题 + 元信息（remarks/year/typeName）。
- `hasRecommend` 控制是否显示；无推荐时 heroHeight=0。

---

## 五、多源引擎契约（PeekPro 最硬核的部分）

### 5.1 源类型编码（config.php 的 `type` 字段）
| type | 引擎 | 说明 |
|:---:|------|------|
| 3 | Python | py 源（TVBox 标准） |
| 4 | PHP | php 源（PeekPro 特色，`spider.php` 引擎） |
| 其他 | JS/drpy | drpy-node 源（`drpy_patches/` 兼容层） |
| 音乐 | LX Music | `lx_bridge.js` QuickJS 桥接（听歌源） |

### 5.2 站点配置字段（config.php 输出）
```json
{
  "key": "php_站点名",
  "name": "站点名(PHP)",
  "type": 4,
  "api": "http://host/站点名.php",
  "searchable": 1,
  "quickSearch": 1,
  "changeable": 0
}
```
- `config.php` 自动扫描同目录 `*.php` 生成站点列表（排除 index/spider/example/test/batch）。
- 若存在 `drpy-node/index.json`，则**合并**：php 站点替换掉原 sites，drpy 站点保留。

### 5.3 PHP 源标准接口（example_t4.php 契约）
| 参数 | 接口 | 返回 |
|------|------|------|
| `filter` | 首页分类 | `{class:[{type_id,type_name}], filters:{type_id:[{key,name,value:[{n,v}]}]}}` |
| `ac=detail` + `t` | 分类列表 | `{page,pagecount,limit,total,list:[{vod_id,vod_name,vod_pic,vod_remarks,vod_year}]}` |
| `ac=detail` + `ids` | 详情 | `{list:[{vod_id,vod_name,...,vod_play_from,vod_play_url}]}` |
| `wd` | 搜索 | `{page,pagecount,list:[...]}` |
| `flag`+`play` | 播放解析 | 播放地址 |
| `ext` | 扩展参数 | Base64 编码的 JSON，`base64_decode` 后 `json_decode` |

- **多线路格式**：`vod_play_from = "线路一$$$线路二$$$线路三"`，`vod_play_url` 各线路用 `$$$` 分隔，集数用 `#`，单集 `集名$地址`。**与 TVBox 完全一致**。

### 5.4 JS 爬虫框架（cat.js）
- 混淆压缩的 TVBox js 源运行时，暴露 `getName`/`init` 等标准接口。
- 配套 `cheerio.min.js`（DOM 解析）+ `crypto-js.js`（加解密）+ `html_parser_lite.js`（轻量 HTML 解析）。

### 5.5 LX Music 桥接（lx_bridge.js）
- 为 flutter_js（QuickJS）打 **Buffer/crypto/zlib/iconv polyfill**。
- 提供 `decodeName`/`formatPlayTime`/`dateFormat` 等音乐源工具函数。
- 证明 PeekPro 支持**音乐/听歌源**，不只是影视。

---

## 六、16 主题设计令牌速查表

| 主题 | 主色 | 主字重 | 风格关键词 |
|------|------|:---:|------|
| aurora_prism | `0xFF69F1FF` 青 | w900 | 极光棱镜，霓虹青 |
| bubble | 白 | w900 | 气泡玻璃拟态 |
| cloud_archive | `0xFFE9D7AA` 米金 | w900 | 云档案，复古纸感 |
| crimson_cinema | 白+红 | w800 | 深红影院 |
| editorial | `0xFFB22C38` 红 | w900 | 杂志编辑风 |
| horizontal_gallery | `0xFFEECA7A` 金 | w800 | 横向画廊 |
| immersive_palette | 白 | w700 | 沉浸光影（默认，取色 Hero） |
| ink_minimal | `0xFF111111` 墨 | w700 | 水墨极简 |
| midnight_rank | 白 | w900 | 午夜榜单 |
| pixel_arcade | `0xFFFFE44D` 黄 | w900 | 像素街机 |
| snow_glass | 白 | w700 | 雪玻璃 |
| sunlit_gallery | 白 | w900 | 阳光画廊 |
| terminal | `0xFF57FF7A` 绿 | w700 | 终端绿 |
| vhs | `0xFFE0A44B` 棕 | w800 | VHS 录像带复古 |

**共性**：深色底（近黑 `0xFF0A0A0A`~`0xFF111111`）+ 单一高饱和主色 + w700~w900 粗字重 + 大圆角（12~22px）。

---

## 七、应用到 tvbox-peek 的落点

1. **底部导航**：首页 / 实验室 / 设置（3 项，PeekPro 框架层确认）。
2. **首页顶部功能键**：按 PeekPro 的 11 个事件清单实现（搜索/收藏/历史/推送/站源/筛选/布局/API/刷新/分类展开/返回）。
3. **7 种布局切换**：实验室里放「显示布局」实验项，做 grid/list/textList 至少 3 种起步。
4. **筛选面板**：分类页顶部 FilterRow 横向滚动 + 展开按钮。
5. **多源引擎**：优先实现 py 源（已有 TVBox 壳基础），PHP 源和 JS 源作为实验室扩展。
6. **主题系统**：实验室里做主题色选择（参考 14 主题主色）+ 至少 3 个预设主题。

---

*PeekPro 学习成果 · 作者：无聊*
