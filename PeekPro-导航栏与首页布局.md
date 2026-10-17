# PeekPro 导航栏 & 首页布局 · 完整实现蓝本

> 来源：`theme_immersive_palette.rfwtxt`（PeekPro 默认主题「沉浸光影」）+ 其余 15 主题交叉印证
> 这是阶段 2 重写 webhtv UI 的**逐像素实现依据**。

---

## 一、导航栏（SectionBar）完整按键清单

PeekPro 的导航栏分**竖屏（Compact）**和**横屏（Wide）**两套，按钮用毛玻璃图标（`PeekGlass` + MaterialIcons，26×26 圆角 13）。

### 竖屏 Compact（手机默认，空间小，按钮精简）

| 按钮 | 图标 | 事件 | 功能 |
|---|---|---|---|
| 站源名（左侧大标题） | — | showSourcePicker | 点击标题切换站源 |
| 筛选 | filter | toggleFilters | 显示/隐藏二级筛选面板 |
| 接口 | api | showApiConfigPicker | **导入 .py 源 / 配置接口** |
| 搜索 | search | openSearch | 搜索 |
| 推送 | push | openPush | 推送链接（远程订阅） |
| 历史 | history | openHistory | 历史记录 |
| 收藏 | favorite | openFavorite | 收藏夹 |
| 布局 | layout | showDisplayStylePicker | **切换 7 种显示布局** |
| 刷新 | refresh | refresh | 刷新当前列表 |

### 横屏 Wide（按钮更全，多出「分类展开」和「站源」）

| 按钮 | 事件 | 功能 |
|---|---|---|
| 分类展开 | showCategoryPicker | 分类过多时的分类选择器 |
| 筛选 | toggleFilters | 二级筛选 |
| 布局 | showDisplayStylePicker | 7 种布局 |
| 站源 | showSourcePicker | 换源 |
| 接口 | showApiConfigPicker | 导入 .py 源 |
| 搜索 | openSearch | 搜索 |
| 推送 | openPush | 推送 |
| 历史 | openHistory | 历史 |
| 收藏 | openFavorite | 收藏 |
| 刷新 | refresh | 刷新 |

### 左侧标题区
- 主标题：当前**站源名**（白 19px w900，带阴影）
- 副标题：`"<总条数> 部内容 · 点击站源名切换站源"`（半透明白 10px）

---

## 二、首页整体布局（垂直结构，从上到下）

```
┌────────────────────────────────────────┐
│ ① Hero 轮播区（PeekCarousel）          │  ← 大图主视觉，自动轮播 6000ms
│    - 海报/Logo 大图 + 渐变遮罩          │
│    - 年份/类型 药丸徽章 + 大标题(28px)   │
│    - remarks 简介(最多3行)              │
│    - 底部指示点 + 0.98 视口比例          │
├────────────────────────────────────────┤
│ ② 分类药丸栏（CategoryHeader，54高）    │  ← 吸顶，横向滚动
│    - 圆角22 毛玻璃容器                  │
│    - 分类药丸 CategoryChip（30高）      │
│    - 选中态：白底深字 / 未选中：透明底白字│
├────────────────────────────────────────┤
│ ③ 二级筛选面板（showFilters 时展开）     │  ← 二级分类核心
│    - 圆角18 毛玻璃容器                  │
│    - 每组一行 FilterRow：FilterLabel +   │
│      FilterOption 药丸横向滚动           │
│    - 选项可展开（canExpand → 弹出选择器）│
├────────────────────────────────────────┤
│ ④ 导航栏 SectionBar                    │  ← 站源名 + 右侧按钮组
├────────────────────────────────────────┤
│ ⑤ 内容网格区（7 种布局切换）            │
│    grid / largeGrid / banner / list /   │
│    list2 / textList / card              │
└────────────────────────────────────────┘
```

---

## 三、卡片组件（4 种核心卡片）

| 卡片 | 形态 | 关键参数 |
|---|---|---|
| **PosterCard** | 海报卡（网格） | 圆角18，封面+年份角标+remarks，底部标题12px w800 |
| **FeatureBanner** | 横版 banner | 圆角22，左→右渐变遮罩，TypeBadge+20px大标题 |
| **ListCard** | 左图右文 | 图112宽+标题16px+remarks，右侧 open 图标 |
| **CompactCard** | 排行紧凑卡 | 图82宽+rankLabel排名数字16px w900+标题 |

---

## 四、配色与材质（PeekPro 签名风格）

- **底色**：深色 0xFF080808 ~ 0xFF111418
- **毛玻璃**：`PeekGlass`（blur 14~18，tintColor 半透明白 0x1A~0x20FFFFFF，borderColor 0x18FFFFFF）
- **主色**：单一高饱和（默认红 0xFFE02020，可选蓝/绿/霓虹等 16 主题）
- **文字**：主白 0xFFFFFFFF w800/w900，次要半透明白 0xAF~0xEBFFFFFF
- **阴影**：柔和投影 + 文字阴影（黑 0xAA 模糊12）
- **圆角**：卡片 18~22，药丸 12~18，图标按钮 12~13

---

## 五、核心交互事件（主题→壳子的桥）

```
openRecommend / openItem / longPressItem     → 打开/长按条目
selectType {typeId}                          → 切分类
selectFilter {key,value}                     → 选二级筛选
toggleFilters / showFilterPicker {key}       → 筛选面板
showSourcePicker / showApiConfigPicker       → 换源/导接口(.py)
showDisplayStylePicker                       → 7 种布局切换
showCategoryPicker                           → 分类选择器
openSearch / openPush / openHistory / openFavorite → 搜索/推送/历史/收藏
refresh                                      → 刷新
```

---

## 六、7 种显示布局（displayStyle，PeekPro 差异化核心）

| style | 列数 | 宽高比 | 卡片 |
|---|---|---|---|
| grid | gridColumns | 0.62 | PosterCard |
| largeGrid | largeGridColumns | 0.62 | PosterCard |
| banner | bannerColumns | 1.15 | FeatureBanner |
| list | 1 | wideListRatio | ListCard |
| list2 | 1 | wideListRatio | ListCard |
| textList | 1 | textListRatio | 纯文字排行 |
| card | 1 | wideListRatio | ListCard |

---

## 七、数据契约 `data.home`（后端→前端要吐的字段）

```json
{
  "source": {"name": "站源名"},
  "totalLabel": "1234",
  "hasRecommend": true,
  "recommend": [{"index","name","pic","remarks","year","typeName","titleLogo"}],
  "classes": [{"typeId","typeName","selected"}],
  "hasFilters": true,
  "showFilters": false,
  "filters": [{"key","name","canExpand","options":[{"filterKey","value","name","selected"}]}],
  "items": [{"index","name","pic","remarks","year","typeName","rankLabel"}],
  "displayStyle": "grid",
  "gridColumns": 3,
  "icons": {"filter","api","search","push","history","favorite","layout","source","refresh","expand","open"},
  "isLandscape": false,
  "immersiveFilterPanelHeight": 80
}
```
