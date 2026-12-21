# 映舟交互与动效升级（39 深研·交互动效批，2026-12-19）

## 研究口径（成熟 App 做法）

- **Material Design 3 motion patterns**：层级前进/后退用 shared-axis X
  （滑行+淡入、方向表达层级，约 300ms）；顶层页签用 fade-through
  （无空间关系不滑行，淡入+轻缩放）；容器变换（卡→详情）关系最强
  但需双页保活；时长按面积/距离分档（已由设计系统批 YzMotion 令牌
  落地：short 50–200 / medium 250–400 / long 450–600，入场
  emphasized-decelerate、退场 emphasized-accelerate、关比开快）。
- **Apple HIG / Reduce Motion**：减少动效不是硬切，而是用溶解
  （短淡入）替代滑行/缩放，停装饰性循环动效，保留颜色/透明度
  这类不产生位移的信号；加载/进度等信息性动效保留但克制。
- **Android「移除动画」**把 animator duration scale 置 0，但 Compose
  动效不自动跟随，必须显式读（本仓既有口径：图片交叉淡入、
  YzPress 按压形变已按此处理，本批推广到转场/底栏/面板/循环脉冲）。
- **按压反馈**：手指挡住落点，纯涟漪等于无反馈；形变（缩放+微透）
  才是付费感来源（YzPress 已有分级口径，本批补覆盖缺口）。
- **列表动效**：keyed 列表用 animateItem 做入场/位移；流式到达的
  结果只淡入、不做 placement 位移动画，避免整表互相打架抖动；
  不做逐项 stagger（海报墙流式加载下是抖动与耗电，不是高级感）。

## 现状盘点（改前）

- 页面转场：**完全没有**。根页签与子页路由全是瞬时 if-else 硬切，
  进详情/返回/切底栏无空间关系信号——本批最大感知缺口。
- 按压：中央组件（YzChip/YzIconButton/YzGlassCard/设置行/选集/
  详情/播放面板）已有 yzPressScale/yzPressable；缺口在首页主卡
  VodCard（HomeThemeVodCard 两式）、搜索结果卡（纯涟漪）。
- 面板：ModalBottomSheet 普遍已用（M3 自带滑入+拖拽）；自定义
  抽屉/折叠/悬浮面板有动画但时长手写、且不理减少动效。
- 底栏：选中指示器/图标/按压弹簧已有，但不理减少动效。
- 循环动效：悬浮圆框播放脉冲、详情呼吸光晕、骨架呼吸、直播点
  均不理减少动效（本批处理装饰性的圆框脉冲；骨架/直播点是
  信息性指示，保留）。
- 列表：首页/收藏历史/精修首页已 animateItem；搜索结果 keyed
  但无入场。

## 本批落地（低风险高感知）

1. **页面转场** `ui/YzPageTransition.kt`（新）+ `AppNavigation.kt`：
   - push shared-axis X：右滑入 30dp+淡入，300ms（medium2）；
     pop 反向左滑入，250ms（medium1，返回更快落位）；
     切页签/回首页 fade-through：淡入+.98→1 轻缩放，250ms。
   - 方向在动作发生时定（push/pop/切页签/专区退出/导入回首页/
     返回键回首页全覆盖），新页挂载播一次。
   - 只做入场不保活旧页（双页转场要重构 ViewModel 生命周期与
     多播放器常驻，风险收益不成比例）；整页仅一层 graphicsLayer
     合成属性，不触发重排重绘。
   - **视频面排除**：播放页、短剧/直播/音乐专区不套转场
     （SurfaceView 黑闪/起播优先，enabled=false 时零包装直通）；
     冷启动首屏不播（启动感知优先）。
   - 减少动效：滑行/缩放全去，只留 100ms 短淡入。
   - 纯规则 `YzPageMotionRules` + 单测 `YzPageMotionRulesTest`
     （方向对称、页签不滑、减少动效无位移且更短、返回不慢于前进）。
2. **按压补齐**：HomeThemeVodCard 网格 .965/列表行 .985 改
   yzPressable；SearchResultCard 接 yzPressScale(.97) 与涟漪同源。
3. **搜索结果入场**：animateItem 只淡入（medium1）、placement/
   fadeOut 关闭；减少动效直接出现。
4. **底栏减少动效** `GlassBottomBar.kt`：指示器滑行、图标放大、
   按压回弹在关动画时 snap 落位，颜色淡入保留。
5. **面板规格化+减少动效**：ReaderSectionDrawer（抽屉滑入
   medium1/退 short4，关动画只淡入）、DanmakuSection 折叠卡
   （展开/收起走令牌、箭头旋转由瞬时跳变改为动画、关动画只
   淡入）、FloatingAudioOrb（面板缩放走令牌、关动画只淡入且
   播放脉冲停）、HomeScreen 筛选条 animateContentSize 走令牌、
   关动画 snap。

## 明确不做（及原因）

- 卡→详情 container transform / shared element：需导航双页保活
  与共享元素框架，属下一批架构活，不在本批低风险范围。
- ModalBottomSheet/Dialog 的减少动效：M3 组件无关闭入场动画的
  API，硬改要自绘 sheet，风险大于收益；系统关动画时其拖拽跟手
  本身是用户主动手势，保留。
- 列表逐项 stagger、海报墙入场编排：流式加载下抖动耗电。
- 收藏/历史行按压（LibraryScreen）：该文件正被续播线施工，
  本批避让，待其落定后按 .985 行项口径补。
- 详情呼吸光晕/骨架呼吸/直播脉冲点的减少动效：前者装饰性可停
  （下一批顺手），后两者信息性保留。

## 未验

- **未编译、未打包、未真机验**（按任务口径不打包不推送；本机
  无 JDK/Gradle 跑不动）。已做静态自查：括号平衡、import 用量、
  API 签名核对（animateItem/scaleIn/expandVertically 等规格参数
  类型推断）、逐文件 diff 审读。
- 真机重点验：①点卡进详情/返回的滑入方向与手感、切底栏淡入；
  ②播放页进入仍硬切无黑闪、起播不受影响；③系统开「移除动画」
  后转场只短淡入、底栏不滑、抽屉/面板不滑、圆框不脉冲；
  ④首页卡/搜索卡按压形变；⑤搜索流式出结果淡入不抖；
  ⑥低端机转场帧率（整页 alpha 层 250–300ms）。
- 两树 cloud-repo 与 push-staging/yingzhou 已同步 diff0
  （cloud-repo/scripts/__pycache__ 为既有未同步项，与本批无关）。
