# Toolbox 项目约定

- `:app` 生成唯一 APK。`:plugins:todo`、`:plugins:zai`、`:plugins:reader` 是同仓库的 Android library，Debug 和 Release 都静态链接。通过 `ToolboxPlugin` 和 `ServiceLoader` 注册，不添加运行时插件包或独立更新机制。功能按需激活，跨模块调用使用 `PluginActionBus` 和平台桥接层。
- 发布时统一升级根 `build.gradle.kts` 的 `toolboxVersionCode` 和 `toolboxVersionName`。修复、小优化升 patch，新功能升 minor，破坏性变更升 major。所有模块随同一个签名 APK 发布到 `haaharden/toolbox-mobile` 的 GitHub Release。已授权 Shizuku 时应用内静默安装，否则交给 Android 系统安装器。v2.4.0 在旧源 `haaharden/toolbox` 镜像一次以便迁移，升级后默认使用新源。
- `plugins/todo/contract/sync-contract.md` 是跨平台同步契约的唯一事实来源，`plugins/todo/contract/golden/` 保留共享 golden fixtures，不能因移动端重构改变它们。
- 验证执行 `./gradlew testDebugUnitTest :app:assembleDebug :app:assembleRelease`。签名仅在本机使用原签名密钥和 `keystore/keystore.properties`，不得提交 `local.properties` 或 `keystore/` 下的任何文件。验证完后移除工作树中的临时副本。
