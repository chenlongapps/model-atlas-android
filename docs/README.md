# 项目文档

协作流程见 [AGENTS.md](../AGENTS.md)，未完成事项见 [TODO](../TODO.md)。产品介绍见[中文首页](../README.zh-CN.md)和 [English README](../README.md)。

## 当前实现与开发指南

| 任务 | 查阅文档 |
| --- | --- |
| 了解分层、数据流和导航 | [架构](architecture.md) |
| 调整界面与交互 | [全局设计规范](Design.md) · [页面布局与交互](page-design.md) · [Compose Preview](compose-preview.md) |
| 核对显示内容与偏好 | [页面字段与格式](page-information.md) · [外观设置](appearance-settings.md) |
| 接入模型、评测和报价 | [Atlas 发布契约](atlas-data.md) · [Models.dev 与计价](data-source.md) |
| 修改存储或迁移 | [Room 表、事务与迁移](local-data.md) · [外观与对比偏好](appearance-settings.md#存储和备份边界) · [AI 配置](chat.md#配置存储) |
| 开发 AI 助手 | [会话、工具与配置](chat.md) · [LLM 请求协议](llm-api.md) |
| 配置环境与验证改动 | [本地工具与技能](tooling.md) · [分级测试](testing.md) |
| 构建、安装和发布 | [Debug / Release 共存](debug-release-coexistence.md) · [GitHub Actions 发布](release.md) |
| 维护素材 | [评测 Logo](benchmark-logos.md) · [首页截图](assets/screenshots/) |

## 审计、草稿与历史

- [LLM 多协议审计](llm-audit.md)记录兼容性、修复和待验证项。
- [Koog 可行性验证](archive/koog-evaluation.md)保留 JVM 复现结果与接入限制，另有 [Anthropic Issue 草稿](koog-anthropic-issue-drafts.md)。
- [开发历史](archive/development-history.md)用于追溯决策和验证结果。历史结论以记录时的版本和测试范围为限。
