# Compose Preview

| 场景 | 页面 | 组件 |
| --- | --- | --- |
| 常态，固定宽度浅色和深色 | `@AtlasScreenPreview` | `@AtlasComponentPreview` |
| 错误、空数据、加载、未选等单一状态 | `@AtlasScreenStatePreview` | `@AtlasComponentStatePreview` |

只在窄屏或大字号引起重排、换行时添加 `@AtlasCompactPreview`。宽屏等特例单独使用 `@Preview`，无需与所有状态组合。

## 实现与检查

- 入口命名为 `组件名状态Preview`，声明为私有、无参数的 `@Composable`，统一用 `AtlasPreviewTheme`。主题沿用应用的字型、形状及配色，关闭系统动态取色。
- 预览调用接收 UI 状态的页面或实际业务组件，回调留空，不走 Route 或访问 ViewModel、数据库、网络和运行时注入。可复用的静态模型、评测与聊天数据维护在 `ui/preview/*PreviewData.kt`；单一状态可就地声明，Debug 专用样例留在 `src/debug/`。
- 多个场景可放在同一功能包的 `*Previews.kt`；需要直接预览私有内容时留在实现文件。依赖窗口或入场动画的底部面板优先在 `AtlasSheetPreviewFrame` 中直接渲染同一份正文；独立弹窗复用同一组内容槽在画布内渲染。窗口、软键盘、手势及实时玻璃效果仍在设备检查。
- 增删预览后先编译 Debug，再在 Android Studio 的 Compose Preview 或 Layoutlib 中检查画面。整页检查首屏，关键的下方内容可用 Interactive Preview 滚动查看；没有新视觉信息的子组件由其宿主覆盖。
- 底栏透镜动效可用 `src/debug/.../LensMotionLab.kt` 的 Interactive Preview 调参：滑杆改变弹簧与拉伸上限，点按标签、按住拖动、动画中途反向，观察整栏浮起提亮、拉伸、挤压和图标交接；该入口不进入 Release。
