# 任务 2.4 真机验证报告：直达参数与长按快捷方式

- 日期：2026-12-28
- 变更：`add-saoma-dual-wheel`（扫！码！）
- 结论版本：`app/src/main/assets/catalog.json`（schemaVersion 1，updatedAt 2026-12-28）

## 1. 验证环境

| 项 | 值 |
| --- | --- |
| 设备 | OnePlus PHB110（ColorOS） |
| 系统 | Android 16（API 36） |
| 分辨率 / 密度 | 1440×3216 / 480dpi（override 640） |
| 微信 | 8.0.81（`com.tencent.mm`） |
| 支付宝 | 12.12.62.8000（`com.eg.android.AlipayGphone`） |
| 云闪付 | 10.4.0（`com.unionpay`） |
| 工具链 | adb（`F:\ai-touching-toolchains\android-sdk\platform-tools\adb.exe`）、JDK 17、Gradle 8.11.1、Android SDK 35 |

> 测试期间设备上有另一个应用的 instrumented test（`com.gouying.app.test`）反复把 `com.gouying.app` 拉到前台；出现干扰时会重测或强制停止该测试应用后再测，不影响下列结论。

## 2. 结论摘要

1. **支付宝三项全部直达可用**（DEEPLINK）：
   - 扫一扫 `alipays://platformapi/startapp?saId=10000007` → `MainCaptureActivity` ✓
   - 付款码 `alipays://platformapi/startapp?appId=20000056` → `OnsitepayActivity`（页面文字确认）✓
   - 乘车码 `alipays://platformapi/startapp?saId=200011235` → `CSGAPushActivity`（落点与桌面固定快捷方式「支付宝乘车码」一致，FLAG_SECURE 保护）✓（间接）
2. **微信扫一扫 / 收付款可用**，但不能用 `weixin://` scheme，必须用**显式 Intent**（等价于长按快捷方式的分发 Intent）：
   - action `com.tencent.mm.ui.ShortCutDispatchAction` + component `com.tencent.mm/com.tencent.mm.ui.LauncherUI`
   - extra `LauncherUI.Shortcut.LaunchType` = `launch_type_scan_qrcode`（扫一扫）或 `launch_type_offline_wallet`（收付款）
   - 普通 String extra 即可被微信 8.0.81 识别（原始快捷方式为 PersistableBundle）
   - 对照测试：`launch_type_invalid_xyz` 只停在 `LauncherUI`，证明参数真实生效
3. **微信乘车码无直达参数**：微信 8.0.81 长按快捷方式只有扫一扫 / 收付款 / 我的二维码 → 标记 `MACRO_HINT`。
4. **云闪付三项暂时无法直达**（扫一扫、收付款、乘车码「出行」）：
   - 长按快捷方式目标 `com.unionpay/.activity.UPActivity3DTouch` **未导出**，显式 Intent 启动抛 `SecurityException: Permission Denial ... not exported`
   - 普通 App 调用 `LauncherApps.getShortcuts` 抛 `SecurityException: Caller can't access shortcut information`（即使系统设置已允许「使用情况访问」`GET_USAGE_STATS=allow`、Manifest 声明了 `PACKAGE_USAGE_STATS`）
   - `upwallet://` 仅打开云闪付首页；`uppaywallet://` 解析到 `UPActivityScanCodePayEntry`（公交地铁乘车码页），但整页被加载遮罩卡住、点击无响应（晚间复测修正，见 §6），不采用
   - 标记 `SHORTCUT_ONLY` + `MACRO_HINT`，快捷方式模板记录在 `shortcutRef` 里（仅默认桌面模式可用）
5. **平台级发现**：Android 16 上 `ShortcutService` 仅放行**默认桌面**（HOME role）读写/触发其他应用快捷方式；公开的 `PACKAGE_USAGE_STATS` 已不足以获得快捷方式宿主权限。因此需求 7「初始化扫描本机长按快捷方式」只在**本应用为默认桌面**时可用；普通模式需降级为「内置已验证模板 + 自定义宏」。参考：HomeLink（LSPosed 模块）README 对同一判定点的说明。
6. **微信 scheme 全部失效**：`weixin://scanqrcode` 启动后 1s 内退回桌面；`weixin://dl/scan` 落到 webview「提示：对不起，当前页面无法访问」。
7. **ColorOS 跨应用启动确认弹窗**（晚间复测发现）：普通 App 通过 scheme / 显式 Intent 打开另一 App 时，ColorOS 可能弹出系统弹窗「“<发起方>”想要打开“<目标>”小程序」（含「始终允许打开」复选框 +「取消」/「打开」）。勾选后当次可进入，但后续再次跳转仍可能复弹（force-stop 目标后复现），属系统行为、应用不可控；应用首次跳转前应给出提示。
8. **支付宝收钱可用**（晚间复测新增）：`alipays://platformapi/startapp?appId=20000123` → `PayeeQRActivity`（页面文字「收钱 / 个人收钱 / 设置金额」），与支付宝长按快捷方式 `1003` 的 `KEY_SCHEME` 一致；暂未写入 catalog（不属于 2.4 约定的条目范围）。

## 3. 设备上的长按快捷方式原始数据

通过 `adb shell cmd shortcut get-shortcuts <pkg>`（shell 身份可读）取得：

### 微信 `com.tencent.mm`（3 条，均 Dynamic）

| id | 标签 | 目标 | 启动方式 |
| --- | --- | --- | --- |
| `launch_type_scan_qrcode` | 扫一扫 | `com.tencent.mm/.ui.LauncherUI` | action `com.tencent.mm.ui.ShortCutDispatchAction` + PersistableBundle `LauncherUI.Shortcut.LaunchType=launch_type_scan_qrcode` |
| `launch_type_offline_wallet` | 收付款 | 同上 | 同上，值 `launch_type_offline_wallet` |
| `launch_type_my_qrcode` | 我的二维码 | 同上 | 同上，值 `launch_type_my_qrcode` |

### 支付宝 `com.eg.android.AlipayGphone`

| id | 标签 | 原始启动方式 |
| --- | --- | --- |
| 1001 | 扫一扫 | `ShortcutsLauncherActivity` + {KEY_APP_ID=10000007, KEY_SCHEME=`alipays://platformapi/startapp?appId=10000007&sourceId=scan3dtouch`} |
| 1002 | 收付款 | 同上 + {KEY_APP_ID=20000056, KEY_SCHEME=`alipays://platformapi/startapp?appId=20000056`} |
| 1003 | 收钱 | 同上 + {KEY_APP_ID=20000123, KEY_SCHEME=`alipays://platformapi/startapp?appId=20000123`}（已解析，未启动验证） |
| 1000 | 更多设置 | 同上（设置页，不纳入目录） |
| 20002047（Pinned） | 支付宝乘车码 | VIEW `alipays://platformapi/...`（dumpsys 截断，未取到完整 URI）+ cmp `com.alipay.mobile.quinox.LauncherActivity.alias` + {directly=true, fromDesktop=true} |

### 云闪付 `com.unionpay`（4 条，均 Dynamic）

| id | 标签 | 目标 Activity | `shortcur_extra` |
| --- | --- | --- | --- |
| id0 | 扫一扫 | `com.unionpay/.activity.UPActivity3DTouch` | `{"chName":"扫一扫","dest":"/upwallet/scan","icon":0,"select":"0","type":"native"}` |
| id1 | 收付款 | 同上（未导出） | `{"chName":"收付款","dest":"/up_payment/qrCode","icon":0,"select":"0","type":"native"}` |
| id2 | 出行 | 同上（未导出） | `{"chName":"出行","dest":"rnhtmlridingcode","icon":0,"select":"0","type":"rn"}` |
| id3 | 更多设置 | 同上（未导出） | `{"chName":"更多设置","dest":"rnshortcutsetting",...}` |

云闪付外露 scheme（`dumpsys package com.unionpay` 的 Activity Resolver Table）：`upwallet` → `UPActivityStartTransition`；`uppaywallet` → `UPActivityScanCodePayEntry`；`upopen` / `upcommon` / `upauth` / `upwrp` / `upclientv3` / `chsp`、`tencent100875153`、`upvivopush`。

## 4. 逐项验证结果

| 条目 | 轮盘 | 方式 | 参数 | 结果 | 证据 |
| --- | --- | --- | --- | --- | --- |
| 微信扫一扫 | LEFT | INTENT | action `com.tencent.mm.ui.ShortCutDispatchAction`，cmp `com.tencent.mm/com.tencent.mm.ui.LauncherUI`，extra `LauncherUI.Shortcut.LaunchType=launch_type_scan_qrcode` | ✅ verified | 前台 `com.tencent.mm/.plugin.scanner.ui.BaseScanUI` 持续 ≥8s；无效值对照停在 `LauncherUI` |
| 支付宝扫一扫 | LEFT | DEEPLINK | `alipays://platformapi/startapp?saId=10000007` | ✅ verified | 前台 `com.eg.android.AlipayGphone/com.alipay.mobile.scan.as.main.MainCaptureActivity` |
| 支付宝扫一扫（备用） | LEFT | DEEPLINK | `alipays://platformapi/startapp?appId=10000007&sourceId=scan3dtouch` | ✅ verified | 前台 `MainCaptureActivity` |
| 云闪付扫一扫 | LEFT | SHORTCUT_ONLY | 见 shortcutRef id0 | ⛔ blocked | 显式 Intent：`not exported from uid 10325`；getShortcuts：`Caller can't access shortcut information` |
| 微信收付款 | RIGHT | INTENT | 同上，extra `=launch_type_offline_wallet` | ✅ verified | 前台 `com.tencent.mm/.framework.app.UIPageFragmentActivity`（FLAG_SECURE 黑屏）；无效值对照停在 `LauncherUI` |
| 支付宝付款码 | RIGHT | DEEPLINK | `alipays://platformapi/startapp?appId=20000056` | ✅ verified | 前台 `OnsitepayActivity`；UI 文本：收付款 / 向商家付款 / 收钱 / 碰一下 / 分期付款码 / 转账 |
| 支付宝乘车码 | RIGHT | DEEPLINK | `alipays://platformapi/startapp?saId=200011235` | ✅ verified（间接） | 前台 `CSGAPushActivity`（FLAG_SECURE），与桌面固定快捷方式「支付宝乘车码」落点一致 |
| 微信乘车码 | RIGHT | MACRO_HINT | — | ⛔ blocked | 微信无乘车码快捷方式；weixin scheme 不可用 |
| 云闪付收付款 | RIGHT | SHORTCUT_ONLY | shortcutRef id1 | ⛔ blocked | 同云闪付扫一扫 |
| 云闪付乘车码（出行） | RIGHT | SHORTCUT_ONLY | shortcutRef id2 | ⛔ blocked | 同云闪付扫一扫 |
| 支付宝 / 微信医保码 | RIGHT | MACRO_HINT | — | ⚪ not_tested | 本次未覆盖，需宏补齐或后续验证 |

方案层面的额外尝试：

| 尝试 | 结果 |
| --- | --- |
| `weixin://scanqrcode` | 解析到 `WXCustomSchemeEntryActivity`，启动后 1s 内退回桌面（微信 8.0.81 不可用） |
| `weixin://dl/scan` | 落到 `MMWebViewUI` 显示「提示：对不起，当前页面无法访问」 |
| `upwallet://` | 打开云闪付首页（UI 文本：收付款 / 出行 / 扫一扫 / 转账…），非直达 |
| `uppaywallet://` | 冷启动前台为 `UPActivityScanCodePayEntry`，但 9s 后窗口透明无内容（UI 文本 0、截图为桌面+启动卡片），不采用 |
| 普通 App 调 `LauncherApps.getShortcuts`（已授予 `GET_USAGE_STATS=allow` + Manifest `PACKAGE_USAGE_STATS`） | 仍抛 `SecurityException: Caller can't access shortcut information` |
| 显式 Intent 启动云闪付 `UPActivity3DTouch` | `SecurityException: Permission Denial ... not exported from uid 10325` |
| 支付宝收钱 `alipays://platformapi/startapp?appId=20000123` | 解析到 `SchemeLauncherActivity`（未启动验证，不纳入目录） |

## 5. 复现步骤

前置：`ADB=` 指向 adb（本机 `F:\ai-touching-toolchains\android-sdk\platform-tools\adb.exe`）。

```powershell
# 1) 列出长按快捷方式（shell 身份可读）
& $ADB shell cmd shortcut get-shortcuts com.tencent.mm
& $ADB shell cmd shortcut get-shortcuts com.eg.android.AlipayGphone
& $ADB shell cmd shortcut get-shortcuts com.unionpay

# 2) 读界面文字（微信/支付宝受保护页面为空属正常）
& $ADB shell am start -W -a android.intent.action.VIEW -d "alipays://platformapi/startapp?appId=20000056"
Start-Sleep 3
& $ADB shell "dumpsys activity activities | grep topResumedActivity | head -1"
& $ADB shell "uiautomator dump /data/local/tmp/ui.xml; cat /data/local/tmp/ui.xml"   # 取 text 属性

# 3) 微信显式 Intent（经 tools/shortcut-probe 的 wechat_scan / wechat_pay 命令，或自建 am start 无法传该 action+extra 组合时用它）
#    构建并安装探测 APK：
$env:JAVA_HOME='F:\ai-touching-toolchains\jdk-17'
$env:GRADLE_USER_HOME='F:\ai-touching-toolchains\gradle-home'
& 'F:\ai-touching-toolchains\gradle-8.11.1\bin\gradle.bat' -p tools\shortcut-probe assembleDebug --no-daemon
& $ADB install -r tools\shortcut-probe\app\build\outputs\apk\debug\app-debug.apk
& $ADB shell am start -n com.saoma.probe/.ProbeActivity --es cmd wechat_scan
& $ADB shell "dumpsys activity activities | grep topResumedActivity | head -1"   # 应见 BaseScanUI
& $ADB shell am start -n com.saoma.probe/.ProbeActivity --es cmd wechat_pay
& $ADB shell "dumpsys activity activities | grep topResumedActivity | head -1"   # 应见 UIPageFragmentActivity
& $ADB shell am start -n com.saoma.probe/.ProbeActivity --es cmd up_scan        # 应记录 SecurityException not exported

# 4) 观察 getShortcuts 在普通 App 下的行为（探测 APK 的 list 命令）
& $ADB shell am start -n com.saoma.probe/.ProbeActivity --es cmd list
& $ADB logcat -d -s SaomaProbe   # 期望：EX|java.lang.SecurityException: Caller can't access shortcut information
```

探测 APK 源码位于 `tools/shortcut-probe/`（仅用于验证，不属于正式应用）：

- `cmd=list`：`LauncherApps.getShortcuts` 读取完整 Intent/extras 并写入 logcat（tag `SaomaProbe`）
- `cmd=start_shortcut` / `start_intent`：测试 `LauncherApps.startShortcut` 与直接 startActivity 快捷方式 Intent
- `cmd=uri`：ACTION_VIEW 启动任意 URI
- `cmd=explicit` / `wechat_scan` / `wechat_pay` / `up_scan` / `up_pay` / `up_ride`：显式 Intent 测试

## 6. 晚间复测（无干扰环境）

第一轮验证期间设备上有 `com.gouying.app.test` 反复抢占前台；用户停掉该测试后，于 2026-12-28 21:42–21:51 在干净环境（前台停在家桌面、无并发测试）逐项重跑，补齐/修正结论如下。

### 6.1 逐项复测结果

| 条目 | 启动方式 | 落点（topResumedActivity） | 判定 | 备注 |
| --- | --- | --- | --- | --- |
| 微信扫一扫 | 显式 INTENT `launch_type_scan_qrcode` | `com.tencent.mm/.plugin.scanner.ui.BaseScanUI` | ✓ 复现 | 冷启动（force-stop 后）一致 |
| 微信收付款 | 显式 INTENT `launch_type_offline_wallet` | `com.tencent.mm/.framework.app.UIPageFragmentActivity` | ✓ 复现 | FLAG_SECURE：uiautomator 仅返回单个空节点 |
| 支付宝扫一扫 | DEEPLINK `saId=10000007` | `com.alipay.mobile.scan.as.main.MainCaptureActivity` | ✓ 复现 | 冷启动一致 |
| 支付宝付款码 | DEEPLINK `appId=20000056` | `com.alipay.mobile.onsitepay.merge.OnsitepayActivity` | ✓ 复现 | UI 文本含「收付款 / 向商家付款 / 收钱 / 点击可查看付款码数字」 |
| 支付宝乘车码 | DEEPLINK `saId=200011235` | `com.alipay.android.phone.xriver.bundlex.CSGAPushActivity` | ✓ 复现 | 冷启动一致；页面受保护，无 UI 文本 |
| 支付宝收钱（新增） | DEEPLINK `appId=20000123` | `com.alipay.mobile.payee.ui.PayeeQRActivity` | ✓ 新验证 | UI 文本「收钱 / 个人收钱 / 设置金额 / 保存图片」；与快捷方式 `1003` 的 `KEY_SCHEME` 一致 |
| 云闪付扫一扫 / 收付款 | 显式 INTENT | —— | ⛔ 仍不可用 | 目标 Activity 未导出（见 6.2） |
| 云闪付乘车码（出行） | DEEPLINK `uppaywallet://` | `UPActivityScanCodePayEntry` | ⛔ 不采用 | 见 6.2 |

### 6.2 云闪付复测与结论修正

- 显式 INTENT 启动以下三个 Activity 均抛 `SecurityException: Permission Denial ... not exported from uid 10325`：
  - `com.unionpay/.activity.UPActivityScan`（从云闪付首页点「扫一扫」进入的页面）
  - `com.unionpay/.activity.payment.UPActivityPaymentQrCodeOutNew`（从首页点「收付款」进入的页面）
  - `com.unionpay/.activity.react.UPActivityReactNative`（从首页点「出行」进入的页面）
- `uppaywallet://`（探针与 `am start` 从 shell 都试过）：前台为 `UPActivityScanCodePayEntry`，能看到「公交地铁·合肥」乘车码页与实时公交数据，但整页被半透明遮罩 + 居中云闪付 logo 卡片卡住，点击「地铁」标签、返回箭头均无响应，等待 10s+ 不消失；有时直接黑屏只剩 logo 卡片。
- 从云闪付自家首页点「出行」（`UPActivityReactNative`）在本机同样长时间黑屏，判断是云闪付 App / 网络状态问题，而不是 `uppaywallet://` 深链独有；无论原因，均不满足「直达可用」标准。
- 结论不变：三项均保持 `SHORTCUT_ONLY` + `MACRO_HINT`；catalog 的 `verification.note` 已把原来「页面未渲染 / 窗口透明无内容」修正为上述精确描述。

### 6.3 ColorOS 跨应用启动确认弹窗（新发现）

- 现象：probe 通过 `alipays://...` 启动支付宝时，前台出现 `com.oplus.securitypermission/.permission.ui.AppStartConfirmDialogActivity`，文案为「“SaomaProbe”想要打开“支付宝”小程序」，控件为「始终允许打开」复选框（`checked=false`）+「取消」/「打开」。
- 测试路径：勾选「始终允许打开」→ 点「打开」→ 当次直接进入目标页；紧接着再跳转一次也直接进入（未复弹）。但之后再次跳转（force-stop 目标 App 后）又出现弹窗，说明该授权在实测中并不持久。
- 影响：正式应用首次跳转也大概率会撞到该弹窗，用户需点「打开」（或先勾选「始终允许打开」）。这不是应用能绕过的限制，已在 `design.md` Risks 中登记，后续 UI 需提供首次跳转说明。
- 复现弹窗按钮坐标（1440×3216）供自动化脚本参考：复选框 (352, 2776)、「打开」(1050, 2947)、「取消」(约 450, 2947)。

### 6.4 复测命令（可复用）

```powershell
$ADB = 'F:\ai-touching-toolchains\android-sdk\platform-tools\adb.exe'
# 微信收付款（冷启动）
& $ADB shell am force-stop com.tencent.mm
& $ADB shell am start -n com.saoma.probe/.ProbeActivity --es cmd wechat_pay
Start-Sleep 3; & $ADB shell "dumpsys activity activities | grep topResumedActivity | head -1"
# 支付宝乘车码（冷启动）
& $ADB shell am force-stop com.eg.android.AlipayGphone
& $ADB shell am start -n com.saoma.probe/.ProbeActivity --es cmd uri --es uri "alipays://platformapi/startapp?saId=200011235"
Start-Sleep 4; & $ADB shell "dumpsys activity activities | grep topResumedActivity | head -1"
# 云闪付：三个页面 Activity 均未导出
& $ADB shell am start -n com.saoma.probe/.ProbeActivity --es cmd explicit --es comp "com.unionpay/.activity.payment.UPActivityScan"
& $ADB logcat -d -s SaomaProbe   # 期望 EX|java.lang.SecurityException ... not exported
```

## 7. 对设计与任务的回写

- `design.md` §3：新增 `INTENT` 启动类型（action + component + extras + flags）；微信两项改为显式 Intent；支付宝三项写入已验证 URI；云闪付标记 `SHORTCUT_ONLY` + `MACRO_HINT`。
- `design.md` §4：快捷方式扫描改为「默认桌面（HOME role）才具备宿主权限」；普通模式直接跳过并降级到内置模板 + 宏，不再依赖 `PACKAGE_USAGE_STATS`。
- `specs/shortcut-catalog/spec.md`：扫描需求补充「具备 `hasShortcutHostPermission()` 时才执行」及普通模式降级场景；新增「直达参数模板（DEEPLINK / INTENT）」需求。
- `specs/quick-code-launch/spec.md`：启动器支持 `INTENT` 类型并补充微信显式 Intent 场景。
- `tasks.md`：2.3、2.4 勾选完成；3.1 / 3.5 / 6.1 按新结论调整。
