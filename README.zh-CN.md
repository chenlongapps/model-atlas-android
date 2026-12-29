<p align="center">
  <img src="app/src/main/ic_launcher-playstore.png" width="104" alt="ModelAtlas">
</p>
<h1 align="center">ModelAtlas Android</h1>
<p align="center">在 Android 上查找 AI 模型，比较规格、价格和评测成绩。</p>
<p align="center">
  <img src="https://img.shields.io/badge/Android-13%2B-42566A" alt="Android 13+">
  <img src="https://img.shields.io/badge/Kotlin-2.4-575073" alt="Kotlin 2.4">
  <img src="https://img.shields.io/badge/Jetpack-Compose-365E57" alt="Jetpack Compose">
</p>
<p align="center">
  <strong><a href="https://github.com/chenlongapps/model-atlas-android/releases/latest">下载最新版 APK</a></strong>
  &nbsp; · &nbsp; <a href="README.md">English</a> / <a href="README.zh-CN.md">简体中文</a>
</p>

> [!WARNING]
> 项目仍处于早期开发阶段。1.0.0 正式发布前，不保证版本间的向后兼容性。升级可能导致本地数据丢失，也可能需要重新安装应用。

## 应用截图

<p align="center">
  <a href="docs/assets/screenshots/catalog.webp"><img src="docs/assets/screenshots/catalog.webp" width="31%" alt="模型目录"></a>
  <a href="docs/assets/screenshots/details.webp"><img src="docs/assets/screenshots/details.webp" width="31%" alt="模型详情"></a>
  <a href="docs/assets/screenshots/benchmarks.webp"><img src="docs/assets/screenshots/benchmarks.webp" width="31%" alt="评测榜单"></a>
</p>

<p align="center">
  <a href="docs/assets/screenshots/compare.webp"><img src="docs/assets/screenshots/compare.webp" width="31%" alt="模型对比"></a>
  <a href="docs/assets/screenshots/assistant.webp"><img src="docs/assets/screenshots/assistant.webp" width="31%" alt="AI 助手欢迎页"></a>
  <a href="docs/assets/screenshots/appearance.webp"><img src="docs/assets/screenshots/appearance.webp" width="31%" alt="个性化外观"></a>
</p>

0.1.0 · 简体中文 · 深色模式 · 点击截图查看原图。

## 功能

- **模型发现**　按名称、ID 或研发机构搜索，组合筛选权重公开状态和输入、输出模态。
- **模型详情**　在概览、价格和评测三个标签页查看规格与许可、各服务商报价和不同测试条件下的成绩。
- **收藏**　在详情页收藏常用模型，刷新后仍可在目录顶部找到它们。
- **评测榜单**　按评测版本、指标和单位分榜，从前三名预览进入完整排名。
- **模型对比**　并排查看两个模型，切换到「仅看差异」，用同一刻度比较共同评测的成绩。
- **AI 助手**　询问模型、价格或成绩。重新打开历史会话时，可继续查看当时的数据卡片和未发送的草稿。
- **个性化外观**　选择浅色、深色或跟随系统，搭配动态色、14 种预设或自定义色相。

## 技术亮点

**Liquid Glass · 液态玻璃**　悬浮导航栏实时采样背后的页面，通过色彩增强、模糊和折射呈现玻璃质感。拖动透镜切换标签，松手后透镜会弹性吸附到目标位置。

**Motion Design · 动效**　系统开屏图标与目录入场共用一个动画时钟。模型卡片通过共享元素展开为详情，预测性返回让过渡跟随手势，取消后保留阅读位置。

**Generative UI · 生成式界面**　试着问「SWE-bench Pro 的前三名是谁？」助手可调用只读目录工具，在流式 Markdown 回复中插入原生榜单。模型卡片、评测成绩和价格表都取自本轮查询返回的记录。

**Offline browsing · 离线浏览**　首次联网同步后，即可离线浏览模型、评测和报价。刷新失败时仍可查看上次成功同步的数据。

## 架构

```mermaid
flowchart TD
    A["ModelAtlas Data + Models.dev"] --> B["目录仓库"]
    B -->|事务更新| C["Room 3"]
    C -->|本地查询| D["ViewModels"]
    D -->|界面状态| E["Compose 页面"]
    C -->|只读工具| F["聊天编排"]
    F <-->|HTTPS / SSE| G["配置的 AI 服务"]
    F -->|回复内容块| D
```

单模块 `:app` 将网络 DTO、存储记录和应用模型分开。刷新时，两个来源的数据在同一事务中提交。列表按需读取展示快照，其他写库操作不会打乱当前顺序。收藏独立保存。

Navigation 3 将主分页和助手放在独立路由中。路由按生命周期收集状态，再将状态和事件回调传给 Compose 页面。

## 技术栈

| 领域 | 技术 |
| --- | --- |
| UI | Jetpack Compose、Material 3 Expressive、Backdrop、MaterialKolor |
| 架构 | Kotlin、ViewModel、Coroutines、Flow、Hilt、Navigation 3、Navigation Event |
| 网络 | Retrofit、OkHttp、kotlinx.serialization |
| 存储 | Room 3、DataStore、Android Keystore |
| AI | OpenAI Chat Completions 与 Responses、Anthropic Messages、Gemini GenerateContent、SSE、工具调用 |
| 测试 | JUnit、kotlinx-coroutines-test、MockWebServer、Compose UI Test、Espresso |

助手使用你填写的 API 地址、模型 ID 和 API Key，通过 Server-Sent Events（SSE）流式接收回复，并将会话上下文和工具结果发送给所配置的服务。历史会话和草稿保存在本机。API Key 使用 Android Keystore 中的密钥经 AES-256-GCM 加密后存入 DataStore。

## 安装

**需要 Android 13（API 33）或更高版本。** [v0.1.0](https://github.com/chenlongapps/model-atlas-android/releases/tag/v0.1.0) 已作为首个公开版本发布。

1. 在 [GitHub Releases](https://github.com/chenlongapps/model-atlas-android/releases/latest) 下载同一版本的 APK 和 `SHA256SUMS.txt`。v0.1.0 的安装包为 `ModelAtlas-v0.1.0.apk`。
2. 在两个文件所在的目录执行校验。Linux 使用 `sha256sum -c SHA256SUMS.txt`，macOS 使用 `shasum -a 256 -c SHA256SUMS.txt`。
3. 确认 APK 的校验结果为 `OK` 后，在 Android 设备上打开安装包并按提示安装。

**v0.1.0 已知问题**　助手仍在回复时，离开前请先点击「停止」。直接离开可能继续生成并产生费用。API 37 模拟器上，取消收藏后的部分返回动画测试仍未通过。

四种协议已通过同一网关的冒烟测试。[真机及服务商兼容性验证](docs/llm-audit.md)尚未全部完成。

## 从源码构建

Gradle 守护进程使用 JDK 25。先安装 Android SDK Command-line Tools（latest），将 `JAVA_HOME` 和 `ANDROID_HOME` 分别指向 JDK 和 Android SDK 目录。Java 源码和目标兼容版本均为 17。

```sh
git clone https://github.com/chenlongapps/model-atlas-android.git
cd model-atlas-android
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "platforms;android-37.2" "build-tools;36.0.0"
./gradlew :app:assembleDebug
```

生成的 `app/build/outputs/apk/debug/app-debug.apk` 可与正式版共存。构建 Debug 无需配置发布签名或 AI 凭据。请勿分享[含本机测试凭据的构建产物](docs/debug-release-coexistence.md)。

## 数据来源

- [ModelAtlas Data](https://github.com/chenlongapps/model-atlas-data) 提供规范模型、评测定义、成绩和中文描述。
- [Models.dev](https://models.dev/) 提供服务和报价，按美元／百万 tokens 计价。只通过显式的 `canonical_model_id` 关联模型，缺失报价与零价分开显示。

## 文档

[文档索引](docs/README.md) · [仓库协作指南](AGENTS.md) · [反馈问题](https://github.com/chenlongapps/model-atlas-android/issues)

| 主题 | 中文指南 |
| --- | --- |
| 应用 | [架构](docs/architecture.md) · [设计规范](docs/Design.md) · [页面字段](docs/page-information.md) |
| 数据 | [Atlas 契约](docs/atlas-data.md) · [报价规则](docs/data-source.md) · [本地存储](docs/local-data.md) |
| 助手 | [聊天与凭据](docs/chat.md) · [请求协议](docs/llm-api.md) · [兼容性审计](docs/llm-audit.md) |
| 交付 | [分级测试](docs/testing.md) · [Debug 与 Release](docs/debug-release-coexistence.md) · [发布流程](docs/release.md) |

## 路线图

[当前优先事项](TODO.md)是解决应用更新问题。后续计划包括改进大屏适配、扩展语言支持，并探索在模型详情页顶部栏使用玻璃效果。

## 许可与致谢

[chenlongapps](https://github.com/chenlongapps) 尚未确定项目许可证。

感谢 ModelAtlas Data、Models.dev、评测维护者和 [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass)。ModelAtlas 是独立第三方应用，与 Models.dev 及各模型提供商无官方隶属关系。第三方许可和署名见应用内「设置 → 关于 → 数据来源与许可」及[品牌 Logo 声明](docs/logos.md#权利与署名)。
