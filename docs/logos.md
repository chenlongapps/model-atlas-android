# 品牌 Logo

唯一来源是 [ModelAtlas Data 的 Logo 发布契约](https://github.com/chenlongapps/model-atlas-data/blob/main/docs/logos.md)。APK 只保留模型、服务商和评测三种通用兜底图。新增、修改或撤下标识均由数据仓库发布，客户端正常刷新即可获取变化。

## 匹配规则

- 模型目录、收藏、详情、对比、候选面板和助手原生卡片都传完整规范模型 ID。`logos.json` 的 `models` 已依次解析模型覆盖、`<lab>/<family>`、研发机构。显式 `null` 用兜底；仅当模型尚未进入索引时，按规范 ID 的机构前缀精确查 `labs`。不从名称推断家族。
- 服务卡按 API 服务商稳定 ID 查 `providers`。评测总览、全榜、详情与对比按完整定义 ID 查 `benchmarks`，包含已解析的主办机构回退和归档映射。不剥离版本、不关联相似名称、不恢复归档成绩。
- `BrandLogo` 根据应用主题明暗选用 `light` 或 `dark` 变体。无对应变体时按 `preferred_background` 选择黑白底板，默认白底。等比完整显示，不裁切、镜像、染色或重复增加内边距。名称承担读屏语义。

## 刷新与缓存

`HttpAtlasDataSource` 复用 [Atlas 发布清单](atlas-data.md#发布校验及同步) 和 `ATLAS_BASE_URL`。每次远端清单校验成功后，将 `logo_files["logos.json"]` 交给独立的 `AtlasLogoStore`。它先在 IO 线程恢复 `noBackupFilesDir/atlas-logos.json`，串行处理最新清单。索引摘要未变则跳过请求。变化时按清单长度下载（上限 4 MiB），校验 SHA-256、版本、相对路径、图片指纹和映射引用后原子替换。无扩展、下载失败、格式不兼容或写入失败保留上次成功索引；目录事务不等待此操作。

模型列表在前台可见且有条目时，按当前主题和展示顺序预取 Logo，最多同时执行 3 个预取请求，不阻塞首屏。滚动时从首个可见模型起优先预解码 12 行，再向后下载并回绕补齐此前的模型，最后下载服务商和评测图。远处图片只预取到磁盘。离页或进入后台取消预取，返回后复用缓存。其他页面仍按需加载。

应用级 Coil 3 使用发布的 SVG 和 PNG 原图。内存 LRU 预算为应用可用内存的 10%，键为内容指纹与目标像素尺寸；各页面使用详情所需的同一解码尺寸。磁盘 LRU 位于 `cacheDir/atlas-logos`，上限 32 MiB，按内容 SHA-256 存原始字节。主图和变体各用自己的摘要。同指纹复用缓存和在途下载；更新或删除条目后旧图自然淘汰，不按时间或应用版本清库。

内存、磁盘均未命中时才请求 Atlas 相对路径，查询参数携带摘要；不跟随重定向，响应限 2 MiB，写入缓存前核对摘要。首次离线、缓存被系统回收、缺图或解码失败时用通用图标。等待索引和图片期间通用图标保持同一尺寸。加载成功后，品牌图标从中心向外以圆形逐渐显现，动画缓入缓出，约 500 ms，遵循系统动画倍率。命中内存缓存或关闭动画时直接显示。底座尺寸稳定，列表与共享转场使用同一图片身份。离线可见范围取决于最近成功的索引及仍保留的图片缓存。

## 核验

`LogoCatalogTest` 覆盖映射、异常清单、新旧索引及错误响应。`BrandLogoTest` 用合成图和模拟 HTTP 响应验证主题、滚动复用和缓存。全库渲染可选用数据仓库已构建的 `dist`，不把样本编入 APK。按[设备测试](testing.md)安装后执行：

```sh
pkg=io.github.chenlongapps.modelatlas.debug
adb shell run-as "$pkg" mkdir -p cache/atlas-fixture
COPYFILE_DISABLE=1 tar -C ../model-atlas-data/dist -cf - logos.json logos/models logos/organizations logos/benchmarks |
  adb shell -T run-as "$pkg" tar -xf - -C cache/atlas-fixture
adb shell am instrument -w -r -e logoDist "/data/user/0/$pkg/cache/atlas-fixture" \
  -e class io.github.chenlongapps.modelatlas.ui.components.BrandLogoTest \
  "$pkg.test/androidx.test.runner.AndroidJUnitRunner"
adb exec-out run-as "$pkg" cat cache/atlas-fixture/rendered.png > rendered.png
```

## 权利与署名

标识仅用于识别，不代表合作或背书。商标归各权利人所有。Gemma is a trademark of Google LLC. 详见[第三方声明](https://chenlongapps.github.io/model-atlas-data/third-party-notices.txt)、[逐项来源与许可](https://github.com/chenlongapps/model-atlas-data/blob/main/logos/logos.toml)。收录不代表已获使用授权，发布前须复核 `restricted`、`unconfirmed` 与未分级条目，按权利人要求撤除。
