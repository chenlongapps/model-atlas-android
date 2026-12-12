# Debug / Release 双版本共存

## 安装身份与隔离

配置入口为 [app/build.gradle.kts](../app/build.gradle.kts) 和 `app/src/debug/res/`。

| 属性 | Release | Debug |
| --- | --- | --- |
| 名称 | Model Atlas | Model Atlas Debug |
| Application ID | `io.github.chenlongapps.modelatlas` | `io.github.chenlongapps.modelatlas.debug` |
| Version Name | 基础版本 | 基础版本加 `-debug` |
| 可调试 | 否 | 是 |
| 图标 | 原版 | 普通／圆形／单色均有 DEBUG 绶带 |
| 调试入口 | 无 | 设置 → 调试 |

- Debug 用 `applicationIdSuffix = ".debug"`、`versionNameSuffix = "-debug"`，不改 namespace、Kotlin 包名或 Release 安装身份。
- `main` 只依赖统一 `ui.debug.DebugFeature` 接口；Debug source set 提供设置入口／Route／Screen／ViewModel／数据库工具与专用资源，Release 同签名空实现、入口为 null。没有 `BuildConfig.DEBUG` 运行时分支，Release 不编译真实工具／专用资源。
- 两 Application ID 各自沙盒，Room 无需改名或 Schema。旧原包名 Debug 的数据仍属原应用，不自动迁移到新 Debug；不能为了安装而卸载旧应用或清数据。
- 检查合并 Manifest 的 Provider authorities；自定义项应使用 `${applicationId}`，不要写死 Release 包名。两套沙盒不等于已验证备份或迁移。

调试页统计／刷新与子页导航见[架构](architecture.md#顶层分页与子页面)，外部链接延迟仅在调试页手动触发测试预置远程源、不自动联网，数据库五表 CRUD 的安全／覆盖边界只在[本地数据](local-data.md#debug-数据库管理)维护。每次打开原生组件示例页时，从本机目录只读抽取模型、Atlas 评测和已明确关联的 Models.dev 基础报价，使用助手相同的组件渲染。样例优先选近期模型、已有排名的榜单和有基础报价的模型，缺项就地显示空态，读取失败可重试。页面不联网，也不读取聊天记录。

## 构建与安装

升级时使用同一来源、相同签名的 APK 覆盖安装。若系统提示签名冲突，先核对下载来源、已安装版本及签名，避免卸载导致本地数据丢失。

环境与选测以 [AGENTS.md](../AGENTS.md#构建与验证) 为准，先 `adb devices -l` 确认目标，多设备时指定 `-s`：

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease
```

Release 签名读取 Gradle 项目属性。本机可在 `~/.gradle/gradle.properties` 配置，[GitHub Actions](release.md) 通过环境变量临时注入同名属性。以下为占位配置，不提交密钥、实际路径或密码。

```properties
modelAtlas.release.storeFile=/absolute/path/to/release.jks
modelAtlas.release.storePassword=你的密钥库密码
modelAtlas.release.keyAlias=你的密钥别名
modelAtlas.release.keyPassword=你的密钥密码
```

密码在本机明文保存，应限制文件权限、安全备份密钥和密码。配置 storeFile 后其余三项须齐全；使用 Release 密钥，不回退 Debug 签名，随后可 `./gradlew :app:installRelease`。

未配置 storeFile 时输出未签名 APK（通常 `app/build/outputs/apk/release/app-release-unsigned.apk`，以产物为准），无 `installRelease` 任务。也可用 Android Studio Generate Signed Bundle / APK 或安全签名流程；构建成功不等于可安装，覆盖已有 Release 必须原签名，签名冲突不直接卸载／清数据。

安装后核对：

```sh
adb shell pm list packages | grep io.github.chenlongapps.modelatlas
```

预期同时存在 `io.github.chenlongapps.modelatlas` 与 `io.github.chenlongapps.modelatlas.debug`。

## 本机 Debug 会话预填

正常打包 Debug 时，如果仓库根的 `local.properties` 中 `LLM_TEST_BASE_URL`、`LLM_TEST_API_KEY`、`LLM_TEST_MODEL_ID` 都有值，Gradle 会生成只含这三项的 Debug 资产。缺少任一项或有空白值时，下次打包会移除该资产。Release 不包含预填资产。表单何时采用预填值见[配置存储](chat.md#配置存储)。

持有 Debug APK 的人可以提取内置 API Key。含预填值的 APK 和相关中间产物仅用于本机调试，勿分享或上传。

## 变更后的验证边界

1. 改构建／资源／隔离时检查合并 Manifest 与 APK 的包名、版本、名称、可调试状态、Startup authorities；Release 不含真实 Debug 类、`debug_*` 文案或专用图标。
2. 设备检查两个入口、独立启动、核心链路及数据互不影响；Debug 普通／圆形遮罩不裁 DEBUG 文字，主题图标角标可辨。
3. 验证更新 Debug 不覆盖 Release；卸载隔离只在确认 Debug 数据可丢弃后人工操作，不自动执行破坏性验收。
4. 按改动选测及发布要求补测试，当前设备须 API 33+；模拟器／资源隔离通过不等于签名共存、真机视觉或 TalkBack 验收完成。
