# Toolbox

全插件化、零耦合、按需懒加载的个人效率 Android 工具台。

## 架构概览

```text
toolbox/
├── build-logic/        # Gradle Convention Plugin (`toolbox.plugin.android`)，新插件构建脚本仅 ~10 行
├── core-plugin-api/    # 纯契约层：ToolboxPlugin / ServiceRegistry / PluginActionBus / StorageSandbox / Shortcut
├── core-ui/            # 共享 Precision Pine 设计语言底座（主题、顶部含 ⊞ 切换栏、设置卡片）
├── plugin-zai/         # 插件 1：Zai 个人 AI 助手与手机自动化（自动发现全平台 PluginAction 成为 AI 工具）
├── plugin-todo/        # 插件 2：四维规划、习惯打卡与碎碎念（对外开放 5 项 PluginAction 协同能力）
└── app/                # 极薄宿主壳（零具体插件 import，通过 ServiceLoader 自动发现并按需懒加载）
```

## 新增插件步骤（无需修改 `:app` 任何一行 Kotlin 代码）

1. 新建 Gradle 模块 `:plugin-xxx`，应用 `id("toolbox.plugin.android")`，并附带自身的 `consumer-rules.pro`。
2. 实现 `ToolboxPlugin`（按需声明 `shortcuts`、`actions` 与 `onRegisterServices` 懒注册工厂），并在 `src/main/resources/META-INF/services/com.self.toolbox.pluginapi.ToolboxPlugin` 写入类名。
3. 在 `settings.gradle.kts` 增加 `include(":plugin-xxx")`，在 `app/build.gradle.kts` 增加 `implementation(project(":plugin-xxx"))`。

完成后，新插件将自动出现在工具台首页、快速切换抽屉、动态桌面快捷方式与插件管理中；其声明的 `PluginAction` 也会在零改动情况下自动成为 Zai 助手的原生工具。

## 构建与校验

```bash
./gradlew testDebugUnitTest assembleRelease
```
