# 本地工具与技能

## Android CLI 与 Agent 技能

[`.agents/skills/`](../.agents/skills/) 随仓库提交。Google 官方技能由 [Update Google Android Skills](https://github.com/chenlongapps/model-atlas-android/actions/workflows/update-skills.yml) 在北京时间每天 04:30 从 [android/skills](https://github.com/android/skills) 默认分支同步。也可在 Actions 中选该工作流，点击 **Run workflow** 并选择 `main`。GitHub 的排队可能使实际启动时间稍晚。

- 官方 Skill 以目录名平铺，文件按原样同步，不执行其脚本。上游已删除的 Skill 留在本地；本地专用 Skill（如 `styles`）和同名但有本地修改的 Skill 保留，并在有冲突时列入摘要。首次同步只自动认领与上游一致的已有文件。
- `.android-skills-sync.json` 记录已管理文件的指纹和最后一次实际同步的上游 SHA；官方许可证放在 `ANDROID-SKILLS-LICENSE.txt`。没有实际文件变化就不提交。有变化时创建或更新 `automation/google-android-skills` 的 PR，随即自动压缩合并到 `main`，不触发 APK 发布。若 PR 最新提交与本次同步不符，或分支规则阻止合并，任务会报错。
- 若创建 PR 遇到 GitHub 权限拒绝，仓库管理员需在 **Settings → Actions → General → Workflow permissions** 勾选 **Allow GitHub Actions to create and approve pull requests**。只给该任务 `contents: write`、`pull-requests: write`，不配置 PAT，也不执行批准操作。
- 需本地检查时，从仓库根目录运行 `python3 scripts/update-skills.py`，用 `git diff -- .agents/skills` 审阅；脚本不提交或暂存。建议在干净的工作区运行，不再用 Android CLI 批量更新同一份受管理目录。
- CLI 自身升级用 `android update`。
