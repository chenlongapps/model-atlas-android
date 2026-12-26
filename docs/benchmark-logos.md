# ModelAtlas 离线 Logo

当前快照来自 [model-atlas-data c11f1fe](https://github.com/chenlongapps/model-atlas-data/tree/c11f1fe9ac29414814e23a6f3a268bceedc40b0c/logos)。原始文件、授权说明、来源和变体以该版本的 logos.toml 为准。对外分发时须核对上游的使用条件。商标归各权利人所有，展示仅用于识别。Gemma is a trademark of Google LLC.

## 更新资源

在数据仓库运行 `python3 scripts/build.py`，然后在 Android 仓库根目录执行以下命令。同步机需要 Python 3.10+、librsvg 的 rsvg-convert 和支持 WebP 的 ImageMagick 7。

```sh
python3 scripts/sync_atlas_logos.py ../model-atlas-data/dist
```

一起提交生成的 `app/atlas-logos.zip`、`AtlasLogos.kt` 并更新本文的来源提交。Gradle 将归档解压为各变体的生成资源，包含 drawable-nodpi 无损 WebP 和 raw/atlas_logo_notices.txt。日常构建和运行无需访问上游或安装转换工具。

- 解析规则见[数据源](data-source.md#logo-映射与维护)。生成器省略与 LAB 图标相同的模型映射。评测表包含上游已解析的主办方回退和归档 ID，不在客户端剥离版本号。
- 所有主题保留白色底座，优先选择浅底变体。只有默认图要求深底且无浅底变体时才在图内加深色衬底。模型与机构使用 288 px，其他图标使用 160 px，等比居中。
- 检查 LabLogoTest、ProviderLogoTest、BenchmarkLogoTest 和对应设备用例。检查新增及撤销的映射，尤其是模型品牌与机构不同的情况。
