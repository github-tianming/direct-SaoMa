# 真机验收清单（任务 9.2）

> 变更：`add-saoma-dual-wheel`（扫！码！）
> 对应 spec：`quick-code-launch` / `wheel-launcher-ui` / `shortcut-catalog` / `macro-automation` / `brand-logo`
> 整理日期：2026-12-28

## 1. 验证环境

| 项 | 值 |
|---|---|
| 设备 | OnePlus PHB110（ColorOS） |
| 系统 | Android 16（API 36） |
| 分辨率 | 1440×3216（截图坐标均为该分辨率原图坐标） |
| 被测应用 | `com.saoma.quickwheel` v0.1.0（`app/build/outputs/apk/debug/app-debug.apk`） |
| 第三方 App | 微信 8.0.81、支付宝 12.12.62.8000、云闪付 10.4.0 |
| 单元测试 | `gradlew testDebugUnitTest`：14 个套件 / **118 项全部通过**，0 失败 0 跳过 |
| 证据目录 | `docs/verify/shots/*.png`（截图）、`docs/verify/task-2.4-device-verification.md`（2.4 真机验证报告） |

## 2. 状态图例

| 标记 | 含义 |
|---|---|
| ✅ | 真机实测通过（附证据） |
| ⚠️ | 部分验证 / 受平台限制（说明限制与替代覆盖） |
| ⬜ | 本次未真机验证（写明单测或静态覆盖情况） |

## 3. 快速复现（真机）

```powershell
$adb='F:\ai-touching-toolchains\android-sdk\platform-tools\adb.exe'
# 构建 + 安装
$env:JAVA_HOME='F:\ai-touching-toolchains\jdk-17'; $env:GRADLE_USER_HOME='F:\ai-touching-toolchains\gradle-home'; $env:ANDROID_HOME='F:\ai-touching-toolchains\android-sdk'
& 'E:\workspace\direct-SaoMa\gradlew.bat' -p 'E:\workspace\direct-SaoMa' testDebugUnitTest assembleDebug
& $adb install -r 'E:\workspace\direct-SaoMa\app\build\outputs\apk\debug\app-debug.apk'
# 开启无障碍（注意：install -r / force-stop 之后 ColorOS 会清掉该设置，必须重新执行，且之后不要再 force-stop）
& $adb shell am force-stop com.saoma.quickwheel
& $adb shell settings put secure enabled_accessibility_services 'com.saoma.quickwheel/com.saoma.quickwheel.a11y.SaoMaAccessibilityService'
& $adb shell settings put secure accessibility_enabled 1
Start-Sleep 2
& $adb shell am start -n com.saoma.quickwheel/.MainActivity
# 辅助工具
python tools\shot.py <绝对路径.png>          # 截图（不要用 PowerShell 重定向，会写成 UTF-16）
python tools\ui_dump.py [find <关键字>|all]   # uiautomator 层级
python tools\db_probe.py                       # 读 Room：usage / entries / macros / overrides
```

手势 / 坐标速查（1440×3216，收起态）：主屏「管理与设置」(424, 2992)、「＋ 新建自定义」(981, 2992)；展开右轮盘 `input swipe 1200 1700 550 1700 250`（展开左轮盘反向从 240→890）；轮盘中央焦点 (720, 1479)；顶部水滴容器约 (720, 300)；录制悬浮条「结束」≈(828, 331)、回放悬浮条「停止」≈(963, 323)。
ColorOS 会周期性弹出「检测到“扫！码！”获取无障碍权限」→ 点「保持开启」(720, 2968)；跨应用跳转可能弹「“扫！码！”想要打开“XX”」→ 点「打开」。

---

## 4. 需求 2 / 6 · `quick-code-launch`（启动链路与最近使用）

| # | Scenario | 结果 | 验证方式与证据 |
|---|---|---|---|
| 4.1 | 启动微信扫一扫（显式 INTENT） | ✅ | 真机：轮盘/单击启动后前台 `com.tencent.mm/.plugin.scanner.ui.BaseScanUI`；见 `launch-wechat-result.png`、`docs/verify/task-2.4-device-verification.md` §4/§6.1 |
| 4.2 | 显式 Intent 因组件未导出被拒 | ✅ | 真机：云闪付 `UPActivity3DTouch` 未导出 → `SecurityException: not exported` 被捕获，应用不崩溃并按 `fallbacks` 处理（task-2.4 §6.2）；`LaunchDispatcherTest` 覆盖 |
| 4.3 | 目标应用未安装 | ⬜ | 真机未构造（三款 App 均已安装）；`LaunchDispatcherTest` 覆盖「未安装 XX」提示；管理页有「未安装」徽标（`PackageManagerAvailability`） |
| 4.4 | 宏条目启动 | ✅ | 真机：右轮盘选 `demo1` 单击中央 (720,1479) → `Launched via MacroRef` → 应用退后台 → 设置打开 → 悬浮条「正在执行：demo1」→「宏执行完成」；截图 `wheel-right-demo1-focus.png` `macro-playing.png` `macro-play-done.png`；usage `custom_macro_d09356a6` 计数递增 |
| 4.5 | 快捷方式启动被拒 → DeepLink → 首页 | ⬜ | 真机普通模式无 startShortcut 权限；`LaunchDispatcherTest` 覆盖逐级降级 |
| 4.6 | 全部失败 → Snackbar + 录制宏入口 | ✅ | 真机：单击 `SHORTCUT_ONLY` 的云闪付扫一扫 → 失败弹窗含原因与「录制宏」引导；截图 `launch-failure-dialog.png`；`LaunchDispatcherTest` 覆盖 |
| 4.7 | DeepLink `resolveActivity` 为 null 跳过 | ⬜ | `LaunchDispatcherTest` 覆盖；真机未构造失效 scheme |
| 4.8 | 成功启动后更新最近使用 | ✅ | 真机：启动后 `db_probe` usage 行更新；顶部水滴显示「乘车码 · 最近」；截图 `wheel-collapsed-after-launch.png` `accept-right-expanded-recent.png` |
| 4.9 | 失败不更新最近使用 | ✅ | 真机受控验证：展开左轮盘拨到「云闪付扫一扫」（云闪付 · 内置 · 需快捷方式）单击中央 → 弹出「启动失败」；点击前后 `db_probe` usage 完全一致（`alipay_scan(1)`/`wechat_scan(1)`/`alipay_ride(2)`/`demo1(7)` 无新增、计数不变）；截图 `accept-left-unionpay-focus.png` `accept-fail-no-usage.png`；`EntryRulesTest` 覆盖 |
| 4.10 | 最近条目被禁用 → 回退下一可用 | ⬜ | `EntryRulesTest` / `EntryRepository` 观察查询覆盖；真机未构造禁用场景 |
| 4.11 | 后台弹出被拦截提示 | ⚠️ | 失败弹窗文案已含「后台弹出界面 / 自启动 / 电池优化」指引（`SaoMaRoot.kt:187`，`launch-failure-dialog.png`）且管理页有「后台启动」说明卡（`accept-manage-rescan.png`）；真机未观测到系统拦截后目标未进前台的专门分支（ColorOS 实际表现为跨应用确认弹窗，见 task-2.4 §6.3） |

> 备注：ColorOS 在跨应用跳转前会弹出系统确认弹窗（「设为始终允许」不持久），属系统行为、应用不可控，已在 `design.md` Risks 登记。

## 5. 需求 3 / 4 / 5 · `wheel-launcher-ui`（双半轮盘、手势、反馈、水滴容器）

| # | Scenario | 结果 | 验证方式与证据 |
|---|---|---|---|
| 5.1 | 首次进入主屏（左右双半轮盘） | ✅ | 真机：`wheel-collapsed.png`、`logo-splash-2.png`（主屏：左「扫一扫 → / 右 ← 码」、底部提示「按住左半屏右滑 · 扫一扫｜按住右半屏左滑 · 码」）|
| 5.2 | 某一侧轮盘为空 → 空态占位 + 去添加 | ⬜ | 代码有占位分支（WheelScreen）；真机两侧均有条目，未构造空态 |
| 5.3 | 展开左轮盘（≥48dp 或 ≥600dp/s） | ✅ | 真机：左半屏向右滑 → 左轮盘放大置顶、右轮盘缩小置底；截图 `wheel-left-expanded.png` `wheel-left-rotated.png` |
| 5.4 | 展开右轮盘 | ✅ | 真机：`swipe 1200 1700 550 1700 250` → 右轮盘放大；截图 `wheel-right-expanded.png` `accept-right-expanded-recent.png`（中央放大项「乘车码」，底部标签「支付宝 · 内置 · 已验证」）|
| 5.5 | 滑动不足阈值 → 回弹 | ⬜ | 未单列实测；阈值判定在 `WheelScreen` 手势状态机，`WheelMathTest` 覆盖角度/吸附数学 |
| 5.6 | 收起轮盘（反向滑 / 点空白 / 返回键） | ✅ | 真机：系统返回键（`keyevent 4`）收起回双半布局（前台仍为 `MainActivity`，`ui_dump` 出现「按住左半屏右滑…」提示）；反向滑与点空白收起见 `wheel-collapsed-after-launch.png` |
| 5.7 | 拨动越过条目 → 新条目放大、标签更新 | ✅ | 真机：展开后拨动（`swipe 720 1550 720 1250 300` 索引增大）中央项与底部标签同步变化；截图 `wheel-right-demo1-focus.png`（聚焦 demo1）、`wheel-right-macro.png` |
| 5.8 | 松手吸附到最近条目 | ✅ | 真机：拨动松手后自动吸附停稳（`wheel-*.png` 多帧）；`WheelMathTest` 覆盖吸附索引 |
| 5.9 | 点击非中央条目不启动 | ⚠️ | 代码仅对居中项启用启动（`WheelScreen` 只处理中心命中区）；真机未逐项点击非中央项做负向断言 |
| 5.10 | 首尾循环 | ⬜ | 真机未单列；`WheelMathTest` 覆盖取模循环 |
| 5.11 | 越过条目 → tick 音效 + 轻震动，30ms 节流 | ⚠️ | 单测 `FeedbackControllerTest` 覆盖 30ms 节流与开关门控；真机音效/震动已启用（开关默认开，`accept-manage-rescan.png`）但未做录音/仪器级断言 |
| 5.12 | 关闭音效开关（保留震动） | ⚠️ | 真机管理页开关可切换并持久化（DataStore）；不播音由 `FeedbackControllerTest` 覆盖 |
| 5.13 | 关闭震动开关 | ⚠️ | 同上；`FeedbackControllerTest` 覆盖 |
| 5.14 | 展开时默认对齐最近使用条目 | ✅ | 真机：最近使用 = `alipay_ride`（乘车码）→ 展开右轮盘，中央最大项为「乘车码」（bounds [600,1359][840,1599]，中心 (720,1479) 与焦点位重合），截图 `accept-right-expanded-recent.png` |
| 5.15 | 单击中央大图标启动 | ✅ | 真机：单击中央 (720,1479) 启动微信扫一扫 / 支付宝 / demo1（§4.1、§4.4）|
| 5.16 | 无历史记录时中央对齐排序第一条 | ⬜ | `EntryRulesTest` 覆盖；真机 DB 已有历史，未清库重测 |
| 5.17 | 顶部水滴展示最近使用条目 | ✅ | 真机：`ui_dump` 见 `View desc='最近使用：乘车码，点按启动' bounds=[288,0][1152,400]` + 名称「乘车码」+「最近」标；截图 `wheel-collapsed-after-launch.png`（微信扫一扫 · 最近）、`accept-right-expanded-recent.png`（乘车码 · 最近）|
| 5.18 | 单击水滴容器直接启动 | ✅ | 真机：单击 (720,300) → 启动链路选中 `alipay_ride`，usage 计数 1→2、时间戳更新（经 ColorOS 跨应用确认弹窗后进入）|
| 5.19 | 无使用记录时水滴隐藏 | ✅ | 真机：首次使用前（usage 为空时）的主屏 `wheel-collapsed.png` 顶部无水滴容器、布局不占位（顶部仅「扫一扫 → / ← 码」）；代码按 `observeLatestUsable` 为空则不绘制 |
| 5.20 | 最近条目不可用时回退 | ⬜ | `EntryRulesTest` 覆盖（禁用/未安装过滤与回退）|
| 5.21 | 展开态水滴不遮挡中央焦点 | ✅ | 真机：`accept-right-expanded-recent.png` 中水滴 bounds 底部 y=400，中央焦点 (720,1479)，二者无重叠 |
| 5.22 | 切换动画与性能（目标 60fps） | ⚠️ | 真机操作流畅、无卡顿主观感受；未做 `dumpsys gfxinfo` 掉帧统计 |
| 5.23 | 管理页 UI（条目列表 / 徽标 / 开关 / 排序 / 归类 / 一键录制 / 权限引导 / 关于入口） | ✅ | 真机：`manage-screen.png` `accept-manage-rescan.png`（扫描状态卡、音效/震动开关、默认桌面引导、无障碍已开启、后台启动提示）；条目列表含「录制宏」「上移/下移」「移到左轮盘」等操作（`ui_dump` 可见），并在宏删除流程中实际操作（§7） |

## 6. 需求 1 / 7 · `shortcut-catalog`（内置目录与快捷方式扫描）

| # | Scenario | 结果 | 验证方式与证据 |
|---|---|---|---|
| 6.1 | 首次启动加载内置目录 | ✅ | 真机：首次启动 seed 后 `db_probe` entries=**11 条内置**（左：微信/支付宝/云闪付扫一扫；右：微信/支付宝/云闪付收付款与乘车码、支付宝/微信医保码等）；创建 demo1 后为 12 条（11 内置 + `custom_macro_d09356a6`）；截图 `wheel-collapsed.png` `wheel-right-expanded.png` |
| 6.2 | 内置条目不可直达 → 优先快捷方式，否则提示录制宏 | ✅ | 真机：普通模式单击云闪付扫一扫 → 提示「需在默认桌面模式下使用快捷方式，或用新建自定义+录制宏补齐」；`launch-failure-dialog.png` |
| 6.3 | 目标应用未安装 → 不可启动 + 管理页未安装标识 | ⬜ | 真机未构造（三款 App 均安装）；`PackageManagerAvailability` + 管理页徽标实现 |
| 6.4 | 扫描到扫一扫快捷方式 → 左轮盘 | ⬜ | 需默认桌面高级模式，真机未切换默认桌面；`ShortcutScannerTest` / `ShortcutMergerTest` 覆盖 |
| 6.5 | 扫描到码类快捷方式 → 右轮盘 | ⬜ | 同上（单测覆盖） |
| 6.6 | 未命中关键词 → PENDING | ⬜ | `ShortcutClassifierTest` 覆盖；真机未构造 |
| 6.7 | 重复快捷方式合并 | ⬜ | `ShortcutMergerTest` / `EntryRulesTest` 覆盖 |
| 6.8 | 再次扫描保留用户调整 | ⬜ | `ShortcutScanCoordinatorTest` / `EntryRulesTest` 覆盖；真机普通模式不写库 |
| 6.9 | 权限缺失 / 结果为空 → 不崩溃 + 引导 | ✅ | 真机：普通模式 `hasShortcutHostPermission()==false` → 跳过扫描，管理页显示「扫描模式：普通模式」「尚未扫描（普通模式不扫描）」「设为默认桌面以开启自动扫描（高级）」入口；`accept-manage-rescan.png`；`ShortcutScannerTest` 覆盖 SecurityException 降级 |
| 6.10 | 普通模式降级（无宿主权限） | ✅ | 同 6.9：跳过扫描、改用内置模板 + 自定义宏，界面明确说明平台限制 |
| 6.11 | 微信扫一扫 INTENT 模板 | ✅ | 真机（task-2.4 §4/§6.1，`launch-wechat-result.png`）|
| 6.12 | 支付宝付款码 DEEPLINK 模板 | ✅ | 真机（task-2.4 §4/§6.1：`alipays://platformapi/startapp?appId=20000056` → `OnsitepayActivity`）|
| 6.13 | SHORTCUT_ONLY 条目普通模式提示录制宏 | ✅ | 真机（6.2）|
| 6.14 | 关键词双重命中 → LEFT（扫优先） | ⬜ | `ShortcutClassifierTest` 覆盖 |
| 6.15 | 关键词大小写无关 | ⬜ | `ShortcutClassifierTest` 覆盖（Scan QR / SCAN）|
| 6.16 | 用户修改归类 → 移动到目标轮盘并保留 | ⚠️ | 管理页「移到左轮盘 / 移到右轮盘」按钮可见（`ui_dump`）；`EntryRepository.setWheel` 写 overrides 持久化（`EntryRulesTest` 覆盖保留逻辑）；本次真机 overrides 表为空（未点归类按钮做端到端）|
| 6.17 | 确认 PENDING 条目 → 加入所选轮盘 | ⬜ | 代码路径（管理页 PENDING 分组 + 加入按钮）存在；真机无 PENDING 条目（未开启默认桌面扫描）|
| 6.18 | 卸载应用 → 快捷方式条目移除、内置转不可用、宏保留 | ⬜ | 未真机卸载三款 App 验证；`EntryRulesTest` / `ShortcutMerger` 覆盖规则 |
| 6.19 | 新安装带快捷方式的应用 → 1s 防抖后自动出现 | ⬜ | 需默认桌面 + 安装新 App；`ShortcutScanCoordinatorTest` 覆盖防抖合并 |
| 6.20 | 管理页手动「重新扫描」 | ✅ | 真机：点击后状态卡更新为「上次扫描：已跳过（普通模式不读取快捷方式；设为默认桌面后可自动扫描）」；`accept-manage-rescan.png` |
| 6.21 | 目录变动监听（`LauncherApps.Callback` 防抖 1s） | ⚠️ | `LauncherAppsChangeWatcher` 已接入 `SaoMaApp`；普通模式回调触发的刷新同样被扫描器安全跳过（不崩溃）；未在默认桌面下做安装/卸载实测 |

## 7. 需求 8 · `macro-automation`（自定义入口与宏录制回放）

| # | Scenario | 结果 | 验证方式与证据 |
|---|---|---|---|
| 7.1 | 创建自定义入口（名称 / 轮盘 / 图标 → 录制 → 保存） | ✅ | 真机：新建自定义 → 名称 `demo1`、选应用（设置）→ 录制 → 预览 → 保存到右轮盘；DB 新增 entry `custom_macro_d09356a6(RIGHT, demo1)` + macro `macro_d09356a6`；截图 `macro-form.png``macro-form2.png``macro-form3.png``macro-form4.png` `wheel-with-macro.png` |
| 7.2 | 名称为空 → 提示必填并阻止保存 | ⬜ | 代码校验（MacroCreateScreen：名称 1–20 字必填，保存按钮门控）；未在真机点空名称保存 |
| 7.3 | 录制中取消 → 不生成入口与宏 | ⚠️ | 取消按钮逻辑已实现（悬浮条「取消」+ `MacroSession.cancel`）；真机仅实测「结束」保存链路与删除链路，未单独点「取消」 |
| 7.4 | 录制点击步骤 → TapNode（viewId/text/desc/class/bounds） | ✅ | 真机：录制中对 WLAN / 返回 / 蓝牙的点击被采集为 TapNode 步骤（`macro-review-*.png` 步骤列表 8 步，含「点击 …」）；ColorOS 列表行无 viewId 时以子节点文案作 selector.text |
| 7.5 | 录制页面等待（WaitWindow） | ✅ | 真机：切到设置页录到 WaitWindow「设置」(4535ms)；demo2 录到 WaitWindow「蓝牙」；`macro-review-demo2.png` |
| 7.6 | 密码框保护（isPassword / 验证码不录文本） | ⚠️ | 代码：录制侧跳过 `isPassword`/`isEditable` 子节点文案，回放侧不以密码框为身份；未在真机做密码框录制实测 |
| 7.7 | 停止或取消录制（悬浮条） | ✅ | 真机：点悬浮条「结束」(≈828,331) → 自动回到本 App 的「步骤预览」；截图 `macro-recording-settings.png` `macro-review.png`（取消见 7.3）|
| 7.8 | 删除录制步骤（预览页） | ✅ | 真机：预览页删除 6 步（含 ColorOS 安全弹窗乱步）→ 剩 2 步 [启动应用 com.android.settings, 等待页面「设置」]；`macro-review-8.png` → 保存为 2 步宏 |
| 7.9 | 回放成功 | ✅ | 真机：展开右轮盘选 `demo1` 单击中央 → 应用退后台 → 设置打开 → 悬浮条「正在执行：demo1」→「宏执行完成」；`macro-playing.png` `macro-play-done.png` |
| 7.10 | 节点等待超时 → 终止并提示失败步骤、不重试 | ✅ | 真机：`demo2`（WaitWindow「蓝牙」）先把设置切回首页再回放 → 悬浮条「第 2 步失败：等待页面「蓝牙」」并终止；`macro-play-failed.png` |
| 7.11 | 用户中断回放（「停止」/ 音量下键） | ⚠️ | 真机：「停止」(≈963,323) → 悬浮条「已停止回放」；`macro-play-cancelled.png`。**音量下键在 ColorOS 不回调 `onKeyEvent`**（日志无 key 事件，`macro-vol-cancel.png`），AOSP 行为已实现但本机不可用，故以悬浮条「停止」为主 |
| 7.12 | 无障碍未开启 → 跳转设置并返回刷新 | ⚠️ | 管理页显示「✔ 无障碍服务：已开启（可录制 / 回放宏）」并在 `LifecycleResumeEffect` 刷新状态（`accept-manage-rescan.png`）；真机主要以 adb 开启，未走「点击跳转系统无障碍页再返回」完整流程 |
| 7.13 | 删除宏条目 → 条目与 Macro 同步删除 | ✅ | 真机：管理页滚到 `demo2` 行点「删除」→ `db_probe` 显示 entries 与 macros 同步删除（`macro-review-demo2.png` 为删除前预览）|
| 7.14 | 不发起网络上传 | ✅ | 静态核查：`AndroidManifest.xml` 未声明 `INTERNET` 权限，应用无联网能力；宏仅存 Room 本地库 |

## 8. 需求 10 · `brand-logo`（品牌标识）

| # | Scenario | 结果 | 验证方式与证据 |
|---|---|---|---|
| 8.1 | `art/logo.svg` 与 `art/logo-512.png` 交付 | ✅ | 已生成：`art/logo.svg`(5984B)、`art/logo-512.png`(35558B)、`art/logo-192.png`、`art/logo-96.png`、`art/logo-48.png`；由 `tools/gen_logo.ps1` 从 Noto Sans SC Black 字形生成；目检通过 |
| 8.2 | 启动页（Splash）显示 logo | ✅ | 真机冷启动连拍：`logo-splash-1.png`（深蓝品牌底 + 圆角图标居中「扫！/码！」）|
| 8.3 | 关于页显示 logo 与应用名 | ✅ | 真机：`logo-about.png`（`ic_brand_logo` 矢量 +「扫！码！」+ 版本 0.1.0）|
| 8.4 | 自适应图标（前景 + 背景）桌面显示 | ✅ | 真机：桌面图标为深蓝 squircle + 2×2 艺术字；`logo-home.png`、放大图 `logo-home-icon-zoom.png` |
| 8.5 | Android 13+ 主题图标（monochrome） | ⚠️ | 资源已生成：`mipmap-anydpi-v33/ic_launcher.xml` 含 `<monochrome>` → `drawable/ic_launcher_monochrome.xml`（单色 #FFFFFFFF）；未在开启主题图标的桌面上目检 |
| 8.6 | 单色通知小图标 | ✅ | 资源已生成：`drawable/ic_stat_saoma.xml`（24dp 单色「扫」）；静态核查（当前通知渠道未在真机单独截图）|
| 8.7 | 48dp 桌面可读性 | ✅ | `art/logo-48.png` 目检仍可辨「扫码」二字与橙色感叹号 |
| 8.8 | 圆形遮罩不裁切主体文字 | ✅ | 以真机桌面图标像素做圆形遮罩模拟：`logo-round-mask-preview.png`（「扫！码！」完整未裁切；前景在 108dp 安全区 46×46 内）|
| 8.9 | 应用名「扫！码！」 | ✅ | 真机：桌面图标 `ui_dump` 见 `desc='扫！码！'`；桌面（负一屏/文件夹区域）图标下方名称显示「扫！码！」（`logo-home-label.png`）；`strings.xml` `app_name`；关于页标题「扫！码！」 |

---

## 9. 未验证 / 受限项汇总（如实记录）

| 项 | 原因 | 现有覆盖 |
|---|---|---|
| 默认桌面高级模式下的快捷方式扫描全链路（6.4–6.8、6.17–6.19、6.21） | 需把设备默认桌面切换为本应用（HOME role），影响用户当前桌面环境，未在真机执行切换 | `ShortcutScannerTest`(11) / `ShortcutClassifierTest`(7) / `ShortcutMergerTest` / `ShortcutScanCoordinatorTest` 覆盖；普通模式降级路径已真机验证（6.9/6.10） |
| 3.6 多品牌机型矩阵（MIUI / OriginOS / HarmonyOS / 原生 Android） | 仅一台 OnePlus PHB110（ColorOS / Android 16）可用 | 单机全流程验证 + 单测 |
| 5.4 静音 / 勿扰 / 省电模式下的音效与震动行为 | 未做真机专项测试 | SoundPool / Vibrator 常规 API，异常均 try/catch |
| 云闪付三项直达（沙箱/支付码） | 目标 Activity 未导出 + 无可用 scheme（task-2.4 §6.2） | 标记 `SHORTCUT_ONLY` + `MACRO_HINT`，提示自定义+录制宏 |
| 宏：音量下键取消回放 | ColorOS 不回调 `onKeyEvent`（`macro-vol-cancel.png`） | 悬浮条「停止」已实测可用；AOSP 行为保留实现 |
| 4.5 帧率量化（dumpsys gfxinfo） | 未采集 | 真机主观流畅、无 ANR/卡顿 |
| 主题图标（monochrome）目检 | 需在桌面开启「主题图标」 | 资源与 `<monochrome>` 声明已生成 |

## 10. 结论

- 10 条用户需求对应 5 个 capability：主流程（双半轮盘、展开/收起/拨动/吸附/中央启动、水滴最近使用、音效震动开关、内置目录直达、宏录制→编辑→回放→失败→取消→删除、品牌 logo/Splash/关于页/桌面图标）均已在真机 OnePlus PHB110 / Android 16 上实测通过，证据截图见 `docs/verify/shots/`。
- 受平台限制的项（默认桌面扫描、云闪付直达、ColorOS 音量键、ColorOS 弹窗）已如实降级并在界面中给出说明与替代路径（内置模板 / 自定义宏）。
- 单元测试 118 项全部通过；`gradlew assembleDebug` 产出可安装 APK（`app/build/outputs/apk/debug/app-debug.apk`）并在真机完成安装与主流程验证。
