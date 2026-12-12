# GitHub Actions 发布

## 版本与环境

[app/build.gradle.kts](../app/build.gradle.kts) 的 `defaultConfig` 是版本来源。首发 `versionName = "0.1.0"`、`versionCode = 1`。后续每次公开发布递增正整数 versionCode，versionName 使用三段数字，Tag 必须精确等于 `v` 加 versionName。已公开版本需要修复时使用新版本和新 Tag。

[CI](../.github/workflows/ci.yml) 在推送到 main 和以 main 为目标的 PR 上执行 Debug JVM 单测、Lint 和 APK 构建，不上传 Debug APK。[发布工作流](../.github/workflows/release.yml) 处理新建的 `v*` Tag，先校验版本，再跑 Debug JVM 单测、Debug 和 Release Lint，通过后签名构建 Release。任一步失败均阻止后续草稿创建。

两者在 Ubuntu 24.04 上使用 Temurin 25、项目 Wrapper 和版本目录，优先使用预装 SDK，缺失时通过 `$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager` 安装 `platforms;android-37.0` 与 AGP 当前默认的 `build-tools;36.0.0`。升级 SDK 或 AGP 时同步检查工作流和[验包脚本](../.github/scripts/release.py)。默认不运行线上付费测试。

## 首次准备

- 在仓库 Settings → Secrets and variables → Actions 配置下表中的 Repository Secrets。妥善离线备份原始密钥、密码与证书指纹，后续升级使用同一签名。
- 建议在 Settings → Rules → Rulesets 限制 `v*` 的创建、更新和删除，仅授权可信发布者。从已审查的 main 提交打 Tag，Tag 所指代码会参与签名。确认仓库允许 Actions 创建 Release 草稿。
- 仅签名步骤接收四项秘密。密钥库在 runner 临时私有目录还原，退出签名函数时清理。密码通过环境变量传递给 Gradle，不写入仓库或命令行。签名禁用配置缓存、构建缓存和常驻 Daemon，工作流不跨运行保存 Gradle 缓存。

| Repository Secret | 用途 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 原始密钥库的 Base64，解码后的临时路径对应 `modelAtlas.release.storeFile` |
| `ANDROID_KEYSTORE_PASSWORD` | `modelAtlas.release.storePassword` |
| `ANDROID_KEY_ALIAS` | `modelAtlas.release.keyAlias` |
| `ANDROID_KEY_PASSWORD` | `modelAtlas.release.keyPassword` |

## 发布操作

1. 提交版本变更并合入 main，确认 CI 通过。按[分级测试](testing.md)完成发布前全量回归，包括设备测试和真机验收。核对[双版本隔离](debug-release-coexistence.md#变更后的验证边界)、素材许可和版本说明。
2. 确认本地 HEAD 是要发布的提交、工作区干净。以下命令仅在决定启动发布时执行。

   ```sh
   git switch main
   git pull --ff-only origin main
   git status --short
   git log -1 --oneline
   GITHUB_REF_NAME=v0.1.0 python3 .github/scripts/release.py check
   git tag -a v0.1.0 -m "ModelAtlas v0.1.0"
   git push origin refs/tags/v0.1.0
   ```

3. 在 Actions → Android Release 查看结果。构建作业仅有读取权限，核对 APK 签名与指定别名证书、安装身份、版本、Startup authority 和可调试状态，并检查资源、R8 映射、DEX 与 Debug 预填标记。仅传递签名 APK 和校验文件，Actions 中间产物保留一天。
4. 独立的 draft 作业有 `contents: write`，使用 GitHub CLI 生成说明并创建草稿。到 Releases 编辑草稿，核对 Tag、变更说明和两份附件。下载后按 [README](../README.md#安装) 验证校验和，用 `apksigner verify --print-certs ModelAtlas-v0.1.0.apk` 对照离线保存的证书 SHA-256，安装并确认启动、核心功能及调试入口隔离。
5. 审核通过后手动点击 **Publish release**。工作流不会自动公开。

## 失败与重试

如果失败原因在工作流本身，原运行重试仍会使用旧流程。将修复合入 main 后，在 Android Release → Run workflow 选择 main 并填入已有 Tag，例如 `v0.1.0`。仅允许构建 main 历史中的 Tag，使用 main 上的工作流和 Tag 对应的源码、验包脚本，保留原 Tag。若 main 与 Tag 的差异仅涉及 JVM 测试、工作流或文档，则用 main 的修正版 JVM 测试验证原版应用，签名前恢复 Tag 中的测试目录。

同一 Tag 串行处理。在 Actions 原运行中选择 **Re-run failed jobs**。若仅草稿作业失败，可复用未过期的原签名产物。产物过期时选择 **Re-run all jobs**。重建的 APK 字节可能不同。

同 Tag 唯一草稿已有的同名附件必须已上传完成且摘要一致。相同文件跳过，只补传缺失文件，保留手改说明。摘要缺失、冲突、多个匹配版本或已公开时均停止。检查失败原因和草稿内容后，若确需替换，先备份草稿说明，人工移除冲突的草稿附件并核对配套校验文件，再重试。不要移动 Tag 或删除已公开版本。
