# ModelAtlas Data 接入契约

## 当前实现

模型、评测成绩／定义和本地化资料来自 [ModelAtlas Data](https://github.com/chenlongapps/model-atlas-data)，基址为 `https://chenlongapps.github.io/model-atlas-data/`。服务商和价格见[Models.dev 契约](data-source.md)，不回退旧模型端点。

| 文件 | 结构与用途 |
| --- | --- |
| `models.json` | `{ "<lab>/<model-id>": { ... } }`；条目 `schema = 2`，字典键是唯一规范 ID，无内嵌 `id` |
| `benchmarks.json` | `{ "<benchmark-id>": { ...定义... } }`，不是成绩列表 |
| `benchmark-selection.json` | 评测总览的精选定义 ID 数组，按展示顺序排列；独立于 `files`、`data_version` |
| `i18n/zh-CN.json` | 原样读取 `model.descriptions`、`benchmark.description`，不改远程表结构 |
| `manifest.json` | `schema_version = 1`、`data_version`、`git_commit`、`published_at`、`files` 的 SHA-256 与字节数 |
| `LICENSE.models-dev` | 校验发布包上游许可与客户端已展示的随包文本一致；变化时拒绝更新，等待人工复核 |

`data/remote/atlas/` 读取发布包，`CatalogMapper.mapAtlas()` 映射本地 Entity。能力只映射明确的 `capabilities.reasoning.supported`、`tools.supported`、`temperature`；缺失保持未知，不从服务商或模态推断其他能力。LLM [收录规则](data-source.md#收录与规范模型语义)独立于发布范围。

### 研发机构品牌名

`models.json` 的 `metadata.modelatlas.lab_display_name` 独立于 `parameters`。非空白字符串保留原文，缺失、空白或类型错误时回退到原始 LAB ID。品牌名随模型快照更新，仅用于显示与搜索；同名机构仍按 LAB ID 分别筛选、计数和匹配 Logo。

### 模态格式与展示类别

模态接受 `image/png`、`audio/mp3`、`video/mp4`、`application/pdf` 等 MIME。DTO／数据库保留原值；`ModalityCategory.kt` 在应用模型映射时将 `text/*`、`image/*`、`audio/*`、`video/*`、`application/pdf` 投影为对应类别，按首次出现去重、沿用中文名与图标。输入／输出独立；未知保留原文，缺失／空集仍为 null／空列表，不推断附件能力。

查询与草稿恢复也按同一类别归并；已有缓存无需重新下载。

### 模型参数量

- 仅读取 Atlas 扩展 `metadata.modelatlas.parameters`，不从名称、描述、权重体积、服务商数据或组件之和推算。
- `total_billion` 为完整模型总量，`active_billion` 为来源明确披露的每 token 激活量，均以 **B（十亿）** 为单位，必须是有限正数；同时存在时激活量不能大于总量。JSON 字符串数字、布尔、零、负数、无穷或仅有说明的空参数表均拒绝。
- 有完整总量或激活量时必须有非空、不重复的 HTTP(S) `sources`；可选 `notes` 保留原文及统计范围，不自行翻译或补充。组件各有非空名称、数值及自己的来源，同一模型内组件名称不重复。整体参数表可缺失；仅有组件时父表不必重复来源。
- 用 JSON 数字和 `BigDecimal` 往返，不经 Double 舍入。参数属于规范模型，参与快照比较；新发布缺失时清旧值。展示格式见[页面字段](page-information.md#通用规则)。

## 精选评测

`benchmark-selection.json` 只决定评测页的展示范围与顺序，不改收录：成绩、定义和详情仍保存整份发布包。该文件不在清单 `files` 内，`HttpAtlasDataSource` 与目录发布并行读取，不参与目录事务；下载失败、非字符串数组、空白或重复 ID 都整份忽略。

- 成功后把内容写入 `noBackupFilesDir/atlas-benchmark-selection.json` 并立即生效，启动时先恢复该缓存，因此离线也能沿用上次成功的列表。文件写入失败只影响下次启动。
- 非空列表时总览只展示其中的定义（未收录的 ID 跳过），并按配置顺序排列；列表为空、从未成功读取或缓存损坏时回退全量。
- 完整榜单仅能从总览进入，配置变更后不再属于精选的榜单按已移除处理。模型详情、双模型对比和助手的评测读取不受影响，始终使用全部已收录成绩。

## 发布校验及同步

- 先读取清单，再下载模型、定义、中文及许可四文件；按清单校验原字节长度和摘要。清单 `files` 规范化为按键排序、UTF-8、无额外空格的 JSON 后核验 `data_version`。哈希表示相同内容，不是可排序的整数版本，允许发布方显式回滚。
- 清单上限 2 MiB（含独立的 `logo_files`），每个核心文件上限 16 MiB，最多 100,000 个模型／成绩、10,000 个定义；下载流式限长，严格 UTF-8，仅 HTTPS，不跟随重定向，取消中止 Call。`files` 路径仅允许已知文件及语言 JSON，不允许远程注入绝对 URL 或父路径。[Logo 索引](logos.md)单独校验、刷新与缓存，不参与核心数据版本或数据库事务。
- 与 Models.dev 报价并行获取，全部成功才[提交快照](local-data.md#快照事务与查询)。初始化与展示快照见[架构](architecture.md#数据与状态流转)。

## 成绩及本地化

- 定义的 `popularity` 为可空有限 JSON 数字，0 有效；字符串数字、其他类型和非有限值拒绝整包，新发布缺失时清旧值。只用于[总览排序](architecture.md#排名分榜与坐标)。
- 成绩来自每个模型的 `benchmarks[]`，不从定义文件生成成绩；按模型路径＋源数组下标产生 ID，原数组顺序及不同配置记录全部保留，不选最高分。
- 成绩按下表匹配定义。仅唯一命中时关联，保留成绩原始版本。版本匹配不核验数据集或运行条件是否可比。

| 匹配步骤 | 规则 |
| --- | --- |
| 筛选候选 | `name` 和 `metric` 均须精确匹配。 |
| 定义省略 `version` | 只匹配也未提供版本的成绩。显式空串或纯空白定义版本无效。 |
| 定义版本为 `unspecified` | 接受任何成绩版本，包括缺失和 `unspecified`。 |
| 其他定义版本 | 成绩必须显式提供版本，且等于定义版本或属于 `compatible_versions`。 |
| 无匹配或多项命中 | 使用独立的 `unmapped:<摘要>` 身份，保留原名，不套用定义单位、方向或描述。宽松与明确版本同时命中也算歧义。 |

### 成绩字段与描述

- 保留分数、来源、日期、版本、`variant`、`dataset`、`harness`；`effort` 原样映射 `reasoningEffort`，不限制枚举、不从 variant 解析或推断工具状态／来源类型。
- 同条成绩的 `cost`（有限、非负）与 `cost_unit`（非空的币种及口径）成对提供。可选 `cost_source` 单独溯源，缺失时沿用成绩 `source`。成本不参与成绩身份或最高分选择，不跨配置补值，不用 Models.dev 报价推算。
- `score` 接受有限数字或非空文本（如 `899 ± 18`）。数字存 `score`，文本存 `scoreText` 且数值列为 null；文本原样显示，不提取中心值、填零或换算。Debug 校验见[独立评测成绩](local-data.md#独立评测成绩)。
- 模型原文保存在 `description`，中文独立保存于 `descriptionZhCn`；定义同样保留双份描述。详情、单条评测与全榜简介在渲染时按界面语言选择。简体中文优先非空白中文，英文优先原文，缺项时使用另一份已有描述。界面语言由 Android 资源匹配决定。名称、ID 和评测条件保留原文。

## 许可与随包维护

应用 APK 保留上游许可文本，不附带目录。JVM 和设备测试共用[真实发布样本](../app/src/androidTest/assets/atlas/manifest.json)，更新时一起核对清单、模型、定义、中文与许可的摘要。摘要不是数字签名或逐条人工核验；来源或许可变化须人工复核分发要求。
