# PeekPro 式 UI 设计规范（工程基准）

> 作者：无聊 ｜ 来源：从 PeekPro 79 个 .rfwtxt 主题文件反推的 UI 设计语言
> 目标：复刻 PeekPro 的现代流媒体审美，明确区别于 OK 影视等传统电视盒 UI

---

## 一、核心设计语言（一句话）

**现代流媒体 App 风**（Netflix / YouTube / Spotify / 抖音 / Instagram），不是传统电视盒格子列表。

| 维度 | PeekPro 式 | OK 影视式（要避免） |
|------|-----------|-------------------|
| 首页 | Hero 大图轮播 + 横向滑动分类 | 平铺格子列表 |
| 卡片 | 圆角 + 柔和阴影 + 渐变遮罩 | 直角方片 |
| 配色 | 深色底 + 单一高饱和主题色 | 花哨多彩 |
| 标签 | 药丸 pill badge | 纯文字 |
| 排版 | 大标题 + 层级分明 | 密集小字 |
| 交互 | 横向滑动 + 堆叠轮播 | 上下翻页 |

---

## 二、配色方案（从主题提取的真实色值）

### 默认深色底（几乎所有主题）
- 背景最深：`0xFF121212` / `0xFF141414` / `0xFF0A0A0A`
- 卡片面：`0xFF212121`
- 文字主色：`0xFFF2F2F2`
- 文字次要：`0xFF888888` / `0xFF666666`

### 主题色（单色高饱和，一主题一主色）
| 主题 | 主色 | 辅助 |
|------|------|------|
| Netflix | `0xFFE50914` 红 | `0xFFB81D24` |
| Spotify | `0xFF1DB954` 绿 | `0xFF1ED760` |
| Instagram | `0xFFE1306C` 粉 | `0xFFF77737` / `0xFFC13584` |
| 抖音 | `0xFF25F4EE` 青 | `0xFFFE2C55` 红 |
| B站弹幕 | `0xFFFB7299` 粉 | `0xFF00AEDC` 蓝 |
| 极光玻璃 | `0xFF00D4AA` 绿 | `0xFF7B2FFF` 紫 |

### 玻璃拟态（aurora-glass / forward极简）
- 半透明卡片 + backdrop blur + 渐变边框

---

## 三、布局结构（从 netflix-horizontal 提取）

### 首页 = 三段式
1. **Hero 推荐区**（顶部）
   - Stack 堆叠轮播大图
   - 底部渐变遮罩（`0x00000000 → 0xE6141414`）
   - 左上角类型药丸标签 + 大标题
   - 顶部主题色装饰条（4px 高，渐变）

2. **横向滑动分类栏**（RecommendToolbar）
   - 药丸/胶囊样式分类项
   - 支持源切换按钮

3. **内容网格**
   - 2~6 列自适应（`gridColumns`）
   - 卡片 aspectRatio 0.56~0.70
   - 圆角 4~16px + 双层阴影

---

## 四、卡片规范

```
卡片 = ClipRRect(圆角 4~16)
  └─ Stack
      ├─ T4Image(封面图，撑满)
      ├─ 渐变遮罩(底部深色，放标题)
      ├─ 类型药丸标签(左上，主题色)
      └─ 标题文字(底部，白/浅色)
阴影: boxShadow 双层
  {color:0x66000000, blur:28, offset:(0,16), spread:1}
  {color:0x44000000, blur:18, offset:(0,5)}
```

---

## 五、核心组件清单（从 DSL import 提取）

- `core.widgets` 基础组件：Container/Column/Row/Stack/Text/Image/GestureDetector/ClipRRect/AspectRatio/Padding/Align/Switch
- `peek.home` 首页组件：HeroPoster / RecommendToolbar / 分类药丸 / 源切换
- 事件：`openRecommend`(打开推荐) / `openDetail`(详情) / `openSearch`(搜索) / `switchSource`(切源)
- 数据绑定：`args.item.pic`(封面) / `args.item.name`(标题) / `args.item.typeName`(类型) / `data.home.gridColumns`(列数)

---

## 六、主题系统（实验室功能）

- 主题文件 = `.rfwtxt` 文本，Remote Flutter Widgets DSL
- 79 个现成主题，6.7 万行
- 用户可自行添加主题文件 → 实验室功能导入
- 主题即声明式 UI，宿主 App 用渲染器解析执行

---

## 七、应用到我们的工程

我们的 TVBox 壳要复刻这套 UI：
1. 首页 Hero 大图轮播 + 横向分类栏
2. 深色底 + 主题色（可切换）
3. 圆角卡片 + 阴影 + 药丸标签
4. 支持 .rfwtxt 主题导入（实验室功能）
5. 二级分类 = 横向筛选药丸栏（不是下拉菜单）
