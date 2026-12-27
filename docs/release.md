# GitHub Actions 发布

## 版本与环境

[app/build.gradle.kts](../app/build.gradle.kts) 的 `defaultConfig` 是版本来源。首发 `versionName = "0.1.0"`、`versionCode = 1`。后续每次公开发布递增正整数 versionCode，versionName 使用三段数字，Tag 必须精确等于 `v` 加 versionName。已公开版本需要修复时使用新版本和新 Tag。

[CI](../.github/workflows/ci.yml) 在推送到 main 和以 main 为目标的 PR 上执行 Debug JVM 单测、Lint 和 APK 构建，不上传 Debug APK。[发布工作流](../.github/workflows/release.yml) 处理新建的 `v*` Tag，先校验版本，再跑 Debug JVM 单测、Debug 和 Release Lint，通过后签名构建 Release。任一步失败均阻止后续草稿创建。

两者在 Ubuntu 24.04 上使用 Temurin 25、项目 Wrapper 和版本目录，优先使用预装 SDK，缺失时通过 `$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager` 安装 `platforms;android-37.0` 与 AGP 当前默认的 `build-tools;36.0.0`。升级 SDK 或 AGP 时同步检查工作流和[验包脚本](../.github/scripts/release.py)。默认不运行线上付费测试。

## 首次准备

- 在仓库 Settings → Secrets and variables → Actions 配置下表中的 Repository Secrets。妥善离线备份原始密钥、密码与证书指纹，后续升级使用同一签名。
- 建议在 Settings → Rules → Rulesets 限制 `v*` 的创建、更新和删除，仅授权可信发布者。从已审查的 main 提交打 Tag，Tag 所指代码会参与签名。确认仓库允许 Actions 创建并公开 Release。
- 仅签名步骤接收四项秘密。密钥库在 runner 临时私有目录还原，退出签名函数时清理。密码通过环境变量传递给 Gradle，不写入仓库或命令行。签名禁用配置缓存、构建缓存和常驻 Daemon，工作流不跨运行保存 Gradle 缓存。

| Repository Secret | 用途 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 原始密钥库的 Base64，解码后的临时路径对应 `modelAtlas.release.storeFile` |
| `ANDROID_KEYSTORE_PASSWORD` | `modelAtlas.release.storePassword` |
| `ANDROID_KEY_ALIAS` | `modelAtlas.release.keyAlias` |
| `ANDROID_KEY_PASSWORD` | `modelAtlas.release.keyPassword` |
| `PGYER_API_KEY` | 蒲公英主账号 API Key，仅供查询版本和上传 APK |

## 发布操作

1. 提交版本变更并合入 main，确认 CI 通过。按[分级测试](testing.md)完成发布前全量回归，包括设备测试和真机验收。核对[双版本隔离](debug-release-coexistence.md#变更后的验证边界)、素材许可和版本说明。
2. 确认本地 HEAD 是要发布的提交、工作区干净。**推送正式 Tag 会自动公开 GitHub Release 并分发至蒲公英**，请在推送前完成审核。

   ```sh
   git switch main
   git pull --ff-only origin main
   git status --short
   git log -1 --oneline
   GITHUB_REF_NAME=v0.1.0 python3 .github/scripts/release.py check
   git tag -a v0.1.0 -m "ModelAtlas v0.1.0"
   git push origin refs/tags/v0.1.0
   ```

3. 在 Actions → Android Release 查看结果。构建作业仅有读取权限，核对 APK 签名与指定别名证书、安装身份、版本、Startup authority 和可调试状态，并检查资源、R8 映射、DEX 与 Debug 预填标记。仅传递签名 APK、校验文件和更新清单，Actions 中间产物保留一天。
4. `publish` 作业使用 `contents: write` 生成说明、创建或续传草稿，复查远端 Tag 和三份附件的 SHA-256，通过后自动公开正式版。已有草稿的说明会保留。公开后 `pages` 作业使用 `contents: write` 和 `pages: write` 同步[应用更新清单](#应用内更新)，与蒲公英分发独立执行。
5. 只读的 `pgyer` 作业下载已公开的 `ModelAtlas-vX.Y.Z.apk` 和 `SHA256SUMS.txt`，对照校验文件和 GitHub 附件摘要。它通过[应用列表](https://www.pgyer.com/doc/view/api_app)和[版本历史](https://www.pgyer.com/doc/view/api_version)检查 Android 包名与 versionName，已有同版时跳过。否则用[官方 Action](https://github.com/PGYER/pgyer-upload-app-action/tree/0a4203d98890749163ae0fb710f4378dbbfd6334)原样上传 APK，将该 Release 正文作为更新日志，沿用蒲公英安装设置。
6. 在 Job Summary 查看版本、状态、版本下载页和源 APK 摘要。从该页下载对应版本，按 [README](../README.zh-CN.md#安装) 对照 GitHub 的 SHA-256，用 `apksigner verify --print-certs` 核对离线保存的证书指纹。Action 未提供独立的下载文件 SHA-256，需实测下载确认。安装并检查启动、核心功能及调试入口隔离。

## 蒲公英补传

在 Actions → Android Release → Run workflow 选择 **main**，保留默认的 **pgyer-only**，填写已公开的正式 Tag。只执行上述第 5、6 步相关的分发流程，不构建、签名或编辑 Release。草稿、预发布、非法 Tag 和摘要不符均拒绝。补传历史版本后检查蒲公英默认下载页的最新版本设置。

同 Tag 的自动与手动任务串行。查询失败时停止上传。分发失败会将该作业和工作流标红，已公开的 GitHub Release 保持不变。若上传超时，先等蒲公英处理完成并核对版本，再补传。尚未出现在历史记录中的上传无法通过查询去重。同版跳过时不覆盖更新日志，也不证明远端文件一致。

## 构建与 GitHub 发布重试

如果失败原因在工作流本身，原运行重试仍会使用旧流程。将修复合入 main 后，在 Android Release → Run workflow 选择 main 和 **publish**（会构建并自动公开），填入已有 Tag，例如 `v0.1.0`。仅允许构建 main 历史中的 Tag，使用 main 上的工作流和 Tag 对应的源码、验包脚本，保留原 Tag。若 main 与 Tag 的差异仅涉及 JVM 测试、工作流、蒲公英查询脚本或文档，则用 main 的修正版 JVM 测试验证原版应用，签名前恢复 Tag 中的测试目录。

同一 Tag 串行处理。在 Actions 原运行中选择 **Re-run failed jobs**。若仅 GitHub 发布作业失败，可复用未过期的原签名产物。产物过期时选择 **Re-run all jobs**。重建的 APK 字节可能不同。

同 Tag 唯一草稿已有的同名附件必须已上传完成且摘要一致。相同文件跳过，只补传缺失文件，保留手改说明。摘要缺失、冲突、多个匹配版本或已公开时均停止。检查失败原因和草稿内容后，若确需替换，先备份草稿说明，人工移除冲突的草稿附件并核对配套校验文件，再重试。不要移动 Tag 或删除已公开版本。

## 应用内更新

自包含更新清单的版本起，验包脚本对签名 APK 执行 `aapt2 dump badging`，从结果读取包名、versionCode、versionName、minSdk 与 ABI。和实际文件名、字节数、SHA-256 一起写入 `update.json`。GitHub 草稿必须同时包含它、`ModelAtlas-vX.Y.Z.apk`、`SHA256SUMS.txt`，三者各自通过附件摘要检查后才能公开。更新日志和发布时间取自 GitHub 正式版正文和 `published_at`，发布前检查正文是否适合在应用中直接阅读。

`pages` 作业用 `.github/scripts/update_pages.py` 获取最新公开正式版，核对 Tag、清单与 APK 的大小及 GitHub 附件摘要，补入 `published` 和 `notes`，生成不超过 256 KiB 的 `update.json`。仅允许更高 versionCode 或同一版本号且 APK 摘要相同的更新。Pages 来源为本仓库 `gh-pages` 分支根目录，保留 `.nojekyll`。作业下载原签名包，复核大小和摘要，将最新的 `ModelAtlas-vX.Y.Z.apk` 和清单一起提交，移除旧版镜像。受 Git 单文件限制，镜像仅接受小于 100 MiB 的 APK，超限时停止同步并保留旧站点。工作流显式请求 Pages 构建并逐字节比对线上清单与 APK。同步失败或编辑正文后，在 Android Release → Run workflow 选择 main、`pages-only` 和最新正式 Tag，可单独重发站点。

正式版与调试版检查时只请求 [GitHub Pages 清单](https://chenlongapps.github.io/model-atlas-android/update.json)，不跟随重定向。客户端检查包名、正式版本格式、文件名、大小、摘要格式、发布时间和设备兼容性。正式版优先从清单同目录下载对应版本的 APK，不跟随重定向。连接、读取失败或 HTTP 状态非 200 时，进度归零并从固定的 GitHub Releases 路径重试一次。取消、本地写入失败或校验不符时不切换来源。安装前校验实际大小、摘要、应用签名等信息。旧版客户端仍依赖 Release 附件，保留原发布文件。

缺清单的历史版本无法用于客户端检查。版本比较只用 versionCode。当前支持单个通用 APK，限制为 512 MiB 以内。分包、变更签名证书或改变 GitHub 下载域名时需要先审查更新路径。

发布前用两个不同 versionCode、同一正式证书的受控构建验证授权拒绝、授权后续装、系统安装器取消和覆盖安装。确认收藏、设置和本地会话保留。不要卸载旧版。蒲公英仍独立分发。
