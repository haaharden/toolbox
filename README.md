# Toolbox

全插件化、零耦合、按需懒加载且支持免改本体动态扩展的个人效率 Android 工具台。

## 架构概览

```text
toolbox/
├── build-logic/                 # Gradle Convention Plugin (`toolbox.plugin.android`) + `.tbx` 打包签名任务
├── platform/
│   ├── sdk/                     # 纯契约层：ToolboxPlugin / ServiceRegistry / PluginActionBus / SignedBundleVerifier
│   ├── ui/                      # 共享 Precision Pine 设计语言底座（主题、顶部栏、设置卡片）
│   └── shell-components/        # Android 系统组件薄壳（无障碍、小组件、前台服务、Shizuku 等 Manifest 桩）
├── plugins/
│   ├── zai/                     # 原生插件 1：Zai 个人 AI 助手与手机自动化（自动发现全平台 PluginAction 成为 AI 工具）
│   └── todo/                    # 原生插件 2：四维规划、习惯打卡与碎碎念（对外开放 PluginAction 协同能力）
├── registry/plugins.json        # 官方原生 `.tbx` 插件目录索引
└── app/                         # 极薄宿主壳（Release 动态加载 `.tbx` 与 `.zip` 插件，支持一键更新与自动回退）
```

## 两种免改本体的插件扩展方式

### 1. 原生 Jetpack Compose 插件（`.tbx` 动态 DEX 包）
- 应用 `id("toolbox.plugin.android")`，实现 `ToolboxPlugin` 并在 `toolboxPlugin { ... }` 中配置 `id / name / version / entryClass / githubRepo`。
- 如需引入宿主未包含的纯 Kotlin/Java 第三方库，直接在插件 `build.gradle.kts` 中使用 `pluginBundled("group:artifact:version")` 声明，执行 `:plugins:<id>:packagePlugin` 时会自动过滤宿主共享库并将其余类打包进 `.tbx` DEX。
- 将生成的签名 `<id>.tbx` 与 `<id>.tbx.manifest.json` 发布到插件自己的 GitHub Release 后：
  - 在 `registry/plugins.json` 新增一条记录，所有老用户可在更新中心直接在线安装；
  - 或在更新中心点 **「从仓库安装」**（输入 `owner/repo`）或 **「导入本地 .tbx」** 直接安装与卸载，均无需重新打包宿主 APK。
- 如需将该原生插件预置进未来新构建的 Release APK 基线，只需在 `settings.gradle.kts` 中 `include(":plugins:<id>")`，`:app` 会自动发现并打入基线，无需修改 `app/build.gradle.kts`。

### 2. 独立动态 Web 插件（`.zip` 轻应用，免重启热插拔）
- 打包 `manifest.json` + HTML/CSS/JS，通过更新中心远程插件源或 **「导入本地包」** 即装即用。
- 在 `manifest.json` 中声明 `actions` 并在页面注册 `window.ToolboxActions = { <actionId>: async (args) => ({ ok: true, summary: "...", payload: ... }) }`，即可自动接入 `PluginActionBus` 并被 Zai AI 发现与前/后台调用。

## 构建与校验

```bash
./gradlew testDebugUnitTest assembleRelease
```
