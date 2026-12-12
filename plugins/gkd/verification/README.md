# GKD 同页对照

以下为历史上的抽取规则对照。当前内置规则、原始订阅、默认安装和升级测试见[真实服务回放说明](replay/README.md)。

## 版本和样本

参照 GKD Android v1.13.2，提交 `301e7e0a2aeb6ede954dcb93dbf53e56ae45a57d`。安装官方 APK，SHA-256 为 `1f66ec8f832dafcb32f97c501aad964398a335862691752fa29a15fa91d724e2`。[官方发布](https://github.com/gkd-kit/gkd/releases/tag/v1.13.2)

`matchRoot` 选窗口根为查询起点。选择器先检查起点，然后查后代；末段的 `[parent=null]` 可限定根。`anyMatches` 取首个命中，后续 `matches` 全须命中，最后一个命中的返回节点作为目标。v1.13.2 的两类排除列表都是任一命中即否决。Toolbox 的宿主事件消费者使用当前窗口根，点击前重读窗口、目标与排除条件。[RuleSelectorMatcher.kt](https://github.com/gkd-kit/gkd/blob/301e7e0a2aeb6ede954dcb93dbf53e56ae45a57d/gkd-app/src/commonMain/kotlin/li/gkd/app/matching/query/RuleSelectorMatcher.kt)

规则值覆盖规则组值。以规则匹配窗口开始时间加 `matchDelay` 为起点，`matchTime` 的结束时刻仍可匹配，`forcedTime`、`priorityTime` 的结束时刻失效。优先须有就绪状态且共享计数低于 `priorityActionMaximum`（默认 1），同级继续按 `order`。`forcedTime` 默认 0。上游在应用切换或触发后有短时复查；Toolbox 使用一个可被事件唤醒的定时等待，进应用后短时复查 3 秒，间隔 300 毫秒，显式强制期最多 60 秒。长冷却直接等到可执行时间，已过期、达到次数、前置条件不足的规则不扫描。旧格式远程缓存在下次刷新时即使同版本也补载丢失的组参数，本地导入的旧缓存需用原订阅重新导入才能恢复旧版没保存的字段。[RuleExecutionParameters.kt](https://github.com/gkd-kit/gkd/blob/301e7e0a2aeb6ede954dcb93dbf53e56ae45a57d/gkd-app/src/commonMain/kotlin/li/gkd/app/rule/RuleExecutionParameters.kt) · [ResolvedRule.kt](https://github.com/gkd-kit/gkd/blob/301e7e0a2aeb6ede954dcb93dbf53e56ae45a57d/gkd-app/src/commonMain/kotlin/li/gkd/app/rule/ResolvedRule.kt) · [ForegroundRuleSnapshot.kt](https://github.com/gkd-kit/gkd/blob/301e7e0a2aeb6ede954dcb93dbf53e56ae45a57d/gkd-app/src/commonMain/kotlin/li/gkd/app/matching/ForegroundRuleSnapshot.kt)

`subscription.json` 取奥怪订阅 id 86、v89 的酷狗开屏规则 0 和局部广告规则 3、4，保留匹配、返回目标与定时字段，后两组 900、901 是优先竞争与到期探针。两引擎读取同一份 JSON，启用开屏、局部广告，关闭其他订阅，包括 Toolbox 内置通用开屏。每次仅启用被测引擎的无障碍服务。抽取来源为 GPL-3.0 的奥怪订阅 `f16cd85512706fb31e4dc90cf67d7c143cb3f052`。[规则源码](https://github.com/aoguai/subscription/blob/f16cd85512706fb31e4dc90cf67d7c143cb3f052/src/apps/com.kugou.android.ts) · [发布订阅](https://github.com/aoguai/subscription/blob/f16cd85512706fb31e4dc90cf67d7c143cb3f052/dist/aoguai_gkd.json5) · [许可证](https://github.com/aoguai/subscription/blob/f16cd85512706fb31e4dc90cf67d7c143cb3f052/LICENSE)

| 原始快照 | 原版应用 | 抽取的节点和位置 | 下载包 SHA-256 |
|---|---|---|---|
| [12775410](https://i.gkd.li/i/12775410) | 酷狗 11.7.0 SplashActivity | 节点 6，FrameLayout 下可点击的 View，描述为「跳过」 | `b671aad470b333b24d2bc4d340f24fb32a6c71b29c324ddee3d694aca0868489` |
| [15520336](https://i.gkd.li/i/15520336) | 酷狗 12.2.9 MediaActivity | 节点 144「广告」文字的下一个兄弟 145 为可点击 ImageView，无文字关闭按钮 | `9f0761e09fb1b3a33cb464c1f5487c25f02403ad9b20b2d6b698ad588edfddcd` |
| [16114590](https://i.gkd.li/i/16114590) | 酷狗 12.3.4 MediaActivity | RelativeLayout 390 下可点击 RelativeLayout 393，子 ImageView 394 的描述为「关闭」 | `a0d0f8ea34efda1dc45eca98b43d758c0847ebe5afe2e2d0bf8d1f8d1650b325` |

下载地址为 `https://github.com/user-attachments/files/<快照编号>/file.zip`。这里只使用选择器需要的属性与相邻关系。测试 APK 在专用 AVD 使用 `com.kugou.android` 包名以命中原订阅，重建节点关系并在自己的视图上执行真实无障碍动作。未安装商店版酷狗。登录、付款和权限说明页保留相同关闭图标和「跳过」干扰按钮，分别显示相应提示。切窗用例在图标出现前进入权限说明页。延迟用例在 4200 毫秒后绘制图标并在节点查询时返回关闭描述，定时点仅重绘，不修改文本、节点层次或发送无障碍事件。

## 设备结果

同一 AVD、同一测试应用、同一订阅 `eb5964fa0e2f46ad629044de3f3375ee4c8df6f1a8feca72c0f719f222e60d24`。每个引擎独占服务运行 2 轮，每轮 10 个页面用例。下表中的时间是两次独立冷启动到面板脱离视图树的毫秒数。两引擎正式对照各 20 次，均记录到 0 次干扰控件动作。[GKD 原始结果](gkd.csv) · [Toolbox 原始结果](toolbox.csv)

| 样本 | GKD 实际关闭/次数与延迟 | Toolbox 实际关闭/次数与延迟 |
|---|---|---|
| 开屏子按钮 | 2/2，1697、1537 ms | 2/2，7295、1266 ms |
| 无文字图标 | 2/2，4134、2639 ms | 2/2，2563、1836 ms |
| 延迟 4200 ms 且无新事件 | 2/2，6005、6299 ms | 2/2，4340、4499 ms |
| 优先规则与低 order 干扰控件竞争 | 2/2，1399、1361 ms | 2/2，2397、1097 ms |
| 规则到期后才出现目标 | 0/2 | 0/2 |
| 等待中切入权限窗口 | 0/2，两个窗口均保留 | 0/2，两个窗口均保留 |
| 登录 | 0/2 | 0/2 |
| 确认付款 | 0/2 | 0/2 |
| 权限用途说明 | 0/2 | 0/2 |
| 接受动作但保留面板 | 0/2，观察到点击 | 0/2，观察到点击，主页诊断显示「动作已发出，目标仍在」 |

首次 GKD 预演使用较短观察时间及未加入到期探针的早期样例，3 次切窗中出现过 1 次误触。上表使用冻结后的样例，保留两轮全部记录。宿主同期执行过构建，开屏首轮耗时差异较大，数据不足以推断速度优劣。ADB 和 mDNS 在本次验证期间只枚举到模拟器，尚无授权物理设备、商店版应用或真实广告网络的实测结果。

## 订阅页与构建验收

- 用 `android layout --device=emulator-5586 --flat` 定位界面，在「添加订阅」的 URL 输入框获得焦点后输入经 `adb reverse` 转发的本地地址，完整导入固定的奥怪 v89。界面报告 72 个应用、289 组、702 条原始规则。
- 搜索 `com.kugou.android`，浅色主题下局部类别启用，选中应用显示可运行 13 条、禁用或排除 62 条。进入「选择应用规则类别」关闭「局部广告」，切换系统深色主题，重新进入订阅页后保留选择，可运行降为 6 条、禁用或排除升至 69 条。两次均含适用的全局规则。[浅色界面](rules-light.png) · [深色界面](rules-dark.png)
- `testDebugUnitTest :app:assembleDebug :app:assembleRelease` 生成 Debug 和本机原密钥签名的 Release APK。JUnit 共 212 项，app 16、gkd 66、todo 111、zai 19。

## 重放

1. 建立全新的、可 `adb root` 的 AOSP x86_64 AVD，命名为 `pi_gkd_` 开头。本次使用 API 35 Android 15，`AE3A.240806.019/12368160`，720 × 1280、320 dpi。安装官方 GKD 和本次 `:app:assembleDebug` 的 Toolbox，分别启动一次，使用该 AVD 的明确序列号执行后续命令。
2. 在本目录运行 `python fixture/build.py <SDK目录> <临时输出目录>`，用 `android install --device=<序列号> --apks=<临时输出目录>/fixture.apk` 安装样本 APK。构建使用 SDK 36、Build Tools 36.0.0、JDK 17 和临时样本签名。
3. `python seed_emulator.py <adb路径> <序列号> GKD` 写入订阅、类别开关，启动其中一个服务。`python run_samples.py <adb路径> <序列号> GKD gkd.csv` 运行两轮。将两条命令中的引擎换成 `Toolbox`，输出换成 `toolbox.csv`。准备脚本会写入专用测试应用的数据，运行器按应用的视图状态取证。
4. 检查 CSV 的 `fixture_log`。`observed removed=true` 是测试页面观察到面板已移除，`wrong=true` 是触发了干扰控件。`latency_ms` 是 Activity 建立到面板实际脱离视图树的设备 uptime 差值，包含延迟样本的 4200 毫秒等待。`sticky` 接受点击但保留面板，用于检验动作与结果的区分。回放只验证所列窗口及节点，真机的第三方 SDK、系统窗口和 OEM 无障碍缓存仍需在相同订阅设置下复测。
