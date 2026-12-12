# Toolbox

Toolbox 是一个单 APK 的 Android 效率工具台，包含 Zai 助手、待办和阅读。

## 全局云同步

在「全局设置 → 云同步 → 连接 Google Drive」登录并确认同步范围。支持待办与积分、习惯与反思、饮食与照片、阅读。换机时用同一账号连接并选择需要恢复的内容。饮食与照片仅在手机间同步。无需配置开发者文件或 GitHub 令牌。

升级后需重新授权。首次确认前可按组选择只读迁入旧库。普通私人目录使用 `drive.file`，旧隐藏区仅在迁入时按需授权。餐照交给 Dot 和阅读收件都需单独开启。真实账号的识图和自动写回需先按[试运行说明](docs/dot.md)验证。

参阅[迁移、恢复和插件接入](docs/drive.md)与[跨端协议和样本](plugins/todo/contract/drive/sync-contract.md)。

## 仓库结构

- `app/` 提供导航、全局设置和 APK 更新界面。
- `platform/sdk/` 提供 `ToolboxPlugin`、服务注册表和 `PluginActionBus`。`platform/ui/` 提供共用 Compose 界面。`platform/shell-components/` 承载 Android 系统组件，以及无障碍和 Shizuku 桥接。
- `plugins/{todo,zai,reader}/` 是普通 Gradle Android libraries，由 Debug 和 Release APK 静态链接。`build-logic/` 为它们提供共用构建配置。

宿主通过 `ServiceLoader` 发现模块，启动时只注册启用模块的轻量服务工厂。打开模块、收到匹配的 Intent 或调用模块服务和动作时才按需激活。Zai 的 `assets/pi/host.js` 随 APK 发布。

待办跨平台同步以 `plugins/todo/contract/sync-contract.md` 为唯一事实来源，`plugins/todo/contract/golden/` 是共享测试数据。

## 构建与发布

```bash
./gradlew testDebugUnitTest
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

Release 启用 R8 和资源压缩，签名使用本地忽略的 `keystore/keystore.properties` 和现有签名密钥。不得提交 `local.properties` 或任何 `keystore/` 文件。用于验证的临时副本应在验证后移除。

每次发布只需将与版本标签匹配的签名 APK 附加到 `haaharden/toolbox-mobile` 的 GitHub Release。Toolbox 在启动时静默检查，用户点击安装后由已授权的 Shizuku 尝试 `pm install -r`，或回退到 Android 系统安装器。旧版使用默认旧源的用户通过 `haaharden/toolbox` 上的 v2.4.0 镜像升级一次，保存的默认源随后迁移到新仓库。自定义源不受影响。
