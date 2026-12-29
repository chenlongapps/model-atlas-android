# 全局 UI/UX 设计规范

这是 ModelAtlas Android 的全局设计契约。具体页面的布局和交互见[页面设计约束](page-design.md)，显示字段见[页面字段](page-information.md)，状态与导航机制见[架构](architecture.md)。UI 变更按[仓库协作流程](../AGENTS.md#ui-修改)执行。

## 设计理念

**Material 3 Expressive + 现代极简主义 + 局部液态玻璃（Liquid Glass）**。悬浮导航、顶部操作、吸顶选择器和助手输入栏可用玻璃区分操作层与滚动内容。正文与数据卡片保留实体表面。相同采样区域共用背景，玻璃不采样自身；无法使用实时效果时回退到不透明的主题容器色。

- 简洁、现代、克制。先让内容、状态和主要操作清楚可见，再考虑装饰。完整信息优先于固定高度和强制单行；说明按需披露，文案见[文案与信息披露](../AGENTS.md#文案与信息披露)。
- 决策顺序：Android 平台与无障碍要求 → Material 3 Expressive 语义 → 本契约 → 项目已有组件和惯例 → 外部示例。保留项目已有且符合平台语义的设计。

## 视觉语言与 Token

- **色彩**：按角色使用 `MaterialTheme.colorScheme`，让强调色服务于操作或信息层级。配对检查前景与背景的对比度，不仅靠颜色传达意义，不照截图取色。
- **字体与层级**：用 `MaterialTheme.typography` 区分标题、正文和辅助信息。通过字号、字重与位置突出重点，不用过多强调样式。
- **间距与容器**：用留白表达分组，页面、卡片和组件按[间距与尺寸](#间距与尺寸)对齐。容器只用于确实需要分隔、承载操作或浮于正文之上的内容；普通容器用 `MaterialTheme.shapes`，有明确功能或品牌用途时才用专用形状。不用叠加卡片、阴影、渐变或描边来填补层级。
- **图标与品牌**：同义操作复用已有图标；图标入口要有可读名称。品牌 Logo 保留原色、比例和既定底座，不随主题染色。
- **动画与反馈**：动效用于说明状态变化、操作结果或空间关系；遵循系统动画倍率和减少动态效果的设置。反馈应就地、可感知，非阻断状态不要打断阅读；禁用动画时仍能理解和完成操作。
- **事实来源**：[`ModelAtlasTheme` / `Theme.kt`](../app/src/main/java/io/github/chenlongapps/modelatlas/ui/theme/Theme.kt) 使用 `MaterialExpressiveTheme`，沿用其默认 Expressive 动效方案，统一提供项目配色、字型与形状。文档引用 Token 名称，不抄录数值。

## 间距与尺寸

- **网格与等级**。采用 4 dp 基础网格和 8 dp 主网格。基础间距等级在 [`Spacing.kt`](../app/src/main/java/io/github/chenlongapps/modelatlas/ui/theme/Spacing.kt) 定义。选值时先看内容关系，同类间距使用同一语义令牌。
- **页面与容器**。正文横向边界用 `PageGutter`，主页面顶部用 `PageTop`，标题轻微内收用 `PageHeadingInset`。卡片之间用 `CardGap`，独立模块之间用 `SectionGap`；按内容密度使用 `CardPadding`、`CompactCardPadding` 或 `RoomyCardPadding`。标签与正文、相邻控件、相关小组依次使用 `TextGap`、`ComponentGap`、`RelatedGroupGap`。
- **共用布局**。[`Layout.kt`](../app/src/main/java/io/github/chenlongapps/modelatlas/ui/theme/Layout.kt) 定义可直接复用的组合边距。目录卡片与骨架共用卡片内边距、组间距和徽标度量；骨架的占位宽度可随内容类型选取，真实内容按实际文本换行。系统安全区、IME 和悬浮栏高度按窗口与实测结果处理。
- **尺寸与可达性**。[`Dimensions.kt`](../app/src/main/java/io/github/chenlongapps/modelatlas/ui/theme/Dimensions.kt) 管理图标、触摸区、表单和面板尺寸。视觉图标与触摸区分别选值，用最小高度给换行留出空间。布局的宽度判断和实际摆放共用间距，保留对 RTL 和字号缩放的适配。
- **局部例外**。光学对齐、边框、玻璃材质、转场几何、图表和内容断点可以使用局部尺寸。需要说明时在组件附近记录用途；数字相同但用途不同的尺寸独立管理。

## 组件复用

- 优先用 Material 3 Expressive 组件或项目中已符合其语义的组件；相同功能保持视觉、状态和交互一致，不另造同义组件。
- 复用的是主题、组件和交互惯例，不是整页模板。按任务选择最清楚的布局，不强制套用卡片或固定页面结构。

## 适配与无障碍

- 支持浅色、深色、动态色和自定义配色。按可用空间、实际内容与字体缩放换行、重排或滚动，不为统一而缩字、裁切重要内容或压缩触摸区。
- 可交互触摸区域通常至少 **48 × 48 dp**。支持键盘焦点与操作、TalkBack、RTL 和系统返回；关键手势提供等效操作，浮层和系统栏不得遮挡操作或重要内容。
