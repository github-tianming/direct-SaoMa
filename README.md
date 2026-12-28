# 扫！码！

安卓端双半轮盘快捷扫码 / 码包启动器：左轮盘 = 扫一扫集合，右轮盘 = 各种码集合；按住半屏向内滑展开、拨动吸附、**单击居中项直达**；顶部水滴式容器展示最近使用条目，单击即用。

> 设计、规格与任务见 `openspec/changes/add-saoma-dual-wheel/`（`proposal.md`、`design.md`、`tasks.md`、`specs/`）。
> 真机验证：`docs/verify/task-2.4-device-verification.md`（直达参数与快捷方式）、`docs/verify/acceptance-checklist.md`（逐 scenario 真机验收清单）、截图 `docs/verify/shots/`。
> 参考资料与许可证：`docs/references.md`。

## 功能概览

- **左右双半轮盘主屏**：左「扫一扫 →」/ 右「← 码」，按住半屏向内滑展开（阈值 48dp 或 600dp/s），另一侧缩放置底；反向滑、点空白或返回键收起。
- **拨动 + 吸附 + 中央放大**：沿弧线拨动条目，距中心越远越小；松手吸附最近项并首尾循环；只有居中项可执行，单击中央大图标即启动。
- **音效与震动**：越项 tick / 吸附 snap / 展开 / 启动提示音（SoundPool）+ `VibrationEffect` 轻震，30ms 节流；管理页可分别关闭，独立持久化（DataStore）。
- **顶部水滴式「最近使用」容器**：贴顶下垂的水滴轮廓 + 高光渐变，显示最近一次成功启动的条目（图标 + 名称 + 「最近」），单击直接启动；无记录时隐藏；轮盘展开时不遮挡中央焦点。
- **启动链路**：`INTENT`（微信扫一扫 / 收付款显式 Intent）、`DEEPLINK`（支付宝扫一扫 / 付款码 / 乘车码）、`SHORTCUT`（默认桌面高级模式）、`MACRO`（无障碍回放）；按 `fallbacks` 逐级降级，失败不崩溃并引导录制宏。
- **内置目录** `assets/catalog.json`（11 条，含真机验证信息）：微信 / 支付宝 / 云闪付的扫一扫、收付款、乘车码、医保码。
- **本机长按快捷方式扫描**：仅在应用为默认桌面（HOME role）时执行 `LauncherApps.getShortcuts` 并自动归类（左 = 扫一扫 / 右 = 码 / 待确认）；普通模式安全跳过，改用内置已验证模板 + 自定义宏，管理页明确说明并提供可选的「设为默认桌面以开启自动扫描（高级）」入口（需二次确认）。
- **自定义入口 + 宏录制回放**：新建自定义（名称 / 轮盘 / 图标 / 目标应用）→ 无障碍服务录制点击、滚动、页面等待（悬浮控制条：结束 / 取消）→ 步骤预览可删改、可插入等待 / 启动应用 / 返回 → 保存进轮盘；回放节点点击优先（上溯 clickable 父节点 → bounds 中心坐标兜底）、`dispatchGesture` 点击滑动、5s 轮询超时即终止并提示失败步骤、悬浮条「停止」可中断。宏仅存本地（应用无 `INTERNET` 权限）。
- **品牌**：`art/logo.svg` / `art/logo-512.png`（「扫！码！」艺术字）；自适应图标（前景 + 渐变背景）、Android 13+ monochrome、通知小图标；Splash（core-splashscreen）与关于页展示 logo。

## 当前状态

- 除下方列出的 3.6 / 5.4 / 6.4 三项外，任务 1.1 – 9.4 均已完成（`openspec/changes/add-saoma-dual-wheel/tasks.md`；9.4 为新增的 openspec 校验项）；`openspec validate add-saoma-dual-wheel --strict --no-color` 通过。
- 单元测试：`gradlew testDebugUnitTest` → 14 个套件 / **118 项全部通过**。
- 真机：OnePlus PHB110（ColorOS / Android 16，1440×3216）安装并跑通主流程，详见 `docs/verify/acceptance-checklist.md`。
- 未完成 / 受平台限制项（如实记录）：
  - 3.6 多品牌机型矩阵（仅 1 台设备）；5.4 静音 / 勿扰 / 省电模式专项验证；
  - 6.4 云闪付三项为 `SHORTCUT_ONLY`（普通模式需自定义宏）；默认桌面高级模式下的扫描全链路未在真机切换默认桌面实测；
  - ColorOS 不回调 `onKeyEvent` → 音量下键取消回放仅保留实现，实际用悬浮条「停止」；
  - ColorOS 会周期性弹「检测到“扫！码！”获取无障碍权限」（点「保持开启」），跨应用跳转可能弹系统确认框（点「打开」）。

## 环境要求

| 项 | 版本 |
| --- | --- |
| JDK | 17（`JAVA_HOME`） |
| Android SDK | platform 35、build-tools 35（`ANDROID_HOME` 或 `local.properties` 的 `sdk.dir`） |
| Gradle | 8.11.1（仓库自带 wrapper，无需本机安装） |
| 设备 | Android 8.0+（minSdk 26），targetSdk 35 |

本机工具链示例（不在 PATH，可用环境变量指定）：

```powershell
$env:JAVA_HOME = 'F:\ai-touching-toolchains\jdk-17'
$env:ANDROID_HOME = 'F:\ai-touching-toolchains\android-sdk'
$env:GRADLE_USER_HOME = 'F:\ai-touching-toolchains\gradle-home'
```

## 构建与测试

```powershell
# Windows：单测 + 构建
.\gradlew.bat testDebugUnitTest assembleDebug
```

```bash
# macOS / Linux
./gradlew testDebugUnitTest assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`（applicationId `com.saoma.quickwheel`，versionName `0.1.0`）。

## 安装

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
# 或指定 adb 路径（本机示例）
& 'F:\ai-touching-toolchains\android-sdk\platform-tools\adb.exe' install -r app\build\outputs\apk\debug\app-debug.apk
```

开启无障碍（宏录制 / 回放需要；也可在系统设置 → 无障碍中手动开启「扫！码！宏录制」）：

```powershell
adb shell settings put secure enabled_accessibility_services 'com.saoma.quickwheel/com.saoma.quickwheel.a11y.SaoMaAccessibilityService'
adb shell settings put secure accessibility_enabled 1
```

> 注意：`install -r` 与 `am force-stop` 之后 ColorOS 会清掉上述无障碍设置，需要重新执行后再启动应用。

## 目录结构

```
app/
  build.gradle.kts
  src/main/
    AndroidManifest.xml                 # 权限、MainActivity、LauncherHomeAlias（默认禁用）、无障碍服务
    assets/catalog.json                 # 内置目录（11 条，真机验证版）
    java/com/saoma/quickwheel/
      SaoMaApp.kt / MainActivity.kt     # Application（DB/仓库/扫描协调器/设置）与单 Activity 入口
      data/                             # 模型、Room、仓库、设置、内置目录解析、启动能力规划
      scanner/                          # ShortcutScanner / Classifier / Merger / Coordinator / LauncherApps 网桥
      launch/                           # LaunchDispatcher（纯决策）+ AndroidLaunchExecutor（真实执行）
      a11y/                             # 无障碍服务、宏录制器、回放器、悬浮条、会话状态
      fx/SaoMaFx.kt                     # SoundPool 音效 + VibrationEffect 震动 + 30ms 节流
      ui/wheel/                         # WheelScreen / WheelMath / RecentDrop / EntryIcon
      ui/manage/                        # ManageScreen / LauncherRole
      ui/macro/MacroCreateScreen.kt     # 新建自定义 + 录制预览编辑
      ui/SaoMaRoot.kt / AboutScreen.kt / BrandLogo.kt
      ui/theme/Theme.kt                 # 深色 / 浅色主题（品牌色）
    res/
      drawable/                         # ic_launcher_foreground / background / monochrome / brand_logo / stat_saoma
      mipmap-anydpi-v26 & v33/          # 自适应图标（v33 含 monochrome）
      raw/                              # tick / snap / expand / launch 音效
      values(-night)/ xml/              # 主题（含 Splash）、颜色、字符串、无障碍配置
art/                                    # logo.svg + logo-512 / 192 / 96 / 48.png（品牌源文件）
tools/                                  # gen_logo.ps1 / gen_sounds.py / shot.py / ui_dump.py / db_probe.py / idea_mcp.py / shortcut-probe/
docs/                                   # references.md、verify/（验证报告、验收清单、截图）
openspec/changes/add-saoma-dual-wheel/  # 规格、设计、任务
```

## 权限与平台说明

- `QUERY_ALL_PACKAGES`：枚举已安装应用与长按快捷方式。
- `VIBRATE`：拨动 / 吸附触感反馈。
- `POST_NOTIFICATIONS`：Android 13+ 宏录制 / 回放前台通知。
- `SaoMaAccessibilityService`：可选开启，仅用于用户显式触发的宏录制 / 回放；不采集密码与验证码文本。
- 无 `INTERNET` 权限：应用不联网、不上传数据；宏与使用记录仅存本地 Room。
- 读取他应用长按快捷方式需本应用为**默认桌面**（HOME role，Android 16 真机实测 `PACKAGE_USAGE_STATS` 不足）；普通模式使用内置已验证模板（微信 / 支付宝的 INTENT / DEEPLINK）+ 自定义宏。
- ColorOS 等系统在跨应用跳转时可能弹系统确认框（「“扫！码！”想要打开…」），需用户点「打开」或勾选「始终允许打开」；周期性会弹无障碍安全提醒，点「保持开启」即可。
