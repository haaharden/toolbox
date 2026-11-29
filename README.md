# Toolbox

模块化、插件解耦的个人效率 Android 应用。

## 架构概览

Toolbox 采用 Gradle 多模块严格隔离架构，所有功能模块仅依赖 `:core-plugin-api`，彼此互不引用、不依赖 `:app` 宿主：

```text
toolbox/
├── core-plugin-api/   # 插件标准契约 (ToolboxPlugin, ToolboxHostContext, PluginSummary)
├── plugin-zai/        # 插件 1：Zai 个人 AI 助手与手机自动化操控
├── plugin-todo/       # 插件 2：四维规划、习惯打卡、碎碎念与用机节律
└── app/               # 极简宿主壳：插件注册表、默认直达上次插件、快速切换抽屉、统一外观与更新
```

## 新增插件步骤

1. 新建 Gradle 模块 `:plugin-xxx`，仅添加 `implementation(project(":core-plugin-api"))`。
2. 实现 `ToolboxPlugin` 接口，并在插件顶部合适位置调用 `host.openPluginSwitcher()` 呼出插件快速切换抽屉。
3. 在 `settings.gradle.kts`、`app/build.gradle.kts` 中引入该模块，并在 `ToolboxApplication.plugins` 中追加 1 行注册即可。

## 构建

```bash
./gradlew testDebugUnitTest assembleRelease
```
