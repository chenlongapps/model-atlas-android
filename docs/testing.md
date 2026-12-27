# 分级测试

## 从 Diff 选测试

1. 用 `git status --short --untracked-files=all` 查工作区，单独检查相关新增文件。
2. 用 `git diff HEAD --` 审查暂存和未暂存改动。若已提交，改用本轮起点作比较基准。
3. 按行为和调用方选测试类或方法。例如，`ui/` 下的纯格式化逻辑优先跑 JVM，修改共享组件则检查受影响的使用方。

| Diff 的实际影响 | 选择 |
| --- | --- |
| 仅文档 | 检查链接、锚点、命令和描述，不构建、不启动模拟器 |
| 业务逻辑、格式化、解析、ViewModel、JVM 测试 | 只跑受影响的 JVM 类／方法；不为此启动模拟器 |
| Compose 渲染、交互或导航 | 相关 JVM 测试，加受影响的页面／交互 Instrumentation；导航覆盖入口和返回链路，按需做视觉检查 |
| Room Schema、DAO、SQL、事务，或 IME、Keystore、备份等系统行为 | 相关 JVM 测试，加对应的设备集成测试；纯数据映射不默认跑 Room |
| 共享组件、全局主题、依赖或构建 | 跨使用方扩展定向覆盖；仅当风险需要时补 Debug 构建／Lint。Release 构建／Lint 只在涉及 Release 优化、资源／构建类型隔离、签名或发布时追加 |

完整回归仅在重大架构调整、发布前或明确要求时执行，覆盖全量 JVM、Debug Lint、全量 Instrumentation 和必要的真机验收。必要测试不能因耗时删除：优先把可纯 JVM 验证的规则留在单元层，把真实 SQLite、渲染、导航和系统契约留在设备层。没有合适用例时补覆盖或说明缺口，不用全量执行代替判断。

## 选测入口

用例位于 `app/src/` 的 `test/`、`testDebug/`、`androidTest/`、`androidTestDebug/`。下表为起点，不是固定回归清单。

| 改动 | 优先检查 |
| --- | --- |
| 目录、搜索和刷新 | `ModelListQueryTest`、`ModelListViewModelTest`、`ModelRepositoryTest`；设备用 `ModelCatalogControlsTest`、`CatalogAutoRefreshTest` 检查启动刷新、原位更新与交互状态 |
| 详情、收藏和对比 | `ModelDetailMapperTest`、`ModelDetailScreenTest`、`ModelDetailNavigationTest`；目录收藏用 `CatalogFavoritesTest`、`ModelCardFavoriteLayoutTest`，按范围选 `FavoritesViewModelTest`、`FavoriteDatabaseTest`、`ModelCompareViewModelTest`、`CompareBenchmarkGroupsTest`、`ModelCompareScreenTest` |
| 评测、榜单和 Logo | `BenchmarkPresentationTest`、`BenchmarkBoardMapperTest`、`BenchmarkChartTest`、`LogoCatalogTest`；设备用 `BrandLogoTest`、`ModelBenchmarkCardTest`、`BenchmarkScreenTest`、`BenchmarkRefreshTest`、`BenchmarkReentryTest` |
| 外观、底栏和导航 | `AppearanceViewModelTest`、`SettingsRepositoryTest`、`NavigationGeometryTest`、`NavigationLensMotionTest`、`NavigationScrollBehaviorTest`；设备用 `AppearanceNavigationTest`、`NavigationScrollTest`、`GlassSurfaceTest`、`GlassNavigationBarTest`、`ModelAtlasAppTest`。底栏检查拖动中间帧、Pager 同步、松手提交、实时取样与主题着色；`GlassNavigationBarTest` 另检查点击拉伸、动画中途反向不跳变、整栏按压放大与深色变亮、落位宽度恢复；显隐专项需开启默认关闭的偏好 |
| 应用语言 | `TranslationResourcesTest` 检查中英文资源与占位符，`AtlasDescriptionTest` 检查描述回退。设备用 `LanguageNavigationTest`、`AppearanceNavigationTest`、`SettingsScreenTest` 检查系统偏好、Activity 重建、在途请求和英文换行 |
| 共享转场 | `ModelSharedTransitionTest`、`BenchmarkSharedTransitionTest` 及各自零动画用例；检查中间帧、暂停、取消、确认和来源移除 |
| 数据源和 Room | `AtlasReleaseLoaderTest`、`AtlasCatalogMapperTest`、`ModelsDevApiTest`、`ModelsDevParserTest`、`ModelPriceMapperTest`；事务用 `AtlasCatalogIntegrationTest`、`CatalogDatabaseTest`、`BenchmarkRankingDatabaseTest` |
| Debug 数据库 | `DebugDatabaseSchemaTest`、`DebugDatabaseStoreTest`、`DebugDatabaseScreenTest`；构建隔离另见[双版本说明](debug-release-coexistence.md#变更后的验证边界) |
| Debug 外部延迟 | `DebugLatencyProberTest`、`DebugViewModelTest`；设备用 `DebugFeatureTest` 检查分阶段结果渲染、缺失阶段与测试中禁用状态 |
| Debug 原生组件示例 | `DebugComponentSamplesTest`、`DebugComponentsScreenTest`：本地记录抽样、缺项、重试、入口与返回链路、窄屏／大字号／RTL／深色渲染 |

当前用 JUnit4、协程虚拟时间、Fake 和 MockWebServer 做 JVM 验证；设备层用 AndroidJUnitRunner 跑 Compose 语义／像素、实际 Room 事务和系统行为测试。保留这些层的覆盖，不以 KSP 编译替代数据库测试，不为精简引入新框架或复制测试数据库。

### AI

| 改动 | 优先检查 |
| --- | --- |
| 请求 | `OpenAiCompatibleClientTest`、`OpenAiResponsesClientTest`、`AnthropicMessagesClientTest`、`GeminiGenerateContentClientTest`、`LlmLiveTestConfigTest`：协议分发、SSE、取消、限制、脱敏和上下文回传。`LlmStreamTraceReplayTest` 回放四协议线级轨迹，`ServerSentEventsTest` 验证通用帧边界 |
| Koog 协议评估 | `KoogAnthropicCompatibilityTest`、`KoogOpenAiResponsesCompatibilityTest`、`KoogGeminiCompatibilityTest` 使用 MockWebServer 独立验证。自研客户端沿用[历史评估](archive/koog-evaluation.md)中的验收场景。 |
| 目录工具 | `CatalogToolsTest`、`ChatOrchestratorTest`（含 MockWebServer）。设备选 `ChatScreenTest` 的工具状态、展开与普通聊天回退，以及 `BenchmarkRankingDatabaseTest` 的只读详情查询。 |
| 聊天 | `ChatViewModelTest`、`ChatScreenTest`、`ChatNavigationTest`：Fake 请求、真实 IME 两阶段返回、重建／预测性取消不重复发送、退出后旧操作不可用；`AssistantRevealTest`、`AssistantRevealNavigationTest`、`AssistantRevealReducedMotionTest`：圆心／半径、双向中间帧、来源保留和零动画 |
| 历史会话 | `ChatViewModelTest` 验证生成中切换、取消、草稿和位置恢复，`ChatHistoryCodecTest` 验证组件与工具结果往返。设备用 `ChatHistoryDatabaseTest` 验证显式迁移和文件重开，用 `ChatHistoryScreenTest` 验证搜索、管理和关闭 |
| 回复排版 | `AssistantMarkdownTest`、`AssistantMarkdownScreenTest`，另选 `ChatScreenTest` 的流式、停止／重试、代码复制及阅读锚点用例 |
| 回复原生组件 | `ShowDataToolTest`、`ChatViewModelTest` 的块顺序与引用隔离；设备用 `AssistantDataScreenTest`、`AssistantModelTransitionTest`、`AssistantModelReducedMotionTest`，另选 `ChatNavigationTest` 的详情覆盖、键盘与在途回复用例 |
| 配置存储 | `LlmConfigRepositoryTest`、`KeystoreConfigTest`、`AppearanceBackupRulesTest`：失败不覆盖、确认清除、旧配置兼容、协议与思考选项往返、真实 Keystore 与备份排除。选 `ChatScreenTest` 验证选择、提交和恢复会话配置；只用测试别名和文件 |

不默认调用付费 API；[线上冒烟](llm-api.md#线上冒烟)只在显式启用后执行，默认跳过不算通过。

Anthropic Messages 与 Gemini GenerateContent 分阶段验收。先定向运行各自客户端及 Koog 兼容性用例，验证完整终止前不执行工具、原生 JSON 恢复与回传，以及取消和禁止重放；再选两个 OpenAI 客户端及共同的编排、历史、配置测试做回归。设备上定向运行 `ChatScreenTest` 中的各协议配置用例，并选 `KeystoreConfigTest` 核对系统密钥保存、`ChatHistoryDatabaseTest` 核对两种原生上下文的文件重开。

按改动协议保留下列对应的 `--tests` 参数。比较包体时分别构建同签名、同构建选项的 `assembleRelease`，记录 APK 字节数，以 `:app:dependencies --configuration releaseRuntimeClasspath` 核对实际运行时依赖。只有生产路径接入后才测量端到端开销。

```sh
./gradlew --build-cache :app:testDebugUnitTest \
  --tests '*KoogAnthropicCompatibilityTest' \
  --tests '*KoogOpenAiResponsesCompatibilityTest' \
  --tests '*KoogGeminiCompatibilityTest'
```

`BrandLogoTest` 的全量发布样本与截图见[品牌 Logo 核验](logos.md#核验)。`LogoLiveSmokeTest` 仅在 runner 显式传入 `-e liveLogos true` 时访问 Atlas，校验线上发布、索引和代表性 SVG、PNG、深色变体；默认离线测试不依赖当前发布状态。

## 执行与复用

保留默认 Gradle Daemon（JDK 25）和仓库已启用的配置缓存；以下命令用 `--build-cache` 复用可缓存的任务输出。多个目标尽量在同一次 `./gradlew` 调用中执行，不默认用 `--rerun-tasks`、`--no-daemon`，也不执行 `clean`、清数据、卸载应用、重建模拟器或关闭全局动画。

### JVM：默认入口

一次传入所有受影响的单元类；需要缩到方法时，用 `全限定类名.方法名`：

```sh
./gradlew --build-cache :app:testDebugUnitTest \
  --tests 'io.github.chenlongapps.modelatlas.ui.modellist.ModelListQueryTest' \
  --tests 'io.github.chenlongapps.modelatlas.ui.modellist.ModelListViewModelTest'
```

### Instrumentation：按需批跑

更新下载的在线验收使用 `io.github.chenlongapps.modelatlas.update.PagesApkLiveSmokeTest`，显式传入 `-e liveUpdate true`，可附加 `-e expectedSigner <正式签名证书的小写SHA-256>`。该测试会下载一次完整 APK，确认只请求 Pages 清单和安装包、校验摘要和包信息，最后删除临时文件，不启动安装器。

1. 先用 `adb devices -l` 查找已就绪设备，选择实际需要的目标（API 33+）。优先复用已连接真机或已启动的模拟器；没有合适设备且确需测试时才启动一个既有 AVD，等待就绪后复用。多类测试不重复启动；不同设备／API 有覆盖要求时，各目标复用同一对 APK。

   ```sh
   export ANDROID_SERIAL=emulator-5554 # 替换为实际序列号
   ```

2. 已有 APK 能确认对应当前应用、测试及其构建输入时，跳过构建。否则在一次 Gradle 调用中请求两个 APK，由 Gradle 判定哪些任务需要重做；若同时需要 JVM 测试，也可将带筛选器的任务加入同一次调用。

   ```sh
   ./gradlew --build-cache :app:assembleDebug :app:assembleDebugAndroidTest
   ```

3. 在目标设备上只安装尚未安装或已变更的 APK。下面是两份都需安装的示例；只有确认当前 APK 已安装（或安装成功）才执行 runner。

   ```sh
   adb -s "$ANDROID_SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk &&
     adb -s "$ANDROID_SERIAL" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
   ```

4. 将同一设备、同一 runner 配置的类／方法放进一条逗号分隔的 `-e class` 参数；方法用 `全限定类名#方法名`。完整回归时才移除 `-e class` 过滤，并另跑未加 `--tests` 的 JVM 任务及 `:app:lintDebug`。

   ```sh
   adb -s "$ANDROID_SERIAL" shell am instrument -w -r \
     -e class 'io.github.chenlongapps.modelatlas.ui.modellist.ModelCatalogControlsTest,io.github.chenlongapps.modelatlas.ui.modeldetail.ModelDetailScreenTest' \
     io.github.chenlongapps.modelatlas.debug.test/androidx.test.runner.AndroidJUnitRunner
   ```

失败先定向复跑：输入没变时复用当前 APK 和安装，只换筛选器；修复后重新看 Diff，按新影响更新产物并补测，不重复执行无关已通过用例。

### 视觉诊断

Debug 的「原生组件示例」中打开 Catalog Motion Preview。横向滚动操作栏可注入增删、价格与参数变化、交换、收藏连点、首屏交接和刷新结果。点卡片进入模拟详情，切换收藏后自动返回。刷新期间可滚动、收藏或切换筛选。目录动画开关用于快速对照，系统零倍率还需使用 MotionDurationScale 测试。模拟数据仅在内存中使用。

Debug 的「原生组件示例」页可打开 LensMotionLab。可切换浅色与深色、选择 0.25×／0.5×／1×、暂停后按 60 或 120 Hz 的时间间隔步进透镜。边界模式显示透镜轮廓、光场椭圆和折射采样矩形。可分别查看底板、光场、边缘高光、折射、图标和阴影。只有设备上的硬件渲染会显示完整效果，Preview 走降级路径。

`GlassNavigationBarTest` 的 `lensLabLightAt60Hz` 和 `lensLabDarkAt120Hz` 按指定时间步长检查相邻点击、跨格、反向、首尾按压和释放。加 `-e captureRegression true` 保存关键帧，再加 `-e captureLensFrames true` 可按每秒 60 张记录含拖动的序列。步进只控制透镜动画时间，不改变屏幕物理刷新率。

`BenchmarkScreenTest`、`BenchmarkSharedTransitionTest`、`ModelCompareScreenTest`、`ChatNavigationTest` 支持 runner 参数 `-e captureRegression true`，截图在 Debug 应用外部专属目录 `files/regression-screenshots/`。预测性取消的像素失败证据在 `files/predictive-failures/`，日志标签为 `PredictiveCancelTest`。不要同时启动其他 UI instrumentation；截图超时与正常截图中的内容缺失分开判断。

## 核对结果

- JVM 核对 `app/build/test-results/testDebugUnitTest/` 的 XML，确认实际类／方法与计数，区分本轮执行和 Gradle 标记的 `UP-TO-DATE`／`FROM-CACHE`；不要引用旧报告冒充本轮结果。
- 设备测试记录 APK、设备 API、实际类／方法、`numtests` 和最终 runner 汇总（成功时 `OK`）。本机曾出现筛选器漏跑；缺类、零项或中断不算整批通过，`-e log true` 只列举。显式 adb 不更新 Gradle 报告。
- 交付简报按 JVM／设备列出已选范围、通过／失败（含错误）／跳过数，以及未验证项和原因。区分首次失败、复跑与未执行；复跑未复现不等于根因已修复，没跑就写「未运行」。测试流水不写进功能文档。
- Mock 响应、模拟器、dispatcher 或注入的触摸探索状态不能替代线上 HTTPS、真机、系统边缘手势、真实 TalkBack 或备份迁移验收。
