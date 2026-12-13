# 本地工具与技能

## Android CLI 与 Agent 技能

[`.agents/skills/`](../.agents/skills/) 存放 Android 官方 agent 技能，由 Android CLI 安装和维护，随仓库一起提交。

更新全部已安装技能（只作用于本仓库，不动 `~/.android-studio/skills`、`~/Workspace/收集的skills` 等其他副本）：

```bash
android skills update --all --project=.
```

- 首次运行需要联网拉取技能仓库，可能超过两分钟，建议放后台执行，别中途打断（写入会在终止后才落地，容易只更新一部分）。
- 更新直接改写 `.agents/skills/` 下的文件，并已进入 git 暂存区；提交前用 `git diff --cached --stat` 核对范围。
- `styles` 不在上游仓库中，更新不会改动它。
- 只装某一个技能用 `android skills add <name> --project=.`，查看可装列表用 `android skills list`。
- CLI 自身升级用 `android update`。
