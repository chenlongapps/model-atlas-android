# 仓库协作指南

## 开始任务

先读[文档索引](docs/README.md)，再按任务查阅专题。修改前必读的文档如下。

| 改动范围 | 必读文档 |
| --- | --- |
| 结构、状态、数据流、导航 | [架构说明](docs/architecture.md) |
| 数据接入、字段映射、计价 | [Atlas 契约](docs/atlas-data.md)、[数据源说明](docs/data-source.md) |
| AI 助手 | [请求契约](docs/llm-api.md)、[聊天与配置存储](docs/chat.md) |
| 界面、动画、交互 | 按本文的 [UI 修改](#ui-修改)流程执行 |

Kotlin 源码位于 `app/src/main/java/io/github/chenlongapps/modelatlas/`，入口为 `MainActivity` → `ModelAtlasTheme` → `ModelAtlasApp`。

文档用中文，区分当前实现、规划和实际验证。每项规则只在一个专题维护，随实现同步更新。未完成事项记入 [TODO.md](TODO.md)。

## 工程约束

- **版本兼容性**　1.0.0 正式发布前，无需兼容应用的历史版本。可直接调整数据库结构、存储格式、内部接口和数据模型，无需为旧版本保留兼容分支或迁移逻辑。以 1.0.0 为向后兼容的起点。
- 单模块 `:app`，使用 `./gradlew`。Gradle Daemon 用 **JDK 25**，Java 源码和目标版本为 **17**，compileSdk 和 targetSdk 为 **37**，minSdk 为 **33**。
- 插件和依赖版本集中在 `gradle/libs.versions.toml`。AGP 9 内置 Kotlin，禁止添加 `org.jetbrains.kotlin.android`。
- Hilt 和 Room3 用 KSP，禁用 kapt。使用 `androidx.room3` 和 `@ColumnTypeConverter`／`@ColumnTypeConverters`，不用 Room2 包名和注解。不另建重复测试数据库或 Room `kspTest`。
- Release 优化用 `app/build.gradle.kts` 的 `optimization` DSL。R8 规则放在 `app/src/main/keepRules/*.keep`，不新建 `proguard-rules.pro`。
- Debug 功能用 `src/debug/` 和 `src/release/` 同名入口隔离，专用资源仅放 `src/debug/res/`。禁止用 `BuildConfig.DEBUG` 替代打包隔离。

## 开发边界

- **分层**　DTO、Entity／本地 JSON 与应用模型分离。Route 获取 ViewModel 并按生命周期收集状态。`Screen(uiState, callbacks)` 不依赖注入，可预览、可独立测试。
- **数据来源**　规范模型、评测和中文来自 Atlas，服务商和价格来自 Models.dev。仅按显式 `canonical_model_id` 关联，规范模型和服务字段不互补，不推算缺失值。区分 null、false、零和空集合。
- **快照**　目录、成绩、定义和发布状态在同一事务提交。远端替换不动收藏，后台写库不得自动改变当前列表的[展示快照](docs/architecture.md#数据与状态流转)。
- **迁移**　从 1.0.0 及后续版本升级时，按[本地数据](docs/local-data.md)显式迁移并保留用户数据，禁止破坏性重建或清数据。所有版本修改列时都要同步导出 Schema，检查 Debug 字段白名单和校验逻辑。
- **导航**　助手使用独立的 Navigation 3 路由，不进主 Pager。详情、榜单和设置子页保留在 Main 外壳。局部改动不得附带迁移导航或改写共享转场。
- **AI 存储**　配置用独立 DataStore 和 Keystore 加密，读写失败不自动覆盖。凭据不得进入日志、SavedState 或备份。运行时不读 `local.properties`。会话和聊天草稿仅存本机，配置草稿仅留内存。
- **AI 请求**　禁止自动重发付费请求、重定向或重放 POST。

## UI 修改

1. 先读[全局设计规范](docs/Design.md)和[目标页面约束](docs/page-design.md)，再检查 `ui/theme/Theme.kt`、目标实现和同类组件。涉及展示字段时查[页面字段](docs/page-information.md)，修改共享组件前检查所有调用方。主题改动还要检查 `app/src/main/res/` 下的 `values/themes.xml` 和 `values-night/themes.xml`。
2. 优先复用 Material 3 Expressive、项目组件和 `ModelAtlasTheme`。按功能选布局，按[间距与尺寸](docs/Design.md#间距与尺寸)选用 `Spacing`、`Dimensions` 和 `Layout`。组件与骨架保持相同的内容边界和布局节奏，专用尺寸留在组件内。勿随意新增颜色、圆角或视觉风格，勿改动无关页面或全局外观。
3. 优先在规范内解决差异。确需例外时，**实现前**说明冲突、理由和影响范围。仅在设计体系变更获明确确认后修改全局原则，禁止事后改规范迁就实现。页面规则只写入对应章节，不抄录开发流水或主题令牌数值。
4. 完成后复查规范、组件一致性和复用机会。按影响验证浅色、深色、动态色、自定义色，窄屏、宽屏、大字号、RTL，触摸区、换行、键盘和读屏，以及加载、空、失败和正常状态。

### 文案与信息披露

- 突出数据、状态和操作。用自然短句，省去无意义的副标题、重复提醒、预防性辩解和无关免责声明。
- 仅在省略说明可能引起实质性误解、误操作或风险时提示。复杂规则、技术细节和次要限制放入信息弹窗、帮助页或可展开区域。
- 保留法定信息、安全警告、关键数据口径和影响决策的说明，明确必要的不确定性。

## 构建与验证

每轮修改后，**先审查暂存、未暂存和相关新增文件，再按受影响的行为和调用方[选测](docs/testing.md)**。

- 纯文档只做静态检查。代码默认只跑相关 JVM 测试，不启动模拟器。涉及 UI、导航、数据库或系统行为时补对应的 Instrumentation。
- 同轮设备用例合并执行，优先复用就绪设备、匹配的 APK 和已有安装。保留 Gradle Daemon 和缓存。日常验证不执行 `clean`、清数据、卸载或重建模拟器，不默认调用付费 API。
- 仅重大架构调整、发布前或明确要求时做完整回归。优先补足受影响范围，不因耗时删减必要测试。
- 核对实际执行的类、方法和结果。交付时说明测试范围、通过／失败／跳过数及未验证项。
