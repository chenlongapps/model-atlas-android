# 项目文档

先读 [AGENTS.md](../AGENTS.md)，再按任务查阅。下面记录当前实现和约束，不代表已验收；产品介绍见 [中文首页](../README.zh-CN.md) 和 [English README](../README.md)，未完成事项见 [TODO](../TODO.md)。

| 任务 | 从这里开始 |
| --- | --- |
| 分层、状态、导航和转场 | [架构](architecture.md) |
| UI 设计与交互 | [全局设计规范](Design.md)（视觉、复用与适配） · [页面设计约束](page-design.md)（布局与交互） · [Compose Preview](compose-preview.md) |
| 显示字段与外观偏好 | [页面字段](page-information.md) · [外观设置](appearance-settings.md) |
| 模型、评测、报价与存储 | [Atlas 发布契约](atlas-data.md) · [Models.dev 与报价](data-source.md) · [本地数据](local-data.md) |
| AI 助手 | [聊天与配置存储](chat.md) · [LLM 请求协议](llm-api.md) · [多协议审计](llm-audit.md) |
| 构建、安装和发布 | [GitHub Actions 发布](release.md) · [Debug / Release](debug-release-coexistence.md) · [分级测试](testing.md) |
| 本地工具 | [Android CLI 与 Agent 技能更新](tooling.md) |
| 评测品牌素材 | [Logo 来源与维护](benchmark-logos.md) |
| 首页素材 | [应用截图](assets/screenshots/) |

[开发历史](archive/development-history.md)只用于追溯历史决策和验证结果，不作为当前实现依据。更新文档时只在对应专题维护规则，其他地方用链接，不复制测试流水。
