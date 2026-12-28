# Design: 扫！码！双半轮盘

## Context

- 需求来源：初始 10 条需求（安卓 APK / 主流扫码与码 / 左右双半轮盘 / 按住滑动展开 + 音效震动 / 拨动放大 / 单击居中项直达 + 顶部水滴式最近使用容器 / 初始化扫描长按快捷方式 / 自定义命名 + 宏录制回放 / 借鉴 GitHub / 「扫！码！」艺术字 logo）。
- 仓库当前为空，无既有代码与约定；本设计选定技术栈、模块边界与关键交互语义，作为 tasks 与 specs 的实现依据。
- 2026-12-28：任务 2.4 真机验证完成（OnePlus PHB110 / Android 16 / 微信 8.0.81 / 支付宝 12.12.62.8000 / 云闪付 10.4.0），结论已回填 `app/src/main/assets/catalog.json`，详见 `docs/verify/task-2.4-device-verification.md`。

## Goals / Non-Goals

**Goals**
- 单手两段手势（按住半屏滑入 → 拨动 → 单击居中项）直达任意主流 App 的扫一扫或码；顶部水滴容器一点直达最近使用条目。
- 冷启动初始化时自动发现本机长按快捷方式并正确归类，减少手工配置（仅默认桌面高级模式下可执行；普通模式以内置已验证模板 + 自定义宏为主）。
- 允许用户用「命名 + 录宏」补齐无快捷方式 / 无 deep link 的入口。
- 界面手感：清脆音效 + 轻震动，动画流畅（目标 60fps）。

**Non-Goals**
- 不做内置相机扫码（入口一律跳转到目标 App 的能力）。
- 不联网、不做账号、不云同步；不采集用户数据。
- 不做自动循环、定时、脚本市场；宏仅由用户显式录制和触发。
- 默认不替换系统桌面：普通模式不申请 HOME role；只有用户明确选择「设为默认桌面（高级模式）」时才申请默认 Launcher，且切换前需明确确认。

## Architecture

- 语言 / UI：Kotlin 2.x + Jetpack Compose（Material 3），单 Activity，edge-to-edge。
- 构建：AGP 8.x，minSdk 26，targetSdk / compileSdk 35，applicationId `com.saoma.quickwheel`，versionName `0.1.0`。
- 存储：Room（entries、macros、usage、overrides）+ DataStore Preferences（设置开关、首次引导标记）。
- 序列化：kotlinx.serialization（宏步骤 JSON）。
- 包结构（单模块 `app`）：
  - `ui/wheel`：双半轮盘、手势、动画、触感 / 音效触发
  - `ui/manage`：条目管理、待确认、设置、权限引导
  - `ui/macro`：新建自定义、宏编辑器、录制控制
  - `data`：Entry / Macro 模型、Room、DataStore、catalog 加载
  - `scanner`：ShortcutScanner、关键词分类器
  - `launch`：LaunchDispatcher、LaunchSpec
  - `a11y`：SaoMaAccessibilityService、MacroRecorder、MacroPlayer
  - `fx`：SoundPool + Vibrator 封装

## Decisions

### 1. 双半轮盘布局与展开语义（需求 3、4）

「左轮盘最上，右轮盘置下」在本文档定义为 **z 序 + 视觉层级**（已与用户确认，不做上下错位排列）：激活轮盘 `zIndex` 最高并放大到屏幕主要区域；非激活轮盘缩小下沉（scale ≈ 0.72、alpha ≈ 0.25、zIndex 更低）。

状态机：

```
DualHalf ──(左半屏按住向右滑 ≥ 阈值)──▶ LeftExpanded
DualHalf ──(右半屏按住向左滑 ≥ 阈值)──▶ RightExpanded
LeftExpanded / RightExpanded ──(反向滑 / 点击空白 / 返回键 / 启动成功)──▶ DualHalf
```

- 阈值：位移 ≥ 48dp 或速度 ≥ 600dp/s；未达阈值回弹不展开。
- 收起态（DualHalf）：左右半圆轮盘各贴屏幕左 / 右边缘，各示出 3–5 个最近 / 常用条目；最近使用条目固定显示在顶部水滴容器中（见 §1.1）。
- 展开态：轮盘弧线半径约 `min(screenW, screenH) * 0.36`，当前条目位于屏幕中心偏上的「中央焦点位」。
- 手势实现：Compose `pointerInput` + `awaitEachGesture`；展开后的拨动把垂直位移映射为弧线角度，松手 `Animatable.animateTo` + `spring` 吸附。
- 中央放大：`scale = lerp(1.5, 0.85, clamp(|angleOffset| / 90°))`；仅中央项显示标签与来源角标。
- 可执行性：**只有被吸附到中央焦点位的条目是可执行项**（放大至最大、显示标签与来源角标）；非中央条目仅作视觉预览，单击不触发启动；空轮盘不响应并给提示。
- 单击：中央大图标响应单击（`detectTapGestures(onTap)`）立即启动；不设双击手势（冗余且会引入双击等待延迟）。
- 循环滚动：首尾相接，越过端点继续循环。

### 1.1 顶部水滴式「最近使用」容器（需求 6 修订）

- 形态：位于屏幕最上端中央、从顶边向下垂出的水滴形容器——顶部收窄并与屏幕顶边 / 状态栏背景连成一体（edge-to-edge 绘制，顶边无可见分界线），向下膨出为圆润的底部弧线，左右以贝塞尔曲线过渡，带一层柔和渐变与高光；用 Compose `Canvas` + `Path` 绘制，内容区放在状态栏 inset 之下，容器本体高约 56dp（不含状态栏）。
- 内容：最近使用条目的图标（约 28dp）+ 名称（单行省略）+ 极小的「最近」角标；整块容器可点，热区 ≥ 48dp。
- 交互：单击容器即通过 `LaunchDispatcher` 启动最近使用条目（与轮盘居中项同一启动链路）；按下有缩放反馈与轻触感；不设双击手势。
- 显示规则：无成功启动记录时隐藏（不占位）；最近条目被禁用 / 目标卸载时回退到下一个最近可用条目，无可用条目则隐藏；收起态与展开态都常驻，展开时轮盘中央焦点布局避让顶部水滴，中央条目不被遮挡。
- 无障碍：`contentDescription = "最近使用：{名称}，点按启动"`。

### 2. 拨动反馈：音效 + 震动（需求 4、5）

- SoundPool 预加载：`tick.ogg`（~20ms 清脆高频短音）、`snap.ogg`（吸附确认，双音上行）、`expand.ogg`（展开 whoosh）、`launch.ogg`。
- 震动：API 26+ `VibrationEffect`；越项 tick 用短促轻震（~10–15ms，幅度中低），吸附用 `EFFECT_CLICK`；API 31+ 经 `VibratorManager`，26–30 经 `Vibrator` 兼容。
- 节流：tick 触发最小间隔 30ms，避免快速滑动时音效连成噪音。
- 设置：音效开关、震动开关分别持久化（DataStore）；关闭某开关不影响另一项。
- 系统静音 / 勿扰下的音效行为交给系统策略，应用不绕过。

### 3. 内置目录与启动链路（需求 2、6）

- `LaunchSpec` 四种形态（真机验证后新增 `INTENT`）：
  - `Intent(action, component, extras: Map<String,String>, flags)`：显式 `startActivity`（`FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TOP`）；用于微信——普通 String extras 已被微信 8.0.81 识别（原始快捷方式为 PersistableBundle）。
  - `DeepLink(uri, pkg, component?)`：`ACTION_VIEW` + `startActivity`（`FLAG_ACTIVITY_NEW_TASK`），先 `resolveActivity` 检查。
  - `Shortcut(pkg, shortcutId)`：`LauncherApps.startShortcut`，仅当本应用为默认桌面（见 §4）时可用。
  - `Macro(macroId)`：走宏回放。
- `LaunchDispatcher` 统一执行并按条目 `fallbacks` 逐级降级：`launch → fallbacks… → 应用首页`；全失败则提示并引导录制宏。
- 启动失败不计入最近使用；成功启动后写 `lastUsedAt` / `useCount`。
- 「最新」定义：`lastUsedAt` 最大且当前可用（enabled 且目标已安装）的条目；它同时展示在顶部水滴容器中（单击即启动），轮盘展开时中央默认对齐它；无记录时轮盘回退到 `sortOrder` 第一项，水滴容器隐藏。
- 内置目录 `app/src/main/assets/catalog.json`（2026-12-28 真机验证版）：顶层 `schemaVersion / updatedAt / verifiedOn / entries[]`；条目字段 `id / wheel / appName / packageName / label / icon / status / marker? / launch / fallbacks[] / shortcutRef? / verification`：
  - `status`：`verified`（真机可直达）/ `shortcut_only`（仅默认桌面模式可走快捷方式）/ `macro_hint`（需宏）；`marker`：`SHORTCUT_ONLY` / `MACRO_HINT`；`verification.result`：`ok / ok_indirect / blocked / failed / not_tested`。
  - **已验证可达**：
    - 微信扫一扫：`INTENT` action `com.tencent.mm.ui.ShortCutDispatchAction`，component `com.tencent.mm/com.tencent.mm.ui.LauncherUI`，extras `{ "LauncherUI.Shortcut.LaunchType": "launch_type_scan_qrcode" }` → 前台 `com.tencent.mm/.plugin.scanner.ui.BaseScanUI`（无效值对照停在 `LauncherUI`）。
    - 微信收付款：同 action / component，extras `{ "LauncherUI.Shortcut.LaunchType": "launch_type_offline_wallet" }` → `com.tencent.mm/.framework.app.UIPageFragmentActivity`（FLAG_SECURE 页面）。
    - 支付宝扫一扫：`DEEPLINK` `alipays://platformapi/startapp?saId=10000007`（备用 `alipays://platformapi/startapp?appId=10000007&sourceId=scan3dtouch`）→ `MainCaptureActivity`。
    - 支付宝付款码：`DEEPLINK` `alipays://platformapi/startapp?appId=20000056` → `OnsitepayActivity`（UI 文本：收付款 / 向商家付款 / 收钱 / 碰一下 / 分期付款码 / 转账）。
    - 支付宝乘车码：`DEEPLINK` `alipays://platformapi/startapp?saId=200011235` → `CSGAPushActivity`（与桌面固定快捷方式「支付宝乘车码」落点一致，FLAG_SECURE，间接验证）。
  - **不可直达**：微信乘车码（8.0.81 无乘车码快捷方式）、云闪付扫一扫 / 收付款 / 乘车码（长按快捷方式指向未导出的 `UPActivity3DTouch`；普通 App 亦无法读取 / 启动他应用快捷方式）→ `shortcut_only` + `MACRO_HINT`，快捷方式模板保存在 `shortcutRef`，仅供默认桌面模式使用；微信 / 支付宝医保码标记 `macro_hint`（本次未验证）。
  - **失效入口（不要使用）**：`weixin://scanqrcode`（启动即回桌面）、`weixin://dl/scan`（webview「当前页面无法访问」）；`upwallet://` 仅打开云闪付首页；`uppaywallet://` 落到 `UPActivityScanCodePayEntry`（乘车码页）但被加载遮罩卡住无法交互；云闪付 `UPActivityScan` / `UPActivityPaymentQrCodeOutNew` / `UPActivityReactNative` 均未导出。
  - 完整数据、证据与复现命令见 `docs/verify/task-2.4-device-verification.md`。

### 4. 本机快捷方式扫描与归类（需求 7）

- 接口：系统服务 `LauncherApps`：
  - 枚举已安装且有桌面入口的包：`launcherApps.getActivityList(null, Process.myUserHandle())`。
  - 每个包查 `ShortcutQuery().setPackage(pkg).setQueryFlags(FLAG_MATCH_DYNAMIC | FLAG_MATCH_MANIFEST | FLAG_MATCH_PINNED)` → `launcherApps.getShortcuts(query, user)`。
  - 提取 `id / shortLabel / longLabel / intent / 包名`；图标优先取快捷方式自带资源，取不到用应用图标。
  - **权限前提（2026-12-28 真机实测）**：Android 16 上 `ShortcutService` 只放行默认桌面（HOME role）；普通 App 调用 `getShortcuts / startShortcut` 抛 `SecurityException: Caller can't access shortcut information`，即使系统设置已允许「使用情况访问」（`GET_USAGE_STATS=allow` + Manifest `PACKAGE_USAGE_STATS`）仍不足（参考 HomeLink 对同一判定点的说明）。故扫描 SHALL 先检查 `launcherApps.hasShortcutHostPermission()`，仅返回 true（本应用为默认桌面）时执行。
- 关键词分类器（先 trim + 小写 + 去空白，按优先级）：
  1. 扫一扫类（→ 左轮盘 LEFT）：`扫一扫 | 扫码 | 扫描 | ^扫$ | scan | scanner | qr`
  2. 码类（→ 右轮盘 RIGHT）：`付款码 | 收付款 | 收款 | 支付码 | 乘车码 | 出行码 | 医保码 | 健康码 | 场所码 | code | pay | ride`
  3. 同时命中时「扫」优先；未命中 → PENDING（待确认，不上盘，仅在管理页展示供用户一键加入）。
- 去重与合并：`naturalKey = packageName + "#" + shortcutId`；与已有条目同包且对应同一能力时合并为一条并优先保留快捷方式启动指针。
- 时机（默认桌面模式下）：首次初始化（引导完成后）全量扫描（IO 协程，不阻塞首屏）；每次冷启动后台刷新；`LauncherApps.Callback`（或包变动广播）防抖 1s 增量刷新；另提供手动刷新。
- 用户覆盖：`EntryOverride(entryId, enabled, wheel, sortOrder)` 独立存放；重新扫描不得覆盖用户调整；卸载应用时移除其 SHORTCUT 条目，内置条目保留但标记「未安装」，MACRO 条目保留。
- 模式与降级：
  - **默认桌面模式**（`hasShortcutHostPermission() == true`）：执行完整扫描 + `LauncherApps.Callback` 监听；`shortcutRef` 对应条目可用 `LauncherApps.startShortcut` 启动。
  - **普通模式**（默认）：不调用会抛异常的接口（或捕获 `SecurityException` 后记住无权限状态，不重试）；直接使用内置目录已验证的 `INTENT` / `DEEPLINK` 条目 + 用户自定义宏；管理页说明原因并提供可选「设为默认桌面以开启自动扫描」入口（需用户明确确认，切换后桌面被本应用替代）。
  - 权限引导页不再把「使用情况访问」作为前置（实测无效）；返回空列表 → 提示「未发现快捷方式，可手动添加或录制宏」。

### 5. 自定义入口与宏录制 / 回放（需求 8）

**入口创建**
- 表单：名称（必填，1–20 字）、归属轮盘（左 / 右）、图标（默认目标应用图标，可选 emoji / 首字）、进入录制。
- 保存为 `Entry(kind = MACRO, launch = Macro(macroId))`，可随时编辑。

**无障碍服务**
- `SaoMaAccessibilityService`：`canPerformGestures=true`、`canRetrieveWindowContent=true`、`accessibilityFlags=flagReportViewIds|flagRetrieveInteractiveWindows`。
- 引导：录制 / 回放前检查服务是否已启用（`Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`）；未启用跳 `Settings.ACTION_ACCESSIBILITY_SETTINGS`，返回后刷新状态。

**录制**
- 控制条：`TYPE_ACCESSIBILITY_OVERLAY` 小悬浮条（开始 / 结束 / 取消），避开目标操作区；Android 13+ 配前台服务通知。
- 主模式（节点事件，免触摸拦截）：
  - `TYPE_VIEW_CLICKED` → `TapNode(selector)`：`viewIdResourceName / text / contentDescription / className / bounds`。
  - `TYPE_VIEW_SCROLLED` → `Scroll(direction, selector)`。
  - `TYPE_WINDOW_STATE_CHANGED` → `WaitWindow(pkg / activity / 标题, timeout)` 作为页面锚点。
  - 步骤间隔按事件时间差记录（夹在 200ms–10s）。
- 兜底模式（坐标手势）：用户主动选择后启用 `TYPE_ACCESSIBILITY_OVERLAY` 全屏透明采集层捕获 DOWN / MOVE / UP → `TapXY` / `Swipe`；系统不允许则该页面仅支持节点模式并提示。
- 隐私：`isPassword` 输入框及验证码类控件不记录文本；仅记录可点击控件的可见标识。

**回放**
- 步骤执行：
  - `TapNode`：当前活动窗口 root 上按 selector 匹配（可见优先），`performAction(ACTION_CLICK)`；节点不可点击则上溯最近 clickable 父节点；仍不行则取其 bounds 中心用 `dispatchGesture` 点击。
  - `TapXY / Swipe`：`dispatchGesture(GestureDescription)`（stroke 50–300ms）。
  - `WaitWindow / Wait(ms)`：轮询等待，默认超时 5s。
  - `Scroll`：`ACTION_SCROLL_FORWARD / BACKWARD`；`LaunchApp(pkg)` 启动目标包；`Back` 用 `performGlobalAction(GLOBAL_ACTION_BACK)`。
- 步骤间隔默认 300ms（可配置）；回放开始时本应用退到后台；提供悬浮「停止」或音量键中断。
- 失败：任一步超时 / 节点找不到 → 立即终止并提示失败步骤，不循环重试。
- 数据：`Macro(id, name, steps, createdAt, updatedAt)` 仅本地 Room；删除宏同步删除入口。

**借鉴调研**
- AutoX.js（Auto.js 社区维护分支，原 hyb1996/Auto.js）：无障碍节点操作、悬浮窗授权流程、手势回放 API 设计。
- GKD（gkd-kit/gkd）：无障碍节点选择器 / 规则匹配、权限引导与保活策略。
- WheelPickerCompose（jackhopner/WheelPickerCompose）：Compose 滚轮吸附与刻度反馈实现思路。
- 约束：只借鉴思路与接口设计；GPL 代码（如 AutoX.js）不得复制进主工程；调研结论落 `docs/references.md`（任务 7.9）。

### 6. 品牌标识「扫！码！」（需求 10）

- 主视觉：中文艺术字「扫！码！」——超粗黑体字形、字距收紧、整体轻微前倾（约 -6°）；「扫」「码」用暖白 `#F5F7FA`，两个「！」用强调橙红 `#FF5A1F` 并加一笔斜切高光；背景为深墨蓝渐变 `#0B1020 → #1A2233`。
- 交付：
  - `art/logo.svg`（矢量源，含安全边距）+ `art/logo-512.png`（512×512）。
  - Android 自适应图标：`ic_launcher_foreground.xml`（文字转路径的 VectorDrawable）+ `ic_launcher_background.xml`，遵守 66% 安全区，48dp 可读。
  - Android 13+ `monochrome` 主题图标；通知小图标简化为单色「扫」字。
  - SplashScreen（`windowSplashScreenAnimatedIcon`）与「关于」页复用同一 logo。
- 约束：圆形 / 圆角方形 mask 下文字不被裁切；小尺寸仍能辨认「扫码」。

## Risks / Trade-offs

| 风险 | 影响 | 缓解 |
| --- | --- | --- |
| 平台限制：普通 App 无法读取 / 启动他应用快捷方式（Android 16 实测，仅默认桌面可读） | 需求 7 自动扫描在普通模式下不可用；云闪付快捷方式无法直达 | 内置已验证的 INTENT / DEEPLINK 模板（微信 / 支付宝已覆盖）；默认桌面模式可选；云闪付等用宏补齐（见 docs/verify/task-2.4-device-verification.md） |
| 目标 App 的 scheme / 参数随版本变化 | 直达失败 | catalog 记录 verifiedOn 版本与验证证据；按 fallbacks 逐级降级；升级后重跑 tools/shortcut-probe 复验 |
| 后台启动 / 电池优化拦截跳转 | 跳转失败 | 提示允许后台弹出 / 自启动；从轮盘前台触发 |
| ColorOS 等系统对跨应用跳转弹确认框（「“扫！码！”想要打开“支付宝”小程序」，含「始终允许打开」；实测勾选后仍可能再次弹出） | 首次或再次启动被系统弹窗打断，需用户点「打开」 | 首次跳转前给出说明文案；不依赖「始终允许」持久生效；跳转后检测目标是否在前台，否则提示用户点「打开」 |
| 无障碍能力被系统判定敏感 | 信任 / 上架风险 | 仅本地、用户显式触发、不采集密码、录制前弹说明 |
| 坐标型宏受分辨率 / 布局变化影响 | 回放失败 | 节点优先、坐标兜底；步骤可编辑 |
| 音效 / 震动过于频繁 | 打扰 | 30ms 节流；两项开关独立 |

## Open Questions

- 无。
- 已确认（2026-12-28，用户确认）：受 Android 平台限制，普通模式下无法读取他应用长按快捷方式（实测 `PACKAGE_USAGE_STATS` 无效）；需求 7 定为「普通模式用内置已验证模板（INTENT / DEEPLINK）+ 自定义宏；只有宏与默认桌面高级模式才扫描/启动他应用快捷方式」。

## Migration Plan

全新项目，无迁移。落地顺序：脚手架 → 数据 / 目录 → 扫描器 → 轮盘 UI / 反馈 → 启动链路 → 宏 → logo → 测试验收。

## Validation

- 单元测试：分类器、LaunchSpec 降级决策、MacroStep 序列化、最近使用选择。
- Compose / 仪器测试：轮盘手势状态机、吸附索引、居中项单击触发、顶部水滴容器显示与点击。
- 真机验收：逐条对照 10 条需求与 5 个 capability 的 scenarios。
- 真机验证工具：`tools/shortcut-probe`（`LauncherApps.getShortcuts / startShortcut` / 显式 Intent 探测），验证记录见 `docs/verify/task-2.4-device-verification.md`。
