# Tasks: add-saoma-dual-wheel

## 1. 项目脚手架
- [x] 1.1 初始化 Android 工程（Kotlin 2.x + Compose BOM + AGP 8.x；applicationId `com.saoma.quickwheel`；minSdk 26 / targetSdk 35）→ 已产出 `settings.gradle.kts` / `build.gradle.kts` / `gradle.properties` / `local.properties` 与 Gradle 8.11.1 wrapper（`gradlew` / `gradlew.bat`）
- [x] 1.2 配置 `gradle/libs.versions.toml` 与依赖（Compose、Room、DataStore、kotlinx.serialization、Lifecycle、Coroutines）→ AGP 8.7.3 / Kotlin 2.1.21 / KSP 2.1.21-2.0.2 / Compose BOM 2024.12.01 / Room 2.7.2 / DataStore 1.1.1 / serialization 1.7.3 / Coroutines 1.9.0 / Navigation 2.8.5 / core-splashscreen 1.0.1
- [x] 1.3 单 Activity 入口 `MainActivity`，启用 edge-to-edge、深色 / 浅色主题 → `MainActivity` + `ui/theme/Theme.kt`（浅色暖白 / 深色墨蓝）；真机安装启动正常，浅色 / 深色截图确认
- [x] 1.4 配置 `AndroidManifest.xml`：`QUERY_ALL_PACKAGES`、`VIBRATE`、`POST_NOTIFICATIONS` 权限与无障碍服务声明 → 已声明 `SaoMaAccessibilityService` 与 `res/xml/accessibility_service_config.xml`（canPerformGestures / canRetrieveWindowContent / flagReportViewIds / flagRetrieveInteractiveWindows）；服务逻辑已于 7.x 补齐
- [x] 1.5 写 `README.md`（构建与安装：`gradlew assembleDebug` 产出 APK 及安装方式）→ 含环境要求、构建 / 安装命令、目录结构、权限与平台说明

## 2. 数据模型与目录
- [x] 2.1 定义 `Entry`、`WheelSide`、`EntryKind`、`LaunchSpec` 及 Room 实体 / DAO → `data/model/Models.kt`（Entry / WheelSide / EntryKind / EntryStatus / LaunchSpec[Intent·DeepLink·Shortcut·MacroRef] / ShortcutRef / Verification / EntryOverride / UsageRecord / Macro）；`data/db/`（entries / entry_overrides / usage_records / macros 四表 + 4 个 DAO + `SaoMaDatabase` v1）；`data/catalog/CatalogLoader.kt` 解析内置目录 DTO 并映射为条目
- [x] 2.2 定义 `Macro`、`MacroStep`（TapNode / TapXY / Swipe / Wait / WaitWindow / LaunchApp / Scroll / Back）与 kotlinx.serialization 编解码 → `data/model/MacroStep.kt`（含 NodeSelector / NodeBounds / ScrollDirection / delayBeforeMs）与 `MacroCodec.kt`（type 判别符、未知字段忽略）；`MacroCodecTest` 7 项通过
- [x] 2.3 编写 `assets/catalog.json` 内置目录（微信、支付宝、云闪付的扫一扫 / 付款码 / 乘车码 / 医保码等）→ 已产出 `app/src/main/assets/catalog.json`（11 条，含验证信息）
- [x] 2.4 真机逐项验证 deep link / scheme 可达性，修正目录并标注 `SHORTCUT_ONLY` / `MACRO_HINT` → OnePlus PHB110 / Android 16：微信扫一扫 / 收付款（显式 INTENT ✓）、支付宝扫一扫 / 付款码 / 乘车码（DEEPLINK ✓）、微信乘车码 / 云闪付三项 / 医保码（SHORTCUT_ONLY / MACRO_HINT）；记录见 `docs/verify/task-2.4-device-verification.md`
- [x] 2.5 仓库层：条目 CRUD、最近使用记录、用户覆盖（禁用 / 排序 / 归类）持久化 → `data/repo/EntryRepository.kt`（observeEntries / observeWheel / observeLatestUsable / seedBuiltin / upsertEntries / deleteEntry / setEnabled / setWheel / reorderWheel / clearOverride / recordUsage / saveMacro / deleteMacro，事务 + 不覆盖用户调整）+ `EntryRules.kt`（纯合并 / 排序 / 最新可用选择）；`EntryRulesTest` 10 项、`CatalogLoaderTest` 2 项通过

## 3. 本机快捷方式扫描（需求 7）
- [x] 3.1 实现 `ShortcutScanner`：先查 `LauncherApps.hasShortcutHostPermission()`；为 true（默认桌面）时用 `LauncherApps.getShortcuts` 遍历可启动包（flags = DYNAMIC | MANIFEST | PINNED）提取标签 / Intent / 图标；为 false 时安全跳过并进入普通模式降级 → `scanner/ShortcutScanner.kt`（`ShortcutGateway` 可替换数据源 + `ScanMode.LAUNCHER / NORMAL` + `ScanResult`，SecurityException 中途失效降级不崩溃，单包异常跳过续扫，重复 `pkg#id` 去重）+ `scanner/LauncherAppsGateway.kt`（真机 LauncherApps 实现）；`ShortcutScannerTest` 11 项通过
- [x] 3.2 实现关键词分类器（左 = 扫一扫 / 右 = 码 / 待确认；「扫」优先）并补单元测试 → `scanner/ShortcutClassifier.kt`（trim + 小写 + 去空白，标签 + 长标签 + 快捷方式 id，扫优先，未命中 PENDING）；`ShortcutClassifierTest` 7 项通过
- [x] 3.3 首次初始化与每次冷启动的异步扫描 + 去重合并（保留用户禁用 / 排序 / 归类）→ `scanner/ShortcutScanCoordinator.kt`（`refreshAsync` 冷启动异步、`refreshNow` Mutex 串行、`refreshManual` 跳过防抖；普通模式返回 NORMAL 不写库）+ `scanner/ShortcutMerger.kt`（合并计划：upsert / 清理旧扫描条目 / 统计）+ `SaoMaApp` 启动时调用；`ShortcutScanCoordinatorTest` / `ShortcutMergerTest` 通过；真机普通模式冷启动不崩溃（`db_probe`：内置 11 条 + 1 条自定义宏保持稳定，无重复/丢失）
- [x] 3.4 监听 `LauncherApps.Callback`（或包变动广播）防抖 1s 增量刷新 + 手动「重新扫描」→ `scanner/LauncherAppsChangeWatcher.kt`（`LauncherApps.Callback` 包装为 `PackageChangeWatcher`）+ 协调器 `onPackageChanged` 1s 防抖 + 管理页「重新扫描」；真机点击「重新扫描」后状态卡更新为「上次扫描：已跳过（普通模式不读取快捷方式；设为默认桌面后可自动扫描）」（`accept-manage-rescan.png`）
- [x] 3.5 权限 / 角色引导：说明「读取他应用快捷方式需本应用为默认桌面」（实测 `PACKAGE_USAGE_STATS` 不足），提供可选「设为默认桌面以开启自动扫描」入口（明确确认）与普通模式降级提示 → `ui/manage/LauncherRole.kt`（仅确认后启用 `LauncherHomeAlias` + 申请 `ROLE_HOME`，管理页 `showLauncherConfirm` 二次确认对话框）+ 管理页 `ScanStatusCard` / `GuideCard`；真机见 `accept-manage-rescan.png`
- [ ] 3.6 真机矩阵验证（MIUI / ColorOS / OriginOS / HarmonyOS / 原生 Android 至少 3 台）并记录结果 → **仅 OnePlus PHB110（ColorOS / Android 16）单机验证**；其余品牌机型未覆盖（见 `docs/verify/acceptance-checklist.md` §9）
- [x] 3.7 普通模式内置模板兜底：catalog 的 `INTENT` / `DEEPLINK` 条目直接可用；`SHORTCUT_ONLY` / `MACRO_HINT` 条目在管理页可一键前往「新建自定义 + 录制宏」→ `data/repo/EntryLaunchPlanner.kt`（DIRECT / MACRO / SHORTCUT_ONLY / NEEDS_MACRO 能力判定 + `normalModeLaunch` + `macroDraftFor` 预填草稿）+ 管理页「录制宏」一键入口；`EntryLaunchPlannerTest` 9 项通过

## 4. 双半轮盘 UI 与手势（需求 3、4、5）
- [x] 4.1 `WheelScreen`：左右两个半圆轮盘（Canvas 弧线布局 + 图标加载 + 空态占位）→ `ui/wheel/WheelScreen.kt` + `WheelMath.kt`（角度 / 索引 / 吸附 / 缩放映射）+ `EntryIcon.kt`（应用图标加载与占位）
- [x] 4.2 展开 / 收起状态机（DualHalf / LeftExpanded / RightExpanded）：按住半屏向内滑阈值判定、放大置顶、另一轮盘缩小置底、反向滑 / 空白点击 / 返回键收起 → `WheelScreen` 手势状态机（阈值 48dp / 600dp/s、z 序与 alpha 置底、返回键拦截收起）；真机截图 `wheel-collapsed.png` `wheel-left-expanded.png` `wheel-right-expanded.png` `accept-right-expanded-recent.png`
- [x] 4.3 拨动滚动 + 中央放大（距中心衰减 scale）+ 松手 spring 吸附 + 首尾循环 → `WheelMath.kt` + `WheelScreen` 动画；`WheelMathTest` 通过；真机拨动吸附见 `wheel-right-demo1-focus.png`
- [x] 4.4 可执行性规则：仅居中条目可执行；单击中央大图标启动；非中央条目点击不启动；中央默认对齐最近使用项 → `WheelScreen` 中央命中区 + `EntryRules.latestUsable` 初始焦点；真机：展开右轮盘默认居中最近使用「乘车码」（`accept-right-expanded-recent.png`），单击中央启动（`launch-wechat-result.png` `macro-playing.png`）
- [x] 4.5 切换动画与性能（目标 60fps、减少不必要 recomposition）→ 动画使用 Compose `animate*AsState` / `Animatable` + `graphicsLayer`，状态以 `State` 最小化提升；真机主观流畅（未做 gfxinfo 量化，见验收清单 5.22）
- [x] 4.6 Compose 手势 / 状态机测试与真机手势验收清单 → `WheelMathTest`（吸附 / 循环 / 缩放 / 角度映射）+ 真机手势截图与 `docs/verify/acceptance-checklist.md` §5 逐条清单
- [x] 4.7 顶部水滴式「最近使用」容器：贴顶下垂的 Path 轮廓与高光渐变、与状态栏 / 顶边无缝过渡；展示最近使用条目（图标 + 名称 + 「最近」标）；单击直接启动；无记录 / 无可用条目时隐藏；展开态不遮挡中央焦点 → `ui/wheel/RecentDrop.kt`；真机：`wheel-collapsed.png`、`accept-right-expanded-recent.png`（水滴可见且不遮中央）、单击水滴启动并更新 usage 计数（验收清单 5.17 / 5.18）
- [x] 4.8 管理页 UI：条目列表（内置 / 扫描 / 宏 / 待确认）与能力徽标（用 `EntryLaunchPlanner`）、启用 / 禁用 / 排序 / 归类、未安装标识、`SHORTCUT_ONLY` / `MACRO_HINT` 条目「新建自定义 + 录制宏」一键入口（`macroDraftFor` 预填）、权限与默认桌面引导、音效 / 震动开关 → `ui/manage/ManageScreen.kt` + `LauncherRole.kt`；真机截图 `manage-screen.png` `accept-manage-rescan.png` `macro-review.png` 等

## 5. 音效与触感（需求 4、5）
- [x] 5.1 生成 / 加入 `tick`、`snap`、`expand`、`launch` 音效资源并用 SoundPool 预加载 → `tools/gen_sounds.py` 生成 `res/raw/tick.wav / snap.wav / expand.wav / launch.wav`；`fx/SaoMaFx.kt` SoundPool 预加载与释放
- [x] 5.2 封装 `VibrationEffect` 触感（越项 tick、吸附 click、展开 / 启动反馈），兼容 API 26–35 → `fx/SaoMaFx.kt` 按 API 分支（API 26+ `VibrationEffect.createOneShot / createWaveform`，API 31+ `VibratorManager`）
- [x] 5.3 越项 / 吸附触发与 30ms 节流；设置页「音效」「震动」开关分别持久化 → `fx/FeedbackController`（30ms 节流）+ `data/settings/UserSettings.kt`（DataStore 两个布尔键独立持久化）；`FeedbackControllerTest` 通过；真机管理页开关可切换
- [ ] 5.4 静音 / 勿扰 / 省电模式下的行为验证 → **未做真机专项测试**（验收清单 §9 已登记）

## 6. 启动链路（需求 2、6）
- [x] 6.1 `LaunchDispatcher`：支持 INTENT / DEEPLINK / SHORTCUT / MACRO 四类启动；按条目 `fallbacks` 逐级降级（失败回退应用首页）+ 异常兜底（含未导出组件的 SecurityException）→ `launch/LaunchDispatcher.kt`（纯决策，可单测）+ `launch/AndroidLaunchExecutor.kt`；`LaunchDispatcherTest` 通过；真机：微信显式 Intent（`launch-wechat-result.png`）、云闪付未导出被捕获不崩溃（task-2.4 §6.2）
- [x] 6.2 成功启动后记录最近使用（失败不写）→ `SaoMaRoot` 仅在 `LaunchOutcome.Launched` 时 `recordUsage`；真机 `db_probe` usage 仅含成功项（`alipay_scan` / `wechat_scan` / `alipay_ride` / `custom_macro_d09356a6`）
- [x] 6.3 失败提示（Snackbar + 引导录制宏）与后台弹出限制提示 / 跳转 → `SaoMaRoot` 失败弹窗（含原因 + 「录制宏」+ 后台弹出 / 自启动 / 电池优化提示）；真机 `launch-failure-dialog.png`；管理页「后台启动」说明卡（`accept-manage-rescan.png`）
- [ ] 6.4 内置 / 扫描 / 宏三类入口端到端真机验证（微信、支付宝、云闪付）→ 内置（微信扫一扫 / 支付宝三项）与宏（demo1）真机端到端通过；云闪付三项为 `SHORTCUT_ONLY`（普通模式仅能引导录制宏）；「扫描类入口」需默认桌面高级模式，真机未切换默认桌面验证（验收清单 §6 / §9）

## 7. 宏录制与无障碍回放（需求 8）
- [x] 7.1 `SaoMaAccessibilityService` 声明与 `accessibility_service_config.xml`（`canPerformGestures`、`canRetrieveWindowContent`、`flagReportViewIds`、`flagRetrieveInteractiveWindows`）→ `a11y/SaoMaAccessibilityService.kt` + `res/xml/accessibility_service_config.xml`（另含 `flagIncludeNotImportantViews`、`flagRequestFilterKeyEvents`）
- [x] 7.2 无障碍权限引导（检测开启状态 + 跳转设置 + 返回后刷新）→ `a11y/AccessibilityState.kt` + 管理页「无障碍服务」行（`LifecycleResumeEffect` 返回刷新）；真机 `accept-manage-rescan.png` 显示「✔ 无障碍服务：已开启（可录制 / 回放宏）」
- [x] 7.3 悬浮控制条（`TYPE_ACCESSIBILITY_OVERLAY`）：开始 / 结束 / 取消，不挡目标操作区 → `a11y/MacroOverlay.kt`（多候选窗口目标：API 30+ `createWindowContext(Display.DEFAULT_DISPLAY, TYPE_ACCESSIBILITY_OVERLAY, null)` 优先，`TYPE_APPLICATION_OVERLAY` 兜底）；真机悬浮条显示 `macro-recording-settings.png` `macro-playing.png`
- [x] 7.4 事件录制器：`TYPE_VIEW_CLICKED` → TapNode、`TYPE_VIEW_SCROLLED` → Scroll、窗口切换 → WaitWindow；密码 / 验证码类控件屏蔽 → `a11y/MacroRecorder.kt`（点击用子节点文案补 selector、滚动忽略 delta 0 抖动并 500ms 合并、密码 / 可编辑控件跳过文案）；`MacroRecorderStateTest` / `MacroMatchersTest` 通过；真机录到点击 + WaitWindow（`macro-review-*.png`）
- [x] 7.5 宏编辑器：步骤列表预览、删除、调整等待、插入「等待 / 启动应用 / 返回」→ `ui/macro/MacroCreateScreen.kt`（预览 / 删除 / 插入步骤 / 等待调整；`withLaunchPrefix` 自动前置 LaunchApp + 去重；`describeStep` 坐标兜底）；真机删除步骤 8→2 保存（`macro-review-8.png`）；`MacroEnsureLaunchStepTest` 通过
- [x] 7.6 回放引擎：节点点击（不可点击时上溯 clickable 父节点，仍不行用 bounds 中心坐标）、`dispatchGesture` 点击 / 滑动、节点轮询等待与超时、失败中止提示、中途取消 → `a11y/MacroPlayer.kt`（findNode / matchesNode / findByPoint / 5s 轮询 / 失败即终止 / 取消）；真机：成功（`macro-play-done.png`）、失败提示（`macro-play-failed.png`）、悬浮条「停止」（`macro-play-cancelled.png`）；音量下键在 ColorOS 不回调（保留实现，验收清单 7.11）
- [x] 7.7 创建入口流程：「新建自定义」→ 命名 / 选轮盘 / 图标 → 录制 → 保存进轮盘 → `MacroCreateScreen`（名称 1–20 字、轮盘选择、应用选择搜索、录制 / 预览 / 保存）；真机 `demo1` 保存进右轮盘（`wheel-with-macro.png`、DB `custom_macro_d09356a6`）
- [x] 7.8 隐私与存储：宏仅本地、不采集密码 / 验证码文本；删除宏同步移除入口 → Manifest 无 `INTERNET` 权限；`EntryRepository.deleteMacro` 事务同步删 entry + macro；真机删除 `demo2` 后 `db_probe` 确认 entries / macros 同步删除
- [x] 7.9 调研 GitHub（AutoX.js、GKD 等）记录借鉴点与许可证，落 `docs/references.md`；确认不复制 GPL 代码 → 已写 `docs/references.md`（AutoX.js GPL-2.0 + 继承 MPL-2.0 非商业；AutoJs6 MPL-2.0；GKD GPL-3.0；WheelPickerCompose Apache-2.0，均经 GitHub API / README 核实；主工程无 GPL 依赖、无复制代码）

## 8. Logo 与品牌（需求 10）
- [x] 8.1 设计「扫！码！」艺术字 logo，输出 `art/logo.svg` 与 `art/logo-512.png` → `tools/gen_logo.ps1`（Noto Sans SC Black 字形 → SVG path；圆角底渐变 + 暖白「扫」「码」+ 橙红「！」+ 斜切高光）生成 `art/logo.svg`、`art/logo-512.png`、`art/logo-192.png`、`art/logo-96.png`、`art/logo-48.png`
- [x] 8.2 生成 Android 矢量资源：adaptive icon（foreground / background）、Android 13+ monochrome、通知小图标 → `drawable/ic_launcher_foreground.xml` / `ic_launcher_background.xml`（`aapt:attr` 渐变）/ `ic_launcher_monochrome.xml` / `ic_stat_saoma.xml` + `mipmap-anydpi-v26/ic_launcher(.round).xml` 与 `mipmap-anydpi-v33/`（含 `<monochrome>`）；`ic_brand_logo.xml` 用于关于页 / Splash
- [x] 8.3 SplashScreen 与关于页展示 logo → `Theme.SaoMa.Splash`（parent `Theme.SplashScreen`，`windowSplashScreenBackground`=`saoma_ink_deep`，`windowSplashScreenAnimatedIcon`=`@mipmap/ic_launcher`，`postSplashScreenTheme`=`Theme.SaoMa`）+ `MainActivity.installSplashScreen()`；真机 `logo-splash-1.png`；`BrandLogo.kt` 改用 `ic_brand_logo` 矢量，关于页 `logo-about.png`
- [x] 8.4 48dp 桌面可读性与圆形遮罩检查；确认应用名「扫！码！」→ `art/logo-48.png` 目检可辨；`docs/verify/shots/logo-round-mask-preview.png` 圆形遮罩不裁字；真机桌面图标 `logo-home.png` / `logo-home-icon-zoom.png`，`ui_dump` 见 `desc='扫！码！'`

## 9. 测试与验收
- [x] 9.1 单元测试：分类器、LaunchSpec 降级决策、MacroStep 序列化、最近使用选择 → `gradlew testDebugUnitTest`：14 个套件 / **118 项全部通过**（含 MacroCodec / CatalogLoader / EntryRules / EntryLaunchPlanner / ShortcutClassifier / ShortcutScanner / ShortcutScanCoordinator / ShortcutMerger / LaunchDispatcher / WheelMath / FeedbackController / MacroRecorderState / MacroMatchers / MacroEnsureLaunchStep）
- [x] 9.2 真机验收清单：10 条需求与 5 个 capability 的 scenarios 逐条对应可复现步骤 → `docs/verify/acceptance-checklist.md`（逐 scenario 状态、证据截图、未验证项与原因汇总）
- [x] 9.3 `gradlew assembleDebug` 产出可安装 APK，并在至少一台真机完成安装与主流程验证 → APK `app/build/outputs/apk/debug/app-debug.apk`；OnePlus PHB110 / Android 16 真机安装并跑通主流程（见验收清单）
- [x] 9.4 `openspec validate add-saoma-dual-wheel --strict --no-color` → 通过（`npx @fission-ai/openspec@latest` 输出 `Change 'add-saoma-dual-wheel' is valid`）
